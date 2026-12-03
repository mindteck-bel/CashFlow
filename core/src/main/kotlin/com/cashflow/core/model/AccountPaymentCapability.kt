package com.cashflow.core.model

/**
 * Payment-source eligibility for Expense account selection.
 * Uses account type / custom-type capability metadata — never account name matching.
 */
object AccountPaymentCapability {

    fun isExpensePaymentSource(
        account: Account,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): Boolean {
        return when (account.accountType) {
            AccountType.CUSTOM -> {
                val customType = account.customAccountTypeId?.let(customTypesById::get)
                customType?.isPaymentSourceEligible == true
            }
            else -> account.accountType.isPaymentCapableSource
        }
    }

    fun filterExpensePaymentSources(
        accounts: Iterable<Account>,
        customTypesById: Map<String, CustomAccountType> = emptyMap(),
    ): List<Account> = accounts.filter { isExpensePaymentSource(it, customTypesById) }
}
