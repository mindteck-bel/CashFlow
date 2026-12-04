package com.cashflow.core.model

/**
 * Resolves presentation and portfolio placement for accounts, honoring custom-type
 * [CustomAccountType.accountGroup] / [CustomAccountType.assetLiabilityKind] metadata.
 */
object AccountClassification {

    /**
     * Accounts-list section for [account]. System types use [AccountType.accountsListGroup];
     * custom types use their metadata via [AccountGroup.toAccountsListGroup], with liability
     * kinds forced into a liability section when the group alone would map to assets.
     */
    fun accountsListGroup(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): AccountsListGroup {
        if (account.accountType != AccountType.CUSTOM) {
            return account.accountType.accountsListGroup
        }
        val custom = account.customAccountTypeId?.let(customTypesById::get)
            ?: return AccountsListGroup.BANK_AND_CASH
        val fromGroup = custom.accountGroup.toAccountsListGroup()
        if (custom.assetLiabilityKind == AssetLiabilityKind.LIABILITY &&
            fromGroup != AccountsListGroup.CREDIT_CARDS &&
            fromGroup != AccountsListGroup.LOANS
        ) {
            // Liability kinds without a credit/loan group still must not land in Bank & Cash.
            return AccountsListGroup.LOANS
        }
        return fromGroup
    }

    fun isLiability(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): Boolean {
        if (account.accountType.isLiability) return true
        if (account.accountType != AccountType.CUSTOM) return false
        val custom = account.customAccountTypeId?.let(customTypesById::get) ?: return false
        return custom.assetLiabilityKind == AssetLiabilityKind.LIABILITY
    }

    fun isInvestment(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): Boolean {
        if (account.accountType.isInvestment) return true
        if (account.accountType != AccountType.CUSTOM) return false
        if (isLiability(account, customTypesById)) return false
        val custom = account.customAccountTypeId?.let(customTypesById::get) ?: return false
        return custom.accountGroup == AccountGroup.INVESTMENTS
    }

    fun isRetirement(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): Boolean {
        if (account.accountType.isRetirement) return true
        if (account.accountType != AccountType.CUSTOM) return false
        if (isLiability(account, customTypesById)) return false
        val custom = account.customAccountTypeId?.let(customTypesById::get) ?: return false
        return custom.accountGroup == AccountGroup.RETIREMENT_AND_GOVERNMENT
    }
}
