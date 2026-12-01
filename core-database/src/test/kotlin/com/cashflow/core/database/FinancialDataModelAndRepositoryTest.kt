package com.cashflow.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.entity.AccountEntity
import com.cashflow.core.database.entity.MerchantAliasEntity
import com.cashflow.core.database.entity.MerchantEntity
import com.cashflow.core.database.entity.PendingClarificationEntity
import com.cashflow.core.database.entity.RecurringPaymentPatternEntity
import com.cashflow.core.database.entity.SmsMessageEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.database.entity.TransactionEntity
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomBackupMetadataRepository
import com.cashflow.core.database.repository.RoomBalanceSnapshotRepository
import com.cashflow.core.database.repository.RoomBudgetGoalRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomSmsAuditRepository
import com.cashflow.core.database.repository.RoomSubscriptionRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.repository.RoomUserSecurityRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.logging.NoOpSafeLogger
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BackupMetadataRecord
import com.cashflow.core.model.BackupOperationType
import com.cashflow.core.model.BackupVerificationStatus
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.ClarificationChannel
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.SmsProcessingHistoryRecord
import com.cashflow.core.model.SmsProcessingStatus
import com.cashflow.core.model.SmsProcessingTriggerSource
import com.cashflow.core.model.SmsRetentionState
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.UserSecurityProfile
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FinancialDataModelAndRepositoryTest {

    private lateinit var database: CashFlowDatabase
    private val now = 1_764_556_800_000L

    private lateinit var userSecurityRepo: RoomUserSecurityRepository
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var smsRepo: RoomSmsAuditRepository
    private lateinit var txnRepo: RoomTransactionRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var subscriptionRepo: RoomSubscriptionRepository
    private lateinit var budgetGoalRepo: RoomBudgetGoalRepository
    private lateinit var balanceSnapshotRepo: RoomBalanceSnapshotRepository
    private lateinit var backupMetadataRepo: RoomBackupMetadataRepository
    private lateinit var seeder: DatabaseSeeder

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SqlCipherDatabaseFactory(NoOpSafeLogger).hardeningCallback(isSqlCipher = false))
            .build()

        userSecurityRepo = RoomUserSecurityRepository { database }
        accountRepo = RoomAccountRepository { database }
        categoryRepo = RoomCategoryRepository { database }
        merchantRepo = RoomMerchantRepository { database }
        smsRepo = RoomSmsAuditRepository { database }
        txnRepo = RoomTransactionRepository { database }
        clarificationRepo = RoomClarificationRepository { database }
        subscriptionRepo = RoomSubscriptionRepository { database }
        budgetGoalRepo = RoomBudgetGoalRepository { database }
        balanceSnapshotRepo = RoomBalanceSnapshotRepository { database }
        backupMetadataRepo = RoomBackupMetadataRepository { database }
        seeder = DatabaseSeeder(wallClock = object : WallClock {
            override fun nowEpochMs(): Long = now
        })
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `seeder is idempotent, populates categories and Indian merchants, and flags aggregators`() = runTest {
        seeder.seedIfNeeded(database, now)
        val catCountFirst = database.transactionCategoryDao().count()
        val merchCountFirst = database.merchantDao().count()
        val aliasCountFirst = database.merchantAliasDao().count()

        assertThat(catCountFirst).isAtLeast(20)
        assertThat(merchCountFirst).isAtLeast(25)
        assertThat(aliasCountFirst).isAtLeast(30)

        // Verify required Indian merchants & category links
        val swiggy = merchantRepo.findByCanonicalName("Swiggy")
        assertThat(swiggy).isNotNull()
        assertThat(swiggy!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_FOOD_DINING)
        assertThat(merchantRepo.findByCanonicalName("Zomato")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_FOOD_DINING)
        assertThat(merchantRepo.findByCanonicalName("Uber")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_TRANSPORTATION)
        assertThat(merchantRepo.findByCanonicalName("Ola")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_TRANSPORTATION)
        assertThat(merchantRepo.findByCanonicalName("Amazon")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_SHOPPING)
        assertThat(merchantRepo.findByCanonicalName("Flipkart")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_SHOPPING)
        assertThat(merchantRepo.findByCanonicalName("Netflix")!!.isSubscriptionCandidate).isTrue()
        assertThat(merchantRepo.findByCanonicalName("Spotify")!!.isSubscriptionCandidate).isTrue()
        assertThat(merchantRepo.findByCanonicalName("YouTube Premium")!!.isSubscriptionCandidate).isTrue()
        assertThat(merchantRepo.findByCanonicalName("Amazon Prime")!!.isSubscriptionCandidate).isTrue()
        assertThat(merchantRepo.findByCanonicalName("Jio")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_BILLS_UTILITIES)
        assertThat(merchantRepo.findByCanonicalName("Airtel")!!.defaultCategoryId).isEqualTo(DatabaseSeeder.CAT_BILLS_UTILITIES)

        // Verify payment aggregators are flagged to block blind auto-categorization
        val razorpay = merchantRepo.findByCanonicalName("Razorpay")
        assertThat(razorpay).isNotNull()
        assertThat(razorpay!!.isAggregator).isTrue()
        assertThat(razorpay.defaultCategoryId).isNull()

        // Customize a category name, re-seed, and confirm idempotency + preservation of customization
        val editedFood = categoryRepo.getById(DatabaseSeeder.CAT_FOOD_DINING)!!.copy(name = "Dining Out")
        categoryRepo.upsert(editedFood)

        seeder.seedIfNeeded(database, now + 60_000L)
        assertThat(database.transactionCategoryDao().count()).isEqualTo(catCountFirst)
        assertThat(database.merchantDao().count()).isEqualTo(merchCountFirst)
        assertThat(database.merchantAliasDao().count()).isEqualTo(aliasCountFirst)
        assertThat(categoryRepo.getById(DatabaseSeeder.CAT_FOOD_DINING)!!.name).isEqualTo("Dining Out")
    }

    @Test
    fun `full CRUD across all repositories, query filtering, transfer linking, and SMS snippet purge work cleanly`() = runTest {
        seeder.seedIfNeeded(database, now)

        // 1. UserSecurityProfile
        val secProfile = UserSecurityProfile(
            pinVerifierHash = ByteArray(32) { 0x11 },
            pinSalt = ByteArray(32) { 0x22 },
            kdfMemoryKib = 49152,
            kdfIterations = 3,
            kdfParallelism = 1,
            biometricEnabled = true,
            recoveryKeyConfigured = true,
            intakePublicKeySpki = ByteArray(16) { 0x33 },
            wrappedIntakePrivateKey = ByteArray(24) { 0x44 },
            updatedAtEpochMs = now,
        )
        userSecurityRepo.upsertProfile(secProfile)
        assertThat(userSecurityRepo.getProfile()).isEqualTo(secProfile)

        // 2. Accounts
        val hdfc = Account(
            id = "acc_hdfc",
            name = "HDFC Savings ••1234",
            accountType = AccountType.SAVINGS,
            institutionName = "HDFC Bank",
            maskedNumber = "1234",
            openingBalanceMinor = 5_000_000L,
            calculatedBalanceMinor = 5_000_000L,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val iciciCard = Account(
            id = "acc_icici_cc",
            name = "ICICI Coral ••9876",
            accountType = AccountType.CREDIT_CARD,
            institutionName = "ICICI Bank",
            maskedNumber = "9876",
            creditLimitMinor = 20_000_000L,
            billingCycleDay = 15,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        accountRepo.upsert(hdfc)
        accountRepo.upsert(iciciCard)
        assertThat(accountRepo.findByInstitutionAndMask("HDFC Bank", "1234", AccountType.SAVINGS)?.id)
            .isEqualTo("acc_hdfc")

        // 3. MerchantRule priority ordering + hit count
        val lowPriority = MerchantRule(
            id = "rule_1",
            ruleName = "Seeded Swiggy",
            matchField = MerchantRuleMatchField.MERCHANT_NORMALIZED,
            matchOperator = MerchantRuleMatchOperator.CONTAINS,
            matchPattern = "swiggy",
            targetMerchantId = "merch_swiggy",
            targetCategoryId = DatabaseSeeder.CAT_FOOD_DINING,
            priority = 50,
            isUserCreated = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val highPriority = lowPriority.copy(
            id = "rule_2",
            ruleName = "User Swiggy Instamart",
            matchPattern = "swiggy instamart",
            targetCategoryId = DatabaseSeeder.CAT_GROCERIES,
            priority = 200,
            isUserCreated = true,
        )
        merchantRepo.upsertRule(lowPriority)
        merchantRepo.upsertRule(highPriority)
        merchantRepo.incrementRuleHitCount("rule_2", now + 1_000L)
        val orderedRules = merchantRepo.getEnabledRulesOrderedByPriority()
        assertThat(orderedRules.map { it.id }).containsExactly("rule_2", "rule_1").inOrder()
        assertThat(orderedRules.first().hitCount).isEqualTo(1)

        // 4. SMS minimal redacted retention + processing history + purge
        val sms = SmsMessageRecord(
            id = "sms_1",
            androidSmsId = 1001L,
            senderAddress = "HDFCBK",
            maskedAccountSuffix = "1234",
            receivedAtEpochMs = now,
            bodySha256 = "a".repeat(64),
            redactedSnippet = "Rs.350.00 debited from A/c XX1234 to SWIGGY",
            retentionState = SmsRetentionState.REDACTED,
            classificationOutcome = SmsClassificationOutcome.TRANSACTION,
            createdAtEpochMs = now,
        )
        smsRepo.insertMessage(sms)
        assertThat(smsRepo.existsByAndroidSmsId(1001L)).isTrue()
        smsRepo.insertProcessingHistory(
            SmsProcessingHistoryRecord(
                id = "hist_1",
                smsMessageId = "sms_1",
                processingRunId = "run_1",
                triggerSource = SmsProcessingTriggerSource.REALTIME_BROADCAST,
                parserRuleId = "IN_HDFC_UPI_DEBIT_V1",
                parserVersion = 1,
                status = SmsProcessingStatus.PARSED,
                extractedTxnCount = 1,
                confidenceScore = 95,
                processedAtEpochMs = now,
            ),
        )
        assertThat(smsRepo.getProcessingHistoryForSms("sms_1")).hasSize(1)
        assertThat(smsRepo.purgeRedactedSnippets()).isEqualTo(1)
        val purgedSms = smsRepo.getById("sms_1")!!
        assertThat(purgedSms.redactedSnippet).isNull()
        assertThat(purgedSms.retentionState).isEqualTo(SmsRetentionState.PURGED)
        assertThat(purgedSms.bodySha256).isEqualTo("a".repeat(64))

        // 5. Subscription & RecurringPaymentPattern
        val netflixSub = Subscription(
            id = "sub_netflix",
            name = "Netflix Standard",
            merchantId = "merch_netflix",
            categoryId = DatabaseSeeder.CAT_SUBSCRIPTIONS,
            accountId = "acc_icici_cc",
            amountMinor = 49_900L,
            billingCycle = BillingCycle.MONTHLY,
            status = SubscriptionStatus.ACTIVE,
            startDateLocal = "2026-01-05",
            nextDueDateLocal = "2026-12-05",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        subscriptionRepo.upsertSubscription(netflixSub)
        subscriptionRepo.upsertPattern(
            RecurringPaymentPattern(
                id = "pat_1",
                clusterKey = "merch_netflix_monthly",
                merchantId = "merch_netflix",
                normalizedDescriptor = "netflix",
                accountId = "acc_icici_cc",
                detectedCadence = BillingCycle.MONTHLY,
                intervalDaysMedian = 30,
                intervalJitterDays = 1,
                expectedAmountMinor = 49_900L,
                occurrenceCount = 4,
                sampleTransactionIds = listOf("txn_1"),
                firstSeenAtEpochMs = now - 90L * 86_400_000L,
                lastSeenAtEpochMs = now,
                nextExpectedDateLocal = "2027-01-05",
                approvalStatus = RecurringApprovalStatus.APPROVED,
                promotedSubscriptionId = "sub_netflix",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        assertThat(subscriptionRepo.findPatternByClusterKey("merch_netflix_monthly")?.sampleTransactionIds)
            .containsExactly("txn_1")

        // 6. Transactions, Filtering, Bidirectional Transfer Linking, Pending Clarification
        val swiggyTxn = FinancialTransaction(
            id = "txn_1",
            amountMinor = 35_000L,
            transactionType = TransactionType.EXPENSE,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = "2026-12-01",
            accountId = "acc_hdfc",
            merchantId = "merch_swiggy",
            rawMerchantText = "SWIGGY BANGALORE",
            categoryId = DatabaseSeeder.CAT_FOOD_DINING,
            referenceNumber = "UTR123456789",
            sourceSmsId = "sms_1",
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 94,
            verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
            dedupFingerprint = "fp_swiggy_1",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val transferDebit = FinancialTransaction(
            id = "txn_tr_out",
            amountMinor = 250_000L,
            transactionType = TransactionType.INTERNAL_TRANSFER,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now + 2_000L,
            localDate = "2026-12-01",
            accountId = "acc_hdfc",
            counterpartyAccountId = "acc_icici_cc",
            categoryId = DatabaseSeeder.CAT_INTERNAL_TRANSFER,
            sourceType = TransactionSourceType.SMS_AUTO,
            confidenceLevel = ConfidenceLevel.MEDIUM,
            confidenceScore = 72,
            verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
            dedupFingerprint = "fp_tr_out",
            isExcludedFromTotals = false,
            createdAtEpochMs = now + 2_000L,
            updatedAtEpochMs = now + 2_000L,
        )
        val transferCredit = transferDebit.copy(
            id = "txn_tr_in",
            direction = TransactionDirection.CREDIT,
            accountId = "acc_icici_cc",
            counterpartyAccountId = "acc_hdfc",
            dedupFingerprint = "fp_tr_in",
        )
        txnRepo.upsert(swiggyTxn)
        txnRepo.upsert(transferDebit)
        txnRepo.upsert(transferCredit)

        // Link transfer legs atomically & exclude from totals
        txnRepo.linkTransactions("txn_tr_out", "txn_tr_in", excludeFromTotals = true, updatedAtEpochMs = now + 5_000L)
        assertThat(txnRepo.getById("txn_tr_out")!!.linkedTransactionId).isEqualTo("txn_tr_in")
        assertThat(txnRepo.getById("txn_tr_in")!!.linkedTransactionId).isEqualTo("txn_tr_out")
        assertThat(txnRepo.getById("txn_tr_out")!!.isExcludedFromTotals).isTrue()

        // Filtered query excluding transfers & searching by UTR
        val filtered = txnRepo.observeTransactions(
            TransactionQueryFilter(
                accountId = "acc_hdfc",
                includeExcludedFromTotals = false,
                searchQuery = "UTR1234",
            ),
        ).first()
        assertThat(filtered.map { it.id }).containsExactly("txn_1")

        // Pending clarification
        clarificationRepo.upsert(
            PendingClarification(
                id = "clar_1",
                transactionId = "txn_tr_out",
                promptReason = ClarificationPromptReason.AMBIGUOUS_TRANSFER,
                suggestedCategoryIds = listOf(DatabaseSeeder.CAT_INTERNAL_TRANSFER, DatabaseSeeder.CAT_CC_SETTLEMENT),
                status = ClarificationStatus.OPEN,
                interactionChannel = ClarificationChannel.SMART_POPUP,
                createdAtEpochMs = now,
            ),
        )
        assertThat(clarificationRepo.observeOpenCount().first()).isEqualTo(1)
        assertThat(clarificationRepo.getByTransactionId("txn_tr_out")!!.suggestedCategoryIds)
            .containsExactly(DatabaseSeeder.CAT_INTERNAL_TRANSFER, DatabaseSeeder.CAT_CC_SETTLEMENT)
            .inOrder()

        // 7. Budget, Goal, BalanceSnapshot, BackupMetadata
        budgetGoalRepo.upsertBudget(
            Budget(
                id = "bud_1",
                name = "Monthly Food",
                categoryId = DatabaseSeeder.CAT_FOOD_DINING,
                periodType = BudgetPeriodType.MONTHLY,
                limitAmountMinor = 1_500_000L,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        budgetGoalRepo.upsertGoal(
            FinancialGoal(
                id = "goal_1",
                name = "Emergency Fund",
                targetAmountMinor = 50_000_000L,
                currentAmountMinor = 12_500_000L,
                linkedAccountId = "acc_hdfc",
                status = FinancialGoalStatus.ACTIVE,
                iconKey = "shield",
                colorToken = "emerald",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        balanceSnapshotRepo.insert(
            BalanceSnapshot(
                id = "snap_1",
                accountId = "acc_hdfc",
                reportedBalanceMinor = 4_965_000L,
                calculatedBalanceAtTimeMinor = 4_965_000L,
                source = BalanceSnapshotSource.SMS_REPORTED,
                sourceSmsId = "sms_1",
                recordedAtEpochMs = now,
            ),
        )
        backupMetadataRepo.insert(
            BackupMetadataRecord(
                id = "bk_1",
                operationType = BackupOperationType.ENCRYPTED_BACKUP_EXPORT,
                fileDisplayName = "cashflow_2026_12_01.cfbk",
                fileSha256 = "b".repeat(64),
                recordCountSummaryJson = """{"txns":3,"accounts":2}""",
                verificationStatus = BackupVerificationStatus.VERIFIED,
                createdAtEpochMs = now,
            ),
        )

        assertThat(budgetGoalRepo.observeActiveBudgets().first()).hasSize(1)
        assertThat(budgetGoalRepo.observeGoals(FinancialGoalStatus.ACTIVE).first()).hasSize(1)
        assertThat(balanceSnapshotRepo.getLatestForAccount("acc_hdfc")?.discrepancyMinor).isEqualTo(0L)
        assertThat(backupMetadataRepo.getLatest()?.verificationStatus).isEqualTo(BackupVerificationStatus.VERIFIED)
    }

    @Test
    fun `enforces foreign key RESTRICT, CASCADE, SET_NULL and unique constraints`() = runTest {
        seeder.seedIfNeeded(database, now)

        val acc = AccountEntity(
            id = "acc_fk",
            name = "SBI ••4321",
            accountType = AccountType.SAVINGS,
            institutionName = "SBI",
            maskedNumber = "4321",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        database.accountDao().insert(acc)

        // Unique constraint on accounts (institution_name, masked_number, account_type)
        assertConstraintViolation {
            database.accountDao().insert(acc.copy(id = "acc_fk_dup", name = "Duplicate SBI"))
        }

        // Unique constraint on transaction_categories (name, kind)
        assertConstraintViolation {
            database.transactionCategoryDao().insert(
                TransactionCategoryEntity(
                    id = "cat_dup",
                    name = "Food & Dining",
                    kind = CategoryKind.EXPENSE,
                    iconKey = "x",
                    colorToken = "x",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
        }

        // Case-insensitive unique constraint on merchants (canonical_name COLLATE NOCASE)
        assertConstraintViolation {
            database.merchantDao().insert(
                MerchantEntity(
                    id = "merch_swiggy_dup",
                    canonicalName = "swiggy",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
        }

        // Unique constraint on merchant_aliases (normalized_alias)
        assertConstraintViolation {
            database.merchantAliasDao().insert(
                MerchantAliasEntity(
                    id = "alias_dup",
                    merchantId = "merch_swiggy",
                    rawAlias = "SWIGGY DUP",
                    normalizedAlias = "swiggy",
                    matchType = MerchantAliasMatchType.EXACT,
                    source = MerchantAliasSource.USER_LEARNED,
                    createdAtEpochMs = now,
                ),
            )
        }

        // Unique constraint on sms_messages (sender_address, body_sha256, received_minute_bucket)
        val sms = SmsMessageEntity(
            id = "sms_fk",
            senderAddress = "SBIBNK",
            receivedAtEpochMs = now,
            receivedMinuteBucket = now / 60_000L,
            bodySha256 = "c".repeat(64),
            classificationOutcome = SmsClassificationOutcome.TRANSACTION,
            createdAtEpochMs = now,
        )
        database.smsMessageDao().insert(sms)
        assertConstraintViolation {
            database.smsMessageDao().insert(sms.copy(id = "sms_fk_dup"))
        }

        // FK check: transaction referencing non-existent account fails
        assertConstraintViolation {
            database.transactionDao().insert(
                TransactionEntity(
                    id = "txn_bad_fk",
                    amountMinor = 10_000L,
                    transactionType = TransactionType.EXPENSE,
                    direction = TransactionDirection.DEBIT,
                    occurredAtEpochMs = now,
                    localDate = "2026-12-01",
                    accountId = "non_existent_account",
                    sourceType = TransactionSourceType.MANUAL,
                    confidenceLevel = ConfidenceLevel.HIGH,
                    confidenceScore = 100,
                    verificationStatus = VerificationStatus.MANUALLY_ENTERED,
                    dedupFingerprint = "fp_bad",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
        }

        // Insert valid transaction + clarification + SMS processing history
        database.transactionDao().insert(
            TransactionEntity(
                id = "txn_valid",
                amountMinor = 25_000L,
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                occurredAtEpochMs = now,
                localDate = "2026-12-01",
                accountId = "acc_fk",
                sourceSmsId = "sms_fk",
                sourceType = TransactionSourceType.SMS_AUTO,
                confidenceLevel = ConfidenceLevel.LOW,
                confidenceScore = 40,
                verificationStatus = VerificationStatus.PENDING_CLARIFICATION,
                dedupFingerprint = "fp_valid",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        database.pendingClarificationDao().insert(
            PendingClarificationEntity(
                id = "clar_fk",
                transactionId = "txn_valid",
                promptReason = ClarificationPromptReason.UNKNOWN_MERCHANT,
                createdAtEpochMs = now,
            ),
        )
        smsRepo.insertProcessingHistory(
            SmsProcessingHistoryRecord(
                id = "hist_fk",
                smsMessageId = "sms_fk",
                processingRunId = "run_fk",
                triggerSource = SmsProcessingTriggerSource.MANUAL_REPARSE,
                parserVersion = 1,
                status = SmsProcessingStatus.PARSED,
                processedAtEpochMs = now,
            ),
        )

        // Unique constraint on pending_clarifications (transaction_id)
        assertConstraintViolation {
            database.pendingClarificationDao().insert(
                PendingClarificationEntity(
                    id = "clar_fk_dup",
                    transactionId = "txn_valid",
                    promptReason = ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY,
                    createdAtEpochMs = now,
                ),
            )
        }

        // Unique constraint on recurring_payment_patterns (cluster_key)
        val pattern = RecurringPaymentPatternEntity(
            id = "pat_fk",
            clusterKey = "unique_cluster_1",
            normalizedDescriptor = "spotify",
            detectedCadence = BillingCycle.MONTHLY,
            intervalDaysMedian = 30,
            intervalJitterDays = 1,
            expectedAmountMinor = 11_900L,
            occurrenceCount = 3,
            firstSeenAtEpochMs = now,
            lastSeenAtEpochMs = now,
            nextExpectedDateLocal = "2027-01-01",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        database.recurringPaymentPatternDao().insert(pattern)
        assertConstraintViolation {
            database.recurringPaymentPatternDao().insert(pattern.copy(id = "pat_fk_dup"))
        }

        // ON DELETE RESTRICT prevents deleting account while referenced by transaction
        assertConstraintViolation {
            database.accountDao().deleteById("acc_fk")
        }

        // Deleting sms_messages cascades sms_processing_history and SET NULLs transactions.source_sms_id
        database.smsMessageDao().deleteById("sms_fk")
        assertThat(database.smsProcessingHistoryDao().getForSmsMessage("sms_fk")).isEmpty()
        assertThat(database.transactionDao().getById("txn_valid")?.sourceSmsId).isNull()

        // Deleting transaction cascades to pending_clarifications
        database.transactionDao().deleteById("txn_valid")
        assertThat(database.pendingClarificationDao().getByTransactionId("txn_valid")).isNull()

        // Now account can be deleted cleanly
        database.accountDao().deleteById("acc_fk")
        assertThat(database.accountDao().getById("acc_fk")).isNull()
    }

    private suspend inline fun assertConstraintViolation(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected SQLiteConstraintException to be thrown")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }
    }
}
