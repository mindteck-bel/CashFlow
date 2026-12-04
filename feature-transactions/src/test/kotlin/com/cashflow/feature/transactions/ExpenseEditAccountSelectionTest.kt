package com.cashflow.feature.transactions

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.TransactionType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Expense edit must not keep a stale primary account id that expense chips filter out
 * (would fail validateExpensePaymentSource on save while chips show no selection).
 */
class ExpenseEditAccountSelectionTest {

    private val epoch = 1_700_000_000_000L

    private fun account(id: String, type: AccountType) = Account(
        id = id,
        name = id,
        accountType = type,
        createdAtEpochMs = epoch,
        updatedAtEpochMs = epoch,
        ownershipStatus = AccountOwnershipStatus.CONFIRMED,
    )

    @Test
    fun expense_edit_drops_ineligible_account_id_from_selection() {
        val savings = account("acc_savings", AccountType.SAVINGS)
        val nps = account("acc_nps", AccountType.NPS)
        val draft = AddEditTransactionUiState(
            isEditMode = true,
            editingTransactionId = "txn_1",
            selectedAccountId = nps.id,
            transactionType = TransactionType.EXPENSE,
            accounts = listOf(savings, nps),
        )
        val selectable = draft.selectablePrimaryAccounts
        assertThat(selectable.map { it.id }).containsExactly(savings.id)
        val selectedAccountId = draft.selectedAccountId?.takeIf { id -> selectable.any { it.id == id } }
        assertThat(selectedAccountId).isNull()
    }

    @Test
    fun expense_edit_keeps_eligible_payment_source() {
        val savings = account("acc_savings", AccountType.SAVINGS)
        val wallet = account("acc_wallet", AccountType.WALLET)
        val draft = AddEditTransactionUiState(
            isEditMode = true,
            editingTransactionId = "txn_2",
            selectedAccountId = wallet.id,
            transactionType = TransactionType.EXPENSE,
            accounts = listOf(savings, wallet),
        )
        val selectable = draft.selectablePrimaryAccounts
        val selectedAccountId = draft.selectedAccountId?.takeIf { id -> selectable.any { it.id == id } }
        assertThat(selectedAccountId).isEqualTo(wallet.id)
    }
}
