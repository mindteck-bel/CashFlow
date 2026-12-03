package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AssetLiabilityKind
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigration6To7Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `migration 6 to 7 adds payment source eligibility defaulting to false`() = runTest {
        val dbName = "migration_test_v6_to_v7.db"
        val t1 = 1_764_556_800_000L

        helper.createDatabase(dbName, 6).apply {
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
            DatabaseMigrations.MIGRATION_6_7,
        )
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
            val type = roomDb.customAccountTypeDao().getById("catype_wallet")!!
            assertThat(type.isPaymentSourceEligible).isFalse()
            assertThat(type.accountGroup).isEqualTo(AccountGroup.CUSTOM)
            assertThat(type.assetLiabilityKind).isEqualTo(AssetLiabilityKind.ASSET)
            assertThat(type.name).isEqualTo("Office Wallet")
        } finally {
            roomDb.close()
        }
    }
}
