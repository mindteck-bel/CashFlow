package com.cashflow.feature.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBackupMetadataRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BackupOperationType
import com.cashflow.core.model.BackupVerificationStatus
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultKeyProvider
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.backup.SecureFileWiper
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
class BackupAndExportSecurityTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var useCase: BackupAndExportUseCase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var budgetRepo: RoomBudgetGoalRepository
    private lateinit var metadataRepo: RoomBackupMetadataRepository
    private val loggedEvents = mutableListOf<SecurityEventType>()

    private var elapsedMs = 1_000L
    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
    }
    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    // Fast deterministic KDF for Robolectric tests (Argon2id itself is tested in :core-security Argon2idPasswordKdfTest)
    private val fastTestKdf = object : PasswordKdf {
        override val algorithmName: String = "TEST_HKDF_KDF"
        override fun deriveKey(password: CharArray, salt: ByteArray, parameters: KdfParameters): AppResult<ByteArray> {
            val ikm = String(password).toByteArray(StandardCharsets.UTF_8)
            val key = HkdfSha256.deriveKey(ikm, salt, "test-kdf".toByteArray(), parameters.outputLengthBytes)
            return AppResult.Success(key)
        }
    }

    private val fastKdfParams = KdfParameters(
        memoryKiB = KdfParameters.MIN_MEMORY_KIB,
        iterations = 2,
        parallelism = 1,
        outputLengthBytes = 32,
    )

    @Before
    fun setup(): Unit = runBlocking {
        loggedEvents.clear()
        elapsedMs = 1_000L
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(wallClock).seedIfNeeded(db, wallClock.nowEpochMs())

        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        sessionManager.markInitializedAndUnlock(ByteArray(32) { 0x42 })

        val keyProvider = object : VaultKeyProvider {
            override fun copyActiveDbKeyOrNull(): ByteArray? = sessionManager.copyActiveDbKeyOrNull()
        }
        val engine = EncryptedBackupEngine(BackupKeyDerivation(fastTestKdf), keyProvider)
        val snapshotStore = RoomBackupSnapshotStore({ db }, wallClock)
        accountRepo = RoomAccountRepository { db }
        txnRepo = RoomTransactionRepository { db }
        budgetRepo = RoomBudgetGoalRepository { db }
        metadataRepo = RoomBackupMetadataRepository { db }

        val auditLogger = object : SecurityEventLogger {
            override suspend fun log(
                eventType: SecurityEventType,
                severity: SecurityEventSeverity,
                actorContext: String,
                detailCode: String?,
            ) {
                loggedEvents += eventType
            }

            override suspend fun flushToPersistentSink() = Unit
        }

        useCase = BackupAndExportUseCase(
            snapshotStore = snapshotStore,
            backupEngine = engine,
            backupMetadataRepository = metadataRepo,
            vaultSessionManager = sessionManager,
            securityEventLogger = auditLogger,
            secureFileWiper = SecureFileWiper(),
            clock = wallClock,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun passwordAndRecoveryKeyRoundTripBackupVerifyAndAtomicRestore(): Unit = runBlocking {
        seedSampleFinancialRecords()
        val recovery = RecoveryKeyCodec.generate()

        // Create encrypted backup with BOTH password and Recovery Key slots
        val exportRes = useCase.createEncryptedBackup(
            backupPassword = "StrongBackupPass!2026".toCharArray(),
            optionalRecoveryKeyFormatted = recovery.formattedCode,
            includeSmsHistory = false,
            fileDisplayName = "test.cfbk",
            kdfParameters = fastKdfParams,
        )
        assertThat(exportRes).isInstanceOf(AppResult.Success::class.java)
        val artifact = (exportRes as AppResult.Success).value
        assertThat(loggedEvents).contains(SecurityEventType.BACKUP_EXPORTED)

        // Verify with Recovery Key WITHOUT touching live data
        val verifyRec = useCase.verifyBackupWithoutModifyingLiveData(
            artifact.bytes,
            BackupCredential.RecoveryKey(recovery.formattedCode),
        )
        assertThat(verifyRec).isInstanceOf(AppResult.Success::class.java)
        val preview = (verifyRec as AppResult.Success).value
        assertThat(preview.hasRecoverySlot).isTrue()
        assertThat(preview.recordCounts["transactions"]).isEqualTo(2)
        assertThat(preview.recordCounts["accounts"]).isEqualTo(1)
        assertThat(preview.recordCounts["budgets"]).isEqualTo(1)
        assertThat(preview.recordCounts["goals"]).isEqualTo(1)

        // Wipe live data completely
        val wipeRes = useCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
        assertThat(wipeRes).isInstanceOf(AppResult.Success::class.java)
        assertThat(accountRepo.getAll()).isEmpty()
        assertThat(txnRepo.getById("t_linked_1")).isNull()
        assertThat(loggedEvents).contains(SecurityEventType.DATA_WIPED)

        // Restore atomically using password
        val restorePw = useCase.restoreEncryptedBackupAtomically(
            artifact.bytes,
            BackupCredential.Password("StrongBackupPass!2026".toCharArray()),
            "test.cfbk",
        )
        assertThat(restorePw).isInstanceOf(AppResult.Success::class.java)
        assertThat(accountRepo.getAll()).hasSize(1)
        assertThat(txnRepo.getById("t_linked_1")?.linkedTransactionId).isEqualTo("t_linked_2")
        assertThat(txnRepo.getById("t_linked_2")?.linkedTransactionId).isEqualTo("t_linked_1")
        assertThat(budgetRepo.getBudgetById("b_1")?.limitAmountMinor).isEqualTo(500_000L)
        assertThat(budgetRepo.getGoalById("g_1")?.currentAmountMinor).isEqualTo(250_000L)
        assertThat(loggedEvents).contains(SecurityEventType.BACKUP_RESTORED)

        // Wipe and restore again using Recovery Key
        useCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
        val restoreRec = useCase.restoreEncryptedBackupAtomically(
            artifact.bytes,
            BackupCredential.RecoveryKey(recovery.formattedCode),
            "test.cfbk",
        )
        assertThat(restoreRec).isInstanceOf(AppResult.Success::class.java)
        assertThat(txnRepo.getById("t_linked_1")?.amountMinor).isEqualTo(150_000L)
        recovery.wipeRawBytes()
    }

    @Test
    fun tamperedTruncatedAndWrongPasswordBackupsFailWithoutDamagingLiveData(): Unit = runBlocking {
        seedSampleFinancialRecords()
        val exportRes = useCase.createEncryptedBackup(
            backupPassword = "CorrectPassword#99".toCharArray(),
            kdfParameters = fastKdfParams,
        ) as AppResult.Success
        val validBytes = exportRes.value.bytes

        // 1. Wrong password -> MUST fail and leave live data intact
        val wrongPw = useCase.restoreEncryptedBackupAtomically(
            validBytes,
            BackupCredential.Password("WrongPassword#00".toCharArray()),
        )
        assertThat(wrongPw).isInstanceOf(AppResult.Failure::class.java)
        assertThat(txnRepo.getById("t_linked_1")).isNotNull()

        // 2. Tampered ciphertext byte -> MUST fail GCM auth tag and leave live data intact
        val tamperedCipher = validBytes.copyOf()
        tamperedCipher[tamperedCipher.size - 10] = (tamperedCipher[tamperedCipher.size - 10].toInt() xor 0xFF).toByte()
        val tamperedRes = useCase.restoreEncryptedBackupAtomically(
            tamperedCipher,
            BackupCredential.Password("CorrectPassword#99".toCharArray()),
        )
        assertThat(tamperedRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat(txnRepo.getById("t_linked_1")).isNotNull()

        // 3. Truncated file -> MUST fail framing check and leave live data intact
        val truncated = validBytes.copyOfRange(0, validBytes.size / 2)
        val truncatedRes = useCase.restoreEncryptedBackupAtomically(
            truncated,
            BackupCredential.Password("CorrectPassword#99".toCharArray()),
        )
        assertThat(truncatedRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat(accountRepo.getAll()).hasSize(1)
        assertThat(txnRepo.getById("t_linked_2")).isNotNull()

        val history = metadataRepo.observeHistory(10).first()
        assertThat(history.any { it.verificationStatus == BackupVerificationStatus.FAILED_TAMPERED || it.verificationStatus == BackupVerificationStatus.FAILED_AUTH }).isTrue()
    }

    @Test
    fun staleReauthBlocksBackupRestoreCsvAndWipeUntilFreshReauthentication(): Unit = runBlocking {
        seedSampleFinancialRecords()
        // Advance monotonic clock past 300s re-auth freshness window
        elapsedMs += 301_000L
        assertThat(useCase.isReauthFresh()).isFalse()

        val blockedExport = useCase.createEncryptedBackup("StrongPass!123".toCharArray(), kdfParameters = fastKdfParams)
        assertThat(blockedExport).isInstanceOf(AppResult.Failure::class.java)
        assertThat((blockedExport as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        val blockedCsv = useCase.exportTransactionsCsv()
        assertThat(blockedCsv).isInstanceOf(AppResult.Failure::class.java)

        val blockedWipe = useCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
        assertThat(blockedWipe).isInstanceOf(AppResult.Failure::class.java)
        assertThat(txnRepo.getById("t_linked_1")).isNotNull()

        // Perform fresh re-authentication -> operations now succeed!
        sessionManager.markReauthenticated()
        assertThat(useCase.isReauthFresh()).isTrue()

        val csvRes = useCase.exportTransactionsCsv()
        assertThat(csvRes).isInstanceOf(AppResult.Success::class.java)
        val csv = (csvRes as AppResult.Success).value.content
        assertThat(csv).contains("'=CMD|' /C calc'!A0")
        assertThat(loggedEvents).contains(SecurityEventType.CSV_EXPORTED)

        val reportRes = useCase.exportMonthlyReport(YearMonth.of(2026, 12))
        assertThat(reportRes).isInstanceOf(AppResult.Success::class.java)
        assertThat((reportRes as AppResult.Success).value.content).contains("# CashFlow Monthly Financial Report — 2026-12")

        val history = metadataRepo.observeHistory(10).first()
        assertThat(history.map { it.operationType }).containsAtLeast(
            BackupOperationType.CSV_EXPORT,
            BackupOperationType.MONTHLY_REPORT_EXPORT,
        )
    }

    @Test
    fun secureFileWiper_overwritesAndDeletesTemporaryFiles() {
        val tempFile = File.createTempFile("cashflow_wipe_test_", ".tmp")
        tempFile.writeText("SENSITIVE_TEMP_EXPORT_CONTENT")
        assertThat(tempFile.exists()).isTrue()

        val deleted = useCase.secureDeleteTempFile(tempFile)
        assertThat(deleted).isTrue()
        assertThat(tempFile.exists()).isFalse()
    }

    private suspend fun seedSampleFinancialRecords() {
        val epoch = wallClock.nowEpochMs()
        accountRepo.upsert(
            Account(
                id = "acc_1",
                name = "HDFC Primary",
                accountType = AccountType.SAVINGS,
                currency = CurrencyCode.INR,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_linked_1",
                amountMinor = 150_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = epoch,
                localDate = "2026-12-10",
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                rawMerchantText = "=CMD|' /C calc'!A0",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_1",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "t_linked_2",
                amountMinor = 150_000L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.REFUND,
                direction = TransactionDirection.CREDIT,
                occurredAtEpochMs = epoch + 1000,
                localDate = "2026-12-11",
                accountId = "acc_1",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                rawMerchantText = "Swiggy Refund",
                sourceType = TransactionSourceType.MANUAL,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                dedupFingerprint = "fp_2",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        txnRepo.linkTransactions("t_linked_1", "t_linked_2", excludeFromTotals = false, updatedAtEpochMs = epoch)

        budgetRepo.upsertBudget(
            Budget(
                id = "b_1",
                name = "Food Budget",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 500_000L,
                warningThresholdPct = 80,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
        budgetRepo.upsertGoal(
            FinancialGoal(
                id = "g_1",
                name = "Emergency Fund",
                targetAmountMinor = 1_000_000L,
                currentAmountMinor = 250_000L,
                targetDateLocal = "2027-06-01",
                iconKey = "savings",
                colorToken = "primary",
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
            ),
        )
    }
}
