package com.cashflow.core.database.seed

import androidx.room.withTransaction
import com.cashflow.core.database.CashFlowDatabase
import com.cashflow.core.database.di.VaultDatabaseManager
import com.cashflow.core.database.entity.MerchantAliasEntity
import com.cashflow.core.database.entity.MerchantEntity
import com.cashflow.core.database.entity.TransactionCategoryEntity
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.MerchantAliasMatchType
import com.cashflow.core.model.MerchantAliasSource
import com.cashflow.core.time.WallClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Idempotent local catalog seeder for default transaction categories, common Indian merchants,
 * normalized aliases, and payment-aggregator safety entries.
 *
 * Uses `INSERT OR IGNORE` on deterministic IDs so repeated executions never duplicate rows
 * or overwrite user customizations.
 */
@Singleton
class DatabaseSeeder @Inject constructor(
    private val wallClock: WallClock,
) {
    suspend fun seedIfNeeded(vaultDatabaseManager: VaultDatabaseManager) {
        seedIfNeeded(vaultDatabaseManager.getOrOpen())
    }

    suspend fun seedIfNeeded(
        database: CashFlowDatabase,
        nowEpochMs: Long = wallClock.nowEpochMs(),
    ) {
        val categories = defaultCategories(nowEpochMs)
        val merchants = defaultMerchants(nowEpochMs)
        val aliases = defaultMerchantAliases(nowEpochMs)

        database.withTransaction {
            database.transactionCategoryDao().insertIgnore(categories)
            database.merchantDao().insertIgnore(merchants)
            val existingMerchantIds = database.merchantDao().getAll().mapTo(hashSetOf()) { it.id }
            val safeAliases = aliases.filter { it.merchantId in existingMerchantIds }
            database.merchantAliasDao().insertIgnore(safeAliases)
        }
    }

    companion object {
        // Stable seeded category IDs
        const val CAT_FOOD_DINING = "cat_food_dining"
        const val CAT_GROCERIES = "cat_groceries"
        const val CAT_TRANSPORTATION = "cat_transportation"
        const val CAT_SHOPPING = "cat_shopping"
        const val CAT_SUBSCRIPTIONS = "cat_subscriptions"
        const val CAT_BILLS_UTILITIES = "cat_bills_utilities"
        const val CAT_ENTERTAINMENT = "cat_entertainment"
        const val CAT_HEALTHCARE = "cat_healthcare"
        const val CAT_RENT_HOUSING = "cat_rent_housing"
        const val CAT_TRAVEL = "cat_travel"
        const val CAT_EMI_LOANS = "cat_emi_loans"
        const val CAT_INVESTMENTS = "cat_investments"
        const val CAT_PERSONAL_TRANSFER = "cat_personal_transfer"
        const val CAT_OTHER_EXPENSE = "cat_other_expense"

        const val CAT_SALARY = "cat_income_salary"
        const val CAT_FREELANCE = "cat_income_freelance"
        const val CAT_INTEREST_DIVIDENDS = "cat_income_interest"
        const val CAT_REFUNDS = "cat_income_refunds"
        const val CAT_OTHER_INCOME = "cat_income_other"

        const val CAT_INTERNAL_TRANSFER = "cat_transfer_internal"
        const val CAT_CC_SETTLEMENT = "cat_transfer_cc_settlement"
        const val CAT_LOAN_INTEREST = "cat_loan_interest"
        const val CAT_LOAN_PRINCIPAL = "cat_transfer_loan_principal"
        const val CAT_LOAN_DISBURSEMENT = "cat_transfer_loan_disbursement"
        const val CAT_UNCATEGORIZED = "cat_system_uncategorized"

        fun defaultCategories(nowEpochMs: Long): List<TransactionCategoryEntity> = listOf(
            // Expense categories
            cat(CAT_FOOD_DINING, "Food & Dining", CategoryKind.EXPENSE, "restaurant", "amber", 10, nowEpochMs),
            cat(CAT_GROCERIES, "Groceries", CategoryKind.EXPENSE, "shopping_basket", "lime", 20, nowEpochMs),
            cat(CAT_TRANSPORTATION, "Transportation", CategoryKind.EXPENSE, "directions_car", "sky", 30, nowEpochMs),
            cat(CAT_SHOPPING, "Shopping", CategoryKind.EXPENSE, "shopping_bag", "rose", 40, nowEpochMs),
            cat(CAT_SUBSCRIPTIONS, "Subscriptions", CategoryKind.EXPENSE, "autorenew", "violet", 50, nowEpochMs),
            cat(CAT_BILLS_UTILITIES, "Bills & Utilities", CategoryKind.EXPENSE, "bolt", "teal", 60, nowEpochMs),
            cat(CAT_ENTERTAINMENT, "Entertainment", CategoryKind.EXPENSE, "movie", "indigo", 70, nowEpochMs),
            cat(CAT_HEALTHCARE, "Healthcare", CategoryKind.EXPENSE, "medical_services", "emerald", 80, nowEpochMs),
            cat(CAT_RENT_HOUSING, "Rent & Housing", CategoryKind.EXPENSE, "home", "slate", 90, nowEpochMs),
            cat(CAT_TRAVEL, "Travel", CategoryKind.EXPENSE, "flight", "cyan", 100, nowEpochMs),
            cat(CAT_EMI_LOANS, "EMI & Loans", CategoryKind.EXPENSE, "account_balance", "orange", 110, nowEpochMs),
            cat(CAT_LOAN_INTEREST, "Loan Interest & Fees", CategoryKind.EXPENSE, "percent", "orange", 115, nowEpochMs),
            cat(CAT_INVESTMENTS, "Investments", CategoryKind.EXPENSE, "trending_up", "emerald_deep", 120, nowEpochMs),
            cat(CAT_PERSONAL_TRANSFER, "Personal Transfer", CategoryKind.EXPENSE, "people", "neutral", 130, nowEpochMs),
            cat(CAT_OTHER_EXPENSE, "Other", CategoryKind.EXPENSE, "category", "muted", 140, nowEpochMs),

            // Income categories
            cat(CAT_SALARY, "Salary", CategoryKind.INCOME, "payments", "emerald", 200, nowEpochMs),
            cat(CAT_FREELANCE, "Freelance & Business", CategoryKind.INCOME, "work", "teal", 210, nowEpochMs),
            cat(CAT_INTEREST_DIVIDENDS, "Interest & Dividends", CategoryKind.INCOME, "savings", "cyan", 220, nowEpochMs),
            cat(CAT_REFUNDS, "Refunds & Cashback", CategoryKind.INCOME, "replay", "lime", 230, nowEpochMs),
            cat(CAT_OTHER_INCOME, "Other Income", CategoryKind.INCOME, "add_circle", "slate", 240, nowEpochMs),

            // Transfer & System categories
            cat(CAT_INTERNAL_TRANSFER, "Internal Transfer", CategoryKind.TRANSFER, "swap_horiz", "slate", 300, nowEpochMs),
            cat(CAT_CC_SETTLEMENT, "Credit Card Payment", CategoryKind.TRANSFER, "credit_card", "slate", 310, nowEpochMs),
            cat(CAT_LOAN_PRINCIPAL, "Loan Principal Repayment", CategoryKind.TRANSFER, "account_balance", "slate", 320, nowEpochMs),
            cat(CAT_LOAN_DISBURSEMENT, "Loan Disbursement", CategoryKind.TRANSFER, "account_balance_wallet", "slate", 330, nowEpochMs),
            cat(CAT_UNCATEGORIZED, "Uncategorized", CategoryKind.SYSTEM, "help_outline", "muted", 999, nowEpochMs),
        )

        fun defaultMerchants(nowEpochMs: Long): List<MerchantEntity> = listOf(
            // Food & Groceries
            merchant("merch_swiggy", "Swiggy", CAT_FOOD_DINING, nowEpochMs),
            merchant("merch_zomato", "Zomato", CAT_FOOD_DINING, nowEpochMs),
            merchant("merch_blinkit", "Blinkit", CAT_GROCERIES, nowEpochMs),
            merchant("merch_zepto", "Zepto", CAT_GROCERIES, nowEpochMs),
            merchant("merch_bigbasket", "BigBasket", CAT_GROCERIES, nowEpochMs),

            // Transportation & Travel
            merchant("merch_uber", "Uber", CAT_TRANSPORTATION, nowEpochMs),
            merchant("merch_ola", "Ola", CAT_TRANSPORTATION, nowEpochMs),
            merchant("merch_rapido", "Rapido", CAT_TRANSPORTATION, nowEpochMs),
            merchant("merch_irctc", "IRCTC", CAT_TRAVEL, nowEpochMs),

            // Shopping
            merchant("merch_amazon", "Amazon", CAT_SHOPPING, nowEpochMs),
            merchant("merch_flipkart", "Flipkart", CAT_SHOPPING, nowEpochMs),
            merchant("merch_myntra", "Myntra", CAT_SHOPPING, nowEpochMs),

            // Subscriptions & Streaming
            merchant("merch_netflix", "Netflix", CAT_SUBSCRIPTIONS, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_spotify", "Spotify", CAT_SUBSCRIPTIONS, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_youtube_premium", "YouTube Premium", CAT_SUBSCRIPTIONS, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_amazon_prime", "Amazon Prime", CAT_SUBSCRIPTIONS, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_hotstar", "JioHotstar", CAT_SUBSCRIPTIONS, nowEpochMs, subscriptionCandidate = true),

            // Telecom & Utilities
            merchant("merch_jio", "Jio", CAT_BILLS_UTILITIES, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_airtel", "Airtel", CAT_BILLS_UTILITIES, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_vi", "Vi", CAT_BILLS_UTILITIES, nowEpochMs, subscriptionCandidate = true),
            merchant("merch_act_fibernet", "ACT Fibernet", CAT_BILLS_UTILITIES, nowEpochMs, subscriptionCandidate = true),

            // Entertainment & Healthcare
            merchant("merch_bookmyshow", "BookMyShow", CAT_ENTERTAINMENT, nowEpochMs),
            merchant("merch_apollo_pharmacy", "Apollo Pharmacy", CAT_HEALTHCARE, nowEpochMs),
            merchant("merch_pharmeasy", "PharmEasy", CAT_HEALTHCARE, nowEpochMs),

            // Payment Aggregators (marked isAggregator = true to prevent blind auto-categorization)
            merchant("merch_razorpay", "Razorpay", null, nowEpochMs, aggregator = true),
            merchant("merch_payu", "PayU", null, nowEpochMs, aggregator = true),
            merchant("merch_billdesk", "BillDesk", null, nowEpochMs, aggregator = true),
            merchant("merch_cashfree", "Cashfree", null, nowEpochMs, aggregator = true),
        )

        fun defaultMerchantAliases(nowEpochMs: Long): List<MerchantAliasEntity> = listOf(
            alias("alias_swiggy_1", "merch_swiggy", "SWIGGY", "swiggy", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_swiggy_2", "merch_swiggy", "BUNDL TECHNOLOGIES", "bundl technologies", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_zomato_1", "merch_zomato", "ZOMATO", "zomato", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_blinkit_1", "merch_blinkit", "BLINKIT", "blinkit", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_blinkit_2", "merch_blinkit", "GROFERS", "grofers", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_zepto_1", "merch_zepto", "ZEPTO", "zepto", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_bigbasket_1", "merch_bigbasket", "BIGBASKET", "bigbasket", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_uber_1", "merch_uber", "UBER INDIA", "uber", MerchantAliasMatchType.PREFIX, nowEpochMs),
            alias("alias_ola_1", "merch_ola", "OLA CABS", "ola cabs", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_ola_2", "merch_ola", "ANI TECHNOLOGIES", "ani technologies", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_rapido_1", "merch_rapido", "RAPIDO", "rapido", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_irctc_1", "merch_irctc", "IRCTC", "irctc", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_amazon_1", "merch_amazon", "AMAZON PAY INDIA", "amazon", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_amazon_2", "merch_amazon", "AMZN MKTP", "amzn", MerchantAliasMatchType.PREFIX, nowEpochMs),
            alias("alias_flipkart_1", "merch_flipkart", "FLIPKART", "flipkart", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_myntra_1", "merch_myntra", "MYNTRA", "myntra", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_netflix_1", "merch_netflix", "NETFLIX", "netflix", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_spotify_1", "merch_spotify", "SPOTIFY", "spotify", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_yt_1", "merch_youtube_premium", "YOUTUBE PREMIUM", "youtube premium", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_yt_2", "merch_youtube_premium", "GOOGLE YOUTUBE", "google youtube", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_prime_1", "merch_amazon_prime", "AMAZON PRIME", "amazon prime", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_hotstar_1", "merch_hotstar", "HOTSTAR", "hotstar", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_jio_1", "merch_jio", "RELIANCE JIO", "jio", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_airtel_1", "merch_airtel", "BHARTI AIRTEL", "airtel", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_vi_1", "merch_vi", "VODAFONE IDEA", "vodafone idea", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_act_1", "merch_act_fibernet", "ACT FIBERNET", "act fibernet", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_bms_1", "merch_bookmyshow", "BOOKMYSHOW", "bookmyshow", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_apollo_1", "merch_apollo_pharmacy", "APOLLO PHARMACY", "apollo pharmacy", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_pharmeasy_1", "merch_pharmeasy", "PHARMEASY", "pharmeasy", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_razorpay_1", "merch_razorpay", "RAZORPAY", "razorpay", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_payu_1", "merch_payu", "PAYU", "payu", MerchantAliasMatchType.PREFIX, nowEpochMs),
            alias("alias_billdesk_1", "merch_billdesk", "BILLDESK", "billdesk", MerchantAliasMatchType.CONTAINS, nowEpochMs),
            alias("alias_cashfree_1", "merch_cashfree", "CASHFREE", "cashfree", MerchantAliasMatchType.CONTAINS, nowEpochMs),
        )

        private fun cat(
            id: String,
            name: String,
            kind: CategoryKind,
            iconKey: String,
            colorToken: String,
            sortOrder: Int,
            nowEpochMs: Long,
        ) = TransactionCategoryEntity(
            id = id,
            name = name,
            parentCategoryId = null,
            kind = kind,
            iconKey = iconKey,
            colorToken = colorToken,
            isSystemDefault = true,
            isArchived = false,
            sortOrder = sortOrder,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )

        private fun merchant(
            id: String,
            canonicalName: String,
            defaultCategoryId: String?,
            nowEpochMs: Long,
            aggregator: Boolean = false,
            subscriptionCandidate: Boolean = false,
        ) = MerchantEntity(
            id = id,
            canonicalName = canonicalName,
            defaultCategoryId = defaultCategoryId,
            isSeeded = true,
            isAggregator = aggregator,
            isPersonalContact = false,
            isSubscriptionCandidate = subscriptionCandidate,
            notes = null,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )

        private fun alias(
            id: String,
            merchantId: String,
            rawAlias: String,
            normalizedAlias: String,
            matchType: MerchantAliasMatchType,
            nowEpochMs: Long,
        ) = MerchantAliasEntity(
            id = id,
            merchantId = merchantId,
            rawAlias = rawAlias,
            normalizedAlias = normalizedAlias,
            matchType = matchType,
            source = MerchantAliasSource.SEEDED,
            createdAtEpochMs = nowEpochMs,
        )
    }
}
