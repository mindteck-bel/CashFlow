package com.cashflow.feature.transactions

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.repository.RoomAccountRepository
import com.cashflow.core.database.repository.RoomCustomAccountTypeRepository
import com.cashflow.core.database.repository.RoomCategoryRepository
import com.cashflow.core.database.repository.RoomClarificationRepository
import com.cashflow.core.database.repository.RoomMerchantRepository
import com.cashflow.core.database.repository.RoomTransactionRepository
import com.cashflow.core.database.seed.DatabaseSeeder
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.intelligence.MerchantLearningEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.time.WallClock
import com.cashflow.feature.transactions.domain.CategoryAndMerchantManagementUseCase
import com.cashflow.feature.transactions.domain.ManualTransactionInput
import com.cashflow.feature.transactions.domain.TransactionManagementUseCase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TransactionManagementTest {

    private lateinit var db: CashFlowDatabase
    private lateinit var accountRepo: RoomAccountRepository
    private lateinit var customTypeRepo: RoomCustomAccountTypeRepository
    private lateinit var categoryRepo: RoomCategoryRepository
    private lateinit var merchantRepo: RoomMerchantRepository
    private lateinit var transactionRepo: RoomTransactionRepository
    private lateinit var clarificationRepo: RoomClarificationRepository
    private lateinit var txnUseCase: TransactionManagementUseCase
    private lateinit var catalogUseCase: CategoryAndMerchantManagementUseCase
    private val clock = object : WallClock {
        override fun nowEpochMs(): Long = 1_764_500_000_000L
    }

    @Before
    fun setup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CashFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder(clock).seedIfNeeded(db, clock.nowEpochMs())

        accountRepo = RoomAccountRepository { db }
        customTypeRepo = RoomCustomAccountTypeRepository { db }
        categoryRepo = RoomCategoryRepository { db }
        merchantRepo = RoomMerchantRepository { db }
        transactionRepo = RoomTransactionRepository { db }
        clarificationRepo = RoomClarificationRepository { db }
        val learningEngine = MerchantLearningEngine(merchantRepo, clock)

        txnUseCase = TransactionManagementUseCase(
            transactionRepository = transactionRepo,
            accountRepository = accountRepo,
            customAccountTypeRepository = customTypeRepo,
            merchantRepository = merchantRepo,
            clarificationRepository = clarificationRepo,
            merchantLearningEngine = learningEngine,
            wallClock = clock,
        )
        catalogUseCase = CategoryAndMerchantManagementUseCase(
            categoryRepository = categoryRepo,
            merchantRepository = merchantRepo,
            merchantLearningEngine = learningEngine,
            wallClock = clock,
        )

        accountRepo.upsert(
            Account(
                id = "acc_hdfc",
                name = "HDFC Savings",
                accountType = AccountType.SAVINGS,
                institutionName = "HDFC Bank",
                maskedNumber = "1234",
                currency = CurrencyCode.INR,
                openingBalanceMinor = 100_000_00L,
                calculatedBalanceMinor = 100_000_00L,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )
        accountRepo.upsert(
            Account(
                id = "acc_icici",
                name = "ICICI Salary",
                accountType = AccountType.SALARY,
                institutionName = "ICICI Bank",
                maskedNumber = "5678",
                currency = CurrencyCode.INR,
                openingBalanceMinor = 50_000_00L,
                calculatedBalanceMinor = 50_000_00L,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun manualCrud_updatesAccountBalancesAndFinancialTotalsConsistently() = runTest {
        val created = txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "1249.50",
                accountId = "acc_hdfc",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "2026-12-01",
                categoryId = "cat_food_dining",
                merchantOrRecipient = "Blue Tokai",
                description = "Morning coffee",
                referenceNumber = "UTR998877",
                rememberMerchantRule = true,
            ),
        )
        assertThat(created).isInstanceOf(AppResult.Success::class.java)
        val txn = (created as AppResult.Success).value
        assertThat(txn.amountMinor).isEqualTo(124_950L)
        assertThat(txn.verificationStatus).isEqualTo(VerificationStatus.MANUALLY_ENTERED)
        assertThat(accountRepo.getById("acc_hdfc")!!.calculatedBalanceMinor).isEqualTo(100_000_00L - 124_950L)

        // Edit amount & move account -> old account restored, new account debited, status becomes USER_VERIFIED
        val updated = txnUseCase.updateTransaction(
            transactionId = txn.id,
            input = ManualTransactionInput(
                amountInput = "2000.00",
                accountId = "acc_icici",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "2026-12-01",
                categoryId = "cat_groceries",
                merchantOrRecipient = "Blue Tokai Roasters",
                description = "Beans pack",
                referenceNumber = "UTR998877",
            ),
        )
        assertThat(updated).isInstanceOf(AppResult.Success::class.java)
        val edited = (updated as AppResult.Success).value
        assertThat(edited.verificationStatus).isEqualTo(VerificationStatus.USER_VERIFIED)
        assertThat(accountRepo.getById("acc_hdfc")!!.calculatedBalanceMinor).isEqualTo(100_000_00L)
        assertThat(accountRepo.getById("acc_icici")!!.calculatedBalanceMinor).isEqualTo(50_000_00L - 200_000L)

        val summaryBeforeDelete = FinancialSummaryCalculator.summarize(
            transactionRepo.observeTransactions(TransactionQueryFilter()).first(),
        )
        assertThat(summaryBeforeDelete.netExpenses.amountMinor).isEqualTo(200_000L)

        // Delete restores balance & zeroes financial totals
        assertThat(txnUseCase.deleteTransaction(txn.id)).isTrue()
        assertThat(accountRepo.getById("acc_icici")!!.calculatedBalanceMinor).isEqualTo(50_000_00L)
        val summaryAfterDelete = FinancialSummaryCalculator.summarize(
            transactionRepo.observeTransactions(TransactionQueryFilter()).first(),
        )
        assertThat(summaryAfterDelete.netExpenses.amountMinor).isEqualTo(0L)
    }

    @Test
    fun searchMultiFacetFiltering_dateGroupingAndDuplicateDetection() = runTest {
        val t1 = (txnUseCase.createManualTransaction(
            ManualTransactionInput("350.00", "acc_hdfc", TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-12-01", "cat_food_dining", "Swiggy", "Lunch", "REF001"),
        ) as AppResult.Success).value
        val t2 = (txnUseCase.createManualTransaction(
            ManualTransactionInput("350.00", "acc_hdfc", TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-12-01", "cat_food_dining", "Swiggy", "Lunch dup", "REF002"),
        ) as AppResult.Success).value
        txnUseCase.createManualTransaction(
            ManualTransactionInput("85000.00", "acc_icici", TransactionType.INCOME, TransactionDirection.CREDIT, "2026-11-30", DatabaseSeeder.CAT_SALARY, "Mindteck Payroll", "Nov Salary", "SAL1126"),
        )

        val all = transactionRepo.observeTransactions(TransactionQueryFilter()).first()
        val grouped = TransactionManagementUseCase.groupByDate(all)
        assertThat(grouped.map { it.localDate }).containsExactly("2026-12-01", "2026-11-30").inOrder()
        assertThat(grouped.first().transactions).hasSize(2)

        // Duplicate detection flags t1 and t2 (same account, amount, direction, within 120s)
        val dupIds = TransactionManagementUseCase.detectPossibleDuplicateIds(all)
        assertThat(dupIds).containsAtLeast(t1.id, t2.id)

        // Multi-facet search + account + type + date + amount bounds
        val salaryFilter = transactionRepo.observeTransactions(
            TransactionQueryFilter(
                searchQuery = "Mindteck",
                accountId = "acc_icici",
                transactionTypes = setOf(TransactionType.INCOME),
                fromLocalDate = "2026-11-01",
                toLocalDate = "2026-11-30",
                minAmountMinor = 50_000_00L,
                maxAmountMinor = 90_000_00L,
            ),
        ).first()
        assertThat(salaryFilter).hasSize(1)
        assertThat(salaryFilter.first().referenceNumber).isEqualTo("SAL1126")
    }

    @Test
    fun customCategories_createRenameDeleteAndProtectSystemDefaults() = runTest {
        val created = catalogUseCase.createCustomCategory("Pet Care", CategoryKind.EXPENSE)
        assertThat(created).isInstanceOf(AppResult.Success::class.java)
        val cat = (created as AppResult.Success).value

        // Duplicate name rejected
        val dup = catalogUseCase.createCustomCategory("pet care", CategoryKind.EXPENSE)
        assertThat(dup).isInstanceOf(AppResult.Failure::class.java)

        // Rename works
        val renamed = catalogUseCase.updateCustomCategory(cat.id, "Pets & Vet", CategoryKind.EXPENSE, "amber")
        assertThat((renamed as AppResult.Success).value.name).isEqualTo("Pets & Vet")

        // System default category cannot be deleted
        assertThat(catalogUseCase.deleteCustomCategory("cat_food_dining")).isFalse()

        // Unused custom category hard-deletes cleanly
        assertThat(catalogUseCase.deleteCustomCategory(cat.id)).isTrue()
        assertThat(categoryRepo.getById(cat.id)).isNull()

        // In-use custom category safely archives instead of violating FK constraint
        val usedCat = (catalogUseCase.createCustomCategory("Hobbies", CategoryKind.EXPENSE) as AppResult.Success).value
        txnUseCase.createManualTransaction(
            ManualTransactionInput("500.00", "acc_hdfc", TransactionType.EXPENSE, TransactionDirection.DEBIT, "2026-12-01", usedCat.id, "Art Shop", "Sketchbook", null),
        )
        assertThat(catalogUseCase.deleteCustomCategory(usedCat.id)).isTrue()
        assertThat(categoryRepo.getById(usedCat.id)?.isArchived).isTrue()
    }

    @Test
    fun merchantRules_editToggleDeleteAndBlockAggregatorOverGeneralization() = runTest {
        // Broad aggregator rule is blocked
        val blocked = catalogUseCase.createOrUpdateRule(
            existingRuleId = null,
            ruleName = "Bad Razorpay Rule",
            matchField = MerchantRuleMatchField.MERCHANT_NORMALIZED,
            matchOperator = MerchantRuleMatchOperator.EQUALS,
            matchPattern = "razorpay",
            targetMerchantId = null,
            targetCategoryId = "cat_food_dining",
        )
        assertThat(blocked).isInstanceOf(AppResult.Failure::class.java)

        // Specific merchant rule succeeds, toggles, and deletes
        val created = catalogUseCase.createOrUpdateRule(
            existingRuleId = null,
            ruleName = "Blue Tokai",
            matchField = MerchantRuleMatchField.MERCHANT_NORMALIZED,
            matchOperator = MerchantRuleMatchOperator.EQUALS,
            matchPattern = "blue tokai",
            targetMerchantId = null,
            targetCategoryId = "cat_food_dining",
        )
        val rule = (created as AppResult.Success).value
        assertThat(merchantRepo.getAllRules().map { it.id }).contains(rule.id)

        val disabled = catalogUseCase.setRuleEnabled(rule, enabled = false)
        assertThat(disabled.isEnabled).isFalse()

        catalogUseCase.deleteRule(rule.id)
        assertThat(merchantRepo.getAllRules().map { it.id }).doesNotContain(rule.id)
    }

    @Test
    fun verificationStatusCardBadges_neverShowAutomaticallyCategorizedAndOnlySurfaceActionableStates() {
        assertThat(VerificationStatus.AUTO_CATEGORIZED.cardBadgeLabel()).isNull()
        assertThat(VerificationStatus.USER_VERIFIED.cardBadgeLabel()).isNull()
        assertThat(VerificationStatus.MANUALLY_ENTERED.cardBadgeLabel()).isNull()
        assertThat(VerificationStatus.PENDING_CLARIFICATION.cardBadgeLabel()).isEqualTo("Needs review")
        assertThat(VerificationStatus.IGNORED.cardBadgeLabel()).isEqualTo("Ignored")

        VerificationStatus.entries.forEach { status ->
            assertThat(status.displayLabel().lowercase()).doesNotContain("automatically")
            assertThat(status.cardBadgeLabel()?.lowercase().orEmpty()).doesNotContain("automatically")
        }
    }

    @Test
    fun createManualTransaction_acceptsDdMmYyyyDateAndStoresCanonicalIso() = runTest {
        val result = txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "250",
                accountId = "acc_hdfc",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "05/12/2026",
                categoryId = "cat_food_dining",
                merchantOrRecipient = "Chai Point",
                description = null,
                referenceNumber = null,
            ),
        )
        assertThat(result).isInstanceOf(AppResult.Success::class.java)
        val saved = (result as AppResult.Success).value
        assertThat(saved.localDate).isEqualTo("2026-12-05")
        assertThat(preferredCategoryKindFor(TransactionType.EXPENSE)).isEqualTo(CategoryKind.EXPENSE)
        assertThat(preferredCategoryKindFor(TransactionType.INCOME)).isEqualTo(CategoryKind.INCOME)
        assertThat(preferredCategoryKindFor(TransactionType.INTERNAL_TRANSFER)).isEqualTo(CategoryKind.TRANSFER)
    }

    @Test
    fun expense_rejects_non_payment_accounts_like_nps_and_loans() = runTest {
        accountRepo.upsert(
            Account(
                id = "acc_nps",
                name = "NPS Tier I",
                accountType = AccountType.NPS,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 10_000_00L,
                calculatedBalanceMinor = 10_000_00L,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )
        accountRepo.upsert(
            Account(
                id = "acc_loan",
                name = "Home Loan",
                accountType = AccountType.LOAN,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 100_000_00L,
                calculatedBalanceMinor = -100_000_00L,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )

        val npsExpense = txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "100",
                accountId = "acc_nps",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "2026-12-01",
                categoryId = "cat_food_dining",
                merchantOrRecipient = "Should Fail",
                description = null,
                referenceNumber = null,
            ),
        )
        assertThat(npsExpense).isInstanceOf(AppResult.Failure::class.java)

        val loanExpense = txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "100",
                accountId = "acc_loan",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "2026-12-01",
                categoryId = "cat_food_dining",
                merchantOrRecipient = "Should Fail",
                description = null,
                referenceNumber = null,
            ),
        )
        assertThat(loanExpense).isInstanceOf(AppResult.Failure::class.java)

        accountRepo.upsert(
            Account(
                id = "acc_meal",
                name = "Pluxee",
                accountType = AccountType.MEAL_BENEFIT,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 2_000_00L,
                calculatedBalanceMinor = 2_000_00L,
                createdAtEpochMs = clock.nowEpochMs(),
                updatedAtEpochMs = clock.nowEpochMs(),
            ),
        )
        val mealExpense = txnUseCase.createManualTransaction(
            ManualTransactionInput(
                amountInput = "120",
                accountId = "acc_meal",
                transactionType = TransactionType.EXPENSE,
                direction = TransactionDirection.DEBIT,
                localDate = "2026-12-01",
                categoryId = "cat_food_dining",
                merchantOrRecipient = "Cafeteria",
                description = null,
                referenceNumber = null,
            ),
        )
        assertThat(mealExpense).isInstanceOf(AppResult.Success::class.java)
    }
}
