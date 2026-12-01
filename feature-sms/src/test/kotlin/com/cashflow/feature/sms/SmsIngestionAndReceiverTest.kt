package com.cashflow.feature.sms

import android.content.Context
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
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.Argon2idPasswordKdf
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.crypto.InMemoryKeystoreProvider
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.sms.IncomingNotificationEvent
import com.cashflow.core.sms.NotificationFilterDecision
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
import com.cashflow.feature.sms.notification.CashFlowNotificationListenerService
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmsIngestionAndReceiverTest {

    private lateinit var context: Context
    private lateinit var tempDir: File
    private lateinit var database: CashFlowDatabase
    private lateinit var vaultSessionManager: VaultSessionManagerImpl
    private lateinit var vaultManager: VaultManager
    private lateinit var intakeQueue: IntakeDropBoxQueue
    private lateinit var processor: DefaultSmsPipelineProcessor
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var smsRepo: RoomSmsAuditRepository

    private var nowEpochMs = 1_764_556_800_000L
    private val testWallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val testMonoClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "sms_test_${System.nanoTime()}").apply { mkdirs() }
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        accountRepo = RoomAccountRepository { database }
        txnRepo = RoomTransactionRepository { database }
        snapshotRepo = RoomBalanceSnapshotRepository { database }
        smsRepo = RoomSmsAuditRepository { database }
        val merchantRepo = RoomMerchantRepository { database }
        val clarificationRepo = RoomClarificationRepository { database }
        kotlinx.coroutines.runBlocking {
            DatabaseSeeder(testWallClock).seedIfNeeded(database, nowEpochMs)
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_hdfc_1234",
                    name = "HDFC Bank ••••1234",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "HDFC Bank",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "1234",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            accountRepo.upsert(
                com.cashflow.core.model.Account(
                    id = "acc_sbi_4321",
                    name = "SBI ••••4321",
                    accountType = com.cashflow.core.model.AccountType.SAVINGS,
                    institutionName = "State Bank of India",
                    canonicalInstitutionKey = "sbi",
                    maskedNumber = "4321",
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
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `notification listener seals financial SMS alert into encrypted drop-box while locked and drains cleanly on unlock`() = runTest {
        // Initialize vault and lock it
        val created = vaultManager.createVault("19283746".toCharArray())
        assertThat(created.isSuccess).isTrue()
        vaultSessionManager.lock("TEST_LOCK")

        val listener = CashFlowNotificationListenerService()
        var workerEnqueued = 0

        val otpDecision = listener.handleIncomingNotification(
            context = context,
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = nowEpochMs,
                title = "VM-HDFCBK",
                text = "482910 is your OTP for Rs. 5,000 at AMAZON. Do not share.",
            ),
            vaultManager = vaultManager,
            vaultSessionManager = vaultSessionManager,
            safeLogger = NoOpSafeLogger,
            enqueueWork = { workerEnqueued++ },
        )
        assertThat(otpDecision).isInstanceOf(NotificationFilterDecision.Ignored::class.java)

        val txnDecision = listener.handleIncomingNotification(
            context = context,
            event = IncomingNotificationEvent(
                packageName = "com.google.android.apps.messaging",
                postTimeEpochMs = nowEpochMs,
                title = "VM-HDFCBK",
                text = "Sent Rs.350.00 From HDFC Bank A/C *1234 To SWIGGY On 01/12/26 Ref 433512345678 Avl Bal Rs.45,120.00",
            ),
            vaultManager = vaultManager,
            vaultSessionManager = vaultSessionManager,
            safeLogger = NoOpSafeLogger,
            enqueueWork = { workerEnqueued++ },
        )
        assertThat(txnDecision).isInstanceOf(NotificationFilterDecision.Accepted::class.java)

        // While locked: sealed to intake_queue/*.enc, zero worker enqueued, zero plaintext on disk
        assertThat(workerEnqueued).isEqualTo(0)
        val encFiles = intakeQueue.listPendingFiles()
        assertThat(encFiles).hasSize(1)
        assertThat(encFiles.first().readText()).doesNotContain("SWIGGY")
        assertThat(encFiles.first().readText()).doesNotContain("350.00")

        // Drain while still locked returns 0 and leaves file intact
        val coordinator = IntakeDropBoxDrainCoordinator(
            vaultManager = vaultManager,
            vaultSessionManager = vaultSessionManager,
            pipelineProcessor = processor,
            safeLogger = NoOpSafeLogger,
        )
        assertThat(coordinator.drainIfUnlocked().unsealedCount).isEqualTo(0)
        assertThat(intakeQueue.listPendingFiles()).hasSize(1)

        // Unlock vault and drain drop-box
        vaultManager.unlockWithPin("19283746".toCharArray())
        val summary = coordinator.drainIfUnlocked()
        assertThat(summary.unsealedCount).isEqualTo(1)
        assertThat(summary.transactionsCreated).isEqualTo(1)
        assertThat(summary.failures).isEqualTo(0)
        assertThat(intakeQueue.listPendingFiles()).isEmpty()

        val txns = txnRepo.observeTransactions().first()
        assertThat(txns).hasSize(1)
        assertThat(txns.first().amountMinor).isEqualTo(35_000L)
        assertThat(txns.first().rawMerchantText).isEqualTo("SWIGGY")
        val accounts = accountRepo.observeActiveAccounts().first()
        val hdfc = accounts.first { it.maskedNumber == "1234" }
        assertThat(snapshotRepo.getLatestForAccount(hdfc.id)?.reportedBalanceMinor)
            .isEqualTo(4_512_000L)
    }

    @Test
    fun `pipeline deduplicates duplicate SMS, updates balance-only alerts, and logs ignored alerts without creating fake transactions`() = runTest {
        val sms1 = RawSmsInput(
            senderAddress = "VM-SBIINB",
            body = "Available Balance in your SBI A/c XX4321 as of 01-12-2026 is INR 84,320.50.",
            receivedAtEpochMs = nowEpochMs,
            androidSmsId = 501L,
        )
        val balRes = processor.processSms(sms1, SmsProcessingTriggerSource.HISTORICAL_IMPORT)
        assertThat(balRes.updatedBalanceSnapshot).isTrue()
        assertThat(balRes.createdTransactionIds).isEmpty()

        // Duplicate androidSmsId is skipped
        val dupRes = processor.processSms(sms1, SmsProcessingTriggerSource.HISTORICAL_IMPORT)
        assertThat(dupRes.status).isEqualTo(SmsProcessingStatus.DUPLICATE)
        assertThat(dupRes.duplicateSkipped).isTrue()

        // Failed transaction is logged as IGNORED with 0 transactions created
        val failedSms = RawSmsInput(
            senderAddress = "VM-AXISBK",
            body = "Transaction of Rs. 999.00 on Axis Bank Card XX6655 was declined due to insufficient balance.",
            receivedAtEpochMs = nowEpochMs + 60_000L,
            androidSmsId = 502L,
        )
        val failRes = processor.processSms(failedSms, SmsProcessingTriggerSource.REALTIME_BROADCAST)
        assertThat(failRes.status).isEqualTo(SmsProcessingStatus.IGNORED)
        assertThat(txnRepo.observeTransactions().first()).isEmpty()
        assertThat(smsRepo.observeRecentMessages().first()).hasSize(2)
    }

    @Test
    fun `notification access helper reports manual fallback mode cleanly when listener access is disabled`() {
        val status = NotificationAccessHelper.checkStatus(context)
        assertThat(status.notificationAccessEnabled).isFalse()
        assertThat(status.manualOnlyMode).isTrue()
    }
}
