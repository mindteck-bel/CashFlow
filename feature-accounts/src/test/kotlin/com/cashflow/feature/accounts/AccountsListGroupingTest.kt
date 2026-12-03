package com.cashflow.feature.accounts

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.AccountsListGroup
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AccountsListGroupingTest {

    private val epoch = 1_700_000_000_000L

    private fun account(id: String, type: AccountType, opening: Long = 0L) = Account(
        id = id,
        name = id,
        accountType = type,
        openingBalanceMinor = opening,
        calculatedBalanceMinor = opening,
        createdAtEpochMs = epoch,
        updatedAtEpochMs = epoch,
        ownershipStatus = AccountOwnershipStatus.CONFIRMED,
    )

    @Test
    fun groupActiveAccounts_uses_exactly_four_presentation_groups() {
        val sections = groupActiveAccounts(
            listOf(
                account("bank", AccountType.SAVINGS, 10_000_00L),
                account("cash", AccountType.CASH, 500_00L),
                account("meal", AccountType.MEAL_BENEFIT, 1_000_00L),
                account("cc", AccountType.CREDIT_CARD, -2_000_00L),
                account("loan", AccountType.LOAN, 50_000_00L),
                account("nps", AccountType.NPS, 20_000_00L),
                account("mf", AccountType.MUTUAL_FUND, 15_000_00L),
            ),
        )
        assertThat(sections.map { it.group }).containsExactly(
            AccountsListGroup.BANK_AND_CASH,
            AccountsListGroup.MEAL_AND_BENEFIT,
            AccountsListGroup.CREDIT_AND_LOANS,
            AccountsListGroup.RETIREMENT_AND_INVESTMENTS,
        ).inOrder()
        assertThat(sections.map { it.title }).containsExactly(
            "Bank & Cash Accounts",
            "Meal & Benefit Cards",
            "Credit Cards & Loans",
            "Retirement & Investments",
        ).inOrder()
        assertThat(sections.first { it.group == AccountsListGroup.BANK_AND_CASH }.accounts.map { it.id })
            .containsExactly("bank", "cash")
        assertThat(sections.first { it.group == AccountsListGroup.MEAL_AND_BENEFIT }.accounts.map { it.id })
            .containsExactly("meal")
        assertThat(sections.first { it.group == AccountsListGroup.RETIREMENT_AND_INVESTMENTS }.accounts.map { it.id })
            .containsExactly("nps", "mf")
    }
}
