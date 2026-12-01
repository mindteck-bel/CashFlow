package com.cashflow.core.security.backup

import com.cashflow.core.security.crypto.AesGcmCipher
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Best-effort secure wipe helper for temporary files created during export/restore flows:
 * overwrites file bytes with CSPRNG noise, then zeros, syncs descriptor, and deletes.
 */
@Singleton
class SecureFileWiper @Inject constructor() {

    fun secureDelete(file: File): Boolean {
        if (!file.exists()) return true
        if (file.isDirectory) {
            file.listFiles()?.forEach { child -> secureDelete(child) }
            return file.delete()
        }
        runCatching {
            val length = file.length()
            if (length > 0L) {
                RandomAccessFile(file, "rws").use { raf ->
                    overwritePass(raf, length, useRandom = true)
                    overwritePass(raf, length, useRandom = false)
                    raf.fd.sync()
                }
            }
        }
        return file.delete()
    }

    private fun overwritePass(raf: RandomAccessFile, length: Long, useRandom: Boolean) {
        raf.seek(0L)
        var remaining = length
        val chunkSize = 8192
        val zeros = ByteArray(chunkSize)
        while (remaining > 0L) {
            val toWrite = minOf(remaining, chunkSize.toLong()).toInt()
            val buf = if (useRandom) AesGcmCipher.randomBytes(toWrite) else zeros
            raf.write(buf, 0, toWrite)
            remaining -= toWrite
        }
    }
}
