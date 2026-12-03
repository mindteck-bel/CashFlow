package com.cashflow.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountPaymentCapabilityTest {

    private val epoch = 1_700_000_000_000L

    private fun account(id: String, type: AccountType, customTypeId: String? = null) = Account(
        id = id,
        name = id,
        accountType = type,
        customAccountTypeId = customTypeId,
        createdAtEpochMs = epoch,
        updatedAtEpochMs = epoch,
        ownershipStatus = AccountOwnershipStatus.CONFIRMED,
    )

    @Test
    fun expense_payment_sources_include_banks_cash_cards_and_meal_not_loans_or_investments() {
        val accounts = listOf(
            account("s", AccountType.SAVINGS),
            account("cc", AccountType.CREDIT_CARD),
            account("meal", AccountType.MEAL_BENEFIT),
            account("cash", AccountType.CASH),
            account("loan", AccountType.LOAN),
            account("nps", AccountType.NPS),
            account("mf", AccountType.MUTUAL_FUND),
            account("fd", AccountType.FIXED_DEPOSIT),
        )
        val eligible = AccountPaymentCapability.filterExpensePaymentSources(accounts)
        assertThat(eligible.map { it.id }).containsExactly("s", "cc", "meal", "cash").inOrder()
    }

    @Test
    fun custom_accounts_require_explicit_payment_source_flag() {
        val customTypeOff = CustomAccountType(
            id = "cat_off",
            name = "Side Ledger",
            isPaymentSourceEligible = false,
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
        val customTypeOn = CustomAccountType(
            id = "cat_on",
            name = "Office Wallet",
            isPaymentSourceEligible = true,
            createdAtEpochMs = epoch,
            updatedAtEpochMs = epoch,
        )
        val accounts = listOf(
            account("c1", AccountType.CUSTOM, "cat_off"),
            account("c2", AccountType.CUSTOM, "cat_on"),
            account("c3", AccountType.CUSTOM, null),
        )
        val byId = mapOf(customTypeOff.id to customTypeOff, customTypeOn.id to customTypeOn)
        val eligible = AccountPaymentCapability.filterExpensePaymentSources(accounts, byId)
        assertThat(eligible.map { it.id }).containsExactly("c2")
    }
}
