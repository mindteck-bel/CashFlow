package com.cashflow.core.security

import com.cashflow.core.error.AppResult
import com.cashflow.core.security.crypto.AesGcmCipher
import com.cashflow.core.security.crypto.BackupKeyDerivation
import com.cashflow.core.security.crypto.HkdfSha256
import com.cashflow.core.security.crypto.IntakeDropBox
import com.cashflow.core.security.crypto.IntakeDropBoxQueue
import com.cashflow.core.security.crypto.RecoveryKeyCodec
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.StandardCharsets
import javax.crypto.AEADBadTagException

class CryptoPrimitivesSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `AES-256-GCM uses unique IVs and rejects 1-bit ciphertext tamper or AAD mismatch`() {
        val key = AesGcmCipher.randomBytes(32)
        val plaintext = "sensitive-dek-material".toByteArray(StandardCharsets.UTF_8)
        val aad = "cashflow-aad-v1".toByteArray(StandardCharsets.UTF_8)

        val env1 = AesGcmCipher.encrypt(key, plaintext, aad)
        val env2 = AesGcmCipher.encrypt(key, plaintext, aad)

        assertThat(env1.iv).isNotEqualTo(env2.iv)
        assertThat(AesGcmCipher.decrypt(key, env1, aad)).isEqualTo(plaintext)

        // Flip 1 bit in ciphertext
        val tamperedCt = env1.ciphertextWithTag.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(key, env1.copy(ciphertextWithTag = tamperedCt), aad)
        }

        // Wrong AAD must fail GCM authentication
        assertThrows(AEADBadTagException::class.java) {
            AesGcmCipher.decrypt(key, env1, "cashflow-aad-v2".toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun `HKDF-SHA256 matches RFC 5869 Test Case 1 and isolates domains`() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c)
        val info = byteArrayOf(
            0xf0.toByte(), 0xf1.toByte(), 0xf2.toByte(), 0xf3.toByte(), 0xf4.toByte(),
            0xf5.toByte(), 0xf6.toByte(), 0xf7.toByte(), 0xf8.toByte(), 0xf9.toByte(),
        )
        val okm = HkdfSha256.deriveKey(ikm, salt, info, 42)
        val hex = okm.joinToString("") { "%02x".format(it) }
        assertThat(hex).isEqualTo(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
        )

        val d1 = HkdfSha256.deriveKey(ikm, salt, "domain-1".toByteArray(), 32)
        val d2 = HkdfSha256.deriveKey(ikm, salt, "domain-2".toByteArray(), 32)
        assertThat(d1).isNotEqualTo(d2)
    }

    @Test
    fun `RecoveryKeyCodec preserves 256-bit entropy, normalizes Crockford chars, and rejects typos`() {
        val generated = RecoveryKeyCodec.generate()
        assertThat(generated.rawKeyBytes).hasLength(32)
        assertThat(generated.groups).hasSize(8)
        assertThat(generated.groups.all { it.length == 7 }).isTrue()

        // Round-trip with lowercase, spaces, and ambiguous O/I/L equivalents
        val normalizedInput = generated.formattedCode
            .lowercase()
            .replace('-', ' ')
            .replace('0', 'o')
            .replace('1', 'l')
        val decoded = RecoveryKeyCodec.decode(normalizedInput)
        assertThat(decoded).isInstanceOf(AppResult.Success::class.java)
        assertThat((decoded as AppResult.Success).value).isEqualTo(generated.rawKeyBytes)

        // Single-character mutation must fail 20-bit SHA-256 checksum
        val chars = generated.formattedCode.toCharArray()
        chars[0] = if (chars[0] == 'A') 'B' else 'A'
        assertThat(RecoveryKeyCodec.decode(String(chars))).isInstanceOf(AppResult.Failure::class.java)
    }

    @Test
    fun `BackupKeyDerivation produces distinct BACKUP_DEK from DB_DEK and verifies password and recovery slots`() {
        val kdf = Argon2idPasswordKdf()
        val fastParams = KdfParameters(memoryKiB = 8 * 1024, iterations = 2, parallelism = 1, outputLengthBytes = 64)
        val derivation = BackupKeyDerivation(kdf)

        val dbDek = AesGcmCipher.randomBytes(32)
        val backupDek1 = derivation.generateBackupDek(activeDbDekToExclude = dbDek)
        val backupDek2 = derivation.generateBackupDek(activeDbDekToExclude = dbDek)
        assertThat(backupDek1).isNotEqualTo(dbDek)
        assertThat(backupDek1).isNotEqualTo(backupDek2)

        val recoveryKey = RecoveryKeyCodec.generate()
        val headerAad = "cfbk-header-v1-sha256".toByteArray(StandardCharsets.UTF_8)

        val wrapped = derivation.wrapBackupDek(
            backupDek = backupDek1,
            backupPassword = "BackupPassphrase#2026".toCharArray(),
            headerAad = headerAad,
            kdfParameters = fastParams,
            optionalRecoveryKeyBytes = recoveryKey.rawKeyBytes,
        ) as AppResult.Success

        val unwrappedByPw = derivation.unwrapWithPassword(
            slots = wrapped.value,
            backupPassword = "BackupPassphrase#2026".toCharArray(),
            headerAad = headerAad,
        ) as AppResult.Success
        assertThat(unwrappedByPw.value).isEqualTo(backupDek1)

        val unwrappedByRec = derivation.unwrapWithRecoveryKey(
            slots = wrapped.value,
            recoveryKeyBytes = recoveryKey.rawKeyBytes,
            headerAad = headerAad,
        ) as AppResult.Success
        assertThat(unwrappedByRec.value).isEqualTo(backupDek1)

        // Tampered header AAD must fail
        val tamperedHeader = derivation.unwrapWithPassword(
            slots = wrapped.value,
            backupPassword = "BackupPassphrase#2026".toCharArray(),
            headerAad = "cfbk-header-tampered".toByteArray(StandardCharsets.UTF_8),
        )
        assertThat(tamperedHeader).isInstanceOf(AppResult.Failure::class.java)
    }

    @Test
    fun `EC P-256 IntakeDropBox seals payloads asymmetrically, rejects tampering, and drains securely`() {
        val keyPair = IntakeDropBox.generateKeyPair()
        val otherKeyPair = IntakeDropBox.generateKeyPair()
        val smsPayload = """{"sender":"HDFCBK","amount":"1499.00"}""".toByteArray(StandardCharsets.UTF_8)

        val sealed = IntakeDropBox.seal(
            recipientPublicKeyX509 = keyPair.publicKeyX509,
            plaintextPayload = smsPayload,
            contextTag = "SMS_INTAKE_V1",
            createdAtEpochMs = 1_764_556_800_000L,
        ) as AppResult.Success

        val unsealed = IntakeDropBox.unseal(keyPair.privateKeyPkcs8, sealed.value, "SMS_INTAKE_V1")
        assertThat(unsealed).isInstanceOf(AppResult.Success::class.java)
        assertThat((unsealed as AppResult.Success).value).isEqualTo(smsPayload)

        // Wrong private key rejected
        assertThat(IntakeDropBox.unseal(otherKeyPair.privateKeyPkcs8, sealed.value, "SMS_INTAKE_V1"))
            .isInstanceOf(AppResult.Failure::class.java)

        // Context mismatch rejected
        assertThat(IntakeDropBox.unseal(keyPair.privateKeyPkcs8, sealed.value, "WRONG_CTX"))
            .isInstanceOf(AppResult.Failure::class.java)

        // File queue enqueue + drain + delete
        val queue = IntakeDropBoxQueue(tempFolder.newFolder("intake_queue"))
        assertThat(queue.enqueueSealed(sealed.value)).isInstanceOf(AppResult.Success::class.java)
        assertThat(queue.listPendingFiles()).hasSize(1)

        val drained = queue.drainAndUnsealAll(keyPair.privateKeyPkcs8, "SMS_INTAKE_V1")
        assertThat(drained).hasSize(1)
        assertThat((drained.single() as AppResult.Success).value).isEqualTo(smsPayload)
        assertThat(queue.listPendingFiles()).isEmpty()
    }
}
