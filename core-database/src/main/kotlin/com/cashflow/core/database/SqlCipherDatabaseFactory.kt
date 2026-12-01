package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.logging.SafeLogger
import com.cashflow.core.security.VaultKeyProvider
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.nio.charset.StandardCharsets
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Constructs encrypted Room [CashFlowDatabase] instances backed by
 * `net.zetetic:sqlcipher-android:4.6.1`.
 *
 * Production builds NEVER use destructive migration fallback.
 */
@Singleton
class SqlCipherDatabaseFactory @Inject constructor(
    private val safeLogger: SafeLogger,
) {

    @Volatile
    private var nativeLoaded: Boolean = false

    fun createSqlCipherOpenHelperFactory(rawDekBytes: ByteArray): SupportSQLiteOpenHelper.Factory {
        require(rawDekBytes.size == REQUIRED_DEK_BYTES) {
            "SQLCipher DB_DEK must be exactly $REQUIRED_DEK_BYTES bytes"
        }
        ensureSqlCipherLibraryLoaded()
        val hexPassphraseBytes = encodeHexPassphraseBytes(rawDekBytes)
        return try {
            SupportOpenHelperFactory(hexPassphraseBytes.copyOf())
        } finally {
            Arrays.fill(hexPassphraseBytes, 0.toByte())
        }
    }

    fun openEncryptedDatabase(
        context: Context,
        vaultKeyProvider: VaultKeyProvider,
        databaseName: String = CashFlowDatabase.DATABASE_NAME,
    ): CashFlowDatabase {
        val keyBytes = vaultKeyProvider.copyActiveDbKeyOrNull()
            ?: error("Cannot open CashFlowDatabase while vault is locked")
        return try {
            val openHelperFactory = createSqlCipherOpenHelperFactory(keyBytes)
            buildDatabase(context, openHelperFactory, databaseName)
        } finally {
            Arrays.fill(keyBytes, 0.toByte())
        }
    }

    internal fun buildDatabase(
        context: Context,
        openHelperFactory: SupportSQLiteOpenHelper.Factory,
        databaseName: String = CashFlowDatabase.DATABASE_NAME,
    ): CashFlowDatabase {
        return Room.databaseBuilder(
            context.applicationContext,
            CashFlowDatabase::class.java,
            databaseName,
        )
            .openHelperFactory(openHelperFactory)
            .addMigrations(*DatabaseMigrations.ALL)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(hardeningCallback(isSqlCipher = openHelperFactory is SupportOpenHelperFactory))
            .build()
    }

    fun hardeningCallback(isSqlCipher: Boolean): RoomDatabase.Callback =
        object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys = ON;")
                db.query("PRAGMA secure_delete = ON;").use { it.moveToFirst() }
                if (isSqlCipher) {
                    db.query("PRAGMA cipher_memory_security = ON;").use { it.moveToFirst() }
                }
                safeLogger.debug(TAG, "Database opened with hardening pragmas")
            }
        }

    fun rekeyDatabase(database: CashFlowDatabase, newRawDekBytes: ByteArray) {
        require(newRawDekBytes.size == REQUIRED_DEK_BYTES) {
            "SQLCipher rekey DB_DEK must be exactly $REQUIRED_DEK_BYTES bytes"
        }
        val hexChars = encodeHexChars(newRawDekBytes)
        try {
            val sql = "PRAGMA rekey = '${String(hexChars)}';"
            database.openHelper.writableDatabase.query(sql).use { it.moveToFirst() }
            safeLogger.info(TAG, "Database rekey completed")
        } finally {
            Arrays.fill(hexChars, '\u0000')
        }
    }

    private fun ensureSqlCipherLibraryLoaded() {
        if (nativeLoaded) return
        synchronized(this) {
            if (!nativeLoaded) {
                System.loadLibrary(SQLCIPHER_LIB_NAME)
                nativeLoaded = true
            }
        }
    }

    companion object {
        private const val TAG = "CashFlowDb"
        private const val SQLCIPHER_LIB_NAME = "sqlcipher"
        const val REQUIRED_DEK_BYTES = 32
        private val HEX_DIGITS = "0123456789abcdef".toCharArray()
        private val HEX_ASCII_BYTES = "0123456789abcdef".toByteArray(StandardCharsets.US_ASCII)

        fun encodeHexChars(bytes: ByteArray): CharArray {
            val out = CharArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                out[i * 2] = HEX_DIGITS[v ushr 4]
                out[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
            }
            return out
        }

        fun encodeHexPassphraseBytes(bytes: ByteArray): ByteArray {
            val out = ByteArray(bytes.size * 2)
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                out[i * 2] = HEX_ASCII_BYTES[v ushr 4]
                out[i * 2 + 1] = HEX_ASCII_BYTES[v and 0x0F]
            }
            return out
        }
    }
}
