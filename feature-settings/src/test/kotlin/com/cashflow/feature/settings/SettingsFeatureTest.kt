package com.cashflow.feature.settings

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.backup.RoomBackupSnapshotStore
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.DatabaseRekeyHook
import com.cashflow.core.security.KdfParameters
import com.cashflow.core.security.PasswordKdf
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.VaultSessionManagerImpl
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.biometric.BiometricAuthHelper
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.AesGcmEnvelope
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.KeystoreProvider
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.EnvironmentProbe
import com.cashflow.core.security.hardening.IntegrityIndicator
import com.cashflow.core.security.preferences.SharedPrefsAppPreferencesStore
import com.cashflow.core.security.vault.VaultAuthResult
import com.cashflow.core.security.vault.VaultHeaderStore
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.settings.SmartAssistantMode
import com.cashflow.core.settings.ThemeMode
import com.cashflow.core.time.DispatcherProvider
import com.cashflow.core.time.MonotonicClock
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsFeatureTest {

    private lateinit var context: Context
    private lateinit var db: CashFlowDatabase
    private lateinit var tempDir: File
    private lateinit var sessionManager: VaultSessionManagerImpl
    private lateinit var auditStore: SecurityEventAuditStore
    private lateinit var eventLogger: SecurityEventLoggerImpl
    private lateinit var vaultManager: VaultManager
    private lateinit var prefsStore: SharedPrefsAppPreferencesStore
    private lateinit var snapshotStore: RoomBackupSnapshotStore
    private lateinit var smsAuditRepo: RoomSmsAuditRepository

    private var nowEpochMs = 1_770_000_000_000L
    private var nowElapsedMs = 10_000L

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

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cashflow_app_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("cashflow_clarification_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        tempDir = File(context.cacheDir, "settings_test_${System.nanoTime()}").apply { mkdirs() }
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        sessionManager = VaultSessionManagerImpl(monotonicClock, NoOpSafeLogger)
        auditStore = SecurityEventAuditStore { db }
        eventLogger = SecurityEventLoggerImpl(wallClock, NoOpSafeLogger)
        eventLogger.attachPersistentSink(auditStore)

        vaultManager = VaultManager(
            headerStore = VaultHeaderStore(File(tempDir, "vault")),
            intakeQueue = IntakeDropBoxQueue(File(tempDir, "intake")),
            passwordKdf = FastTestKdf(),
            keystoreProvider = InMemoryKeystoreProvider(),
            vaultSessionManager = sessionManager,
            vaultKeyProvider = sessionManager,
            securityEventLogger = eventLogger,
            wallClock = wallClock,
            monotonicClock = monotonicClock,
            safeLogger = NoOpSafeLogger,
        )
        prefsStore = SharedPrefsAppPreferencesStore(context)
        snapshotStore = RoomBackupSnapshotStore({ db }, wallClock)
        smsAuditRepo = RoomSmsAuditRepository { db }
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun settingsAndNotificationPreferencesPersistAcrossReloadsAndLockVault(): Unit = runBlocking {
        val creation = vaultManager.createVault("73920481".toCharArray())
        assertThat(creation).isInstanceOf(AppResult.Success::class.java)
        assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Unlocked::class.java)

        val settingsVm = SettingsViewModel(prefsStore, sessionManager)
        val notifVm = NotificationPreferencesViewModel(prefsStore)
        try {
            settingsVm.setThemeMode(ThemeMode.DARK)
            settingsVm.setDynamicColorEnabled(true)

            notifVm.selectSmartAssistantMode(SmartAssistantMode.SILENT_REVIEW)
            notifVm.setBudgetWarningAlerts(false)
            notifVm.setMonthlySummaryAlerts(false)

            // Re-instantiate store from disk to verify persistence
            val reloaded = SharedPrefsAppPreferencesStore(context)
            assertThat(reloaded.appearance.value.themeMode).isEqualTo(ThemeMode.DARK)
            assertThat(reloaded.appearance.value.dynamicColorEnabled).isTrue()
            assertThat(reloaded.notifications.value.smartAssistantMode).isEqualTo(SmartAssistantMode.SILENT_REVIEW)
            assertThat(reloaded.notifications.value.budgetWarningAlerts).isFalse()
            assertThat(reloaded.notifications.value.monthlySummaryAlerts).isFalse()
            assertThat(reloaded.notifications.value.emiReminderAlerts).isTrue()

            // Verify clarification prefs mirror stayed synchronized
            val clarMode = context.getSharedPreferences("cashflow_clarification_prefs", Context.MODE_PRIVATE)
                .getString("interaction_mode", null)
            assertThat(clarMode).isEqualTo(SmartAssistantMode.SILENT_REVIEW.name)

            // Verify Lock Vault Now action zeroes session state
            settingsVm.lockVaultNow()
            assertThat(sessionManager.sessionState.value).isInstanceOf(VaultSessionState.Locked::class.java)
        } finally {
            settingsVm.viewModelScope.cancel()
            notifVm.viewModelScope.cancel()
        }
    }

    @Test
    fun securitySettingsEnforcesReauthUpdatesPinRotatesDekRegeneratesRecoveryAndVerifiesAuditChain(): Unit =
        runBlocking {
            val created = (vaultManager.createVault("84261953".toCharArray()) as AppResult.Success).value
            var rekeyCallCount = 0
            val rekeyHook = DatabaseRekeyHook {
                rekeyCallCount++
                AppResult.Success(Unit)
            }
            val probe = object : EnvironmentProbe {
                override fun fileExists(path: String): Boolean = path == "/system/bin/su"
                override fun isPathWritable(path: String): Boolean = false
                override fun buildTags(): String = "release-keys"
                override fun isDebuggerConnected(): Boolean = false
            }
            val vm = SecuritySettingsViewModel(
                vaultManager = vaultManager,
                vaultSessionManager = sessionManager,
                databaseRekeyHook = rekeyHook,
                integrityChecker = EnvironmentIntegrityChecker(probe, ignoreDebuggerInDebugBuild = true),
                securityAuditReader = auditStore,
                biometricAuthHelper = BiometricAuthHelper(context),
                dispatchers = testDispatchers,
            )
            try {
                waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.vaultStatus.isInitialized }

                // Environment integrity report surfaces advisory indicator
                assertThat(vm.uiState.value.integrityReport.isCompromised).isTrue()
                assertThat(vm.uiState.value.integrityReport.indicators)
                    .contains(IntegrityIndicator.SU_BINARY_PRESENT)

                // Advance past the 5-minute re-auth window so re-auth gate blocks sensitive changes
                nowElapsedMs += 310_000L
                vm.changePin("84261953", "91537428", "91537428")
                assertThat(vm.uiState.value.errorMessage).contains("Verify your identity")

                // Mark fresh re-auth
                sessionManager.markReauthenticated()
                vm.refresh()
                waitUntil { vm.uiState.value.isReauthFresh }

                // Update inactivity timeout
                vm.updateInactivityTimeout(300L)
                waitUntil { vm.uiState.value.vaultStatus.inactivityTimeoutSeconds == 300L }

                // Change PIN
                vm.changePin("84261953", "91537428", "91537428")
                waitUntil { vm.uiState.value.statusMessage?.contains("PIN updated") == true }

                // Rotate DB_DEK (v1 -> v2)
                vm.rotateDatabaseKey("91537428", created.formattedRecoveryKey)
                waitUntil { vm.uiState.value.vaultStatus.keyVersion == 2 }
                assertThat(rekeyCallCount).isEqualTo(1)

                // Regenerate Recovery Key
                vm.regenerateRecoveryKey()
                waitUntil { vm.uiState.value.newlyGeneratedRecoveryKey != null }
                val regeneratedKey = vm.uiState.value.newlyGeneratedRecoveryKey!!
                assertThat(regeneratedKey).isNotEqualTo(created.formattedRecoveryKey)

                // Old recovery key must no longer reset PIN; new recovery key succeeds
                val oldReset = vaultManager.resetPinWithRecoveryKey(created.formattedRecoveryKey, "52917364".toCharArray())
                assertThat(oldReset).isInstanceOf(AppResult.Failure::class.java)
                val newReset = vaultManager.resetPinWithRecoveryKey(regeneratedKey, "52917364".toCharArray())
                assertThat(newReset).isInstanceOf(AppResult.Success::class.java)

                // Unlock with newly reset PIN succeeds
                sessionManager.lock("TEST")
                assertThat(vaultManager.unlockWithPin("52917364".toCharArray())).isEqualTo(VaultAuthResult.Unlocked)

                // Audit log chain is verified intact with recorded events
                vm.refresh()
                waitUntil { vm.uiState.value.recentAuditEvents.size >= 4 }
                assertThat(vm.uiState.value.auditVerification)
                    .isInstanceOf(SecurityAuditHashChain.VerificationResult.Valid::class.java)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun privacyAndDataScreenCountsRecordsPurgesSnippetsAndWipesAtomicallyAfterReauth(): Unit =
        runBlocking {
            val created = vaultManager.createVault("73920481".toCharArray())
            assertThat(created).isInstanceOf(AppResult.Success::class.java)

            val accountRepo = RoomAccountRepository { db }
            val txnRepo = RoomTransactionRepository { db }
            accountRepo.upsert(
                Account(
                    id = "acc_1",
                    name = "HDFC Savings",
                    accountType = AccountType.SAVINGS,
                    institutionName = "HDFC",
                    maskedNumber = "4321",
                    currency = CurrencyCode.INR,
                    openingBalanceMinor = 500_000L,
                    calculatedBalanceMinor = 450_000L,
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            txnRepo.upsert(
                FinancialTransaction(
                    id = "txn_1",
                    accountId = "acc_1",
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    amountMinor = 50_000L,
                    currency = CurrencyCode.INR,
                    occurredAtEpochMs = nowEpochMs,
                    localDate = "2026-12-01",
                    sourceType = TransactionSourceType.SMS_AUTO,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 95,
                    verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                    dedupFingerprint = "fp_1",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
            smsAuditRepo.insertMessage(
                SmsMessageRecord(
                    id = "sms_1",
                    senderAddress = "HDFCBK",
                    bodySha256 = "abc123",
                    receivedAtEpochMs = nowEpochMs,
                    receivedMinuteBucket = nowEpochMs / 60_000L,
                    redactedSnippet = "Rs 500 debited from A/c XX4321",
                    classificationOutcome = SmsClassificationOutcome.TRANSACTION,
                    createdAtEpochMs = nowEpochMs,
                ),
            )

            val vm = PrivacyAndDataViewModel(
                backupSnapshotStore = snapshotStore,
                smsAuditRepository = smsAuditRepo,
                smsDataPurgeStore = com.cashflow.core.database.repository.RoomSmsDataPurgeStore { db },
                vaultSessionManager = sessionManager,
                securityEventLogger = eventLogger,
                dispatchers = testDispatchers,
                appPreferencesStore = prefsStore,
                wallClock = wallClock,
            )
            try {
                waitUntil { (vm.uiState.value.recordCounts["transactions"] ?: 0) == 1 }
                assertThat(vm.uiState.value.recordCounts["accounts"]).isEqualTo(1)
                assertThat(vm.uiState.value.recordCounts["smsMessages"]).isEqualTo(1)

                // Purge redacted SMS snippets while keeping audit row
                vm.purgeRedactedSmsSnippets()
                waitUntil { vm.uiState.value.statusMessage?.contains("Cleared redacted SMS snippets") == true }
                assertThat(smsAuditRepo.getById("sms_1")?.redactedSnippet).isNull()

                // Advance past the 5-minute re-auth window so wipe is rejected without fresh re-auth
                nowElapsedMs += 310_000L
                vm.wipeAllLocalData(PrivacyAndDataViewModel.WIPE_CONFIRMATION_PHRASE)
                assertThat(vm.uiState.value.errorMessage).contains("Verify your identity")

                // Fresh re-auth + wrong confirmation phrase rejected
                sessionManager.markReauthenticated()
                vm.wipeAllLocalData("WRONG")
                assertThat(vm.uiState.value.errorMessage).contains("DELETE ALL")

                // Fresh re-auth + exact confirmation phrase wipes all local financial records
                vm.wipeAllLocalData(PrivacyAndDataViewModel.WIPE_CONFIRMATION_PHRASE)
                waitUntil {
                    vm.uiState.value.statusMessage?.contains("securely wiped") == true &&
                        (vm.uiState.value.recordCounts["transactions"] ?: -1) == 0
                }
                assertThat(vm.uiState.value.recordCounts["accounts"]).isEqualTo(0)
                assertThat(vm.uiState.value.recordCounts["smsMessages"]).isEqualTo(0)
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun `SecuritySettingsViewModel blocks biometric and device credential changes when reauth is stale`() =
        runBlocking {
            vaultManager.createVault("84261953".toCharArray()) as AppResult.Success
            val probe = object : EnvironmentProbe {
                override fun fileExists(path: String): Boolean = false
                override fun isPathWritable(path: String): Boolean = false
                override fun buildTags(): String = "release-keys"
                override fun isDebuggerConnected(): Boolean = false
            }
            val vm = SecuritySettingsViewModel(
                vaultManager = vaultManager,
                vaultSessionManager = sessionManager,
                databaseRekeyHook = DatabaseRekeyHook { AppResult.Success(Unit) },
                integrityChecker = EnvironmentIntegrityChecker(probe, ignoreDebuggerInDebugBuild = true),
                securityAuditReader = auditStore,
                biometricAuthHelper = BiometricAuthHelper(context),
                dispatchers = testDispatchers,
            )
            try {
                waitUntil { !vm.uiState.value.isLoading && vm.uiState.value.vaultStatus.isInitialized }

                // Expire 5-minute re-auth window
                nowElapsedMs += 310_000L

                vm.setBiometricEnabled(enabled = false, activity = null)
                assertThat(vm.uiState.value.errorMessage).contains("Verify your identity")

                // Enrollment of phone screen-lock unlock is removed; enabling is rejected outright.
                vm.setDeviceCredentialEnabled(enabled = true, activity = null)
                assertThat(vm.uiState.value.errorMessage).contains("no longer available")

                // Disabling still requires a fresh re-auth window.
                vm.setDeviceCredentialEnabled(enabled = false, activity = null)
                assertThat(vm.uiState.value.errorMessage).contains("Verify your identity")
            } finally {
                vm.viewModelScope.cancel()
            }
        }

    @Test
    fun `formatAppVersionLabel formats pre-release and stable build versions cleanly`() {
        assertThat(formatAppVersionLabel("1.0.0-rc4", 1000004)).isEqualTo("v1.0.0-rc4 (1000004)")
        assertThat(formatAppVersionLabel("v1.0.0", 1000099)).isEqualTo("v1.0.0 (1000099)")
    }

    private suspend fun waitUntil(predicate: () -> Boolean) {
        withTimeout(5_000L) {
            while (!predicate()) {
                delay(20L)
            }
        }
    }

    private class FastTestKdf : PasswordKdf {
        override val algorithmName: String = "TEST_SHA256"

        override fun deriveKey(
            password: CharArray,
            salt: ByteArray,
            parameters: KdfParameters,
        ): AppResult<ByteArray> {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(salt)
            md.update(password.concatToString().toByteArray(Charsets.UTF_8))
            return AppResult.Success(md.digest())
        }
    }

    private class InMemoryKeystoreProvider : KeystoreProvider {
        private var pinGateKey = AesGcmCipher.randomBytes(32)
        private val lockoutHmacKey = AesGcmCipher.randomBytes(32)
        private var bioKey: ByteArray? = null
        private var devKey: ByteArray? = null

        override val isHardwareBacked: Boolean = false
        override fun hasPinGateKey(): Boolean = true

        override fun wrapWithPinGate(plaintext: ByteArray, aad: ByteArray): AppResult<AesGcmEnvelope> =
            AppResult.Success(AesGcmCipher.encrypt(pinGateKey, plaintext, aad))

        override fun unwrapWithPinGate(envelope: AesGcmEnvelope, aad: ByteArray): AppResult<ByteArray> =
            AppResult.Success(AesGcmCipher.decrypt(pinGateKey, envelope, aad))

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
