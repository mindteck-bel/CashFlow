package com.cashflow.core.ui.navigation

import kotlinx.serialization.Serializable

/**
 * Complete type-safe Compose Navigation routes covering all 25 CashFlow screens
 * plus the Vault Lock gate and Settings Hub.
 */
sealed interface CashFlowRoute {

    // Onboarding & Security Setup (Screens 1-5 + Notification Access Setup) + Lock Gate
    @Serializable data object Welcome : CashFlowRoute
    @Serializable data object SecuritySetup : CashFlowRoute
    @Serializable data object PinCreation : CashFlowRoute
    @Serializable data object BiometricConfig : CashFlowRoute
    @Serializable data object RecoveryKeySetup : CashFlowRoute
    @Serializable data object NotificationAccessSetup : CashFlowRoute
    @Serializable data object VaultLock : CashFlowRoute

    // Tab 1: Home (Screen 6)
    @Serializable data object HomeDashboard : CashFlowRoute

    // Tab 2: Transactions (Screens 7-10)
    @Serializable data class TransactionList(
        val filterQuery: String? = null,
        val categoryId: String? = null,
        val accountId: String? = null,
        val fromLocalDate: String? = null,
        val toLocalDate: String? = null,
    ) : CashFlowRoute
    @Serializable data class TransactionDetail(val transactionId: String) : CashFlowRoute
    @Serializable data class AddTransaction(val prefillAccountId: String? = null) : CashFlowRoute
    @Serializable data class EditTransaction(val transactionId: String) : CashFlowRoute

    // Smart Clarification (Screens 11-12)
    @Serializable data object PendingClarifications : CashFlowRoute
    @Serializable data class SmartClarificationSheet(val clarificationId: String) : CashFlowRoute

    // SMS Processing (Screen 13)
    @Serializable data object SmsProcessingHistory : CashFlowRoute

    // Tab 4: Subscriptions (Screens 14-15)
    @Serializable data object SubscriptionDashboard : CashFlowRoute
    @Serializable data class SubscriptionDetail(val subscriptionId: String) : CashFlowRoute

    // Accounts (Screens 16-17) + custom account types
    @Serializable data object AccountManagement : CashFlowRoute
    /** Category list under Accounts (Bank & Cash, Credit Cards, …). Parent is always [AccountManagement]. */
    @Serializable data class AccountCategoryDetail(val group: String) : CashFlowRoute
    @Serializable data class AccountDetail(val accountId: String) : CashFlowRoute
    @Serializable data object CustomAccountTypes : CashFlowRoute

    // Tab 3: Insights & Budgets (Screens 20-21)
    @Serializable data object FinancialInsights : CashFlowRoute
    @Serializable data object BudgetsAndGoals : CashFlowRoute

    // Tab 5: Settings Hub & Screens 18, 19, 22, 23, 24, 25
    @Serializable data object SettingsHub : CashFlowRoute
    @Serializable data object FinancialPeriodSettings : CashFlowRoute
    @Serializable data object CategoryManagement : CashFlowRoute
    @Serializable data object MerchantManagement : CashFlowRoute
    @Serializable data object NotificationPreferences : CashFlowRoute
    @Serializable data object SecuritySettings : CashFlowRoute
    @Serializable data object BackupAndRestore : CashFlowRoute
    @Serializable data object PrivacyAndData : CashFlowRoute
}

enum class TopLevelTab(
    val label: String,
    val route: CashFlowRoute,
) {
    HOME("Home", CashFlowRoute.HomeDashboard),
    TRANSACTIONS("Transactions", CashFlowRoute.TransactionList()),
    INSIGHTS("Insights", CashFlowRoute.FinancialInsights),
    SUBSCRIPTIONS("Subscriptions", CashFlowRoute.SubscriptionDashboard),
    SETTINGS("Settings", CashFlowRoute.SettingsHub),
}
