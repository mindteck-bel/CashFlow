package com.cashflow.feature.sms.ingestion

import com.cashflow.core.error.AppResult
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.security.VaultSessionManager
import com.cashflow.core.security.VaultSessionState
import com.cashflow.core.security.vault.VaultManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Arrays
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class DropBoxDrainSummary(
    val unsealedCount: Int,
    val transactionsCreated: Int,
    val pendingClarificationIds: List<String>,
    val failures: Int,
)

/**
 * Drains EC P-256 sealed SMS payloads from `IntakeDropBoxQueue` whenever the encrypted vault is
 * unlocked, feeding each unsealed payload through [SmsPipelineProcessor] and zero-wiping `.enc` files.
 */
@Singleton
class IntakeDropBoxDrainCoordinator @Inject constructor(
    private val vaultManager: VaultManager,
    private val vaultSessionManager: VaultSessionManager,
    private val pipelineProcessor: SmsPipelineProcessor,
    private val safeLogger: SafeLogger,
) {
    private val drainMutex = Mutex()

    suspend fun drainIfUnlocked(
        triggerSource: SmsProcessingTriggerSource = SmsProcessingTriggerSource.INTAKE_DRAIN,
    ): DropBoxDrainSummary = drainMutex.withLock {
        if (vaultSessionManager.sessionState.value !is VaultSessionState.Unlocked) {
            return@withLock DropBoxDrainSummary(0, 0, emptyList(), 0)
        }
        val drained = when (
            val res = vaultManager.drainSealedIntakeDropBox(expectedContextTag = SealedSmsPayload.CONTEXT_TAG)
        ) {
            is AppResult.Success -> res.value
            is AppResult.Failure -> {
                safeLogger.warn("IntakeDropBoxDrain", "Unable to drain sealed intake drop-box")
                return@withLock DropBoxDrainSummary(0, 0, emptyList(), 1)
            }
        }
        if (drained.isEmpty()) {
            return@withLock DropBoxDrainSummary(0, 0, emptyList(), 0)
        }

        val runId = UUID.randomUUID().toString()
        var unsealedCount = 0
        var txnsCreated = 0
        var failures = 0
        val clarificationIds = mutableListOf<String>()

        for (item in drained) {
            when (item) {
                is AppResult.Failure -> failures++
                is AppResult.Success -> {
                    val payload = try {
                        runCatching { SealedSmsPayload.decode(item.value) }.getOrNull()
                    } finally {
                        Arrays.fill(item.value, 0.toByte())
                    }
                    if (payload == null) {
                        failures++
                        continue
                    }
                    unsealedCount++
                    val result = runCatching {
                        pipelineProcessor.processSms(
                            input = payload.toRawSmsInput(),
                            triggerSource = triggerSource,
                            processingRunId = runId,
                        )
                    }.getOrNull()
                    if (result == null) {
                        failures++
                    } else {
                        txnsCreated += result.createdTransactionIds.size
                        clarificationIds += result.pendingClarificationIds
                    }
                }
            }
        }

        safeLogger.info(
            "IntakeDropBoxDrain",
            "Drained intake drop-box: unsealed=$unsealedCount txns=$txnsCreated clarifications=${clarificationIds.size} failures=$failures",
        )
        DropBoxDrainSummary(
            unsealedCount = unsealedCount,
            transactionsCreated = txnsCreated,
            pendingClarificationIds = clarificationIds,
            failures = failures,
        )
    }
}
