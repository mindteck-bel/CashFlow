package com.cashflow.app

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.backup.CashFlowBackupSnapshot
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBackupMetadataRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.backup.BackupCredential
import com.cashflow.core.security.backup.EncryptedBackupEngine
import com.cashflow.core.security.backup.SecureFileWiper
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.AesGcmEnvelope
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.KeystoreProvider
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.cashflow.core.security.vault.VaultAuthResult
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.cashflow.feature.backup.BackupAndExportUseCase
import com.cashflow.feature.settings.PrivacyAndDataViewModel
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.YearMonth
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Phase 21 — Comprehensive Offline Verification & Backup Resilience Suite.
 *
 * Verifies:
 * 1. Both debug and release merged manifests strip all forbidden network/overlay/background
 *    permissions and disable Android automatic backups across every domain.
 * 2. Production Kotlin sources and Gradle build definitions contain zero network SDKs,
 *    HTTP/Socket clients, WebViews, or telemetry/analytics libraries.
 * 3. Full encrypted `.cfbk` backup & atomic restore round-trips via Password AND Recovery Key
 *    without leaking plaintext financial data in the artifact.
 * 4. Complete forgot-PIN recovery workflow via Recovery Key (including total Keystore loss)
 *    preserves the exact underlying `DB_DEK` and 100% of live Room financial data.
 * 5. Adversarial tamper/corruption matrix (empty, truncated, malformed framing, single bit-flip
 *    in AAD/IV/ciphertext/GCM tag/key-wrap, wrong password, wrong recovery key, invalid JSON
 *    payload, unsupported schemaVersion, dangling FK references) fails safely every time and
 *    leaves existing live Room records 100% intact.
 * 6. Re-authentication and unlocked-vault enforcement across every export, restore, and wipe
 *    entry point (`BackupAndExportUseCase` + `PrivacyAndDataViewModel`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase21OfflineAndBackupVerificationTest {

    private lateinit var context: Context
    private lateinit var db: CashFlowDatabase
    private lateinit var tempDir: File
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var keystoreProvider: TestInMemoryKeystoreProvider
    private lateinit var eventLogger: SecurityEventLoggerImpl
    private lateinit var vaultManager: VaultManager
    private lateinit var snapshotStore: RoomBackupSnapshotStore
    private lateinit var backupEngine: EncryptedBackupEngine
    private lateinit var backupUseCase: BackupAndExportUseCase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var budgetRepo: RoomBudgetGoalRepository
    private lateinit var subscriptionRepo: RoomSubscriptionRepository
    private lateinit var balanceRepo: RoomBalanceSnapshotRepository
    private lateinit var smsAuditRepo: RoomSmsAuditRepository

    private var nowEpochMs = 1_775_000_000_000L
    private var nowElapsedMs = 50_000L

    private val wallClock = object : WallClock {
        override fun nowEpochMs(): Long = nowEpochMs
    }
    private val monotonicClock = object : MonotonicClock {
        override fun elapsedRealtimeMs(): Long = nowElapsedMs
    }
    private val testDispatchers = object : DispatcherProvider {
        override val io: CoroutineDispatcher = Dispatchers.Default
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.Default
    }

    private val fastTestKdf = object : PasswordKdf {
        override val algorithmName: String = "TEST_HKDF_KDF"
        override fun deriveKey(
            password: CharArray,
            salt: ByteArray,
            parameters: KdfParameters,
        ): AppResult<ByteArray> {
            val ikm = String(password).toByteArray(StandardCharsets.UTF_8)
            val key = HkdfSha256.deriveKey(ikm, salt, "phase21-kdf".toByteArray(), parameters.outputLengthBytes)
            return AppResult.Success(key)
        }
    }

    private val fastKdfParams = KdfParameters(
        memoryKiB = KdfParameters.MIN_MEMORY_KIB,
        iterations = KdfParameters.MIN_ITERATIONS,
        parallelism = 1,
        outputLengthBytes = 32,
    )

    private val forbiddenPermissions = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.ACCESS_WIFI_STATE",
        "com.google.android.gms.permission.AD_ID",
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.WAKE_LOCK",
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        "android.permission.RECEIVE_SMS",
    )

    @Before
    fun setUp(): Unit = runBlocking {
        Dispatchers.setMain(Dispatchers.Default)
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "phase21_test_${System.nanoTime()}").apply { mkdirs() }

        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(wallClock).seedIfNeeded(db, nowEpochMs)

        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        keystoreProvider = TestInMemoryKeystoreProvider()
        val auditStore = SecurityEventAuditStore { db }
        eventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger)
        eventLogger.attachPersistentSink(auditStore)

        vaultManager = VaultManager(
            headerStore = VaultHeaderStore(File(tempDir, "vault")),
            intakeQueue = IntakeDropBoxQueue(File(tempDir, "intake")),
            passwordKdf = fastTestKdf,
            keystoreProvider = keystoreProvider,
            vaultSessionManager = sessionManager,
            vaultKeyProvider = sessionManager,
            securityEventLogger = eventLogger,
            wallClock = wallClock,
            monotonicClock = monotonicClock,
            safeLogger = NoOpSafeLogger,
            defaultKdfParameters = fastKdfParams,
        )

        snapshotStore = RoomBackupSnapshotStore({ db }, wallClock)
        backupEngine = EncryptedBackupEngine(BackupKeyDerivation(fastTestKdf), sessionManager)
        accountRepo = RoomAccountRepository { db }
        txnRepo = RoomTransactionRepository { db }
        budgetRepo = RoomBudgetGoalRepository { db }
        subscriptionRepo = RoomSubscriptionRepository { db }
        balanceRepo = RoomBalanceSnapshotRepository { db }
        smsAuditRepo = RoomSmsAuditRepository { db }

        backupUseCase = BackupAndExportUseCase(
            snapshotStore = snapshotStore,
            backupEngine = backupEngine,
            backupMetadataRepository = RoomBackupMetadataRepository { db },
            vaultSessionManager = sessionManager,
            securityEventLogger = eventLogger,
            secureFileWiper = SecureFileWiper(),
            clock = wallClock,
        )
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `debug and release merged manifests strip all forbidden permissions and exclude all Android automatic backups`() {
        val repoRoot = locateRepoRoot()
        val debugManifest = File(repoRoot, "app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
        val releaseManifest = File(repoRoot, "app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml")

        assertThat(debugManifest.exists()).isTrue()
        assertThat(releaseManifest.exists()).isTrue()

        listOf("debug" to debugManifest, "release" to releaseManifest).forEach { (variant, file) ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            doc.documentElement.normalize()

            val permissions = mutableSetOf<String>()
            val permissionNodes = doc.getElementsByTagName("uses-permission")
            for (i in 0 until permissionNodes.length) {
                permissionNodes.item(i).attributes.getNamedItem("android:name")?.nodeValue?.let {
                    permissions += it
                }
            }
            for (forbidden in forbiddenPermissions) {
                assertThat(permissions).doesNotContain(forbidden)
            }

            val appNode = doc.getElementsByTagName("application").item(0)
            assertThat(appNode.attributes.getNamedItem("android:allowBackup")?.nodeValue).isEqualTo("false")
            assertThat(appNode.attributes.getNamedItem("android:usesCleartextTraffic")?.nodeValue).isEqualTo("false")
            assertThat(appNode.attributes.getNamedItem("android:fullBackupContent")?.nodeValue)
                .isEqualTo("@xml/backup_rules")
            assertThat(appNode.attributes.getNamedItem("android:dataExtractionRules")?.nodeValue)
                .isEqualTo("@xml/data_extraction_rules")

            if (variant == "release") {
                assertThat(appNode.attributes.getNamedItem("android:debuggable")?.nodeValue).isNull()
                val activities = doc.getElementsByTagName("activity")
                for (i in 0 until activities.length) {
                    val name = activities.item(i).attributes.getNamedItem("android:name")?.nodeValue.orEmpty()
                    assertThat(name).doesNotContain("PreviewActivity")
                }
            }
        }

        // Verify backup_rules.xml excludes ALL 5 Android backup domains and includes nothing
        val expectedDomains = setOf("root", "file", "database", "sharedpref", "external")
        val backupRulesDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(repoRoot, "app/src/main/res/xml/backup_rules.xml"))
        assertThat(backupRulesDoc.getElementsByTagName("include").length).isEqualTo(0)
        val backupExcludes = mutableSetOf<String>()
        val excludeNodes = backupRulesDoc.getElementsByTagName("exclude")
        for (i in 0 until excludeNodes.length) {
            val attrs = excludeNodes.item(i).attributes
            val domain = attrs.getNamedItem("domain")?.nodeValue
            val path = attrs.getNamedItem("path")?.nodeValue
            assertThat(path).isEqualTo(".")
            if (domain != null) backupExcludes += domain
        }
        assertThat(backupExcludes).containsAtLeastElementsIn(expectedDomains)

        // Verify data_extraction_rules.xml excludes ALL 5 domains in both cloud-backup & device-transfer
        val extractionDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(repoRoot, "app/src/main/res/xml/data_extraction_rules.xml"))
        assertThat(extractionDoc.getElementsByTagName("include").length).isEqualTo(0)
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val sectionNode = extractionDoc.getElementsByTagName(section).item(0)
            assertThat(sectionNode).isNotNull()
            val domains = mutableSetOf<String>()
            val children = sectionNode.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeName == "exclude") {
                    assertThat(child.attributes.getNamedItem("path")?.nodeValue).isEqualTo(".")
                    child.attributes.getNamedItem("domain")?.nodeValue?.let { domains += it }
                }
            }
            assertThat(domains).containsAtLeastElementsIn(expectedDomains)
        }
    }

    @Test
    fun `production codebase and Gradle definitions contain zero network APIs or third-party telemetry SDKs`() {
        val repoRoot = locateRepoRoot()
        val forbiddenCodeRegex = Regex(
            """\b(java\.net\.|javax\.net\.|android\.net\.http|ConnectivityManager|HttpURLConnection|URLConnection|okhttp3|retrofit2|io\.ktor|com\.google\.firebase|android\.webkit\.WebView|SocketChannel|DatagramSocket|ServerSocket|SmsBroadcastReceiver)\b""",
        )

        val mainKotlinFiles = repoRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                val rel = file.relativeTo(repoRoot).invariantSeparatorsPath
                rel.contains("/src/main/") && !rel.startsWith("build/") && !rel.contains("/build/")
            }
            .toList()
        assertThat(mainKotlinFiles.size).isGreaterThan(30)

        val codeViolations = mutableListOf<String>()
        for (file in mainKotlinFiles) {
            val content = file.readText(StandardCharsets.UTF_8)
            val match = forbiddenCodeRegex.find(content)
            if (match != null) {
                codeViolations += "${file.relativeTo(repoRoot).path}: ${match.value}"
            }
            // Telephony.Sms access is strictly isolated to HistoricalSmsImportWorker (read-only query)
            if (content.contains("Telephony.Sms") && file.name != "HistoricalSmsImportWorker.kt") {
                codeViolations += "${file.relativeTo(repoRoot).path}: unexpected Telephony.Sms access"
            }
            if (file.name == "HistoricalSmsImportWorker.kt") {
                assertThat(content).doesNotContain("contentResolver.insert(")
                assertThat(content).doesNotContain("contentResolver.update(")
                assertThat(content).doesNotContain("contentResolver.delete(")
            }
        }
        assertThat(codeViolations).isEmpty()

        val forbiddenDependencyRegex = Regex(
            """\b(okhttp|retrofit|ktor|firebase|crashlytics|analytics|amplitude|mixpanel|sentry|appsflyer|admob|play-services-ads)\b""",
            RegexOption.IGNORE_CASE,
        )
        val gradleFiles = listOf(File(repoRoot, "gradle/libs.versions.toml")) +
            repoRoot.walkTopDown()
                .filter { it.isFile && it.name == "build.gradle.kts" }
                .filter { !it.relativeTo(repoRoot).invariantSeparatorsPath.contains("/build/") }
                .toList()
        assertThat(gradleFiles).isNotEmpty()

        val depViolations = mutableListOf<String>()
        for (file in gradleFiles) {
            val match = forbiddenDependencyRegex.find(file.readText(StandardCharsets.UTF_8))
            if (match != null) {
                depViolations += "${file.relativeTo(repoRoot).path}: ${match.value}"
            }
        }
        assertThat(depViolations).isEmpty()
    }

    @Test
    fun `encrypted cfbk backup and atomic restore round-trips cleanly via Password and via Recovery Key`(): Unit =
        runBlocking {
            val createdVault = (vaultManager.createVault("84291736".toCharArray()) as AppResult.Success).value
            seedRichLiveDataset()
            val expectedBefore = snapshotStore.captureSnapshot(includeSmsHistory = true)

            val backupPassword = "VaultBackup#2026!Safe"
            val exportRes = backupUseCase.createEncryptedBackup(
                backupPassword = backupPassword.toCharArray(),
                optionalRecoveryKeyFormatted = createdVault.formattedRecoveryKey,
                includeSmsHistory = true,
                fileDisplayName = "phase21_full.cfbk",
                kdfParameters = fastKdfParams,
            )
            assertThat(exportRes).isInstanceOf(AppResult.Success::class.java)
            val artifact = (exportRes as AppResult.Success).value

            // Artifact must not leak sensitive plaintext financial data
            val rawAscii = String(artifact.bytes, StandardCharsets.UTF_8)
            assertThat(rawAscii).doesNotContain("HDFC Salary Account")
            assertThat(rawAscii).doesNotContain("Netflix India")
            assertThat(rawAscii).doesNotContain("Emergency Corpus")
            assertThat(rawAscii).doesNotContain("Rs 4250 debited")

            // Read-only verify works with BOTH password and Recovery Key
            val pwPreview = backupUseCase.verifyBackupWithoutModifyingLiveData(
                artifact.bytes,
                BackupCredential.Password(backupPassword.toCharArray()),
            )
            assertThat(pwPreview).isInstanceOf(AppResult.Success::class.java)
            assertThat((pwPreview as AppResult.Success).value.hasRecoverySlot).isTrue()
            assertThat(pwPreview.value.includesSmsHistory).isTrue()

            // Wipe live DB and restore via Password
            val wipe1 = backupUseCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
            assertThat(wipe1).isInstanceOf(AppResult.Success::class.java)
            assertThat(accountRepo.getAll()).isEmpty()
            assertThat(txnRepo.getById("txn_p21_exp")).isNull()

            val restoreByPw = backupUseCase.restoreEncryptedBackupAtomically(
                cfbkBytes = artifact.bytes,
                credential = BackupCredential.Password(backupPassword.toCharArray()),
                fileDisplayName = "phase21_full.cfbk",
            )
            assertThat(restoreByPw).isInstanceOf(AppResult.Success::class.java)
            assertLiveDataMatchesSnapshot(expectedBefore)

            // Wipe live DB again and restore via Recovery Key (lowercase + Crockford ambiguous char normalization)
            val wipe2 = backupUseCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
            assertThat(wipe2).isInstanceOf(AppResult.Success::class.java)
            assertThat(accountRepo.getAll()).isEmpty()

            val noisyRecoveryInput = createdVault.formattedRecoveryKey
                .lowercase()
                .replace('0', 'o')
                .replace('1', 'l')
            val restoreByRecovery = backupUseCase.restoreEncryptedBackupAtomically(
                cfbkBytes = artifact.bytes,
                credential = BackupCredential.RecoveryKey(noisyRecoveryInput),
                fileDisplayName = "phase21_full.cfbk",
            )
            assertThat(restoreByRecovery).isInstanceOf(AppResult.Success::class.java)
            assertLiveDataMatchesSnapshot(expectedBefore)
        }

    @Test
    fun `forgot-PIN recovery via Recovery Key restores access after total Keystore wipe with zero data loss`(): Unit =
        runBlocking {
            val oldPin = "73918462"
            val newPin = "95173842"
            val createdVault = (vaultManager.createVault(oldPin.toCharArray()) as AppResult.Success).value
            val originalDbDek = sessionManager.copyActiveDbKeyOrNull()!!
            seedRichLiveDataset()
            val snapshotBeforeLock = snapshotStore.captureSnapshot(includeSmsHistory = true)

            // Simulate user locking device, forgetting PIN, AND Android Keystore wipe
            sessionManager.lock("USER_LOCK")
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)
            keystoreProvider.wipeAllKeys()

            // Old PIN now reports KeystoreCorruptedUseRecovery
            val oldPinOutcome = vaultManager.unlockWithPin(oldPin.toCharArray())
            assertThat(oldPinOutcome).isEqualTo(VaultAuthResult.KeystoreCorruptedUseRecovery)

            // Wrong Recovery Key must be rejected safely
            val wrongRecovery = RecoveryKeyCodec.generate()
            val failedReset = vaultManager.resetPinWithRecoveryKey(
                formattedRecoveryKey = wrongRecovery.formattedCode,
                newPin = newPin.toCharArray(),
            )
            wrongRecovery.wipeRawBytes()
            assertThat(failedReset).isInstanceOf(AppResult.Failure::class.java)
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)

            // Valid Recovery Key resets PIN, regenerates PIN gate, and unlocks with the EXACT same DB_DEK
            val resetResult = vaultManager.resetPinWithRecoveryKey(
                formattedRecoveryKey = createdVault.formattedRecoveryKey,
                newPin = newPin.toCharArray(),
            )
            assertThat(resetResult).isInstanceOf(AppResult.Success::class.java)
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Unlocked::class.java)

            val recoveredDbDek = sessionManager.copyActiveDbKeyOrNull()!!
            assertThat(MessageDigest.isEqual(originalDbDek, recoveredDbDek)).isTrue()

            // Lock and unlock cleanly using the newly set PIN; old PIN no longer works
            sessionManager.lock("VERIFY_NEW_PIN")
            val oldPinAfterReset = vaultManager.unlockWithPin(oldPin.toCharArray())
            assertThat(oldPinAfterReset).isInstanceOf(VaultAuthResult.InvalidCredentials::class.java)

            val newPinUnlock = vaultManager.unlockWithPin(newPin.toCharArray())
            assertThat(newPinUnlock).isEqualTo(VaultAuthResult.Unlocked)

            // 100% of live Room financial data remains completely intact
            assertLiveDataMatchesSnapshot(snapshotBeforeLock)
        }

    @Test
    fun `adversarial tamper and corruption matrix rejects every invalid backup and leaves live DB 100 percent intact`(): Unit =
        runBlocking {
            val createdVault = (vaultManager.createVault("84291736".toCharArray()) as AppResult.Success).value
            seedRichLiveDataset()
            val liveSentinel = snapshotStore.captureSnapshot(includeSmsHistory = true)

            val validPassword = "CorrectBackupPass#2026"
            val validBytes = (
                backupUseCase.createEncryptedBackup(
                    backupPassword = validPassword.toCharArray(),
                    optionalRecoveryKeyFormatted = createdVault.formattedRecoveryKey,
                    includeSmsHistory = true,
                    fileDisplayName = "sentinel.cfbk",
                    kdfParameters = fastKdfParams,
                ) as AppResult.Success
                ).value.bytes

            val otherRecovery = RecoveryKeyCodec.generate()
            val adversarialCases = linkedMapOf<String, Pair<ByteArray, BackupCredential>>(
                "empty_file" to (
                    ByteArray(0) to BackupCredential.Password(validPassword.toCharArray())
                    ),
                "truncated_header" to (
                    validBytes.copyOfRange(0, 6) to BackupCredential.Password(validPassword.toCharArray())
                    ),
                "wrong_magic" to (
                    validBytes.copyOf().also { it[0] = 'X'.code.toByte() } to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "unsupported_format_version" to (
                    validBytes.copyOf().also { ByteBuffer.wrap(it, 4, 4).putInt(99) } to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "truncated_ciphertext" to (
                    validBytes.copyOfRange(0, validBytes.size - 16) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "trailing_garbage_byte" to (
                    (validBytes + byteArrayOf(0x7F)) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "bitflip_header_aad" to (
                    mutateContainerField(validBytes) { json ->
                        val header = json.getString("metadataHeaderJson")
                        json.put("metadataHeaderJson", header.replace("\"includesSmsHistory\":true", "\"includesSmsHistory\":false"))
                    } to BackupCredential.Password(validPassword.toCharArray())
                    ),
                "bitflip_payload_iv" to (
                    flipBase64BitInContainer(validBytes, "payloadIvB64", byteIndexFromEnd = 0, byteIndexFromStart = 0) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "bitflip_payload_ciphertext" to (
                    flipBase64BitInContainer(validBytes, "payloadCtB64", byteIndexFromEnd = null, byteIndexFromStart = 5) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "bitflip_payload_gcm_tag" to (
                    flipBase64BitInContainer(validBytes, "payloadCtB64", byteIndexFromEnd = 1, byteIndexFromStart = null) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "bitflip_wrapped_dek_tag" to (
                    flipBase64BitInContainer(validBytes, "passwordWrappedDekCtB64", byteIndexFromEnd = 1, byteIndexFromStart = null) to
                        BackupCredential.Password(validPassword.toCharArray())
                    ),
                "wrong_password" to (
                    validBytes to BackupCredential.Password("WrongPassword#9999".toCharArray())
                    ),
                "wrong_recovery_key_valid_checksum" to (
                    validBytes to BackupCredential.RecoveryKey(otherRecovery.formattedCode)
                    ),
                "wrong_recovery_key_bad_checksum" to (
                    validBytes to BackupCredential.RecoveryKey("AAAAAAA-BBBBBBB-CCCCCCC-DDDDDDD-EEEEEEE-FFFFFFF-GGGGGGG-HHHHHHH")
                    ),
                "validly_encrypted_invalid_json_payload" to (
                    craftCustomEncryptedCfbk(
                        payloadJson = """{"notAValidSnapshot":true,"broken":123}""",
                        backupPassword = validPassword,
                        recordCounts = emptyMap(),
                    ) to BackupCredential.Password(validPassword.toCharArray())
                    ),
                "validly_encrypted_unsupported_schema_version" to (
                    craftCustomEncryptedCfbk(
                        payloadJson = """{"schemaVersion":99,"exportedAtEpochMs":$nowEpochMs,"includesSmsHistory":false}""",
                        backupPassword = validPassword,
                        recordCounts = emptyMapCounts(),
                    ) to BackupCredential.Password(validPassword.toCharArray())
                    ),
                "validly_encrypted_dangling_account_fk" to (
                    craftCustomEncryptedCfbk(
                        payloadJson = """{
                            "schemaVersion":2,
                            "exportedAtEpochMs":$nowEpochMs,
                            "includesSmsHistory":false,
                            "transactions":[{
                                "id":"bad_txn",
                                "accountId":"nonexistent_account",
                                "transactionType":"EXPENSE",
                                "direction":"DEBIT",
                                "amountMinor":1000,
                                "currency":"INR",
                                "occurredAtEpochMs":$nowEpochMs,
                                "localDate":"2026-12-01",
                                "sourceType":"MANUAL",
                                "confidenceLevel":"HIGH",
                                "confidenceScore":100,
                                "verificationStatus":"MANUALLY_ENTERED",
                                "dedupFingerprint":"fp_bad",
                                "createdAtEpochMs":$nowEpochMs,
                                "updatedAtEpochMs":$nowEpochMs
                            }]
                        }""".trimIndent(),
                        backupPassword = validPassword,
                        recordCounts = emptyMapCounts().toMutableMap().apply { put("transactions", 1) },
                    ) to BackupCredential.Password(validPassword.toCharArray())
                    ),
            )
            otherRecovery.wipeRawBytes()

            for ((caseName, pair) in adversarialCases) {
                val (tamperedBytes, credential) = pair
                val restoreRes = backupUseCase.restoreEncryptedBackupAtomically(
                    cfbkBytes = tamperedBytes,
                    credential = credential,
                    fileDisplayName = "$caseName.cfbk",
                )
                assertThat(restoreRes).isInstanceOf(AppResult.Failure::class.java)
                assertLiveDataMatchesSnapshot(liveSentinel, contextNote = "after adversarial case '$caseName'")
            }
        }

    @Test
    fun `every export, restore, and wipe entry point enforces fresh re-authentication and unlocked vault`(): Unit =
        runBlocking {
            vaultManager.createVault("84291736".toCharArray()) as AppResult.Success
            seedRichLiveDataset()
            val liveSentinel = snapshotStore.captureSnapshot(includeSmsHistory = true)

            val validBackupBytes = (
                backupUseCase.createEncryptedBackup(
                    backupPassword = "StrongPass#2026".toCharArray(),
                    kdfParameters = fastKdfParams,
                ) as AppResult.Success
                ).value.bytes

            val privacyVm = PrivacyAndDataViewModel(
                backupSnapshotStore = snapshotStore,
                smsAuditRepository = smsAuditRepo,
                smsDataPurgeStore = com.cashflow.core.database.repository.RoomSmsDataPurgeStore { db },
                vaultSessionManager = sessionManager,
                securityEventLogger = eventLogger,
                dispatchers = testDispatchers,
                appPreferencesStore = com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore(context),
                wallClock = wallClock,
            )

            try {
                waitUntil { !privacyVm.uiState.value.isLoading }

                // Case A: Re-auth window expired while unlocked (> 300s)
                nowElapsedMs += 305_000L
                assertThat(sessionManager.isReauthFresh()).isFalse()
                assertAllSensitiveEntryPointsRefuse(validBackupBytes, privacyVm, liveSentinel)

                // Case B: Vault completely locked
                sessionManager.lock("USER_LOCK")
                assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)
                assertThat(sessionManager.isReauthFresh()).isFalse()
                assertAllSensitiveEntryPointsRefuse(validBackupBytes, privacyVm, liveSentinel)

                // Unlock with PIN (grants fresh re-auth) -> all export/restore/wipe entry points now succeed
                assertThat(vaultManager.unlockWithPin("84291736".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)
                assertThat(sessionManager.isReauthFresh()).isTrue()

                assertThat(
                    backupUseCase.createEncryptedBackup("StrongPass#2026".toCharArray(), kdfParameters = fastKdfParams),
                ).isInstanceOf(AppResult.Success::class.java)
                assertThat(backupUseCase.exportTransactionsCsv()).isInstanceOf(AppResult.Success::class.java)
                assertThat(backupUseCase.exportMonthlyReport(YearMonth.of(2026, 12)))
                    .isInstanceOf(AppResult.Success::class.java)
                assertThat(
                    backupUseCase.restoreEncryptedBackupAtomically(
                        validBackupBytes,
                        BackupCredential.Password("StrongPass#2026".toCharArray()),
                    ),
                ).isInstanceOf(AppResult.Success::class.java)
                assertThat(
                    backupUseCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE),
                ).isInstanceOf(AppResult.Success::class.java)
                assertThat(accountRepo.getAll()).isEmpty()
            } finally {
                privacyVm.viewModelScope.cancel()
            }
        }

    private suspend fun assertAllSensitiveEntryPointsRefuse(
        validBackupBytes: ByteArray,
        privacyVm: PrivacyAndDataViewModel,
        liveSentinel: CashFlowBackupSnapshot,
    ) {
        val createRes = backupUseCase.createEncryptedBackup("StrongPass#2026".toCharArray(), kdfParameters = fastKdfParams)
        assertThat(createRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat((createRes as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        val restoreRes = backupUseCase.restoreEncryptedBackupAtomically(
            validBackupBytes,
            BackupCredential.Password("StrongPass#2026".toCharArray()),
        )
        assertThat(restoreRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat((restoreRes as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        val csvRes = backupUseCase.exportTransactionsCsv()
        assertThat(csvRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat((csvRes as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        val reportRes = backupUseCase.exportMonthlyReport(YearMonth.of(2026, 12))
        assertThat(reportRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat((reportRes as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        val wipeUseCaseRes = backupUseCase.wipeAllFinancialDataConfirmed(BackupAndExportUseCase.WIPE_CONFIRMATION_PHRASE)
        assertThat(wipeUseCaseRes).isInstanceOf(AppResult.Failure::class.java)
        assertThat((wipeUseCaseRes as AppResult.Failure).error).isInstanceOf(AppError.AuthFailed::class.java)

        privacyVm.wipeAllLocalData(PrivacyAndDataViewModel.WIPE_CONFIRMATION_PHRASE)
        assertThat(privacyVm.uiState.value.errorMessage).contains("Verify your identity")

        assertLiveDataMatchesSnapshot(liveSentinel)
    }

    private suspend fun seedRichLiveDataset() {
        accountRepo.upsert(
            Account(
                id = "acc_hdfc",
                name = "HDFC Salary Account",
                accountType = AccountType.SAVINGS,
                institutionName = "HDFC Bank",
                maskedNumber = "4821",
                currency = CurrencyCode.INR,
                openingBalanceMinor = 10_000_000L,
                calculatedBalanceMinor = 9_575_000L,
                lastReportedBalanceMinor = 9_575_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        accountRepo.upsert(
            Account(
                id = "acc_icici",
                name = "ICICI Savings",
                accountType = AccountType.SAVINGS,
                institutionName = "ICICI Bank",
                maskedNumber = "9012",
                currency = CurrencyCode.INR,
                openingBalanceMinor = 2_500_000L,
                calculatedBalanceMinor = 2_500_000L,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        subscriptionRepo.upsertSubscription(
            Subscription(
                id = "sub_netflix",
                name = "Netflix India",
                categoryId = DatabaseSeeder.CAT_SUBSCRIPTIONS,
                accountId = "acc_hdfc",
                amountMinor = 64_900L,
                currency = CurrencyCode.INR,
                billingCycle = BillingCycle.MONTHLY,
                startDateLocal = "2026-01-28",
                nextDueDateLocal = "2026-12-28",
                status = SubscriptionStatus.ACTIVE,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        smsAuditRepo.insertMessage(
            SmsMessageRecord(
                id = "sms_p21_1",
                senderAddress = "HDFCBK",
                bodySha256 = "sha256_p21_1",
                receivedAtEpochMs = nowEpochMs,
                receivedMinuteBucket = nowEpochMs / 60_000L,
                redactedSnippet = "Rs 4250 debited from A/c XX4821",
                classificationOutcome = SmsClassificationOutcome.TRANSACTION,
                createdAtEpochMs = nowEpochMs,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_p21_exp",
                accountId = "acc_hdfc",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                amountMinor = 425_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.SMS_AUTO,
                sourceSmsId = "sms_p21_1",
                rawMerchantText = "Swiggy Instamart",
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 94,
                verificationStatus = VerificationStatus.USER_VERIFIED,
                dedupFingerprint = "fp_p21_exp",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        txnRepo.upsert(
            FinancialTransaction(
                id = "txn_p21_ref",
                accountId = "acc_hdfc",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                transactionType = TransactionType.REFUND,
                direction = TransactionDirection.CREDIT,
                amountMinor = 100_000L,
                currency = CurrencyCode.INR,
                occurredAtEpochMs = nowEpochMs + 1_000L,
                localDate = "2026-12-01",
                sourceType = TransactionSourceType.MANUAL,
                rawMerchantText = "Swiggy Partial Refund",
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 100,
                verificationStatus = VerificationStatus.USER_VERIFIED,
                dedupFingerprint = "fp_p21_ref",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        txnRepo.linkTransactions("txn_p21_exp", "txn_p21_ref", excludeFromTotals = false, updatedAtEpochMs = nowEpochMs)
        budgetRepo.upsertBudget(
            Budget(
                id = "bud_food",
                name = "Food & Dining",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 1_500_000L,
                warningThresholdPct = 80,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        budgetRepo.upsertGoal(
            FinancialGoal(
                id = "goal_emerg",
                name = "Emergency Corpus",
                targetAmountMinor = 50_000_000L,
                currentAmountMinor = 12_500_000L,
                targetDateLocal = "2028-01-01",
                iconKey = "savings",
                colorToken = "primary",
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        balanceRepo.insert(
            BalanceSnapshot(
                id = "bal_1",
                accountId = "acc_hdfc",
                reportedBalanceMinor = 9_575_000L,
                calculatedBalanceAtTimeMinor = 9_575_000L,
                currency = CurrencyCode.INR,
                source = BalanceSnapshotSource.SMS_REPORTED,
                sourceSmsId = "sms_p21_1",
                recordedAtEpochMs = nowEpochMs,
            ),
        )
    }

    private suspend fun assertLiveDataMatchesSnapshot(
        expected: CashFlowBackupSnapshot,
        contextNote: String = "",
    ) {
        val actual = snapshotStore.captureSnapshot(includeSmsHistory = true)
        assertWithMessage("accounts $contextNote").that(actual.accounts).containsExactlyElementsIn(expected.accounts)
        assertWithMessage("transactions $contextNote").that(actual.transactions).containsExactlyElementsIn(expected.transactions)
        assertWithMessage("budgets $contextNote").that(actual.budgets).containsExactlyElementsIn(expected.budgets)
        assertWithMessage("goals $contextNote").that(actual.goals).containsExactlyElementsIn(expected.goals)
        assertWithMessage("subscriptions $contextNote").that(actual.subscriptions).containsExactlyElementsIn(expected.subscriptions)
        assertWithMessage("balanceSnapshots $contextNote").that(actual.balanceSnapshots).containsExactlyElementsIn(expected.balanceSnapshots)
        assertWithMessage("smsMessages $contextNote").that(actual.smsMessages).containsExactlyElementsIn(expected.smsMessages)
    }

    private fun mutateContainerField(validCfbk: ByteArray, mutator: (JSONObject) -> Unit): ByteArray {
        val containerJson = String(validCfbk, 12, validCfbk.size - 12, StandardCharsets.UTF_8)
        val obj = JSONObject(containerJson)
        mutator(obj)
        val updated = obj.toString().toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(12 + updated.size)
            .put("CFBK".toByteArray(StandardCharsets.US_ASCII))
            .putInt(EncryptedBackupEngine.FORMAT_VERSION)
            .putInt(updated.size)
            .put(updated)
            .array()
    }

    private fun flipBase64BitInContainer(
        validCfbk: ByteArray,
        field: String,
        byteIndexFromEnd: Int?,
        byteIndexFromStart: Int?,
    ): ByteArray = mutateContainerField(validCfbk) { obj ->
        val raw = Base64.getDecoder().decode(obj.getString(field))
        val idx = when {
            byteIndexFromEnd != null -> raw.size - 1 - byteIndexFromEnd
            byteIndexFromStart != null -> byteIndexFromStart
            else -> 0
        }
        raw[idx] = (raw[idx].toInt() xor 0x01).toByte()
        obj.put(field, Base64.getEncoder().encodeToString(raw))
    }

    private fun craftCustomEncryptedCfbk(
        payloadJson: String,
        backupPassword: String,
        recordCounts: Map<String, Int>,
    ): ByteArray {
        val payloadBytes = payloadJson.toByteArray(StandardCharsets.UTF_8)
        val payloadSha = EncryptedBackupEngine.sha256Hex(payloadBytes)
        val countsJson = JSONObject()
        recordCounts.forEach { (k, v) -> countsJson.put(k, v) }
        val metadataHeaderJson = JSONObject()
            .put("magic", EncryptedBackupEngine.MAGIC)
            .put("formatVersion", EncryptedBackupEngine.FORMAT_VERSION)
            .put("createdAtEpochMs", nowEpochMs)
            .put("payloadSha256Hex", payloadSha)
            .put("includesSmsHistory", false)
            .put("recordCounts", countsJson)
            .toString()
        val headerAad = metadataHeaderJson.toByteArray(StandardCharsets.UTF_8)

        val derivation = BackupKeyDerivation(fastTestKdf)
        val dek = derivation.generateBackupDek()
        val slots = (
            derivation.wrapBackupDek(
                backupDek = dek,
                backupPassword = backupPassword.toCharArray(),
                headerAad = headerAad,
                kdfParameters = fastKdfParams,
            ) as AppResult.Success
            ).value
        val payloadEnv = AesGcmCipher.encrypt(dek, payloadBytes, headerAad)

        val enc = Base64.getEncoder()
        val container = JSONObject()
            .put("metadataHeaderJson", metadataHeaderJson)
            .put(
                "kdfParams",
                JSONObject()
                    .put("memoryKiB", fastKdfParams.memoryKiB)
                    .put("iterations", fastKdfParams.iterations)
                    .put("parallelism", fastKdfParams.parallelism)
                    .put("outputLengthBytes", fastKdfParams.outputLengthBytes),
            )
            .put("passwordSaltB64", enc.encodeToString(slots.passwordSalt))
            .put("passwordWrappedDekIvB64", enc.encodeToString(slots.passwordWrappedDek.iv))
            .put("passwordWrappedDekCtB64", enc.encodeToString(slots.passwordWrappedDek.ciphertextWithTag))
            .put("payloadIvB64", enc.encodeToString(payloadEnv.iv))
            .put("payloadCtB64", enc.encodeToString(payloadEnv.ciphertextWithTag))
            .toString()
            .toByteArray(StandardCharsets.UTF_8)

        return ByteBuffer.allocate(12 + container.size)
            .put("CFBK".toByteArray(StandardCharsets.US_ASCII))
            .putInt(EncryptedBackupEngine.FORMAT_VERSION)
            .putInt(container.size)
            .put(container)
            .array()
    }

    private fun emptyMapCounts(): Map<String, Int> = mapOf(
        "accounts" to 0,
        "categories" to 0,
        "merchants" to 0,
        "merchantAliases" to 0,
        "merchantRules" to 0,
        "subscriptions" to 0,
        "recurringPatterns" to 0,
        "transactions" to 0,
        "pendingClarifications" to 0,
        "budgets" to 0,
        "goals" to 0,
        "balanceSnapshots" to 0,
        "smsMessages" to 0,
        "smsProcessingHistory" to 0,
    )

    private fun locateRepoRoot(): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").exists() && File(dir, "app/build.gradle.kts").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        error("Could not locate repository root from ${File(".").canonicalPath}")
    }

    private suspend fun waitUntil(predicate: () -> Boolean) {
        withTimeout(5_000L) {
            while (!predicate()) {
                delay(20L)
            }
        }
    }

    private class TestInMemoryKeystoreProvider : KeystoreProvider {
        private var pinGateKey: ByteArray? = AesGcmCipher.randomBytes(32)
        private var lockoutHmacKey: ByteArray = AesGcmCipher.randomBytes(32)
        private var bioKey: ByteArray? = null
        private var devKey: ByteArray? = null

        override val isHardwareBacked: Boolean = false
        override fun hasPinGateKey(): Boolean = pinGateKey != null

        fun wipeAllKeys() {
            pinGateKey = null
            bioKey = null
            devKey = null
            lockoutHmacKey = AesGcmCipher.randomBytes(32)
        }

        override fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope> {
            val key = pinGateKey ?: return AppResult.Failure(AppError.Security("PIN_GATE_MISSING"))
            return AppResult.Success(AesGcmCipher.encrypt(key, plaintext, aad))
        }

        override fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray> {
            val key = pinGateKey ?: return AppResult.Failure(AppError.Security("PIN_GATE_MISSING"))
            return runCatching {
                AppResult.Success(AesGcmCipher.decrypt(key, envelope, aad))
            }.getOrElse { AppResult.Failure(AppError.Security("PIN_GATE_UNWRAP_FAILED", it)) }
        }

        override fun regeneratePinGateKey(): AppResult<Unit> {
            pinGateKey = AesGcmCipher.randomBytes(32)
            return AppResult.Success(Unit)
        }

        override fun computeStateMac(data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(lockoutHmacKey, "HmacSHA256"))
            return mac.doFinal(data)
        }

        override fun verifyStateMac(data: ByteArray, expectedMac: ByteArray): Boolean =
            MessageDigest.isEqual(computeStateMac(data), expectedMac)

        override fun createBiometricEncryptCipher(): AppResult<Cipher> {
            val key = AesGcmCipher.randomBytes(32).also { bioKey = it }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return AppResult.Success(cipher)
        }

        override fun createBiometricDecryptCipher(iv: ByteArray): AppResult<Cipher> {
            val key = bioKey ?: return AppResult.Failure(AppError.Security("KEY_MISSING"))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return AppResult.Success(cipher)
        }

        override fun deleteBiometricKey() {
            bioKey = null
        }

        override fun createDeviceCredentialEncryptCipher(): AppResult<Cipher> {
            val key = AesGcmCipher.randomBytes(32).also { devKey = it }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
            return AppResult.Success(cipher)
        }

        override fun createDeviceCredentialDecryptCipher(iv: ByteArray): AppResult<Cipher> {
            val key = devKey ?: return AppResult.Failure(AppError.Security("KEY_MISSING"))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            return AppResult.Success(cipher)
        }

        override fun deleteDeviceCredentialKey() {
            devKey = null
        }
    }
}
