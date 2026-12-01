package com.cashflow.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashflow.core.database.audit.SecurityEventAuditStore
import com.cashflow.core.database.entity.IgnoredAccountReferenceEntity
import com.cashflow.core.database.migration.DatabaseMigrations
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomIgnoredAccountReferenceRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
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
class DatabaseMigration2To3Test {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CashFlowDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `migration 2 to 3 preserves all realistic v2 user data and supports all v3 schema features`() = runTest {
        val dbName = "migration_test_v2_to_v3.db"
        val t1 = 1_764_556_800_000L
        val t2 = 1_764_556_900_000L

        val hash1 = SecurityAuditHashChain.computeHash(
            prevEventHash = SecurityAuditHashChain.GENESIS_HASH,
            seqId = 1L,
            eventId = "evt-v2-1",
            eventType = SecurityEventType.AUTH_SUCCESS_PIN,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = t1,
            detailCode = "KV_2",
        )
        val hash2 = SecurityAuditHashChain.computeHash(
            prevEventHash = hash1,
            seqId = 2L,
            eventId = "evt-v2-2",
            eventType = SecurityEventType.BACKUP_EXPORTED,
            severity = SecurityEventSeverity.INFO,
            actorContext = "FOREGROUND_UI",
            occurredAtEpochMs = t2,
            detailCode = "MANUAL",
        )

        // 1. Create authentic Schema v2 database from exported 2.json and seed realistic v2 user data
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                """
                INSERT INTO vault_metadata (id, schema_initialized_at, default_currency, key_version, opening_balance_minor)
                VALUES (1, $t1, 'INR', 3, 12500000)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO accounts (
                    id, name, account_type, institution_name, masked_number, upi_handle_suffix,
                    currency_code, opening_balance_minor, calculated_balance_minor,
                    last_reported_balance_minor, last_reported_balance_at_epoch_ms,
                    credit_limit_minor, track_card_purchases_individually, billing_cycle_day,
                    is_archived, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('acc_hdfc_sav', 'HDFC Savings', 'SAVINGS', 'HDFC Bank', '4821', '@okhdfcbank',
                 'INR', 10000000, 9540000, 9540000, $t2, NULL, 1, NULL, 0, $t1, $t2),
                ('acc_icici_cc', 'ICICI Amazon Pay CC', 'CREDIT_CARD', 'ICICI Bank', '9012', NULL,
                 'INR', 0, -425000, NULL, NULL, 25000000, 1, 15, 0, $t1, $t2)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO transaction_categories (
                    id, name, parent_category_id, kind, icon_key, color_token,
                    is_system_default, is_archived, sort_order, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('${DatabaseSeeder.CAT_FOOD_DINING}', 'Food & Dining', NULL, 'EXPENSE', 'restaurant', 'expense', 1, 0, 10, $t1, $t1),
                ('${DatabaseSeeder.CAT_SALARY}', 'Salary', NULL, 'INCOME', 'payments', 'income', 1, 0, 20, $t1, $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO merchants (
                    id, canonical_name, default_category_id, is_seeded, is_aggregator,
                    is_personal_contact, is_subscription_candidate, notes, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('m_swiggy', 'Swiggy', '${DatabaseSeeder.CAT_FOOD_DINING}', 1, 0, 0, 0, 'Food delivery', $t1, $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO sms_messages (
                    id, android_sms_id, sender_address, masked_account_suffix,
                    received_at_epoch_ms, received_minute_bucket, body_sha256,
                    redacted_snippet, retention_state, classification_outcome, created_at_epoch_ms
                ) VALUES
                ('sms_v2_1', 101, 'VM-HDFCBK', '4821', $t1, ${t1 / 60_000L},
                 'a1b2c3d4', 'Rs.460.00 debited from A/c XX4821', 'REDACTED', 'TRANSACTION', $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO transactions (
                    id, amount_minor, currency_code, transaction_type, direction,
                    occurred_at_epoch_ms, local_date, account_id, counterparty_account_id,
                    merchant_id, raw_merchant_text, recipient_name, recipient_upi_vpa,
                    category_id, description, reference_number, source_sms_id,
                    source_type, confidence_level, confidence_score, verification_status,
                    linked_transaction_id, subscription_id, dedup_fingerprint,
                    is_excluded_from_totals, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('txn_v2_1', 46000, 'INR', 'EXPENSE', 'DEBIT',
                 $t1, '2026-11-30', 'acc_hdfc_sav', NULL,
                 'm_swiggy', 'SWIGGY', 'Swiggy', 'swiggy@icici',
                 '${DatabaseSeeder.CAT_FOOD_DINING}', 'Dinner order', 'UTR432198765432', 'sms_v2_1',
                 'SMS_IMPORT', 'HIGH', 95, 'AUTO_CATEGORIZED',
                 NULL, NULL, 'fp_v2_1', 0, $t1, $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO balance_snapshots (
                    id, account_id, reported_balance_minor, calculated_balance_at_time_minor,
                    discrepancy_minor, currency_code, source, source_sms_id, recorded_at_epoch_ms
                ) VALUES
                ('bal_v2_1', 'acc_hdfc_sav', 9540000, 9540000, 0, 'INR', 'SMS_REPORTED', 'sms_v2_1', $t2)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO budgets (
                    id, name, category_id, period_type, period_key, is_recurring_template,
                    limit_amount_minor, currency_code, warning_threshold_pct, alerts_enabled,
                    is_active, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('bud_v2_1', 'Food Monthly', '${DatabaseSeeder.CAT_FOOD_DINING}', 'MONTHLY', NULL, 1,
                 1000000, 'INR', 80, 1, 1, $t1, $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO financial_goals (
                    id, name, target_amount_minor, current_amount_minor, currency_code,
                    linked_account_id, target_date_local, status, icon_key, color_token,
                    notes, created_at_epoch_ms, updated_at_epoch_ms
                ) VALUES
                ('goal_v2_1', 'Emergency Fund', 50000000, 12500000, 'INR',
                 'acc_hdfc_sav', '2027-12-31', 'ACTIVE', 'savings', 'primary', NULL, $t1, $t1)
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO security_events (
                    seq_id, event_id, event_type, severity, actor_context, detail_code,
                    prev_event_hash, event_hash, occurred_at
                ) VALUES
                (1, 'evt-v2-1', 'AUTH_SUCCESS_PIN', 'INFO', 'FOREGROUND_UI', 'KV_2', '${SecurityAuditHashChain.GENESIS_HASH}', '$hash1', $t1),
                (2, 'evt-v2-2', 'BACKUP_EXPORTED', 'INFO', 'FOREGROUND_UI', 'MANUAL', '$hash1', '$hash2', $t2)
                """.trimIndent(),
            )
            close()
        }

        // 2. Run MIGRATION_2_3 and validate exact schema equality against exported 3.json
        val migratedSqlite = helper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            DatabaseMigrations.MIGRATION_2_3,
        )
        migratedSqlite.close()

        // 3. Re-open through Room CashFlowDatabase v3 and verify preserved v2 rows + v3 defaults + new v3 writes
        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        try {
            val accountRepo = RoomAccountRepository { roomDb }
            val txnRepo = RoomTransactionRepository { roomDb }
            val smsRepo = RoomSmsAuditRepository { roomDb }
            val ignoredRepo = RoomIgnoredAccountReferenceRepository { roomDb }

            // Preserved v2 accounts with v3 defaults
            val hdfc = accountRepo.getById("acc_hdfc_sav")
            assertThat(hdfc).isNotNull()
            assertThat(hdfc!!.calculatedBalanceMinor).isEqualTo(9_540_000L)
            assertThat(hdfc.ownershipStatus).isEqualTo(AccountOwnershipStatus.CONFIRMED)
            assertThat(hdfc.isAutoCreated).isFalse()
            assertThat(hdfc.canonicalInstitutionKey).isNull()
            assertThat(hdfc.loanOriginalPrincipalMinor).isNull()

            val iciciCc = accountRepo.getById("acc_icici_cc")
            assertThat(iciciCc).isNotNull()
            assertThat(iciciCc!!.creditLimitMinor).isEqualTo(25_000_000L)
            assertThat(iciciCc.ownershipStatus).isEqualTo(AccountOwnershipStatus.CONFIRMED)
            assertThat(iciciCc.availableCreditLimitMinor).isNull()
            assertThat(iciciCc.creditCardOutstandingMinor).isNull()

            // Preserved v2 SMS with v3 defaults
            val v2Sms = smsRepo.getById("sms_v2_1")
            assertThat(v2Sms).isNotNull()
            assertThat(v2Sms!!.sourceChannel).isEqualTo(SmsSourceChannel.SMS_INBOX)
            assertThat(v2Sms.messageCategory).isNull()

            // Preserved v2 transaction with v3 defaults
            val v2Txn = txnRepo.getById("txn_v2_1")
            assertThat(v2Txn).isNotNull()
            assertThat(v2Txn!!.amountMinor).isEqualTo(46_000L)
            assertThat(v2Txn.referenceNumber).isEqualTo("UTR432198765432")
            assertThat(v2Txn.upiNarration).isNull()
            assertThat(v2Txn.userNote).isNull()
            assertThat(v2Txn.principalMinor).isNull()
            assertThat(v2Txn.interestMinor).isNull()

            // Preserved audit hash chain
            val auditStore = SecurityEventAuditStore(databaseProvider = { roomDb })
            assertThat(auditStore.verifyIntegrity())
                .isEqualTo(SecurityAuditHashChain.VerificationResult.Valid(checkedCount = 2))

            // Idempotent DatabaseSeeder adds new v3 loan categories without clobbering existing v2 rows
            DatabaseSeeder(wallClock = object : WallClock {
                override fun nowEpochMs(): Long = t2
            }).seedIfNeeded(roomDb, t2)
            assertThat(roomDb.transactionCategoryDao().getById(DatabaseSeeder.CAT_LOAN_INTEREST)).isNotNull()
            assertThat(roomDb.transactionCategoryDao().getById(DatabaseSeeder.CAT_LOAN_PRINCIPAL)).isNotNull()
            assertThat(roomDb.transactionCategoryDao().getById(DatabaseSeeder.CAT_LOAN_DISBURSEMENT)).isNotNull()

            // Write new v3 Loan & Bank accounts + EMI transaction + UPI notification SMS + IgnoredAccountReference
            val loanAccount = Account(
                id = "acc_sbi_loan",
                name = "SBI Home Loan",
                accountType = AccountType.LOAN,
                institutionName = "State Bank of India",
                maskedNumber = "7744",
                currency = CurrencyCode.INR,
                calculatedBalanceMinor = -4_800_000_00L,
                ownershipStatus = AccountOwnershipStatus.PENDING_CONFIRMATION,
                isAutoCreated = true,
                canonicalInstitutionKey = "sbi",
                loanOriginalPrincipalMinor = 5_000_000_00L,
                loanInterestRateBps = 865,
                loanEmiAmountMinor = 43_500_00L,
                loanEmiDay = 5,
                createdAtEpochMs = t2,
                updatedAtEpochMs = t2,
            )
            accountRepo.upsert(loanAccount)
            val savedLoan = accountRepo.getById("acc_sbi_loan")
            assertThat(savedLoan).isEqualTo(loanAccount)
            assertThat(savedLoan!!.accountType.isLiability).isTrue()

            val bankAccount = Account(
                id = "acc_axis_bank",
                name = "Axis Bank Account",
                accountType = AccountType.BANK,
                institutionName = "Axis Bank",
                maskedNumber = "3322",
                currency = CurrencyCode.INR,
                canonicalInstitutionKey = "axis_bank",
                createdAtEpochMs = t2,
                updatedAtEpochMs = t2,
            )
            accountRepo.upsert(bankAccount)
            assertThat(accountRepo.getById("acc_axis_bank")?.accountType?.isBankAccount).isTrue()

            val v3Sms = SmsMessageRecord(
                id = "sms_v3_upi",
                senderAddress = "AX-HDFCBK-S",
                maskedAccountSuffix = "4821",
                receivedAtEpochMs = t2 + 1_000L,
                receivedMinuteBucket = (t2 + 1_000L) / 60_000L,
                bodySha256 = "e5f6g7h8",
                redactedSnippet = "EMI Rs.43500 debited",
                retentionState = SmsRetentionState.REDACTED,
                classificationOutcome = SmsClassificationOutcome.TRANSACTION,
                createdAtEpochMs = t2 + 1_000L,
                messageCategory = FinancialMessageCategory.LOAN_REPAYMENT_EMI,
                sourceChannel = SmsSourceChannel.NOTIFICATION_BANK,
            )
            smsRepo.insertMessage(v3Sms)
            assertThat(smsRepo.getById("sms_v3_upi")).isEqualTo(v3Sms)

            val emiTxn = FinancialTransaction(
                id = "txn_v3_emi",
                amountMinor = 43_500_00L,
                currency = CurrencyCode.INR,
                transactionType = TransactionType.LOAN_REPAYMENT,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = t2 + 1_000L,
                localDate = "2026-12-01",
                accountId = "acc_hdfc_sav",
                counterpartyAccountId = "acc_sbi_loan",
                categoryId = DatabaseSeeder.CAT_LOAN_PRINCIPAL,
                sourceSmsId = "sms_v3_upi",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.HIGH,
                confidenceScore = 96,
                verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                dedupFingerprint = "fp_v3_emi",
                createdAtEpochMs = t2 + 1_000L,
                updatedAtEpochMs = t2 + 1_000L,
                counterpartyName = "SBI Home Loan",
                matchedContactName = null,
                upiNarration = "Monthly home loan EMI",
                userNote = "Dec 2026 installment",
                principalMinor = 18_500_00L,
                interestMinor = 25_000_00L,
                detectedAccountHint = "HDFC Bank XX4821",
                messageCategory = FinancialMessageCategory.LOAN_REPAYMENT_EMI,
            )
            txnRepo.upsert(emiTxn)
            assertThat(txnRepo.getById("txn_v3_emi")).isEqualTo(emiTxn)

            val ignoredRef = IgnoredAccountReference(
                id = "ign_1",
                canonicalInstitutionKey = "hdfc_bank",
                maskedNumber = "9988",
                accountType = AccountType.BANK,
                createdAtEpochMs = t2,
            )
            ignoredRepo.upsert(ignoredRef)
            assertThat(ignoredRepo.isIgnored("hdfc_bank", "9988", AccountType.BANK)).isTrue()
            assertThat(ignoredRepo.getAll()).containsExactly(ignoredRef)

            // Unique index on (canonical_institution_key, masked_number, account_type) prevents duplicate entries
            roomDb.ignoredAccountReferenceDao().upsert(
                IgnoredAccountReferenceEntity(
                    id = "ign_1_dup",
                    canonicalInstitutionKey = "hdfc_bank",
                    maskedNumber = "9988",
                    accountType = AccountType.BANK,
                    createdAtEpochMs = t2 + 5_000L,
                ),
            )
            assertThat(ignoredRepo.getAll()).hasSize(1)
            assertThat(ignoredRepo.getAll().single().id).isEqualTo("ign_1")
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `full migration chain 1 to 2 to 3 validates cleanly and preserves v1 data`() = runTest {
        val dbName = "migration_test_v1_to_v3.db"
        val t1 = 1_764_556_800_000L

        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO vault_metadata (id, schema_initialized_at, default_currency, key_version, opening_balance_minor)
                VALUES (1, $t1, 'INR', 1, 500000)
                """.trimIndent(),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            3,
            true,
            *DatabaseMigrations.ALL,
        )
        migrated.close()

        val context: Context = ApplicationProvider.getApplicationContext()
        val roomDb = Room.databaseBuilder(context, CashFlowDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(*DatabaseMigrations.ALL)
            .build()
        try {
            val meta = roomDb.vaultMetadataDao().getMetadata()
            assertThat(meta?.openingBalanceMinor).isEqualTo(500_000L)
            assertThat(roomDb.ignoredAccountReferenceDao().getAll()).isEmpty()
        } finally {
            roomDb.close()
        }
    }
}
