package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.ValuationSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigration4To5Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `migration 4 to 5 preserves accounts and unlocks investment tables`() = runTest {
        val dbName = "migration_test_v4_to_v5.db"
        val t1 = 1_764_556_800_000L

        helper.createDatabase(dbName, 4).apply {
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
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            5,
            true,
            DatabaseMigrations.MIGRATION_4_5,
        )
        migrated.query("SELECT loan_kind, custom_account_type_id FROM accounts WHERE id = 'acc_savings'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.isNull(0)).isTrue()
            assertThat(cursor.isNull(1)).isTrue()
        }
        migrated.query("SELECT name FROM sqlite_master WHERE type='table' AND name='investment_holdings'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
        }
        migrated.query("SELECT name FROM sqlite_master WHERE type='table' AND name='sip_schedules'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
        }
        migrated.query("SELECT name FROM sqlite_master WHERE type='table' AND name='custom_account_types'").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
        }
        migrated.close()

        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .build()
        try {
            assertThat(CashFlowDatabase.SCHEMA_VERSION).isEqualTo(7)
            val accounts = roomDb.accountDao().getAll()
            assertThat(accounts).hasSize(1)
            assertThat(accounts.first().accountType).isEqualTo(AccountType.SAVINGS)
            assertThat(accounts.first().calculatedBalanceMinor).isEqualTo(1_000_000L)

            roomDb.customAccountTypeDao().upsert(
                com.cashflow.core.database.entity.CustomAccountTypeEntity(
                    id = "catype_1",
                    name = "Chit Fund",
                    createdAtEpochMs = t1,
                    updatedAtEpochMs = t1,
                ),
            )
            roomDb.investmentHoldingDao().upsert(
                com.cashflow.core.database.entity.InvestmentHoldingEntity(
                    id = "hold_1",
                    accountId = "acc_savings",
                    instrumentKind = InstrumentKind.MUTUAL_FUND_SCHEME,
                    displayName = "Nifty Index",
                    quantityMicro = 1_000_000L,
                    costBasisMinor = 10_000L,
                    createdAtEpochMs = t1,
                    updatedAtEpochMs = t1,
                ),
            )
            roomDb.holdingValuationDao().insert(
                com.cashflow.core.database.entity.HoldingValuationEntity(
                    id = "hval_1",
                    holdingId = "hold_1",
                    asOfEpochMs = t1,
                    valueMinor = 11_000L,
                    source = ValuationSource.MANUAL,
                    recordedAtEpochMs = t1,
                ),
            )

            assertThat(roomDb.customAccountTypeDao().getAll()).hasSize(1)
            assertThat(roomDb.investmentHoldingDao().getAll()).hasSize(1)
            assertThat(roomDb.holdingValuationDao().getLatestForHolding("hold_1")?.valueMinor).isEqualTo(11_000L)
        } finally {
            roomDb.close()
        }
    }
}
