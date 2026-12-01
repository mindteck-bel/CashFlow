package com.cashflow.feature.insights

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class InsightsFeatureTest {

    private lateinit var db: CashFlowDatabase
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, clock.nowEpochMs())
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun insightsViewModel_switchesPeriodFiltersAndExcludesInternalTransfers() = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }

        val today = LocalDate.now()
        val epoch = today.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account("acc_1", "HDFC", AccountType.SAVINGS, currency = CurrencyCode.INR, createdAtEpochMs = epoch, updatedAtEpochMs = epoch),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_this_month",
                amountMinor = 300_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_GROCERIES,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_tm",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_internal_transfer",
                amountMinor = 900_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.INTERNAL_TRANSFER,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = today.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_INTERNAL_TRANSFER,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_it",
                isExcludedFromTotals = true,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        val vm = InsightsViewModel(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo)
        try {
            val monthly = withTimeout(5_000) {
                vm.uiState.first { it.snapshot.summary.netExpenses.amountMinor == 300_000L }
            }
            assertThat(monthly.selectedPeriod).isEqualTo(InsightsPeriod.MONTHLY)
            assertThat(monthly.snapshot.summary.excludedTransferVolume.amountMinor).isEqualTo(900_000L)

            vm.selectPeriod(InsightsPeriod.YEARLY)
            val yearly = withTimeout(5_000) {
                vm.uiState.first { it.selectedPeriod == InsightsPeriod.YEARLY }
            }
            assertThat(yearly.snapshot.monthlyTrends).hasSize(12)
            assertThat(yearly.snapshot.summary.netExpenses.amountMinor).isEqualTo(300_000L)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
