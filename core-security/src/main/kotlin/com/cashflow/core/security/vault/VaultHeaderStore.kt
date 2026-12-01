package com.cashflow.core.security.vault

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

/**
 * Atomic file-backed persistence for `vault_header.bin` inside `noBackupFilesDir`.
 * Uses write-temp -> fsync -> atomic rename so sudden power loss or crash can never
 * leave a half-written vault header on disk.
 */
class VaultHeaderStore(
    private val vaultDir: File,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val headerFile: File get() = File(vaultDir, HEADER_FILENAME)
    val rekeyJournalFile: File get() = File(vaultDir, REKEY_JOURNAL_FILENAME)

    fun exists(): Boolean = headerFile.exists() && headerFile.length() > 0L

    fun read(): AppResult<VaultHeader> {
        if (!exists()) {
            return AppResult.Failure(AppError.NotFound("Vault header not found"))
        }
        return try {
            val content = headerFile.readText(StandardCharsets.UTF_8)
            AppResult.Success(json.decodeFromString<VaultHeader>(content))
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Storage("Failed to parse vault header", t))
        }
    }

    fun writeAtomic(header: VaultHeader): AppResult<Unit> {
        val tmpFile = File(vaultDir, "$HEADER_FILENAME.tmp")
        var bytes: ByteArray? = null
        return try {
            if (!vaultDir.exists()) {
                vaultDir.mkdirs()
            }
            bytes = json.encodeToString(header).toByteArray(StandardCharsets.UTF_8)
            FileOutputStream(tmpFile).use { fos ->
                fos.write(bytes)
                fos.fd.sync()
            }
            enforceOwnerOnlyPermissions(tmpFile)
            if (!tmpFile.renameTo(headerFile)) {
                // Fallback for filesystems where renameTo does not overwrite existing target
                headerFile.delete()
                if (!tmpFile.renameTo(headerFile)) {
                    tmpFile.delete()
                    return AppResult.Failure(AppError.Storage("Atomic rename failed for vault header"))
                }
            }
            enforceOwnerOnlyPermissions(headerFile)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            runCatching { if (tmpFile.exists()) tmpFile.delete() }
            AppResult.Failure(AppError.Storage("Failed to persist vault header", t))
        } finally {
            bytes?.let { java.util.Arrays.fill(it, 0.toByte()) }
        }
    }

    fun writeRekeyJournal(targetKeyVersion: Int): AppResult<Unit> = try {
        if (!vaultDir.exists()) vaultDir.mkdirs()
        FileOutputStream(rekeyJournalFile).use { fos ->
            fos.write("REKEY_IN_PROGRESS:$targetKeyVersion".toByteArray(StandardCharsets.UTF_8))
            fos.fd.sync()
        }
        enforceOwnerOnlyPermissions(rekeyJournalFile)
        AppResult.Success(Unit)
    } catch (t: Throwable) {
        AppResult.Failure(AppError.Storage("Failed to write rekey journal", t))
    }

    private fun enforceOwnerOnlyPermissions(file: File) {
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
        file.setExecutable(false, false)
    }

    fun clearRekeyJournal() {
        runCatching {
            if (rekeyJournalFile.exists()) rekeyJournalFile.delete()
        }
    }

    fun hasPendingRekeyJournal(): Boolean = rekeyJournalFile.exists()

    fun deleteAll() {
        runCatching { headerFile.delete() }
        runCatching { rekeyJournalFile.delete() }
    }

    companion object {
        private const val HEADER_FILENAME = "vault_header.bin"
        private const val REKEY_JOURNAL_FILENAME = "rekey_journal.bin"
    }
}
