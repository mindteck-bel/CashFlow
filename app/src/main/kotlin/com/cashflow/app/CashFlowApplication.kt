package com.cashflow.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.cashflow.app.background.BackgroundWorkScheduler
import com.cashflow.app.notifications.CashFlowNotificationChannels
import com.cashflow.core.database.di.VaultDatabaseManager
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.feature.sms.ingestion.IntakeDropBoxDrainCoordinator
import com.cashflow.core.security.SecurityEventLogger
import com.cashflow.core.security.SecurityEventLoggerImpl
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventSink
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.hardening.ClipboardSecurityGuard
import com.cashflow.core.security.hardening.EnvironmentIntegrityChecker
import com.cashflow.core.security.hardening.SignatureCheckResult
import com.cashflow.core.security.hardening.SignatureIntegrityChecker
import com.cashflow.core.security.vault.VaultManager
import com.cashflow.core.time.DispatcherProvider
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CashFlowApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var vaultManager: VaultManager

    @Inject
    lateinit var vaultSessionManager: VaultSessionManager

    @Inject
    lateinit var vaultDatabaseManager: VaultDatabaseManager

    @Inject
    lateinit var databaseSeeder: DatabaseSeeder

    @Inject
    lateinit var intakeDropBoxDrainCoordinator: IntakeDropBoxDrainCoordinator

    @Inject
    lateinit var securityEventLogger: SecurityEventLogger

    @Inject
    lateinit var securityEventSink: SecurityEventSink

    @Inject
    lateinit var environmentIntegrityChecker: EnvironmentIntegrityChecker

    @Inject
    lateinit var signatureIntegrityChecker: SignatureIntegrityChecker

    @Inject
    lateinit var clipboardSecurityGuard: ClipboardSecurityGuard

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private val appScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.io) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        (securityEventLogger as? SecurityEventLoggerImpl)?.attachPersistentSink(securityEventSink)
        vaultManager.syncSessionInitializationState()

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    vaultSessionManager.onAppForegrounded()
                    if (vaultSessionManager.sessionState.value is VaultSessionState.Unlocked) {
                        appScope.launch {
                            runCatching { intakeDropBoxDrainCoordinator.drainIfUnlocked() }
                        }
                    }
                }

                override fun onStop(owner: LifecycleOwner) {
                    vaultSessionManager.onAppBackgrounded()
                }
            },
        )

        observeVaultSessionForDatabaseAndAudit()
        runStartupIntegrityChecks()
        CashFlowNotificationChannels.ensureAllRegistered(this)
        BackgroundWorkScheduler.ensureAllPeriodicWorkScheduled(this)
    }

    private fun observeVaultSessionForDatabaseAndAudit() {
        appScope.launch {
            vaultSessionManager.sessionState
                .map { state ->
                    when (state) {
                        is VaultSessionState.Unlocked -> "UNLOCKED"
                        is VaultSessionState.ReauthRequired -> "REAUTH"
                        is VaultSessionState.Locked -> "LOCKED"
                        is VaultSessionState.Uninitialized -> "UNINITIALIZED"
                    }
                }
                .distinctUntilChanged()
                .collectLatest { phase ->
                    when (phase) {
                        "LOCKED", "UNINITIALIZED" -> {
                            vaultDatabaseManager.closeIfOpen()
                            runCatching { clipboardSecurityGuard.clearSensitiveClipboardNow() }
                        }
                        "UNLOCKED" -> {
                            // Ensure default categories/merchants exist, drain pre-unlock audit events,
                            // and reconcile any EC P-256 sealed SMS/notifications captured while locked.
                            // Distinct lifecycle phases ensure user touches (recordUserActivity) never cancel drain.
                            runCatching { databaseSeeder.seedIfNeeded(vaultDatabaseManager) }
                            securityEventLogger.flushToPersistentSink()
                            runCatching { intakeDropBoxDrainCoordinator.drainIfUnlocked() }
                        }
                        else -> Unit
                    }
                }
        }
    }

    private fun runStartupIntegrityChecks() {
        appScope.launch {
            val envReport = environmentIntegrityChecker.evaluate()
            if (envReport.isCompromised) {
                val codes = envReport.indicators.joinToString(",") { it.code }
                securityEventLogger.log(
                    eventType = SecurityEventType.ROOT_WARNING,
                    severity = SecurityEventSeverity.CRITICAL,
                    actorContext = "SYSTEM",
                    detailCode = codes,
                )
            }
            val expectedFingerprints = BuildConfig.EXPECTED_SIGNING_CERT_SHA256
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val sigResult = signatureIntegrityChecker.verifySigningCertificate(expectedFingerprints)
            if (sigResult is SignatureCheckResult.Mismatch) {
                securityEventLogger.log(
                    eventType = SecurityEventType.SIGNATURE_WARNING,
                    severity = SecurityEventSeverity.CRITICAL,
                    actorContext = "SYSTEM",
                    detailCode = "SIGNING_CERT_MISMATCH",
                )
            }
        }
    }
}
