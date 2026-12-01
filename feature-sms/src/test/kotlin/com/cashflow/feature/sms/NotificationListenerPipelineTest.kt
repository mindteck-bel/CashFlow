package com.cashflow.feature.sms

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.SqlCipherDatabaseFactory
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.Argon2idPasswordKdf
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.crypto.InMemoryKeystoreProvider
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.sms.IncomingNotificationEvent
import com.cashflow.core.sms.NotificationAccessGuidanceState
import com.cashflow.core.sms.NotificationFilterDecision
import com.cashflow.core.sms.NotificationSourceCategory
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.permissions.NotificationAccessAndroidHelper
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
import com.cashflow.feature.sms.notification.CashFlowNotificationListenerService
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationListenerPipelineTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private lateinit var database: CashFlowDatabase
    private lateinit var vaultSessionManager: VaultSessionManagerImpl
    private lateinit var vaultManager: VaultManager
    private lateinit var intakeQueue: IntakeDropBoxQueue
    private lateinit var processor: DefaultSmsPipelineProcessor
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore

    private var nowEpochMs = 1_796_092_800_000L // 2026-12-01T02:40:00Z (08:10 IST)
    private val testWallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val testMonoClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "notif_listener_test_${System.nanoTime()}").apply { mkdirs() }
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        val accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        val snapshotRepo = RoomBalanceSnapshotRepository { database }
        smsRepo = RoomSmsAuditRepository { database }
        val merchantRepo = RoomMerchantRepository { database }
        val clarificationRepo = RoomClarificationRepository { database }
        runBlocking {
            DatabaseSeeder(testWallClock).seedIfNeeded(database, nowEpochMs)
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_hdfc_4821",
                    name = "HDFC Bank ••••4821",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "4821",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
        }

        vaultSessionManager = VaultSessionManagerImpl(testMonoClock, NoOpSafeLogger)
        intakeQueue = IntakeDropBoxQueue(File(tempDir, "intake_queue"))
        vaultManager = VaultManager(
            headerStore = VaultHeaderStore(File(tempDir, "header")),
            intakeQueue = intakeQueue,
            passwordKdf = Argon2idPasswordKdf(),
            keystoreProvider = InMemoryKeystoreProvider(),
            vaultSessionManager = vaultSessionManager,
            vaultKeyProvider = vaultSessionManager,
            securityEventLogger = SecurityEventLoggerImpl(testWallClock, NoOpSafeLogger),
            wallClock = testWallClock,
            monotonicClock = testMonoClock,
            safeLogger = NoOpSafeLogger,
            defaultKdfParameters = KdfParameters(
                memoryKiB = KdfParameters.MIN_MEMORY_KIB,
                iterations = 2,
                parallelism = 1,
            ),
        )
        processor = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = ClarificationNotificationDispatcher.NoOp,
            wallClock = testWallClock,
            ignoredAccountReferenceRepository = RoomIgnoredAccountReferenceRepository { database },
        )
        prefsStore = SharedPrefsAppPreferencesStore(context)
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `listener rejects chat apps and self notifications and cross-deduplicates simultaneous SMS and UPI push alerts`() =
        runBlocking {
            assertThat(vaultManager.createVault("84291736".toCharArray()).isSuccess).isTrue()
            vaultSessionManager.lock("LOCKED_BEFORE_ALERTS")

            val listener = CashFlowNotificationListenerService()
            var enqueued = 0

            // 1. Personal chat app must be ignored with 0 drop-box writes
            val whatsappDecision = listener.handleIncomingNotification(
                context = context,
                event = IncomingNotificationEvent(
                    packageName = "com.whatsapp",
                    postTimeEpochMs = nowEpochMs,
                    title = "Alice",
                    text = "Paid ₹450 to Swiggy via UPI",
                ),
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                safeLogger = NoOpSafeLogger,
                enqueueWork = { enqueued++ },
            )
            assertThat(whatsappDecision).isEqualTo(NotificationFilterDecision.Ignored("PACKAGE_NOT_IN_ALLOWLIST"))
            assertThat(intakeQueue.listPendingFiles()).isEmpty()

            // 2. Self notification must be ignored
            val selfDecision = listener.handleIncomingNotification(
                context = context,
                event = IncomingNotificationEvent(
                    packageName = context.packageName,
                    postTimeEpochMs = nowEpochMs,
                    title = "CashFlow",
                    text = "Paid ₹450 to Swiggy",
                ),
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                safeLogger = NoOpSafeLogger,
                enqueueWork = { enqueued++ },
            )
            assertThat(selfDecision).isEqualTo(NotificationFilterDecision.Ignored("SELF_OR_EMPTY_PACKAGE"))

            // 3. Bank SMS notification arrives in Google Messages while vault is locked
            val smsNotifDecision = listener.handleIncomingNotification(
                context = context,
                event = IncomingNotificationEvent(
                    packageName = "com.google.android.apps.messaging",
                    postTimeEpochMs = nowEpochMs,
                    title = "VM-HDFCBK",
                    bigText = "Sent Rs.450.00 From HDFC Bank A/C *4821 To SWIGGY On 01/12/26 Ref 633598765432",
                ),
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                safeLogger = NoOpSafeLogger,
                enqueueWork = { enqueued++ },
            )
            assertThat(smsNotifDecision).isInstanceOf(NotificationFilterDecision.Accepted::class.java)

            // 4. Simultaneous GPay push notification arrives 12 seconds later for the same payment
            val gpayDecision = listener.handleIncomingNotification(
                context = context,
                event = IncomingNotificationEvent(
                    packageName = "com.google.android.apps.nbu.paisa.user",
                    postTimeEpochMs = nowEpochMs + 12_000L,
                    title = "Google Pay",
                    text = "Paid ₹450 to Swiggy",
                ),
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                safeLogger = NoOpSafeLogger,
                enqueueWork = { enqueued++ },
            )
            assertThat(gpayDecision).isInstanceOf(NotificationFilterDecision.Accepted::class.java)

            // Still locked: 2 sealed drop-box envelopes, 0 worker dispatches, zero plaintext on disk
            assertThat(enqueued).isEqualTo(0)
            val pendingFiles = intakeQueue.listPendingFiles()
            assertThat(pendingFiles).hasSize(2)
            pendingFiles.forEach { file ->
                val raw = file.readText()
                assertThat(raw).doesNotContain("Swiggy")
                assertThat(raw).doesNotContain("SWIGGY")
                assertThat(raw).doesNotContain("633598765432")
                assertThat(raw).doesNotContain("Paid ₹450")
            }

            // Unlock and drain: cross-channel dedup must produce EXACTLY 1 transaction with UTR preserved!
            vaultManager.unlockWithPin("84291736".toCharArray())
            val drainCoordinator = IntakeDropBoxDrainCoordinator(
                vaultManager = vaultManager,
                vaultSessionManager = vaultSessionManager,
                pipelineProcessor = processor,
                safeLogger = NoOpSafeLogger,
            )
            val summary = drainCoordinator.drainIfUnlocked()
            assertThat(summary.unsealedCount).isEqualTo(2)
            assertThat(summary.transactionsCreated).isEqualTo(1)
            assertThat(summary.failures).isEqualTo(0)

            val txns = txnRepo.observeTransactions().first()
            assertThat(txns).hasSize(1)
            assertThat(txns.first().amountMinor).isEqualTo(45_000L)
            assertThat(txns.first().referenceNumber).isEqualTo("633598765432")
            assertThat(txns.first().rawMerchantText?.lowercase()).contains("swiggy")
        }

    @Test
    fun `settings intents target Android Notification Listener Settings and App Info cleanly`() {
        val listenerIntent = NotificationAccessAndroidHelper.buildNotificationListenerSettingsIntent()
        assertThat(listenerIntent.action).isEqualTo(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        val appInfoIntent = NotificationAccessAndroidHelper.buildAppDetailsSettingsIntent("com.cashflow.app")
        assertThat(appInfoIntent.action).isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        assertThat(appInfoIntent.data?.scheme).isEqualTo("package")
        assertThat(appInfoIntent.data?.schemeSpecificPart).isEqualTo("com.cashflow.app")
    }

    @Test
    fun `SmsHistoryViewModel triggers Android 13+ Restricted Settings fallback and persists allowed source toggles`() =
        runBlocking {
            val vm = SmsHistoryViewModel(
                appContext = context,
                smsAuditRepository = smsRepo,
                appPreferencesStore = prefsStore,
                wallClock = testWallClock,
            )
            try {
                // Simulate returning from Notification Access settings still disabled on API 35
                vm.onOpenedNotificationSettings()
                vm.onLifecycleResume(sdkInt = 35)
                val stateAfterReturn = vm.uiState.first {
                    it.accessUiState.guidanceState ==
                        NotificationAccessGuidanceState.RETURNED_STILL_DISABLED_RESTRICTED_SETTINGS
                }
                assertThat(stateAfterReturn.accessUiState.showRestrictedSettingsCard).isTrue()

                // Simulate returning from App Info still disabled
                vm.onOpenedAppInfoSettings()
                vm.onLifecycleResume(sdkInt = 35)
                val stateAfterAppInfo = vm.uiState.first {
                    it.accessUiState.returnedFromAppInfoStillDisabled
                }
                assertThat(stateAfterAppInfo.accessUiState.showRestrictedSettingsCard).isTrue()

                // Toggle UPI category off and verify local persistence across fresh store read
                vm.setCategoryEnabled(NotificationSourceCategory.UPI_AND_WALLETS, false)
                vm.setPackageEnabled("com.snapwork.hdfc", false)

                val reloaded = SharedPrefsAppPreferencesStore(context).notificationCapture.value
                assertThat(reloaded.enabledCategories).doesNotContain(NotificationSourceCategory.UPI_AND_WALLETS)
                assertThat(reloaded.disabledPackages).contains("com.snapwork.hdfc")

                vm.resetSourceDefaults()
                val resetPrefs = SharedPrefsAppPreferencesStore(context).notificationCapture.value
                assertThat(resetPrefs.enabledCategories).containsExactlyElementsIn(NotificationSourceCategory.entries)
                assertThat(resetPrefs.disabledPackages).isEmpty()
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun `extractNotificationEvent reads full SMS text from MessagingStyle EXTRA_MESSAGES bundle`() {
        val msgBundle = Bundle().apply {
            putCharSequence("sender", "VM-SBIUPI")
            putCharSequence(
                "text",
                "Dear UPI user A/C X1234 credited by 10.0 on date 01Dec26 trf to RAVI KUMAR Refno 433512345678",
            )
            putLong("time", nowEpochMs)
        }
        val notification = Notification().apply {
            extras = Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE, "VM-SBIUPI")
                putCharSequence(Notification.EXTRA_TEXT, "2 new messages")
                putParcelableArray(Notification.EXTRA_MESSAGES, arrayOf(msgBundle))
            }
        }
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            42,
            null,
            1000,
            0,
            0,
            notification,
            UserHandle.getUserHandleForUid(1000),
            nowEpochMs,
        )

        val extracted = CashFlowNotificationListenerService.extractNotificationEvent(sbn)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.title).isEqualTo("VM-SBIUPI")
        assertThat(extracted.bigText).contains("credited by 10.0")
        assertThat(extracted.bigText).contains("RAVI KUMAR")
    }
}
