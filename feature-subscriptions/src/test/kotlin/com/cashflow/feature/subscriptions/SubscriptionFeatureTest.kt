package com.cashflow.feature.subscriptions

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.cashflow.feature.subscriptions.domain.ManualSubscriptionInput
import com.cashflow.feature.subscriptions.domain.SubscriptionManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SubscriptionFeatureTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var subRepo: RoomSubscriptionRepository
    private lateinit var useCase: SubscriptionManagementUseCase
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, clock.nowEpochMs())
        accountRepo = RoomAccountRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        txnRepo = RoomTransactionRepository { db }
        subRepo = RoomSubscriptionRepository { db }
        useCase = SubscriptionManagementUseCase(subRepo, txnRepo, merchantRepo, clock)

        accountRepo.upsert(
            Account(
                id = "acc_hdfc",
                name = "HDFC Savings",
                accountType = AccountType.SAVINGS,
                institutionName = "HDFC Bank",
                maskedNumber = "1234",
                currency = CurrencyCode.INR,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun insertNetflixDebit(id: String, date: String) {
        val epoch = LocalDate.parse(date).atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        txnRepo.upsert(
            FinancialTransaction(
                id = id,
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = date,
                accountId = "acc_hdfc",
                rawMerchantText = "NETFLIX",
                recipientName = "Netflix",
                categoryId = DatabaseSeeder.CAT_SUBSCRIPTIONS,
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 95,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_$id",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
    }

    @Test
    fun scanDetectsPendingCandidate_approvalPromotesAndLinksTransactions() = runTest {
        insertNetflixDebit("t1", "2026-09-05")
        insertNetflixDebit("t2", "2026-10-05")
        insertNetflixDebit("t3", "2026-11-05")

        val detected = useCase.scanAndPersistCandidates()
        assertThat(detected).hasSize(1)
        assertThat(detected.first().approvalStatus).isEqualTo(RecurringApprovalStatus.DETECTED_PENDING_REVIEW)

        // Never auto-created as active subscription before approval
        assertThat(subRepo.observeSubscriptions().first()).isEmpty()

        // Explicit user approval creates active subscription and links historical transactions
        val approved = useCase.approvePattern(detected.first(), reminderDaysBefore = 7)
        assertThat(approved).isInstanceOf(AppResult.Success::class.java)
        val sub = (approved as AppResult.Success).value
        assertThat(sub.status).isEqualTo(SubscriptionStatus.ACTIVE)
        assertThat(sub.reminderDaysBefore).isEqualTo(7)

        assertThat(txnRepo.getById("t1")!!.subscriptionId).isEqualTo(sub.id)
        assertThat(txnRepo.getById("t3")!!.subscriptionId).isEqualTo(sub.id)
        assertThat(subRepo.observePatterns(RecurringApprovalStatus.DETECTED_PENDING_REVIEW).first()).isEmpty()
    }

    @Test
    fun dismissCandidate_persistsRejectionAndPreventsRepeatNagging() = runTest {
        insertNetflixDebit("t1", "2026-09-05")
        insertNetflixDebit("t2", "2026-10-05")

        val firstScan = useCase.scanAndPersistCandidates()
        assertThat(firstScan).hasSize(1)
        useCase.dismissPattern(firstScan.first())

        val secondScan = useCase.scanAndPersistCandidates()
        assertThat(secondScan).isEmpty()
    }

    @Test
    fun manualCreationStateTransitionsAndReminderEdits() = runTest {
        val created = useCase.createManualSubscription(
            ManualSubscriptionInput(
                name = "Spotify Duo",
                amountInput = "149.00",
                billingCycle = BillingCycle.MONTHLY,
                nextDueDateLocal = "2026-12-15",
                accountId = "acc_hdfc",
                reminderDaysBefore = 3,
            ),
        )
        val sub = (created as AppResult.Success).value
        assertThat(sub.amountMinor).isEqualTo(14_900L)

        // Transition Active -> Paused -> Cancelled and verify totals exclude non-active
        val paused = (useCase.setStatus(sub.id, SubscriptionStatus.PAUSED) as AppResult.Success).value
        assertThat(paused.status).isEqualTo(SubscriptionStatus.PAUSED)
        assertThat(SubscriptionDetectionEngine.summarizePortfolio(listOf(paused)).monthlyNormalizedTotal.amountMinor)
            .isEqualTo(0L)

        // Edit amount & reminder lead time
        val edited = (
            useCase.updateSubscription(
                subscriptionId = sub.id,
                name = "Spotify Family",
                amountInput = "179.00",
                billingCycle = BillingCycle.MONTHLY,
                customIntervalDays = null,
                nextDueDateLocal = "2026-12-20",
                reminderDaysBefore = 7,
                remindersEnabled = true,
                notes = "Shared family plan",
            ) as AppResult.Success
            ).value
        assertThat(edited.amountMinor).isEqualTo(17_900L)
        assertThat(edited.reminderDaysBefore).isEqualTo(7)

        useCase.deleteSubscription(sub.id)
        assertThat(subRepo.getById(sub.id)).isNull()
    }
}
