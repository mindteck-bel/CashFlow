package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityEventRecord
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityEventAuditPersistenceTest {

    private lateinit var context: Context
    private lateinit var database: CashFlowDatabase
    private var vaultOpen = false
    private var nowEpochMs = 1_764_556_800_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val factory = SqlCipherDatabaseFactory(NoOpSafeLogger)
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(factory.hardeningCallback(isSqlCipher = false))
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `audit store refuses writes while locked, chains rows when unlocked, and detects raw SQL tampering`() = runTest {
        val auditStore = SecurityEventAuditStore(databaseProvider = { if (vaultOpen) database else null })
        val pending = listOf(
            SecurityEventRecord(
                eventId = "evt-1",
                eventType = SecurityEventType.AUTH_FAILURE_PIN,
                severity = SecurityEventSeverity.WARNING,
                actorContext = "FOREGROUND_UI",
                detailCode = "ATTEMPT_1",
                occurredAtEpochMs = nowEpochMs.also { nowEpochMs += 1_000L },
            ),
            SecurityEventRecord(
                eventId = "evt-2",
                eventType = SecurityEventType.AUTH_SUCCESS_PIN,
                severity = SecurityEventSeverity.INFO,
                actorContext = "FOREGROUND_UI",
                detailCode = "KV_1",
                occurredAtEpochMs = nowEpochMs.also { nowEpochMs += 1_000L },
            ),
        )

        // While vault is locked, persistence must return false and write nothing
        assertThat(auditStore.appendEvent(pending[0])).isFalse()
        assertThat(auditStore.flushBuffered(pending)).isFalse()
        assertThat(database.securityEventDao().count()).isEqualTo(0)

        // Vault unlocks -> flush buffered + append live event into hash-chained Room table
        vaultOpen = true
        assertThat(auditStore.flushBuffered(pending)).isTrue()
        assertThat(
            auditStore.appendEvent(
                SecurityEventRecord(
                    eventId = "evt-3",
                    eventType = SecurityEventType.PIN_CHANGED,
                    severity = SecurityEventSeverity.INFO,
                    actorContext = "FOREGROUND_UI",
                    detailCode = "USER_INITIATED",
                    occurredAtEpochMs = nowEpochMs.also { nowEpochMs += 1_000L },
                ),
            ),
        ).isTrue()

        assertThat(database.securityEventDao().count()).isEqualTo(3)
        assertThat(auditStore.verifyIntegrity())
            .isEqualTo(SecurityAuditHashChain.VerificationResult.Valid(checkedCount = 3))

        // Simulate attacker tampering with row 2 directly via raw SQL
        database.openHelper.writableDatabase.execSQL(
            "UPDATE security_events SET detail_code = 'TAMPERED' WHERE seq_id = 2",
        )
        val tampered = auditStore.verifyIntegrity()
        assertThat(tampered).isInstanceOf(SecurityAuditHashChain.VerificationResult.Tampered::class.java)
        assertThat((tampered as SecurityAuditHashChain.VerificationResult.Tampered).brokenSeqId).isEqualTo(2L)
    }
}
