package com.cashflow.feature.clarification

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.intelligence.TransactionClassificationEngine
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import com.cashflow.feature.clarification.notification.ClarificationActionIntentValidator
import com.cashflow.feature.clarification.notification.ClarificationActionReceiver
import com.cashflow.feature.clarification.notification.SmartClarificationNotifier
import com.cashflow.feature.clarification.notification.ValidatedClarificationAction
import com.cashflow.feature.clarification.policy.ClarificationAssistantSettings
import com.cashflow.feature.clarification.policy.ClarificationInteractionMode
import com.cashflow.feature.clarification.policy.ClarificationRateLimiter
import com.cashflow.feature.clarification.policy.ClarificationSettingsStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartTransactionAssistantTest {

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var learningEngine: MerchantLearningEngine
    private lateinit var useCase: ClarificationResolutionUseCase
    private lateinit var settingsStore: InMemorySettingsStore
    private lateinit var rateLimiter: ClarificationRateLimiter
    private lateinit var notifier: SmartClarificationNotifier

    private var nowEpochMs = 1_764_556_800_000L
    private var monoElapsedMs = 100_000L

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monoClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = monoElapsedMs
    }

    private lateinit var testAccount: Account

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        merchantRepo = RoomMerchantRepository { database }
        clarificationRepo = RoomClarificationRepository { database }
        learningEngine = MerchantLearningEngine(merchantRepo, wallClock)
        useCase = ClarificationResolutionUseCase(
            clarificationRepository = clarificationRepo,
            transactionRepository = txnRepo,
            accountRepository = accountRepo,
            merchantRepository = merchantRepo,
            merchantLearningEngine = learningEngine,
            wallClock = wallClock,
        )
        settingsStore = InMemorySettingsStore()
        rateLimiter = ClarificationRateLimiter(monoClock)
        notifier = SmartClarificationNotifier(
            context = context,
            settingsStore = settingsStore,
            rateLimiter = rateLimiter,
            safeLogger = NoOpSafeLogger,
        )

        testAccount = Account(
            id = "acc_hdfc_1234",
            name = "HDFC Bank ••••1234",
            accountType = AccountType.SAVINGS,
            institutionName = "HDFC Bank",
            maskedNumber = "1234",
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )

        runBlocking {
            DatabaseSeeder(wallClock).seedIfNeeded(database, nowEpochMs)
            accountRepo.upsert(testAccount)
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `clarification resolution updates transaction, trains local merchant rule, and enforces aggregator safety`() = runTest {
        // 1. Unknown commercial merchant -> eligible & creates local rule on resolution
        val (clar1, txn1) = insertPending("clar_cafe", "txn_cafe", "THIRD WAVE COFFEE", null, 35_000L)
        assertThat(useCase.evaluateLearningEligibility(txn1)).isInstanceOf(LearningEligibility.Eligible::class.java)

        val cafeOutcome = useCase.resolveClarification(
            clarificationId = clar1.id,
            selectedCategoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
            merchantOrRecipientName = "Third Wave Coffee",
            description = "Morning latte",
            rememberLocally = true,
        )
        assertThat(cafeOutcome.resolved).isTrue()
        assertThat(cafeOutcome.updatedTransaction?.verificationStatus).isEqualTo(VerificationStatus.USER_VERIFIED)
        assertThat(cafeOutcome.updatedTransaction?.categoryId).isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
        assertThat(cafeOutcome.updatedTransaction?.description).isEqualTo("Morning latte")
        assertThat(cafeOutcome.learningResult?.createdRule).isNotNull()
        assertThat(clarificationRepo.getById(clar1.id)?.status).isEqualTo(ClarificationStatus.RESOLVED)

        // 2. Aggregator-only (RAZORPAY) -> resolves single transaction, strictly blocks broad rule creation!
        val (clar2, txn2) = insertPending("clar_rzp", "txn_rzp", "RAZORPAY", null, 89_900L)
        assertThat(useCase.evaluateLearningEligibility(txn2)).isInstanceOf(LearningEligibility.BlockedAggregator::class.java)

        val rzpOutcome = useCase.resolveClarification(
            clarificationId = clar2.id,
            selectedCategoryId = TransactionClassificationEngine.CAT_SHOPPING,
            merchantOrRecipientName = "Razorpay",
            rememberLocally = true,
        )
        assertThat(rzpOutcome.resolved).isTrue()
        assertThat(rzpOutcome.updatedTransaction?.categoryId).isEqualTo(TransactionClassificationEngine.CAT_SHOPPING)
        assertThat(rzpOutcome.learningResult?.createdRule).isNull()
        assertThat(rzpOutcome.learningResult?.blockedReason).isNotNull()

        // 3. Personal P2P UPI -> opt-in scoped only with defaultRememberChecked = false
        val (_, txn3) = insertPending("clar_p2p", "txn_p2p", "Rahul", "rahul.sharma@okicici", 50_000L)
        val p2pElig = useCase.evaluateLearningEligibility(txn3)
        assertThat(p2pElig).isInstanceOf(LearningEligibility.OptInScopedOnly::class.java)
        assertThat((p2pElig as LearningEligibility.OptInScopedOnly).defaultRememberChecked).isFalse()
    }

    @Test
    fun `dismiss and remind later preserve items in PendingClarifications while ignore excludes from totals`() = runTest {
        val (clar1, _) = insertPending("clar_dismiss", "txn_dismiss", "LOCAL SHOP", null, 12_000L)
        val (clar2, _) = insertPending("clar_snooze", "txn_snooze", "LOCAL MART", null, 22_000L)
        val (clar3, _) = insertPending("clar_ignore", "txn_ignore", "DUPLICATE ENTRY", null, 32_000L)

        // Dismiss preserves item as OPEN
        useCase.preserveOnDismiss(clar1.id)
        assertThat(clarificationRepo.getById(clar1.id)?.status).isEqualTo(ClarificationStatus.OPEN)

        // Remind Later snoozes but keeps item in actionable PendingClarifications queue
        useCase.remindLater(clar2.id, snoozeDurationMs = 30 * 60_000L)
        val snoozed = clarificationRepo.getById(clar2.id)!!
        assertThat(snoozed.status).isEqualTo(ClarificationStatus.SNOOZED)
        assertThat(snoozed.snoozeUntilEpochMs).isEqualTo(nowEpochMs + 30 * 60_000L)

        // Ignore marks transaction IGNORED + excluded from totals and removes from actionable queue
        useCase.ignoreTransaction(clar3.id)
        val ignoredTxn = txnRepo.getById(clar3.transactionId)!!
        assertThat(ignoredTxn.verificationStatus).isEqualTo(VerificationStatus.IGNORED)
        assertThat(ignoredTxn.isExcludedFromTotals).isTrue()

        val actionableIds = clarificationRepo.observeActionableQueue().first().map { it.id }
        assertThat(actionableIds).containsExactly(clar1.id, clar2.id)
    }

    @Test
    fun `interaction modes and anti-interruption rate limiter throttle bursts while preserving queue items`() = runTest {
        val (clar1, txn1) = insertPending("clar_m1", "txn_m1", "SHOP A", null, 15_000L)
        val (clar2, txn2) = insertPending("clar_m2", "txn_m2", "SHOP B", null, 25_000L)
        val (clar3, txn3) = insertPending("clar_m3", "txn_m3", "SHOP C", null, 35_000L)
        val (clar4, txn4) = insertPending("clar_m4", "txn_m4", "SHOP D", null, 45_000L)

        // SILENT_REVIEW posts zero notifications
        settingsStore.setInteractionMode(ClarificationInteractionMode.SILENT_REVIEW)
        val silentRes = notifier.dispatchClarification(clar1, txn1, testAccount, keyguardLockedOverride = false)
        assertThat(silentRes.posted).isFalse()
        assertThat(silentRes.suppressedReason).isEqualTo("SILENT_REVIEW_MODE")

        // NOTIFICATION_ONLY posts without quick action buttons
        settingsStore.setInteractionMode(ClarificationInteractionMode.NOTIFICATION_ONLY)
        val quietRes = notifier.dispatchClarification(clar1, txn1, testAccount, keyguardLockedOverride = false)
        assertThat(quietRes.posted).isTrue()
        assertThat(quietRes.notification?.actions).isNull()

        // Cooldown (30s) throttles immediate second alert
        monoElapsedMs += 5_000L
        settingsStore.setInteractionMode(ClarificationInteractionMode.SMART_NOTIFICATION)
        val throttledCooldown = notifier.dispatchClarification(clar2, txn2, testAccount, keyguardLockedOverride = false)
        assertThat(throttledCooldown.posted).isFalse()
        assertThat(throttledCooldown.suppressedReason).contains("Cooldown")

        // Advancing past cooldown allows 2nd & 3rd alert (with 3 quick actions in SMART_NOTIFICATION)
        monoElapsedMs += 35_000L
        val smart2 = notifier.dispatchClarification(clar2, txn2, testAccount, keyguardLockedOverride = false)
        assertThat(smart2.posted).isTrue()
        assertThat(smart2.notification?.actions?.size).isEqualTo(3)

        monoElapsedMs += 35_000L
        val smart3 = notifier.dispatchClarification(clar3, txn3, testAccount, keyguardLockedOverride = false)
        assertThat(smart3.posted).isTrue()

        // 4th alert inside 10-minute window hits burst cap (max 3)
        monoElapsedMs += 35_000L
        val burstThrottled = notifier.dispatchClarification(clar4, txn4, testAccount, keyguardLockedOverride = false)
        assertThat(burstThrottled.posted).isFalse()
        assertThat(burstThrottled.suppressedReason).contains("Burst cap")

        // All 4 items remain preserved in PendingClarifications!
        assertThat(clarificationRepo.observeActionableQueue().first()).hasSize(4)
    }

    @Test
    fun `lock-screen notification strictly enforces VISIBILITY_SECRET and redacts all financial data`() = runTest {
        val (clar, txn) = insertPending("clar_lock", "txn_lock", "SECRET CLINIC", null, 35_000L)

        val lockedNotif = notifier.buildNotification(
            clarification = clar,
            transaction = txn,
            account = testAccount,
            mode = ClarificationInteractionMode.SMART_NOTIFICATION,
            keyguardLocked = true,
        )

        assertThat(lockedNotif.visibility).isEqualTo(Notification.VISIBILITY_SECRET)
        val title = lockedNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = lockedNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertThat(title).doesNotContain("350")
        assertThat(text).doesNotContain("HDFC")
        assertThat(text).doesNotContain("1234")
        assertThat(text).doesNotContain("SECRET CLINIC")
        assertThat(lockedNotif.actions).isNull()

        // Even unlocked notifications retain VISIBILITY_SECRET so locking device later never reveals them
        val unlockedNotif = notifier.buildNotification(
            clarification = clar,
            transaction = txn,
            account = testAccount,
            mode = ClarificationInteractionMode.SMART_NOTIFICATION,
            keyguardLocked = false,
        )
        assertThat(unlockedNotif.visibility).isEqualTo(Notification.VISIBILITY_SECRET)
        assertThat(unlockedNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()).contains("350.00")
        assertThat(unlockedNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()).contains("••••1234")
    }

    @Test
    fun `ClarificationActionReceiver strictly validates intents and guards vault lock state`() = runTest {
        // Malformed / forged intents rejected
        assertThat(ClarificationActionIntentValidator.validate(null))
            .isInstanceOf(ValidatedClarificationAction.Rejected::class.java)
        assertThat(
            ClarificationActionIntentValidator.validate(
                Intent("com.evil.FORGED").putExtra(ClarificationActionIntentValidator.EXTRA_CLARIFICATION_ID, "clar_1"),
            ),
        ).isInstanceOf(ValidatedClarificationAction.Rejected::class.java)
        assertThat(
            ClarificationActionIntentValidator.validate(
                ClarificationActionReceiver.buildQuickCategorizeIntent(
                    context = context,
                    clarificationId = "../traversal",
                    categoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
                    notificationId = 1001,
                ),
            ),
        ).isInstanceOf(ValidatedClarificationAction.Rejected::class.java)
        assertThat(
            ClarificationActionIntentValidator.validate(
                ClarificationActionReceiver.buildQuickCategorizeIntent(
                    context = context,
                    clarificationId = "clar_valid_1",
                    categoryId = "INVALID;DROP TABLE",
                    notificationId = 1001,
                ),
            ),
        ).isInstanceOf(ValidatedClarificationAction.Rejected::class.java)

        // Valid quick categorize intent
        val (clar, _) = insertPending("clar_act_1", "txn_act_1", "CORNER DELI", null, 18_500L)
        val validIntent = ClarificationActionReceiver.buildQuickCategorizeIntent(
            context = context,
            clarificationId = clar.id,
            categoryId = TransactionClassificationEngine.CAT_FOOD_DINING,
            notificationId = 2001,
        )
        val validated = ClarificationActionIntentValidator.validate(validIntent)
        assertThat(validated).isInstanceOf(ValidatedClarificationAction.QuickCategorize::class.java)

        val receiver = ClarificationActionReceiver()
        val sessionManager = VaultSessionManagerImpl(monoClock, NoOpSafeLogger)
        sessionManager.initializeFromVaultStatus(true)

        // While locked -> refuses mutation and preserves pending item
        val handledWhileLocked = receiver.executeValidatedAction(
            context = context,
            action = validated,
            resolutionUseCase = useCase,
            vaultSessionManager = sessionManager,
            safeLogger = NoOpSafeLogger,
        )
        assertThat(handledWhileLocked).isFalse()
        assertThat(clarificationRepo.getById(clar.id)?.status).isEqualTo(ClarificationStatus.OPEN)

        // Once unlocked -> executes cleanly and categorizes transaction
        sessionManager.unlock(ByteArray(32) { 1 })
        val handledWhileUnlocked = receiver.executeValidatedAction(
            context = context,
            action = validated,
            resolutionUseCase = useCase,
            vaultSessionManager = sessionManager,
            safeLogger = NoOpSafeLogger,
        )
        assertThat(handledWhileUnlocked).isTrue()
        assertThat(clarificationRepo.getById(clar.id)?.status).isEqualTo(ClarificationStatus.RESOLVED)
        assertThat(txnRepo.getById(clar.transactionId)?.categoryId)
            .isEqualTo(TransactionClassificationEngine.CAT_FOOD_DINING)
    }

    @Test
    fun `smart clarification sheet exposes the exact 8 quick category options`() {
        val labels = SmartQuickCategories.ALL_EIGHT.map { it.label }
        assertThat(labels).containsExactly(
            "Food & Dining",
            "Shopping",
            "Transportation",
            "Bills & Utilities",
            "Entertainment",
            "Healthcare",
            "Personal Transfer",
            "Other",
        ).inOrder()
    }

    private suspend fun insertPending(
        clarId: String,
        txnId: String,
        rawMerchant: String,
        vpa: String?,
        amountMinor: Long,
    ): Pair<PendingClarification, FinancialTransaction> {
        val txn = FinancialTransaction(
            id = txnId,
            amountMinor = amountMinor,
            currency = CurrencyCode.INR,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = nowEpochMs,
            localDate = "2026-12-01",
            accountId = testAccount.id,
            rawMerchantText = rawMerchant,
            recipientUpiVpa = vpa,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.MEDIUM,
            confidenceScore = 65,
            verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
            dedupFingerprint = "fp_$txnId",
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )
        val clar = PendingClarification(
            id = clarId,
            transactionId = txnId,
            promptReason = ClarificationPromptReason.UNKNOWN_MERCHANT,
            suggestedCategoryIds = listOf(
                TransactionClassificationEngine.CAT_FOOD_DINING,
                TransactionClassificationEngine.CAT_SHOPPING,
            ),
            status = ClarificationStatus.OPEN,
            createdAtEpochMs = nowEpochMs,
        )
        txnRepo.upsert(txn)
        clarificationRepo.upsert(clar)
        return clar to txn
    }

    private class InMemorySettingsStore : ClarificationSettingsStore {
        private val _settings = MutableStateFlow(ClarificationAssistantSettings())
        override val settings: StateFlow<ClarificationAssistantSettings> = _settings
        override fun setInteractionMode(mode: ClarificationInteractionMode) {
            _settings.value = _settings.value.copy(interactionMode = mode)
        }
        override fun updateSettings(transform: (ClarificationAssistantSettings) -> ClarificationAssistantSettings) {
            _settings.value = transform(_settings.value)
        }
    }
}
