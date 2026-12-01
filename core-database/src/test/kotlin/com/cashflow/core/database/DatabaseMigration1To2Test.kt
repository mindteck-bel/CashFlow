package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.security.SecurityAuditHashChain
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigration1To2Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `migration 1 to 2 preserves vault_metadata and hash-chained security_events and creates all 16 new tables`() = runTest {
        val dbName = "migration_test_v1_to_v2.db"
        val t1 = 1_764_556_800_000L
        val t2 = 1_764_556_805_000L

        val hash1 = SecurityAuditHashChain.computeHash(
            prevEventHash = SecurityAuditHashChain.GENESIS_HASH,
            seqId = 1L,
            eventId = "evt-v1-1",
            eventType = SecurityEventType.AUTH_SUCCESS_PIN,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = t1,
            detailCode = "KV_1",
        )
        val hash2 = SecurityAuditHashChain.computeHash(
            prevEventHash = hash1,
            seqId = 2L,
            eventId = "evt-v1-2",
            eventType = SecurityEventType.PIN_CHANGED,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = t2,
            detailCode = "USER",
        )

        // 1. Create authentic Schema v1 database from exported 1.json and seed v1 data
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO vault_metadata (id, schema_initialized_at, default_currency, key_version, opening_balance_minor)
                VALUES (1, $t1, 'INR', 2, 7500000)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO security_events (seq_id, event_id, event_type, severity, actor_context, detail_code, prev_event_hash, event_hash, occurred_at)
                VALUES (1, 'evt-v1-1', 'AUTH_SUCCESS_PIN', 'INFO', 'FOREGROUND_UI', 'KV_1', '${SecurityAuditHashChain.GENESIS_HASH}', '$hash1', $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO security_events (seq_id, event_id, event_type, severity, actor_context, detail_code, prev_event_hash, event_hash, occurred_at)
                VALUES (2, 'evt-v1-2', 'PIN_CHANGED', 'INFO', 'FOREGROUND_UI', 'USER', '$hash1', '$hash2', $t2)
                """.trimIndent(),
            )
            close()
        }

        // 2. Run Migration(1, 2) and validate schema against exported 2.json
        val migratedSqlite = helper.runMigrationsAndValidate(
            dbName,
            2,
            true,
            DatabaseMigrations.MIGRATION_1_2,
        )

        // Verify all 18 tables exist in sqlite_master (17 Phase 3 domain entities + preserved vault_metadata)
        val tables = mutableSetOf<String>()
        migratedSqlite.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables += cursor.getString(0)
            }
        }
        val expectedTables = listOf(
            "vault_metadata",
            "user_security",
            "accounts",
            "transaction_categories",
            "merchants",
            "merchant_aliases",
            "merchant_rules",
            "sms_messages",
            "sms_processing_history",
            "transactions",
            "pending_clarifications",
            "subscriptions",
            "recurring_payment_patterns",
            "budgets",
            "financial_goals",
            "balance_snapshots",
            "security_events",
            "backup_metadata",
        )
        assertThat(tables).containsAtLeastElementsIn(expectedTables)
        migratedSqlite.close()

        // 3. Re-open migrated database through Room CashFlowDatabase v2 and verify preserved data + hash chain + seeding
        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        try {
            val metadata = roomDb.vaultMetadataDao().getMetadata()
            assertThat(metadata).isNotNull()
            assertThat(metadata!!.keyVersion).isEqualTo(2)
            assertThat(metadata.openingBalanceMinor).isEqualTo(7_500_000L)

            val events = roomDb.securityEventDao().getAllOrderedAsc()
            assertThat(events).hasSize(2)
            assertThat(events[0].eventId).isEqualTo("evt-v1-1")
            assertThat(events[1].eventId).isEqualTo("evt-v1-2")

            val auditStore = SecurityEventAuditStore(databaseProvider = { roomDb })
            assertThat(auditStore.verifyIntegrity())
                .isEqualTo(SecurityAuditHashChain.VerificationResult.Valid(checkedCount = 2))

            // Verify new tables accept writes cleanly via DatabaseSeeder
            val seeder = DatabaseSeeder(wallClock = object : WallClock {
                override fun nowEpochMs(): Long = t2
            })
            seeder.seedIfNeeded(roomDb, t2)
            assertThat(roomDb.transactionCategoryDao().count()).isGreaterThan(15)
            assertThat(roomDb.merchantDao().count()).isGreaterThan(20)
        } finally {
            roomDb.close()
        }
    }
}
