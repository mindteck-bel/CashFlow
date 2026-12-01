package com.cashflow.feature.sms.ingestion

import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.sms.RawSmsInput
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets

/**
 * Minimal wire payload sealed into CashFlow's EC P-256 `IntakeDropBoxQueue`
 * whenever an SMS arrives (while locked OR before worker ingestion), ensuring
 * plaintext SMS bodies NEVER touch WorkManager's unencrypted SQLite database.
 */
@Serializable
data class SealedSmsPayload(
    val senderAddress: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val androidSmsId: Long? = null,
    val sourceChannelName: String = SmsSourceChannel.SMS_INBOX.name,
) {
    override fun toString(): String =
        "SealedSmsPayload(receivedAtEpochMs=$receivedAtEpochMs, body=[REDACTED])"

    fun toRawSmsInput(): RawSmsInput = RawSmsInput(
        senderAddress = senderAddress,
        body = body,
        receivedAtEpochMs = receivedAtEpochMs,
        androidSmsId = androidSmsId,
        sourceChannel = runCatching { SmsSourceChannel.valueOf(sourceChannelName) }
            .getOrDefault(SmsSourceChannel.SMS_INBOX),
    )

    companion object {
        const val CONTEXT_TAG: String = "SMS_INTAKE_V1"
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(payload: SealedSmsPayload): ByteArray =
            json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)

        fun decode(bytes: ByteArray): SealedSmsPayload =
            json.decodeFromString(String(bytes, StandardCharsets.UTF_8))
    }
}
