package com.cashflow.app

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.cashflow.app.background.BackgroundWorkScheduler
import com.cashflow.app.background.BootCompletedReschedulerReceiver
import com.cashflow.app.notifications.CashFlowNotificationCategory
import com.cashflow.app.notifications.CashFlowNotificationCenter
import com.cashflow.app.notifications.NotificationDispatchResult
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.intelligence.ClarificationNotificationDispatcher
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.Argon2idPasswordKdf
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.InMemoryKeystoreProvider
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.security.vault.VaultAuthResult
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.sms.RawSmsInput
import com.cashflow.core.sms.SmsParsingEngine
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.sms.SmsPermissionHelper
import com.cashflow.feature.sms.ingestion.DefaultSmsPipelineProcessor
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
import com.cashflow.feature.sms.ingestion.SealedSmsPayload
import com.cashflow.feature.sms.worker.HistoricalSmsImportWorker
import com.cashflow.feature.transactions.domain.TransactionManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.system.measureTimeMillis

/**
 * Phase 19 end-to-end reliability & scale integration tests:
 * 1. 2,500-SMS mixed batch import & cross-channel deduplication throughput + accuracy in Room
 * 2. 5,000-transaction Room ledger query, indexed subscription lookup, duplicate detection, and encrypted .cfbk backup/restore integrity
 * 3. Process death / app restart / locked-vault EC P-256 intake drop-box recovery & concurrent drain mutex safety
 * 4. Permission revocation (`READ_SMS`, `POST_NOTIFICATIONS`), `BootCompletedReschedulerReceiver`, and WorkManager unique-work idempotency
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase19ReliabilityAndScaleTest {

    private lateinit var app: Application
    private lateinit var tempDir: File
    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var snapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var subRepo: RoomSubscriptionRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var backupStore: RoomBackupSnapshotStore
    private lateinit var pipeline: DefaultSmsPipelineProcessor

    private var nowEpochMs = 1_779_278_400_000L // 2026-05-20T12:00:00Z
    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monoClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowEpochMs
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        tempDir = File(app.cacheDir, "phase19_test_${System.nanoTime()}").apply { mkdirs() }
        db = Room.inMemoryDatabaseBuilder(app, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        accountRepo = RoomAccountRepository { db }
        txnRepo = RoomTransactionRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        snapshotRepo = RoomBalanceSnapshotRepository { db }
        smsRepo = RoomSmsAuditRepository { db }
        subRepo = RoomSubscriptionRepository { db }
        categoryRepo = RoomCategoryRepository { db }
        backupStore = RoomBackupSnapshotStore({ db }, wallClock)

        pipeline = DefaultSmsPipelineProcessor(
            parsingEngine = SmsParsingEngine(),
            smsAuditRepository = smsRepo,
            accountRepository = accountRepo,
            transactionRepository = txnRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            balanceSnapshotRepository = snapshotRepo,
            clarificationDispatcher = ClarificationNotificationDispatcher.NoOp,
            wallClock = wallClock,
        )

        runBlocking { DatabaseSeeder(wallClock).seedIfNeeded(db, nowEpochMs) }
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `2500 mixed SMS batch import deduplicates accurately and completes with high throughput`() = runBlocking {
        val savings = Account(
            id = "acc_batch_4321",
            name = "HDFC Savings",
            institutionName = "HDFC Bank",
            maskedNumber = "4321",
            accountType = AccountType.SAVINGS,
            currency = CurrencyCode.INR,
            openingBalanceMinor = 50_000_000L, // ₹5,00,000
            calculatedBalanceMinor = 50_000_000L,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )
        accountRepo.upsert(savings)

        // 2,500 SMS:
        // - 500 unique bank debits (₹200 each) -> 500 created txns
        // - 500 cross-channel UPI duplicate alerts sharing the exact same UTRs -> 500 merged (0 extra txns!)
        // - 750 OTP messages -> ignored
        // - 750 promotional messages -> ignored
        val batch = ArrayList<RawSmsInput>(2_500)
        val baseTs = nowEpochMs - 30L * 86_400_000L
        var smsId = 1L

        val dateFmt = java.time.format.DateTimeFormatter.ofPattern("dd-MM-yy")
        val istZone = java.time.ZoneId.of("Asia/Kolkata")

        for (i in 0 until 500) {
            val ts = baseTs + i * 3_600_000L
            val smsDateStr = java.time.Instant.ofEpochMilli(ts).atZone(istZone).toLocalDate().format(dateFmt)
            val utr = "6140${100_000 + i}"
            batch += RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Rs.200.00 debited from A/c XX4321 on $smsDateStr to Swiggy. Ref $utr. Avl Bal Rs.${500000 - (i + 1) * 200}.00",
                receivedAtEpochMs = ts,
                androidSmsId = smsId++,
            )
            // Cross-channel UPI duplicate alert with identical UTR 15s later
            batch += RawSmsInput(
                senderAddress = "AX-UPIBNK",
                body = "UPI debit of Rs.200.00 from HDFC Bank A/c XX4321 to swiggy@axisbank. Ref $utr.",
                receivedAtEpochMs = ts + 15_000L,
                androidSmsId = smsId++,
            )
        }
        for (i in 0 until 750) {
            batch += RawSmsInput(
                senderAddress = "VM-HDFCBK",
                body = "Your OTP is ${100_000 + i} for online login. Valid for 5 minutes.",
                receivedAtEpochMs = baseTs + i * 1_000L,
                androidSmsId = smsId++,
            )
            batch += RawSmsInput(
                senderAddress = "AD-PROMOS",
                body = "Pre-approved instant loan offer #$i up to Rs.10,00,000! Click now for cashback.",
                receivedAtEpochMs = baseTs + i * 1_000L + 500L,
                androidSmsId = smsId++,
            )
        }
        assertThat(batch).hasSize(2_500)

        var results = emptyList<com.cashflow.feature.sms.ingestion.SmsIngestionResult>()
        val elapsedMs = measureTimeMillis {
            results = pipeline.processBatch(
                inputs = batch,
                triggerSource = SmsProcessingTriggerSource.HISTORICAL_IMPORT,
            )
        }

        val createdCount = results.sumOf { it.createdTransactionIds.size }
        val mergedCount = results.sumOf { it.mergedTransactionIds.size }
        val ignoredCount = results.count { it.status == SmsProcessingStatus.IGNORED }

        assertThat(createdCount).isEqualTo(500)
        assertThat(mergedCount).isEqualTo(500)
        assertThat(ignoredCount).isEqualTo(1_500)

        val persistedTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
        assertThat(persistedTxns).hasSize(500)

        // Exact calculated balance: ₹5,00,000 - (500 * ₹200) = ₹4,00,000 (40,000,000 minor)
        val updatedAccount = accountRepo.getById(savings.id)!!
        assertThat(updatedAccount.calculatedBalanceMinor).isEqualTo(40_000_000L)
        assertThat(updatedAccount.lastReportedBalanceMinor).isEqualTo(40_000_000L)
        assertThat(elapsedMs).isLessThan(30_000L)

        // Distinct UTR guard: two back-to-back ₹200 debits 10s apart with DIFFERENT UTRs must BOTH survive L3 fuzzy dedup
        val burstTs = nowEpochMs - 60_000L
        val burstDate = java.time.Instant.ofEpochMilli(burstTs).atZone(istZone).toLocalDate().format(dateFmt)
        val burstResults = pipeline.processBatch(
            inputs = listOf(
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.200.00 debited from A/c XX4321 on $burstDate to Swiggy. Ref 6140999001.",
                    receivedAtEpochMs = burstTs,
                    androidSmsId = smsId++,
                ),
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.200.00 debited from A/c XX4321 on $burstDate to Swiggy. Ref 6140999002.",
                    receivedAtEpochMs = burstTs + 10_000L,
                    androidSmsId = smsId++,
                ),
            ),
            triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
        )
        assertThat(burstResults.sumOf { it.createdTransactionIds.size }).isEqualTo(2)
        assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).hasSize(502)
    }

    @Test
    fun `5000-transaction Room ledger filtering, indexed subscription lookup, and encrypted backup restore preserve exact integrity`() =
        runBlocking {
            val acc = Account(
                id = "acc_scale_1",
                name = "Scale Savings",
                institutionName = "HDFC Bank",
                maskedNumber = "7777",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 100_000_000L,
                calculatedBalanceMinor = 100_000_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            accountRepo.upsert(acc)

            val sub = Subscription(
                id = "sub_scale_nf",
                name = "Netflix",
                accountId = acc.id,
                categoryId = "cat_subscriptions",
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                status = SubscriptionStatus.ACTIVE,
                startDateLocal = "2025-01-05",
                nextDueDateLocal = "2026-06-05",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
            subRepo.upsertSubscription(sub)

            val anchorDate = LocalDate.of(2026, 5, 20)
            var totalDelta = 0L
            var linkedSubCount = 0

            // Bulk insert 5,000 transactions inside a single SQLite transaction
            db.withTransaction {
                for (i in 0 until 5_000) {
                    val d = anchorDate.minusDays((i % 365).toLong())
                    val ts = d.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli() + i * 1_000L
                    val isSub = i % 250 == 0
                    val amt = if (isSub) 64_900L else (10_000L + (i % 50) * 500L)
                    if (isSub) linkedSubCount++
                    totalDelta -= amt
                    txnRepo.upsert(
                        FinancialTransaction(
                            id = "txn_5k_$i",
                            amountMinor = amt,
                            currency = CurrencyCode.INR,
                            transactionType = TransactionType.EXPENSE,
                            direction = TransactionDirection.DEBIT,
                            occurredAtEpochMs = ts,
                            localDate = d.toString(),
                            accountId = acc.id,
                            rawMerchantText = if (isSub) "NETFLIX" else "MERCHANT_${i % 40}",
                            recipientName = if (isSub) "Netflix" else "Merchant ${i % 40}",
                            categoryId = if (isSub) "cat_subscriptions" else "cat_food_dining",
                            subscriptionId = if (isSub) sub.id else null,
                            sourceType = TransactionSourceType.SMS_IMPORT,
                            confidenceLevel = ConfidenceLevel.HIGH,
                            confidenceScore = 95,
                            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                            dedupFingerprint = "fp_5k_$i",
                            createdAtEpochMs = ts,
                            updatedAtEpochMs = ts,
                        ),
                    )
                }
            }
            accountRepo.updateCalculatedBalance(acc.id, 100_000_000L + totalDelta, nowEpochMs)

            // 1. Indexed subscription lookup (zero full-table Kotlin filter!)
            val linkedTxns = txnRepo.getBySubscriptionId(sub.id)
            assertThat(linkedTxns).hasSize(linkedSubCount)

            // 2. Filtered Room query + duplicate detector + balance reconciliation across all 5,000 rows
            val queryMs = measureTimeMillis {
                val filtered = txnRepo.observeTransactions(
                    TransactionQueryFilter(
                        accountId = acc.id,
                        categoryId = "cat_subscriptions",
                    ),
                ).first()
                assertThat(filtered).hasSize(linkedSubCount)

                val allTxns = txnRepo.observeTransactions(TransactionQueryFilter()).first()
                assertThat(allTxns).hasSize(5_000)

                val dupIds = TransactionManagementUseCase.detectPossibleDuplicateIds(allTxns)
                assertThat(dupIds).isEmpty()

                val rec = AccountBalanceReconciler.reconcile(accountRepo.getById(acc.id)!!, allTxns)
                assertThat(rec.calculatedBalance.amountMinor).isEqualTo(100_000_000L + totalDelta)
            }
            assertThat(queryMs).isLessThan(10_000L)

            // 3. Encrypted .cfbk backup -> wipe -> restore round-trip over 5,000 transactions
            val keyProvider = object : VaultKeyProvider {
                override fun copyActiveDbKeyOrNull(): ByteArray = ByteArray(32) { 0x5A }
            }
            val engine = EncryptedBackupEngine(BackupKeyDerivation(Argon2idPasswordKdf()), keyProvider)
            val fastKdf = KdfParameters(memoryKiB = KdfParameters.MIN_MEMORY_KIB, iterations = 2, parallelism = 1, outputLengthBytes = 32)

            val backupRestoreMs = measureTimeMillis {
                val beforeSnap = backupStore.captureSnapshot(includeSmsHistory = false)
                assertThat(beforeSnap.transactions).hasSize(5_000)

                val artifact = (
                    engine.createBackup(
                        snapshot = beforeSnap,
                        backupPassword = "ScaleBackup#2026".toCharArray(),
                        kdfParameters = fastKdf,
                    ) as AppResult.Success
                ).value

                backupStore.wipeAllFinancialDataAtomically()
                assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).isEmpty()

                val decrypted = (
                    engine.verifyAndDecrypt(
                        cfbkBytes = artifact.bytes,
                        credential = BackupCredential.Password("ScaleBackup#2026".toCharArray()),
                    ) as AppResult.Success
                ).value
                backupStore.replaceAllDataAtomically(decrypted.snapshot)
            }

            assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).hasSize(5_000)
            assertThat(accountRepo.getById(acc.id)!!.calculatedBalanceMinor).isEqualTo(100_000_000L + totalDelta)
            assertThat(txnRepo.getBySubscriptionId(sub.id)).hasSize(linkedSubCount)
            assertThat(backupRestoreMs).isLessThan(20_000L)
        }

    @Test
    fun `process restart preserves locked-vault sealed SMS drop-box and concurrent unlock drains serialize without duplicates`() =
        runBlocking {
            val headerDir = File(tempDir, "vault_header")
            val intakeDir = File(tempDir, "intake_dropbox")
            val sharedKeystore = InMemoryKeystoreProvider()
            val fastKdf = KdfParameters(memoryKiB = KdfParameters.MIN_MEMORY_KIB, iterations = 2, parallelism = 1)

            // Process Instance #1: initialize vault with PIN, then lock (app closed / killed)
            val session1 = VaultSessionManagerImpl(monoClock, NoOpSafeLogger)
            val vault1 = VaultManager(
                headerStore = VaultHeaderStore(headerDir),
                intakeQueue = IntakeDropBoxQueue(intakeDir),
                passwordKdf = Argon2idPasswordKdf(),
                keystoreProvider = sharedKeystore,
                vaultSessionManager = session1,
                vaultKeyProvider = session1,
                securityEventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger),
                wallClock = wallClock,
                monotonicClock = monoClock,
                safeLogger = NoOpSafeLogger,
                defaultKdfParameters = fastKdf,
            )
            assertThat(vault1.createVault("84729163".toCharArray())).isInstanceOf(AppResult.Success::class.java)
            session1.lock("test_process_death")
            assertThat(session1.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)

            // Simulate Cold Process Restart (Process Instance #2 with fresh VaultManager & VaultSessionManager)
            val session2 = VaultSessionManagerImpl(monoClock, NoOpSafeLogger)
            val queue2 = IntakeDropBoxQueue(intakeDir)
            val vault2 = VaultManager(
                headerStore = VaultHeaderStore(headerDir),
                intakeQueue = queue2,
                passwordKdf = Argon2idPasswordKdf(),
                keystoreProvider = sharedKeystore,
                vaultSessionManager = session2,
                vaultKeyProvider = session2,
                securityEventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger),
                wallClock = wallClock,
                monotonicClock = monoClock,
                safeLogger = NoOpSafeLogger,
                defaultKdfParameters = fastKdf,
            )
            vault2.syncSessionInitializationState()
            assertThat(session2.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)

            // Receive 12 real bank SMS while vault is LOCKED after process death (sealed via EC P-256 public key)
            val lockedCandidates = (1..12).map { i ->
                RawSmsInput(
                    senderAddress = "VM-HDFCBK",
                    body = "Rs.${100 * i}.00 debited from A/c XX4321 on 20-05-26 to Swiggy. Ref 99100000${100 + i}.",
                    receivedAtEpochMs = nowEpochMs + i * 10_000L,
                    androidSmsId = 8000L + i,
                )
            }
            var sealedCount = 0
            for (candidate in lockedCandidates) {
                val payload = SealedSmsPayload.encode(
                    SealedSmsPayload(
                        senderAddress = candidate.senderAddress,
                        body = candidate.body,
                        receivedAtEpochMs = candidate.receivedAtEpochMs,
                        androidSmsId = candidate.androidSmsId,
                    ),
                )
                val res = vault2.sealPayloadToIntakeDropBox(payload, SealedSmsPayload.CONTEXT_TAG)
                assertThat(res).isInstanceOf(AppResult.Success::class.java)
                sealedCount++
            }
            assertThat(sealedCount).isEqualTo(12)
            assertThat(queue2.listPendingFiles()).hasSize(12)

            val drainCoordinator = IntakeDropBoxDrainCoordinator(
                vaultManager = vault2,
                vaultSessionManager = session2,
                pipelineProcessor = pipeline,
                safeLogger = NoOpSafeLogger,
            )

            // Drain while still locked -> MUST do nothing & keep all 12 sealed files intact
            val lockedDrain = drainCoordinator.drainIfUnlocked()
            assertThat(lockedDrain.unsealedCount).isEqualTo(0)
            assertThat(queue2.listPendingFiles()).hasSize(12)

            // Unlock vault with PIN and fire 3 concurrent drain calls simultaneously (simulates unlock observer + SmsIngestionWorker racing!)
            assertThat(vault2.unlockWithPin("84729163".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
            val summaries = listOf(
                async { drainCoordinator.drainIfUnlocked() },
                async { drainCoordinator.drainIfUnlocked() },
                async { drainCoordinator.drainIfUnlocked() },
            ).awaitAll()

            assertThat(summaries.sumOf { it.unsealedCount }).isEqualTo(12)
            assertThat(summaries.sumOf { it.transactionsCreated }).isEqualTo(12)
            assertThat(summaries.sumOf { it.failures }).isEqualTo(0)
            assertThat(queue2.listPendingFiles()).isEmpty()
            assertThat(txnRepo.observeTransactions(TransactionQueryFilter()).first()).hasSize(12)
        }

    @Test
    fun `permission revocation degrades safely and boot receiver plus WorkManager enforce unique-work idempotency`() =
        runBlocking {
            // 1. Revoke READ_SMS, RECEIVE_SMS & POST_NOTIFICATIONS
            shadowOf(app).denyPermissions(
                Manifest.permission.READ_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.POST_NOTIFICATIONS,
            )
            val keyguard = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            shadowOf(keyguard).setIsDeviceLocked(false)

            val permStatus = SmsPermissionHelper.checkStatus(app)
            assertThat(permStatus.manualOnlyMode).isTrue()
            assertThat(permStatus.fullyEnabled).isFalse()

            val session = VaultSessionManagerImpl(monoClock, NoOpSafeLogger).apply {
                initializeFromVaultStatus(true)
                unlock(ByteArray(32) { 0x11 })
            }

            // HistoricalSmsImportWorker precondition MUST fail cleanly when READ_SMS is revoked (and when vault is locked)
            val revokedError = HistoricalSmsImportWorker.checkImportPrecondition(app, session)
            assertThat(revokedError).isNotNull()
            assertThat(revokedError).contains("READ_SMS")

            shadowOf(app).grantPermissions(Manifest.permission.READ_SMS)
            assertThat(HistoricalSmsImportWorker.checkImportPrecondition(app, session)).isNull()
            session.lock("test_locked")
            assertThat(HistoricalSmsImportWorker.checkImportPrecondition(app, session)).contains("Vault")
            session.unlock(ByteArray(32) { 0x11 })

            // CashFlowNotificationCenter must degrade cleanly when POST_NOTIFICATIONS is revoked
            val prefsStore = SharedPrefsAppPreferencesStore(app)
            val notificationCenter = CashFlowNotificationCenter(app, prefsStore, session)
            val notifResult = notificationCenter.postNotification(
                category = CashFlowNotificationCategory.BUDGET_WARNINGS,
                notificationId = 42,
                unlockedTitle = "Budget Warning",
                unlockedBody = "85% used",
                redactedPublicText = "Budget alert",
            )
            assertThat(notifResult).isEqualTo(NotificationDispatchResult.PermissionDenied)

            // 2. WorkManager unique-work idempotency across repeated app launches & device reboots
            runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
            val wm = WorkManager.getInstance(app)
            val bootReceiver = BootCompletedReschedulerReceiver()

            // Call scheduler + boot receiver repeatedly (5x total + spoofed/null intents)
            repeat(3) {
                assertThat(BackgroundWorkScheduler.ensureAllPeriodicWorkScheduled(app)).isTrue()
            }
            bootReceiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
            bootReceiver.onReceive(app, Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED))
            bootReceiver.onReceive(app, Intent("com.evil.SPOOFED_BOOT"))
            bootReceiver.onReceive(app, null)

            // Verify EXACTLY ONE unique periodic job exists per work name (zero duplicate scheduling!)
            for (uniqueName in listOf(
                BackgroundWorkScheduler.WORK_UPCOMING_BILLS_EMI,
                BackgroundWorkScheduler.WORK_BUDGET_ALERTS,
                BackgroundWorkScheduler.WORK_MONTHLY_SUMMARY,
            )) {
                val infos = wm.getWorkInfosForUniqueWork(uniqueName).get()
                assertThat(infos).hasSize(1)
            }
        }
}
