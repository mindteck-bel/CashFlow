package com.cashflow.core.security

import java.io.Closeable
import java.util.Arrays

/**
 * Auto-zeroing container for sensitive key bytes in memory.
 */
class ClearableSecret(rawBytes: ByteArray) : Closeable {
    private var bytes: ByteArray? = rawBytes.copyOf()

    @Synchronized
    fun copyBytesOrNull(): ByteArray? = bytes?.copyOf()

    @Synchronized
    fun isCleared(): Boolean = bytes == null

    @Synchronized
    fun wipe() {
        bytes?.let { Arrays.fill(it, 0.toByte()) }
        bytes = null
    }

    override fun close() = wipe()
}
