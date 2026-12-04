package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.migration.DatabaseMigrations
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Chained schema open covering both UPI attribution (5→6 `source_app_code`) and expense
 * payment-source eligibility (6→7 `is_payment_source_eligible`) in one Room reopen to v7.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigration5To7Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `chained migration 5 to 7 preserves source_app_code and payment eligibility defaults`() = runTest {
        val dbName = "migration_test_v5_to_v7.db"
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
            execSQL(
                """
                INSERT INTO custom_account_types (
                    id, name, account_group, asset_liability_kind, icon_key, color_token,
                    parent_type_id, is_system_default, is_archived, sort_order,
                    created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES (
                    'catype_wallet', 'Office Wallet', 'CUSTOM', 'ASSET', 'custom', 'teal',
                    NULL, 0, 0, 100,
                    $t1, $t1
                )
                """.trimIndent(),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            7,
            true,
            DatabaseMigrations.MIGRATION_5_6,
            DatabaseMigrations.MIGRATION_6_7,
        )
        migrated.query("SELECT source_app_code FROM transactions WHERE id = 'txn_1'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
        }
        migrated.query(
            "SELECT is_payment_source_eligible FROM custom_account_types WHERE id = 'catype_wallet'",
        ).use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(0)
        }
        migrated.close()

        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .build()
        try {
            assertThat(CashFlowDatabase.SCHEMA_VERSION).isEqualTo(7)
            val txn = roomDb.transactionDao().getById("txn_1")!!
            assertThat(txn.sourceAppCode).isNull()
            val type = roomDb.customAccountTypeDao().getById("catype_wallet")!!
            assertThat(type.isPaymentSourceEligible).isFalse()
        } finally {
            roomDb.close()
        }
    }
}
