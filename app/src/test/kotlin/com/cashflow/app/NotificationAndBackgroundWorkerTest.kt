package com.cashflow.app

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import com.cashflow.app.background.BackgroundWorkScheduler
import com.cashflow.app.background.BootCompletedReschedulerReceiver
import com.cashflow.app.background.BudgetThresholdAlertEvaluator
import com.cashflow.app.background.MonthlySummaryEvaluator
import com.cashflow.app.background.ReminderDeduplicationStore
import com.cashflow.app.background.UpcomingBillsAndEmiEvaluator
import com.cashflow.app.notifications.CashFlowNotificationCategory
import com.cashflow.app.notifications.CashFlowNotificationCenter
import com.cashflow.app.notifications.CashFlowNotificationChannels
import com.cashflow.app.notifications.NotificationDispatchResult
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomFinancialObligationRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationAndBackgroundWorkerTest {

    private lateinit var app: Application
    private lateinit var db: CashFlowDatabase
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var notificationCenter: CashFlowNotificationCenter
    private lateinit var dedupStore: ReminderDeduplicationStore
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var subRepo: RoomSubscriptionRepository
    private lateinit var obligationRepo: RoomFinancialObligationRepository
    private lateinit var budgetRepo: RoomBudgetGoalRepository
    private lateinit var clarificationRepo: RoomClarificationRepository

    private var nowEpochMs = LocalDate.of(2026, 12, 1)
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = 10_000L
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("cashflow_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("cashflow_reminder_dedup", Context.MODE_PRIVATE).edit().clear().commit()

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        shadowOf(keyguard).setIsDeviceLocked(false)

        db = Room.inMemoryDatabaseBuilder(app, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = SharedPrefsAppPreferencesStore(app)
        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        sessionManager.initializeFromVaultStatus(true)
        notificationCenter = CashFlowNotificationCenter(app, prefsStore, sessionManager)
        dedupStore = ReminderDeduplicationStore(app)

        accountRepo = RoomAccountRepository { db }
        categoryRepo = RoomCategoryRepository { db }
        txnRepo = RoomTransactionRepository { db }
        subRepo = RoomSubscriptionRepository { db }
        obligationRepo = RoomFinancialObligationRepository { db }
        budgetRepo = RoomBudgetGoalRepository { db }
        clarificationRepo = RoomClarificationRepository { db }

        runBlocking<Unit> {
            DatabaseSeeder(wallClock).seedIfNeeded(db)
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun allSixChannelsRegisteredWithVisibilitySecretAndRedactedPublicVersion() {
        CashFlowNotificationChannels.ensureAllRegistered(app)
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = nm.notificationChannels
        val channelIds = channels.map { it.id }

        assertThat(channelIds).containsAtLeastElementsIn(
            CashFlowNotificationCategory.entries.map { it.channelId },
        )
        CashFlowNotificationCategory.entries.forEach { category ->
            val channel = nm.getNotificationChannel(category.channelId)
            assertThat(channel).isNotNull()
            assertThat(channel.lockscreenVisibility).isEqualTo(Notification.VISIBILITY_SECRET)
        }

        // Unlock vault, lock device keyguard -> notification must redact sensitive financial text
        sessionManager.unlock(ByteArray(32) { 7 })
        val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        shadowOf(keyguard).setIsDeviceLocked(true)

        val result = notificationCenter.postNotification(
            category = CashFlowNotificationCategory.NEW_TRANSACTIONS,
            notificationId = 101,
            unlockedTitle = "₹1,450.00 at Swiggy",
            unlockedBody = "HDFC Bank ••••4321",
        )
        assertThat(result).isEqualTo(NotificationDispatchResult.Posted(101, redacted = true))

        val posted = shadowOf(nm).getNotification(101)
        assertThat(posted).isNotNull()
        assertThat(posted.visibility).isEqualTo(Notification.VISIBILITY_SECRET)
        assertThat(posted.publicVersion).isNotNull()
        val title = posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertThat(title).doesNotContain("Swiggy")
        assertThat(title).doesNotContain("1,450")
        assertThat(text).doesNotContain("4321")
        assertThat(text).doesNotContain("HDFC")
    }

    @Test
    fun notificationCenterHandlesPermissionDenialPreferenceOffAndLockedVaultSafely() {
        // 1. Vault locked -> suppresses sensitive alerts
        val lockedResult = notificationCenter.postNotification(
            category = CashFlowNotificationCategory.BUDGET_WARNINGS,
            notificationId = 201,
            unlockedTitle = "Budget Exceeded",
            unlockedBody = "₹12,000 spent",
        )
        assertThat(lockedResult).isEqualTo(NotificationDispatchResult.SuppressedWhileLocked)

        // 2. Vault unlocked + category disabled -> DisabledByPreference
        sessionManager.unlock(ByteArray(32) { 3 })
        prefsStore.updateNotifications { it.copy(budgetWarningAlerts = false) }
        val disabledResult = notificationCenter.postNotification(
            category = CashFlowNotificationCategory.BUDGET_WARNINGS,
            notificationId = 202,
            unlockedTitle = "Budget Exceeded",
            unlockedBody = "₹12,000 spent",
        )
        assertThat(disabledResult).isEqualTo(NotificationDispatchResult.DisabledByPreference)

        // 3. POST_NOTIFICATIONS denied on API 33+ -> returns PermissionDenied without crashing
        prefsStore.updateNotifications { it.copy(budgetWarningAlerts = true) }
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val deniedResult = notificationCenter.postNotification(
            category = CashFlowNotificationCategory.BUDGET_WARNINGS,
            notificationId = 203,
            unlockedTitle = "Budget Exceeded",
            unlockedBody = "₹12,000 spent",
        )
        assertThat(deniedResult).isEqualTo(NotificationDispatchResult.PermissionDenied)
    }

    @Test
    fun upcomingBillsAndEmiEvaluatorDeduplicatesRemindersAndRespectsLockedVault(): Unit = runBlocking {
        seedAccount("acc_1")
        subRepo.upsertSubscription(
            Subscription(
                id = "sub_netflix",
                name = "Netflix",
                accountId = "acc_1",
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2026-01-03",
                nextDueDateLocal = "2026-12-03",
                reminderDaysBefore = 3,
                remindersEnabled = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        subRepo.upsertSubscription(
            Subscription(
                id = "sub_paused",
                name = "Paused Plan",
                accountId = "acc_1",
                amountMinor = 29_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.PAUSED,
                startDateLocal = "2026-01-02",
                nextDueDateLocal = "2026-12-02",
                reminderDaysBefore = 3,
                remindersEnabled = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        // Prior month EMI paid 2026-11-02 -> next EMI due 2026-12-02 (1 day from 2026-12-01)
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_emi_1",
                accountId = "acc_1",
                transactionType = TransactionType.EMI,
                direction = TransactionDirection.DEBIT,
                amountMinor = 1_500_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs - 29L * 86_400_000L,
                localDate = "2026-11-02",
                rawMerchantText = "HDFC Home Loan EMI",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 95,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "emi_fp_1",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        val evaluator = UpcomingBillsAndEmiEvaluator(
            vaultSessionManager = sessionManager,
            subscriptionRepository = subRepo,
            transactionRepository = txnRepo,
            financialObligationRepository = obligationRepo,
            deduplicationStore = dedupStore,
            notificationCenter = notificationCenter,
            wallClock = wallClock,
        )

        // While vault is locked -> 0 alerts
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(0)

        // Unlock -> posts exactly 2 (1 active subscription + 1 EMI; paused subscription skipped)
        sessionManager.unlock(ByteArray(32) { 5 })
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(2)

        // Second run on same day -> 0 duplicates!
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(0)
    }

    @Test
    fun budgetThresholdAlertEvaluatorAlertsOncePerThresholdCrossing(): Unit = runBlocking {
        seedAccount("acc_1")
        budgetRepo.upsertBudget(
            Budget(
                id = "b_food",
                name = "Food & Dining Budget",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 1_000_000L, // ₹10,000
                currency = CurrencyCode.INR,
                warningThresholdPct = 80,
                isActive = true,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        // Spend ₹8,500 (85% -> APPROACHING_LIMIT)
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_food_1",
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                amountMinor = 850_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "food_1",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        val evaluator = BudgetThresholdAlertEvaluator(
            vaultSessionManager = sessionManager,
            accountRepository = accountRepo,
            budgetGoalRepository = budgetRepo,
            transactionRepository = txnRepo,
            categoryRepository = categoryRepo,
            deduplicationStore = dedupStore,
            notificationCenter = notificationCenter,
            wallClock = wallClock,
        )

        sessionManager.unlock(ByteArray(32) { 9 })
        // First run crosses 80% -> 1 alert
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(1)
        // Repeat run -> 0 alerts (deduplicated)
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(0)

        // Add ₹2,000 more -> crosses 100% (EXCEEDED) -> 1 alert
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_food_2",
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                amountMinor = 200_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs + 1000L,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "food_2",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(1)
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(0)
    }

    @Test
    fun monthlySummaryEvaluatorPostsOncePerMonthWithinWindow() = runBlocking {
        seedAccount("acc_1")
        // November income + expense
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_nov_inc",
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_SALARY,
                transactionType = TransactionType.INCOME,
                direction = TransactionDirection.CREDIT,
                amountMinor = 5_000_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs - 10L * 86_400_000L,
                localDate = "2026-11-20",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 98,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "nov_inc",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )

        val evaluator = MonthlySummaryEvaluator(
            vaultSessionManager = sessionManager,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            categoryRepository = categoryRepo,
            subscriptionRepository = subRepo,
            clarificationRepository = clarificationRepo,
            deduplicationStore = dedupStore,
            notificationCenter = notificationCenter,
            wallClock = wallClock,
        )

        sessionManager.unlock(ByteArray(32) { 4 })
        // Outside summary window (day 10) -> 0
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 10))).isEqualTo(0)
        // Within window (day 1) -> posts once for 2026-11
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 1))).isEqualTo(1)
        // Second run -> deduplicated (0)
        assertThat(evaluator.evaluate(LocalDate.of(2026, 12, 2))).isEqualTo(0)
    }

    @Test
    fun workManagerRequestsEnforceBatteryNotLowAndBootReceiverReschedulesSafely() {
        val requests = listOf(
            BackgroundWorkScheduler.buildUpcomingBillsRequest(),
            BackgroundWorkScheduler.buildBudgetAlertRequest(),
            BackgroundWorkScheduler.buildMonthlySummaryRequest(),
        )
        requests.forEach { request ->
            val constraints = request.workSpec.constraints
            assertThat(constraints.requiresBatteryNotLow()).isTrue()
            assertThat(constraints.requiredNetworkType).isEqualTo(NetworkType.NOT_REQUIRED)
        }

        // Ensure WorkManager is initialized for Robolectric boot receiver test
        runCatching {
            WorkManager.initialize(app, Configuration.Builder().build())
        }

        val receiver = BootCompletedReschedulerReceiver()
        // Untrusted / unrelated action is safely ignored
        receiver.onReceive(app, Intent("com.evil.UNEXPECTED_ACTION"))
        // Valid BOOT_COMPLETED action reschedules without throwing
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))

        val wm = WorkManager.getInstance(app)
        val billsWork = wm.getWorkInfosForUniqueWork(BackgroundWorkScheduler.WORK_UPCOMING_BILLS_EMI).get()
        val budgetWork = wm.getWorkInfosForUniqueWork(BackgroundWorkScheduler.WORK_BUDGET_ALERTS).get()
        val summaryWork = wm.getWorkInfosForUniqueWork(BackgroundWorkScheduler.WORK_MONTHLY_SUMMARY).get()

        assertThat(billsWork).isNotEmpty()
        assertThat(budgetWork).isNotEmpty()
        assertThat(summaryWork).isNotEmpty()
    }

    private suspend fun seedAccount(id: String) {
        accountRepo.upsert(
            Account(
                id = id,
                name = "HDFC Savings",
                accountType = AccountType.SAVINGS,
                institutionName = "HDFC",
                maskedNumber = "4321",
                currency = CurrencyCode.INR,
                openingBalanceMinor = 5_000_000L,
                calculatedBalanceMinor = 5_000_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
    }
}
