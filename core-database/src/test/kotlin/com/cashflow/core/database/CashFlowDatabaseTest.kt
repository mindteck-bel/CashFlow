package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.converter.DatabaseConverters
import com.cashflow.core.database.entity.SecurityEventEntity
import com.cashflow.core.database.entity.VaultMetadataEntity
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.security.VaultKeyProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CashFlowDatabaseTest {

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private val sqlCipherFactory = SqlCipherDatabaseFactory(NoOpSafeLogger)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(sqlCipherFactory.hardeningCallback(isSqlCipher = false))
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `vault metadata and security event DAOs persist and convert Instant and minor units accurately`() = runTest {
        val now = Instant.ofEpochMilli(1_764_556_800_000L)
        val metadata = VaultMetadataEntity(
            schemaInitializedAt = now,
            defaultCurrency = CurrencyCode.INR,
            keyVersion = 1,
            openingBalanceMinor = 12_500_050L,
        )
        database.vaultMetadataDao().upsert(metadata)

        val loaded = database.vaultMetadataDao().getMetadata()
        assertThat(loaded).isEqualTo(metadata)

        val event = SecurityEventEntity(
            eventId = "evt-001",
            eventType = SecurityEventType.AUTH_SUCCESS_PIN,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            detailCode = "INIT",
            prevEventHash = "GENESIS",
            eventHash = "hash-001",
            occurredAt = now,
        )
        database.securityEventDao().insert(event)

        val recent = database.securityEventDao().observeRecent(10).first()
        assertThat(recent).hasSize(1)
        assertThat(recent.single().eventType).isEqualTo(SecurityEventType.AUTH_SUCCESS_PIN)
        assertThat(recent.single().occurredAt).isEqualTo(now)
    }

    @Test
    fun `openEncryptedDatabase refuses to open while vault is locked`() {
        val lockedProvider = object : VaultKeyProvider {
            override fun copyActiveDbKeyOrNull(): ByteArray? = null
        }

        assertThrows(IllegalStateException::class.java) {
            sqlCipherFactory.openEncryptedDatabase(context, lockedProvider)
        }
    }

    @Test
    fun `sqlcipher SupportOpenHelperFactory is present on classpath and DatabaseConverters round-trip`() {
        val factory = SupportOpenHelperFactory(ByteArray(32) { 0x42 })
        assertThat(factory).isNotNull()

        val converters = DatabaseConverters()
        val instant = Instant.ofEpochMilli(1_764_556_800_123L)
        assertThat(converters.toInstant(converters.fromInstant(instant))).isEqualTo(instant)
        assertThat(converters.toCurrencyCode(converters.fromCurrencyCode(CurrencyCode.INR)))
            .isEqualTo(CurrencyCode.INR)
    }

    @Test
    fun `SqlCipherDatabaseFactory encodes hex passphrase directly and rejects non-32-byte keys`() {
        val dek = ByteArray(32) { i -> (i * 7).toByte() }
        val chars = SqlCipherDatabaseFactory.encodeHexChars(dek)
        val bytes = SqlCipherDatabaseFactory.encodeHexPassphraseBytes(dek)
        assertThat(bytes).hasLength(64)
        assertThat(String(bytes, Charsets.US_ASCII)).isEqualTo(String(chars))

        val factory = SqlCipherDatabaseFactory(NoOpSafeLogger)
        assertThat(runCatching { factory.createSqlCipherOpenHelperFactory(ByteArray(16)) }.isFailure).isTrue()
        assertThat(runCatching { factory.rekeyDatabase(database, ByteArray(16)) }.isFailure).isTrue()
    }
}
