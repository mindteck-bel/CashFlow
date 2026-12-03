package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigration5To6Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `migration 5 to 6 adds nullable source_app_code and preserves transactions`() = runTest {
        val dbName = "migration_test_v5_to_v6.db"
        val t1 = 1_764_556_800_000L

        helper.createDatabase(dbName, 5).apply {
            execSQL(
                """
                INSERT INTO accounts (
                    id, name, account_type, institution_name, masked_number, upi_handle_suffix,
                    currency_code, opening_balance_minor, calculated_balance_minor,
                    last_reported_balance_minor, last_reported_balance_at_epoch_ms,
                    credit_limit_minor, track_card_purchases_individually, billing_cycle_day,
                    is_archived, created_at_epoch_ms, updated_at_epoch_ms,
                    ownership_status, is_auto_created, canonical_institution_key,
                    available_credit_limit_minor, credit_card_outstanding_minor,
                    loan_original_principal_minor, loan_interest_rate_bps,
                    loan_emi_amount_minor, loan_emi_day
                ) VALUES (
                    'acc_savings', 'HDFC Savings', 'SAVINGS', 'HDFC', '1234', NULL,
                    'INR', 1000000, 1000000,
                    NULL, NULL,
                    NULL, 1, NULL,
                    0, $t1, $t1,
                    'CONFIRMED', 0, 'hdfc',
                    NULL, NULL,
                    NULL, NULL,
                    NULL, NULL
                )
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO transactions (
                    id, amount_minor, currency_code, transaction_type, direction,
                    occurred_at_epoch_ms, local_date, account_id,
                    source_type, confidence_level, confidence_score, verification_status,
                    dedup_fingerprint, is_excluded_from_totals, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES (
                    'txn_1', 45000, 'INR', 'EXPENSE', 'DEBIT',
                    $t1, '2026-12-01', 'acc_savings',
                    'SMS_AUTO', 'MEDIUM', 70, 'USER_VERIFIED',
                    'fp_1', 0, $t1, $t1
                )
                """.trimIndent(),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            6,
            true,
            DatabaseMigrations.MIGRATION_5_6,
        )
        migrated.query("SELECT source_app_code FROM transactions WHERE id = 'txn_1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
        }
        migrated.close()

        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .build()
        try {
            assertThat(CashFlowDatabase.SCHEMA_VERSION).isEqualTo(7)
            val txns = roomDb.transactionDao().getByAccountId("acc_savings")
            assertThat(txns).hasSize(1)
            assertThat(txns.first().sourceAppCode).isNull()

            roomDb.transactionDao().upsert(
                txns.first().copy(sourceAppCode = "PHONPE"),
            )
            val updated = roomDb.transactionDao().getById("txn_1")!!
            assertThat(updated.sourceAppCode).isEqualTo("PHONPE")
            assertThat(updated.amountMinor).isEqualTo(45_000L)
            assertThat(updated.currencyCode).isEqualTo(CurrencyCode.INR)
            assertThat(updated.transactionType).isEqualTo(TransactionType.EXPENSE)
            assertThat(updated.direction).isEqualTo(TransactionDirection.DEBIT)
            assertThat(updated.sourceType).isEqualTo(TransactionSourceType.SMS_AUTO)
            assertThat(updated.confidenceLevel).isEqualTo(ConfidenceLevel.MEDIUM)
            assertThat(updated.verificationStatus).isEqualTo(VerificationStatus.USER_VERIFIED)
        } finally {
            roomDb.close()
        }
    }
}
