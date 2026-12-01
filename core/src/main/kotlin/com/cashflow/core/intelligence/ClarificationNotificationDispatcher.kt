package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification

/**
 * Decoupled hook notified when the SMS ingestion pipeline creates a new [PendingClarification]
 * requiring Smart Transaction Assistant review.
 */
interface ClarificationNotificationDispatcher {
    suspend fun onClarificationCreated(
        clarification: PendingClarification,
        transaction: FinancialTransaction,
        account: Account,
    )

    companion object {
        val NoOp: ClarificationNotificationDispatcher = object : ClarificationNotificationDispatcher {
            override suspend fun onClarificationCreated(
                clarification: PendingClarification,
                transaction: FinancialTransaction,
                account: Account,
            ) = Unit
        }
    }
}
