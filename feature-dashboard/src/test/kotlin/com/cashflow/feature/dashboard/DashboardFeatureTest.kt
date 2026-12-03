package com.cashflow.feature.dashboard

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
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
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
class DashboardFeatureTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L // ~2025-12-01-ish UTC
    }

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("cashflow_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        prefsStore = SharedPrefsAppPreferencesStore(context)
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

    private fun createVm(
        txnRepo: RoomTransactionRepository,
        accountRepo: RoomAccountRepository,
        categoryRepo: RoomCategoryRepository,
        subRepo: RoomSubscriptionRepository,
        clarRepo: RoomClarificationRepository,
    ) = DashboardViewModel(
        transactionRepository = txnRepo,
        accountRepository = accountRepo,
        categoryRepository = categoryRepo,
        subscriptionRepository = subRepo,
        clarificationRepository = clarRepo,
        appPreferencesStore = prefsStore,
        wallClock = clock,
    )

    @Test
    fun dashboardViewModel_aggregatesLiveIncomeExpensesClarificationsAndSubscriptions() = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }

        val todayLocal = java.time.Instant.ofEpochMilli(clock.nowEpochMs())
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
        val epoch = todayLocal.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account(
                id = "acc_1",
                name = "HDFC Savings",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_inc",
                amountMinor = 10_000_00L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.INCOME,
                direction = TransactionDirection.CREDIT,
                occurredAtEpochMs = epoch,
                localDate = todayLocal.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_SALARY,
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_inc",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_exp",
                amountMinor = 2_500_00L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = todayLocal.toString(),
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.LOW,
                confidenceScore = 40,
                verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
                dedupFingerprint = "fp_exp",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        clarRepo.upsert(
            PendingClarification(
                id = "clar_1",
                transactionId = "t_exp",
                promptReason = ClarificationPromptReason.UNKNOWN_MERCHANT,
                status = ClarificationStatus.OPEN,
                createdAtEpochMs = epoch,
            ),
        )
        subRepo.upsertSubscription(
            Subscription(
                id = "sub_1",
                name = "Netflix",
                amountMinor = 64_900L,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = todayLocal.minusMonths(2).toString(),
                nextDueDateLocal = todayLocal.plusDays(5).toString(),
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        // Use calendar month so the seeded "today" transactions fall in-window regardless of salary cycle default.
        prefsStore.setFinancialPeriod(
            FinancialPeriodPreferences(kind = FinancialPeriodKind.CALENDAR_MONTH),
        )

        val vm = createVm(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo)
        try {
            val state = withTimeout(5_000) { vm.uiState.first { it.activeAccountCount == 1 } }

            assertThat(state.snapshot.summary.grossIncome.amountMinor).isEqualTo(1_000_000L)
            assertThat(state.snapshot.summary.netExpenses.amountMinor).isEqualTo(250_000L)
            assertThat(state.snapshot.summary.netCashFlow.amountMinor).isEqualTo(750_000L)
            assertThat(state.snapshot.pendingClarificationsCount).isEqualTo(1)
            assertThat(state.snapshot.subscriptionPortfolio.monthlyNormalizedTotal.amountMinor).isEqualTo(64_900L)
            assertThat(state.recentTransactions).hasSize(2)
            assertThat(state.periodPreferences.kind).isEqualTo(FinancialPeriodKind.CALENDAR_MONTH)
            assertThat(state.resolvedPeriod.start.dayOfMonth).isEqualTo(1)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun dashboardViewModel_excludesStagingAccountAndIgnoredTxnsAndComputesPortfolioNetWorth(): Unit = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }

        val todayLocal = java.time.Instant.ofEpochMilli(clock.nowEpochMs())
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
        val epoch = todayLocal.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        accountRepo.upsert(
            Account(
                id = "acc_sav",
                name = "SBI Savings",
                accountType = AccountType.SAVINGS,
                openingBalanceMinor = 4_000_000L,
                currency = CurrencyCode.INR,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        accountRepo.upsert(
            Account(
                id = "acc_cc",
                name = "HDFC Millennia",
                accountType = AccountType.CREDIT_CARD,
                openingBalanceMinor = 1_000_000L,
                creditLimitMinor = 5_000_000L,
                currency = CurrencyCode.INR,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        accountRepo.upsert(
            Account(
                id = com.cashflow.core.intelligence.AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID,
                name = "Unassigned Inbox",
                accountType = AccountType.CUSTOM,
                ownershipStatus = com.cashflow.core.model.AccountOwnershipStatus.UNASSIGNED_SYSTEM,
                currency = CurrencyCode.INR,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_staged",
                amountMinor = 50_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = todayLocal.toString(),
                accountId = com.cashflow.core.intelligence.AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID,
                detectedAccountHint = "Kotak ••••7744",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.LOW,
                confidenceScore = 40,
                verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
                dedupFingerprint = "fp_staged",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_ignored",
                amountMinor = 90_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = todayLocal.toString(),
                accountId = "acc_sav",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.LOW,
                confidenceScore = 20,
                verificationStatus = VerificationStatus.IGNORED,
                dedupFingerprint = "fp_ignored",
                isExcludedFromTotals = true,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )

        prefsStore.setFinancialPeriod(
            FinancialPeriodPreferences(kind = FinancialPeriodKind.CALENDAR_MONTH),
        )

        val vm = createVm(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo)
        try {
            val state = withTimeout(5_000) { vm.uiState.first { it.activeAccountCount == 2 } }
            assertThat(state.activeAccountCount).isEqualTo(2)
            assertThat(state.snapshot.portfolio.totalAssets.amountMinor).isEqualTo(4_000_000L)
            assertThat(state.snapshot.portfolio.totalLiabilities.amountMinor).isEqualTo(1_000_000L)
            assertThat(state.snapshot.portfolio.netWorth.amountMinor).isEqualTo(3_000_000L)
            assertThat(state.snapshot.portfolio.totalAvailableCreditLimit.amountMinor).isEqualTo(4_000_000L)
            assertThat(state.snapshot.pendingAccountConfirmationsCount).isEqualTo(1)
            assertThat(state.recentTransactions.map { it.id }).containsExactly("t_staged")
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun dashboardViewModel_respectsSalaryCyclePeriodAndOffset() = runBlocking {
        val accountRepo = RoomAccountRepository { db }
        val categoryRepo = RoomCategoryRepository { db }
        val txnRepo = RoomTransactionRepository { db }
        val subRepo = RoomSubscriptionRepository { db }
        val clarRepo = RoomClarificationRepository { db }

        prefsStore.setFinancialPeriod(
            FinancialPeriodPreferences(
                kind = FinancialPeriodKind.SALARY_CYCLE,
                salaryCycleStartDay = 25,
            ),
        )

        val vm = createVm(txnRepo, accountRepo, categoryRepo, subRepo, clarRepo)
        try {
            val state = withTimeout(5_000) { vm.uiState.first { !it.isLoading } }
            assertThat(state.periodPreferences.kind).isEqualTo(FinancialPeriodKind.SALARY_CYCLE)
            assertThat(state.resolvedPeriod.start.dayOfMonth).isEqualTo(25)

            vm.shiftPeriod(-1)
            val previous = withTimeout(5_000) { vm.uiState.first { it.periodOffset == -1 } }
            assertThat(previous.resolvedPeriod.start).isEqualTo(state.resolvedPeriod.previousStart)
            assertThat(previous.resolvedPeriod.end).isEqualTo(state.resolvedPeriod.previousEnd)

            vm.setPeriodKind(FinancialPeriodKind.CALENDAR_MONTH)
            val switched = withTimeout(5_000) {
                vm.uiState.first {
                    it.periodPreferences.kind == FinancialPeriodKind.CALENDAR_MONTH && it.periodOffset == 0
                }
            }
            assertThat(switched.resolvedPeriod.start.dayOfMonth).isEqualTo(1)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
