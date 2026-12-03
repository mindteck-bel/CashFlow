package com.cashflow.core.database.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit, non-destructive Room migrations for [com.cashflow.core.database.CashFlowDatabase].
 * Production builds NEVER use `fallbackToDestructiveMigration`.
 */
object DatabaseMigrations {

    /**
     * Schema v1 -> v2:
     * Preserves existing `vault_metadata` and hash-chained `security_events` tables verbatim
     * while adding the remaining 16 Phase 3 domain entities, foreign keys, unique constraints,
     * and query indexes.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. user_security
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `user_security` (
                    `id` INTEGER NOT NULL,
                    `pin_verifier_hash` BLOB NOT NULL,
                    `pin_salt` BLOB NOT NULL,
                    `kdf_algorithm` TEXT NOT NULL,
                    `kdf_memory_kib` INTEGER NOT NULL,
                    `kdf_iterations` INTEGER NOT NULL,
                    `kdf_parallelism` INTEGER NOT NULL,
                    `min_pin_length` INTEGER NOT NULL,
                    `failed_attempts` INTEGER NOT NULL,
                    `lockout_until_elapsed_ms` INTEGER NOT NULL,
                    `lockout_until_epoch_ms` INTEGER NOT NULL,
                    `biometric_enabled` INTEGER NOT NULL,
                    `device_credential_fallback_enabled` INTEGER NOT NULL,
                    `inactivity_timeout_sec` INTEGER NOT NULL,
                    `key_version` INTEGER NOT NULL,
                    `recovery_key_configured` INTEGER NOT NULL,
                    `recovery_key_created_at_epoch_ms` INTEGER,
                    `db_key_rotated_at_epoch_ms` INTEGER,
                    `intake_public_key_spki` BLOB,
                    `wrapped_intake_private_key` BLOB,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )

            // 2. accounts
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `accounts` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `account_type` TEXT NOT NULL,
                    `institution_name` TEXT,
                    `masked_number` TEXT,
                    `upi_handle_suffix` TEXT,
                    `currency_code` TEXT NOT NULL,
                    `opening_balance_minor` INTEGER NOT NULL,
                    `calculated_balance_minor` INTEGER NOT NULL,
                    `last_reported_balance_minor` INTEGER,
                    `last_reported_balance_at_epoch_ms` INTEGER,
                    `credit_limit_minor` INTEGER,
                    `track_card_purchases_individually` INTEGER NOT NULL,
                    `billing_cycle_day` INTEGER,
                    `is_archived` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_accounts_institution_masked_type` ON `accounts` (`institution_name`, `masked_number`, `account_type`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_accounts_is_archived` ON `accounts` (`is_archived`)",
            )

            // 3. transaction_categories
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `transaction_categories` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `parent_category_id` TEXT,
                    `kind` TEXT NOT NULL,
                    `icon_key` TEXT NOT NULL,
                    `color_token` TEXT NOT NULL,
                    `is_system_default` INTEGER NOT NULL,
                    `is_archived` INTEGER NOT NULL,
                    `sort_order` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`parent_category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_categories_name_kind` ON `transaction_categories` (`name`, `kind`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transaction_categories_parent_category_id` ON `transaction_categories` (`parent_category_id`)",
            )

            // 4. merchants
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `merchants` (
                    `id` TEXT NOT NULL,
                    `canonical_name` TEXT NOT NULL COLLATE NOCASE,
                    `default_category_id` TEXT,
                    `is_seeded` INTEGER NOT NULL,
                    `is_aggregator` INTEGER NOT NULL,
                    `is_personal_contact` INTEGER NOT NULL,
                    `is_subscription_candidate` INTEGER NOT NULL,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`default_category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_merchants_canonical_name` ON `merchants` (`canonical_name`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchants_default_category_id` ON `merchants` (`default_category_id`)",
            )

            // 5. merchant_aliases
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `merchant_aliases` (
                    `id` TEXT NOT NULL,
                    `merchant_id` TEXT NOT NULL,
                    `raw_alias` TEXT NOT NULL,
                    `normalized_alias` TEXT NOT NULL,
                    `match_type` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`merchant_id`) REFERENCES `merchants`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_merchant_aliases_normalized_alias` ON `merchant_aliases` (`normalized_alias`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchant_aliases_merchant_id` ON `merchant_aliases` (`merchant_id`)",
            )

            // 6. merchant_rules
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `merchant_rules` (
                    `id` TEXT NOT NULL,
                    `rule_name` TEXT NOT NULL,
                    `match_field` TEXT NOT NULL,
                    `match_operator` TEXT NOT NULL,
                    `match_pattern` TEXT NOT NULL,
                    `target_merchant_id` TEXT,
                    `target_category_id` TEXT,
                    `target_transaction_type` TEXT,
                    `min_amount_minor` INTEGER,
                    `max_amount_minor` INTEGER,
                    `priority` INTEGER NOT NULL,
                    `is_enabled` INTEGER NOT NULL,
                    `is_user_created` INTEGER NOT NULL,
                    `hit_count` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`target_merchant_id`) REFERENCES `merchants`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`target_category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchant_rules_enabled_priority_desc` ON `merchant_rules` (`is_enabled` ASC, `priority` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchant_rules_field_pattern` ON `merchant_rules` (`match_field`, `match_pattern`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchant_rules_target_merchant_id` ON `merchant_rules` (`target_merchant_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_merchant_rules_target_category_id` ON `merchant_rules` (`target_category_id`)",
            )

            // 7. sms_messages
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sms_messages` (
                    `id` TEXT NOT NULL,
                    `android_sms_id` INTEGER,
                    `sender_address` TEXT NOT NULL,
                    `masked_account_suffix` TEXT,
                    `received_at_epoch_ms` INTEGER NOT NULL,
                    `received_minute_bucket` INTEGER NOT NULL,
                    `body_sha256` TEXT NOT NULL,
                    `redacted_snippet` TEXT,
                    `retention_state` TEXT NOT NULL,
                    `classification_outcome` TEXT NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_sms_messages_dedup_key` ON `sms_messages` (`sender_address`, `body_sha256`, `received_minute_bucket`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sms_messages_android_sms_id` ON `sms_messages` (`android_sms_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sms_messages_received_desc` ON `sms_messages` (`received_at_epoch_ms` DESC)",
            )

            // 8. sms_processing_history
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sms_processing_history` (
                    `id` TEXT NOT NULL,
                    `sms_message_id` TEXT NOT NULL,
                    `processing_run_id` TEXT NOT NULL,
                    `trigger_source` TEXT NOT NULL,
                    `parser_rule_id` TEXT,
                    `parser_version` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `extracted_txn_count` INTEGER NOT NULL,
                    `confidence_score` INTEGER NOT NULL,
                    `error_code` TEXT,
                    `processed_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`sms_message_id`) REFERENCES `sms_messages`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sms_processing_history_sms_message_id` ON `sms_processing_history` (`sms_message_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sms_processing_history_processed_desc` ON `sms_processing_history` (`processed_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sms_processing_history_status` ON `sms_processing_history` (`status`)",
            )

            // 9. subscriptions (created prior to transactions for clean FK ordering)
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `subscriptions` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `merchant_id` TEXT,
                    `category_id` TEXT,
                    `account_id` TEXT,
                    `amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `billing_cycle` TEXT NOT NULL,
                    `custom_interval_days` INTEGER,
                    `status` TEXT NOT NULL,
                    `start_date_local` TEXT NOT NULL,
                    `next_due_date_local` TEXT NOT NULL,
                    `last_charged_at_epoch_ms` INTEGER,
                    `reminder_days_before` INTEGER NOT NULL,
                    `reminders_enabled` INTEGER NOT NULL,
                    `is_auto_detected` INTEGER NOT NULL,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`merchant_id`) REFERENCES `merchants`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_subscriptions_status_due` ON `subscriptions` (`status`, `next_due_date_local`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_subscriptions_merchant_id` ON `subscriptions` (`merchant_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_subscriptions_category_id` ON `subscriptions` (`category_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_subscriptions_account_id` ON `subscriptions` (`account_id`)",
            )

            // 10. transactions
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `transactions` (
                    `id` TEXT NOT NULL,
                    `amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `transaction_type` TEXT NOT NULL,
                    `direction` TEXT NOT NULL,
                    `occurred_at_epoch_ms` INTEGER NOT NULL,
                    `local_date` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `counterparty_account_id` TEXT,
                    `merchant_id` TEXT,
                    `raw_merchant_text` TEXT,
                    `recipient_name` TEXT,
                    `recipient_upi_vpa` TEXT,
                    `category_id` TEXT,
                    `description` TEXT,
                    `reference_number` TEXT,
                    `source_sms_id` TEXT,
                    `source_type` TEXT NOT NULL,
                    `confidence_level` TEXT NOT NULL,
                    `confidence_score` INTEGER NOT NULL,
                    `verification_status` TEXT NOT NULL,
                    `linked_transaction_id` TEXT,
                    `subscription_id` TEXT,
                    `dedup_fingerprint` TEXT NOT NULL,
                    `is_excluded_from_totals` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                    FOREIGN KEY(`counterparty_account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`merchant_id`) REFERENCES `merchants`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`source_sms_id`) REFERENCES `sms_messages`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`linked_transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`subscription_id`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_occurred_desc` ON `transactions` (`occurred_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_date_type_excluded` ON `transactions` (`local_date`, `transaction_type`, `is_excluded_from_totals`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_account_occurred_desc` ON `transactions` (`account_id` ASC, `occurred_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_category_date` ON `transactions` (`category_id`, `local_date`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_merchant_occurred_desc` ON `transactions` (`merchant_id` ASC, `occurred_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_reference_number` ON `transactions` (`reference_number`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_dedup_fingerprint` ON `transactions` (`dedup_fingerprint`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_verification_status` ON `transactions` (`verification_status`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_source_sms_id` ON `transactions` (`source_sms_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_counterparty_account_id` ON `transactions` (`counterparty_account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_linked_transaction_id` ON `transactions` (`linked_transaction_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_subscription_id` ON `transactions` (`subscription_id`)",
            )

            // 11. pending_clarifications
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pending_clarifications` (
                    `id` TEXT NOT NULL,
                    `transaction_id` TEXT NOT NULL,
                    `prompt_reason` TEXT NOT NULL,
                    `suggested_category_ids_json` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `interaction_channel` TEXT NOT NULL,
                    `snooze_until_epoch_ms` INTEGER,
                    `prompt_count` INTEGER NOT NULL,
                    `last_prompted_at_epoch_ms` INTEGER,
                    `resolved_at_epoch_ms` INTEGER,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_clarifications_transaction_id` ON `pending_clarifications` (`transaction_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_pending_clarifications_status_snooze` ON `pending_clarifications` (`status`, `snooze_until_epoch_ms`)",
            )

            // 12. recurring_payment_patterns
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `recurring_payment_patterns` (
                    `id` TEXT NOT NULL,
                    `cluster_key` TEXT NOT NULL,
                    `merchant_id` TEXT,
                    `normalized_descriptor` TEXT NOT NULL,
                    `account_id` TEXT,
                    `detected_cadence` TEXT NOT NULL,
                    `interval_days_median` INTEGER NOT NULL,
                    `interval_jitter_days` INTEGER NOT NULL,
                    `expected_amount_minor` INTEGER NOT NULL,
                    `amount_tolerance_bps` INTEGER NOT NULL,
                    `occurrence_count` INTEGER NOT NULL,
                    `sample_transaction_ids_json` TEXT NOT NULL,
                    `first_seen_at_epoch_ms` INTEGER NOT NULL,
                    `last_seen_at_epoch_ms` INTEGER NOT NULL,
                    `next_expected_date_local` TEXT NOT NULL,
                    `approval_status` TEXT NOT NULL,
                    `promoted_subscription_id` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`merchant_id`) REFERENCES `merchants`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`promoted_subscription_id`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_recurring_patterns_cluster_key` ON `recurring_payment_patterns` (`cluster_key`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recurring_patterns_approval_status` ON `recurring_payment_patterns` (`approval_status`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recurring_patterns_merchant_id` ON `recurring_payment_patterns` (`merchant_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recurring_patterns_account_id` ON `recurring_payment_patterns` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recurring_patterns_promoted_sub_id` ON `recurring_payment_patterns` (`promoted_subscription_id`)",
            )

            // 13. budgets
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `budgets` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `category_id` TEXT,
                    `period_type` TEXT NOT NULL,
                    `period_key` TEXT,
                    `is_recurring_template` INTEGER NOT NULL,
                    `limit_amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `warning_threshold_pct` INTEGER NOT NULL,
                    `alerts_enabled` INTEGER NOT NULL,
                    `is_active` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`category_id`) REFERENCES `transaction_categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_budgets_active_period_category` ON `budgets` (`is_active`, `period_type`, `category_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_budgets_category_id` ON `budgets` (`category_id`)",
            )

            // 14. financial_goals
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `financial_goals` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `target_amount_minor` INTEGER NOT NULL,
                    `current_amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `linked_account_id` TEXT,
                    `target_date_local` TEXT,
                    `status` TEXT NOT NULL,
                    `icon_key` TEXT NOT NULL,
                    `color_token` TEXT NOT NULL,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`linked_account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_goals_status_target_date` ON `financial_goals` (`status`, `target_date_local`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_goals_linked_account_id` ON `financial_goals` (`linked_account_id`)",
            )

            // 15. balance_snapshots
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `balance_snapshots` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `reported_balance_minor` INTEGER NOT NULL,
                    `calculated_balance_at_time_minor` INTEGER NOT NULL,
                    `discrepancy_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `source_sms_id` TEXT,
                    `recorded_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`source_sms_id`) REFERENCES `sms_messages`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_balance_snapshots_account_recorded_desc` ON `balance_snapshots` (`account_id` ASC, `recorded_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_balance_snapshots_source_sms_id` ON `balance_snapshots` (`source_sms_id`)",
            )

            // 16. backup_metadata
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `backup_metadata` (
                    `id` TEXT NOT NULL,
                    `operation_type` TEXT NOT NULL,
                    `format_version` INTEGER NOT NULL,
                    `file_display_name` TEXT NOT NULL,
                    `file_sha256` TEXT NOT NULL,
                    `kdf_params_json` TEXT,
                    `includes_sms_history` INTEGER NOT NULL,
                    `record_count_summary_json` TEXT NOT NULL,
                    `verification_status` TEXT NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_backup_metadata_created_desc` ON `backup_metadata` (`created_at_epoch_ms` DESC)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_backup_metadata_operation_type` ON `backup_metadata` (`operation_type`)",
            )
        }
    }

    /**
     * Non-destructive Schema v2 -> v3 migration.
     * Preserves all existing financial, security, and audit data while adding:
     * - Account ownership/confirmation metadata, canonical institution key, credit card limit/outstanding
     *   separation, and loan liability fields on `accounts`
     * - Counterparty, matched contact, UPI narration, user note, loan principal/interest split,
     *   detected account hint, and classifier message category columns on `transactions`
     * - Classifier message category and source channel columns on `sms_messages`
     * - `ignored_account_references` table for accounts explicitly marked as not belonging to the user
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. accounts extensions
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `ownership_status` TEXT NOT NULL DEFAULT 'CONFIRMED'")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `is_auto_created` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `canonical_institution_key` TEXT")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `available_credit_limit_minor` INTEGER")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `credit_card_outstanding_minor` INTEGER")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `loan_original_principal_minor` INTEGER")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `loan_interest_rate_bps` INTEGER")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `loan_emi_amount_minor` INTEGER")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `loan_emi_day` INTEGER")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_accounts_canonical_inst_mask` ON `accounts` (`canonical_institution_key`, `masked_number`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_accounts_ownership_status` ON `accounts` (`ownership_status`)",
            )

            // 2. transactions extensions
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `counterparty_name` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `matched_contact_name` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `upi_narration` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `user_note` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `principal_minor` INTEGER")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `interest_minor` INTEGER")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `detected_account_hint` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `message_category` TEXT")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transactions_source_type` ON `transactions` (`source_type`)",
            )

            // 3. sms_messages extensions
            db.execSQL("ALTER TABLE `sms_messages` ADD COLUMN `message_category` TEXT")
            db.execSQL("ALTER TABLE `sms_messages` ADD COLUMN `source_channel` TEXT NOT NULL DEFAULT 'SMS_INBOX'")

            // 4. ignored_account_references
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ignored_account_references` (
                    `id` TEXT NOT NULL,
                    `canonical_institution_key` TEXT,
                    `masked_number` TEXT,
                    `account_type` TEXT NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_ignored_account_refs_inst_mask_type` ON `ignored_account_references` (`canonical_institution_key`, `masked_number`, `account_type`)",
            )
        }
    }

    /**
     * Non-destructive Schema v3 -> v4 migration.
     * Adds `financial_obligations` for utility/EMI/CC/insurance/subscription due reminders.
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `financial_obligations` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `due_date_local` TEXT NOT NULL,
                    `account_id` TEXT,
                    `linked_transaction_id` TEXT,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    `paid_at_epoch_ms` INTEGER,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`linked_transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_obligations_status_due` ON `financial_obligations` (`status`, `due_date_local`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_obligations_kind` ON `financial_obligations` (`kind`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_obligations_account_id` ON `financial_obligations` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_financial_obligations_linked_txn` ON `financial_obligations` (`linked_transaction_id`)",
            )
        }
    }

    /**
     * Non-destructive Schema v4 -> v5 migration.
     * Adds account/investment wealth modelling while preserving all existing financial data:
     * - `custom_account_types` registry (user-defined types separate from system AccountType)
     * - `loan_kind` + `custom_account_type_id` on `accounts`
     * - Deposit terms (FD/RD), retirement scheme details (incl. NPS PRAN field),
     *   investment holdings, holding valuations (with provenance), SIP schedules,
     *   F&O positions and trades
     *
     * SIP is modelled as a schedule table, not an AccountType. PRAN is a field on
     * retirement_scheme_details, not a separate account type.
     */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `custom_account_types` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `account_group` TEXT NOT NULL,
                    `asset_liability_kind` TEXT NOT NULL,
                    `icon_key` TEXT NOT NULL,
                    `color_token` TEXT NOT NULL,
                    `parent_type_id` TEXT,
                    `is_system_default` INTEGER NOT NULL,
                    `is_archived` INTEGER NOT NULL,
                    `sort_order` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_custom_account_types_name` ON `custom_account_types` (`name`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_custom_account_types_archived` ON `custom_account_types` (`is_archived`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_custom_account_types_parent` ON `custom_account_types` (`parent_type_id`)",
            )

            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `loan_kind` TEXT")
            db.execSQL("ALTER TABLE `accounts` ADD COLUMN `custom_account_type_id` TEXT")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_accounts_custom_type` ON `accounts` (`custom_account_type_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `deposit_terms` (
                    `account_id` TEXT NOT NULL,
                    `principal_minor` INTEGER NOT NULL,
                    `interest_rate_bps` INTEGER,
                    `start_date_local` TEXT,
                    `maturity_date_local` TEXT,
                    `compounding` TEXT NOT NULL,
                    `rd_installment_minor` INTEGER,
                    `bank_name` TEXT,
                    `notes` TEXT,
                    `currency_code` TEXT NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`account_id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_deposit_terms_account` ON `deposit_terms` (`account_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `retirement_scheme_details` (
                    `account_id` TEXT NOT NULL,
                    `scheme_account_number` TEXT,
                    `employer_name` TEXT,
                    `contribution_day` INTEGER,
                    `notes` TEXT,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`account_id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_retirement_scheme_account` ON `retirement_scheme_details` (`account_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `investment_holdings` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `instrument_kind` TEXT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `symbol_or_isin` TEXT,
                    `folio_or_demat_ref` TEXT,
                    `quantity_micro` INTEGER NOT NULL,
                    `cost_basis_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `is_archived` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_investment_holdings_account` ON `investment_holdings` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_investment_holdings_archived` ON `investment_holdings` (`is_archived`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `holding_valuations` (
                    `id` TEXT NOT NULL,
                    `holding_id` TEXT NOT NULL,
                    `as_of_epoch_ms` INTEGER NOT NULL,
                    `value_minor` INTEGER NOT NULL,
                    `unit_price_minor` INTEGER,
                    `source` TEXT NOT NULL,
                    `notes` TEXT,
                    `currency_code` TEXT NOT NULL,
                    `recorded_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`holding_id`) REFERENCES `investment_holdings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_holding_valuations_holding_asof` ON `holding_valuations` (`holding_id` ASC, `as_of_epoch_ms` DESC)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sip_schedules` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `holding_id` TEXT,
                    `amount_minor` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `cadence` TEXT NOT NULL,
                    `day_of_period` INTEGER,
                    `next_due_date_local` TEXT,
                    `status` TEXT NOT NULL,
                    `funding_account_id` TEXT,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`holding_id`) REFERENCES `investment_holdings`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`funding_account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sip_schedules_account` ON `sip_schedules` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sip_schedules_holding` ON `sip_schedules` (`holding_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sip_schedules_status` ON `sip_schedules` (`status`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_sip_schedules_funding` ON `sip_schedules` (`funding_account_id`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `fno_positions` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `underlying_symbol` TEXT NOT NULL,
                    `instrument_label` TEXT NOT NULL,
                    `quantity` INTEGER NOT NULL,
                    `average_price_minor` INTEGER NOT NULL,
                    `margin_blocked_minor` INTEGER,
                    `status` TEXT NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `opened_at_epoch_ms` INTEGER NOT NULL,
                    `closed_at_epoch_ms` INTEGER,
                    `notes` TEXT,
                    `updated_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_positions_account` ON `fno_positions` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_positions_status` ON `fno_positions` (`status`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `fno_trades` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `position_id` TEXT,
                    `trade_side` TEXT NOT NULL,
                    `underlying_symbol` TEXT NOT NULL,
                    `instrument_label` TEXT NOT NULL,
                    `quantity` INTEGER NOT NULL,
                    `price_minor` INTEGER NOT NULL,
                    `brokerage_minor` INTEGER NOT NULL,
                    `charges_minor` INTEGER NOT NULL,
                    `realized_pnl_minor` INTEGER,
                    `traded_at_epoch_ms` INTEGER NOT NULL,
                    `currency_code` TEXT NOT NULL,
                    `linked_transaction_id` TEXT,
                    `notes` TEXT,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`position_id`) REFERENCES `fno_positions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                    FOREIGN KEY(`linked_transaction_id`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_trades_account` ON `fno_trades` (`account_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_trades_position` ON `fno_trades` (`position_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_trades_linked_txn` ON `fno_trades` (`linked_transaction_id`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_fno_trades_traded_at` ON `fno_trades` (`traded_at_epoch_ms`)",
            )
        }
    }

    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `source_app_code` TEXT")
        }
    }

    /**
     * Schema v6 -> v7:
     * Adds explicit payment-source eligibility on custom account types.
     * Existing rows default to ineligible (0) — never inferred from name.
     */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `custom_account_types` ADD COLUMN `is_payment_source_eligible` INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
    )
}
