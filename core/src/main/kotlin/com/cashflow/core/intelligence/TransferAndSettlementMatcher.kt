package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.sms.ParsedTransactionCandidate
import com.cashflow.core.sms.SmsSignalFlag
import kotlin.math.abs

sealed interface TransferSettlementMatch {
    data object None : TransferSettlementMatch

    /**
     * Both legs belong to the user's own accounts: reclassify as `INTERNAL_TRANSFER`
     * with `isExcludedFromTotals = true` and link via `linkedTransactionId`.
     */
    data class InternalTransferPaired(
        val counterpartyTransaction: FinancialTransaction,
        val counterpartyAccountId: String,
    ) : TransferSettlementMatch

    /**
     * Unpaired self-transfer hint detected on a single leg.
     */
    data object InternalTransferSingleLeg : TransferSettlementMatch

    /**
     * Credit card bill payment from a bank account to a credit card.
     * `excludeFromTotals` is `true` when the card tracks purchases individually.
     */
    data class CreditCardSettlement(
        val counterpartyTransaction: FinancialTransaction?,
        val creditCardAccountId: String?,
        val excludeFromTotals: Boolean,
    ) : TransferSettlementMatch

    /**
     * Refund or reversal credit matched to a prior debit transaction within 30 days.
     */
    data class RefundOrReversalLinked(
        val originalDebit: FinancialTransaction,
    ) : TransferSettlementMatch
}

/**
 * Deterministic Transfer Pairing, Credit Card Settlement Anti-Double-Count, and
 * Refund/Reversal Linking Engine (Section 6 Stage 7).
 */
object TransferAndSettlementMatcher {

    const val INTERNAL_TRANSFER_WINDOW_MS: Long = 15L * 60L * 1000L // ±15 minutes
    const val CC_SETTLEMENT_WINDOW_MS: Long = 24L * 60L * 60L * 1000L // ±24 hours
    const val REFUND_LOOKBACK_MS: Long = 30L * 24L * 60L * 60L * 1000L // 30 days

    fun match(
        candidate: ParsedTransactionCandidate,
        resolvedAccount: Account,
        allAccountsById: Map<String, Account>,
        recentTransactions: List<FinancialTransaction>,
    ): TransferSettlementMatch {
        // 1. Refund / Reversal linking to prior debit (within 30 days)
        if (candidate.transactionType == TransactionType.REFUND ||
            candidate.transactionType == TransactionType.REVERSAL ||
            SmsSignalFlag.REFUND_REVERSAL in candidate.signalFlags
        ) {
            val priorDebit = findMatchingDebitForRefund(candidate, resolvedAccount.id, recentTransactions)
            if (priorDebit != null) {
                return TransferSettlementMatch.RefundOrReversalLinked(priorDebit)
            }
            return TransferSettlementMatch.None
        }

        // 2. Credit Card Settlement (Bank DEBIT <-> Credit Card CREDIT, or explicit CC bill payment hint)
        val isExplicitCcPayment = candidate.transactionType == TransactionType.CREDIT_CARD_PAYMENT ||
            SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT in candidate.signalFlags

        if (resolvedAccount.accountType != AccountType.CREDIT_CARD && candidate.direction == TransactionDirection.DEBIT) {
            val pairedCardCredit = recentTransactions.firstOrNull { other ->
                val otherAcc = allAccountsById[other.accountId]
                other.verificationStatus != VerificationStatus.IGNORED &&
                    otherAcc?.accountType == AccountType.CREDIT_CARD &&
                    other.direction == TransactionDirection.CREDIT &&
                    other.amountMinor == candidate.amountMinor &&
                    other.linkedTransactionId == null &&
                    abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs) <= CC_SETTLEMENT_WINDOW_MS
            }
            if (pairedCardCredit != null) {
                val cardAccount = allAccountsById[pairedCardCredit.accountId]
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = pairedCardCredit,
                    creditCardAccountId = pairedCardCredit.accountId,
                    excludeFromTotals = cardAccount?.trackCardPurchasesIndividually ?: true,
                )
            }
            if (isExplicitCcPayment) {
                val matchingCard = allAccountsById.values.firstOrNull {
                    it.accountType == AccountType.CREDIT_CARD &&
                        (candidate.rawMerchantText?.contains(it.institutionName.orEmpty(), ignoreCase = true) == true)
                }
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = null,
                    creditCardAccountId = matchingCard?.id,
                    excludeFromTotals = matchingCard?.trackCardPurchasesIndividually ?: true,
                )
            }
        }

        if (resolvedAccount.accountType == AccountType.CREDIT_CARD && candidate.direction == TransactionDirection.CREDIT) {
            val pairedBankDebit = recentTransactions.firstOrNull { other ->
                val otherAcc = allAccountsById[other.accountId]
                other.verificationStatus != VerificationStatus.IGNORED &&
                    otherAcc != null &&
                    otherAcc.accountType != AccountType.CREDIT_CARD &&
                    other.direction == TransactionDirection.DEBIT &&
                    other.amountMinor == candidate.amountMinor &&
                    other.linkedTransactionId == null &&
                    abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs) <= CC_SETTLEMENT_WINDOW_MS
            }
            if (pairedBankDebit != null) {
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = pairedBankDebit,
                    creditCardAccountId = resolvedAccount.id,
                    excludeFromTotals = resolvedAccount.trackCardPurchasesIndividually,
                )
            }
        }

        // 3. Internal Transfer pairing (opposite direction, different non-CC account, exact amount within ±15m or same UTR)
        val oppositeDirection = if (candidate.direction == TransactionDirection.DEBIT) {
            TransactionDirection.CREDIT
        } else {
            TransactionDirection.DEBIT
        }
        val pairedTransfer = recentTransactions.firstOrNull { other ->
            other.verificationStatus != VerificationStatus.IGNORED &&
                other.accountId != resolvedAccount.id &&
                other.direction == oppositeDirection &&
                other.amountMinor == candidate.amountMinor &&
                other.linkedTransactionId == null &&
                (
                    (!candidate.referenceNumber.isNullOrBlank() &&
                        other.referenceNumber.equals(candidate.referenceNumber, ignoreCase = true)) ||
                        abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs) <= INTERNAL_TRANSFER_WINDOW_MS
                    )
        }
        if (pairedTransfer != null) {
            return TransferSettlementMatch.InternalTransferPaired(
                counterpartyTransaction = pairedTransfer,
                counterpartyAccountId = pairedTransfer.accountId,
            )
        }

        if (candidate.transactionType == TransactionType.INTERNAL_TRANSFER ||
            SmsSignalFlag.SELF_TRANSFER_HINT in candidate.signalFlags
        ) {
            return TransferSettlementMatch.InternalTransferSingleLeg
        }

        return TransferSettlementMatch.None
    }

    private fun findMatchingDebitForRefund(
        candidate: ParsedTransactionCandidate,
        accountId: String,
        recentTransactions: List<FinancialTransaction>,
    ): FinancialTransaction? {
        val candidateMerchantNorm = MerchantNormalizer.normalizeDescriptor(candidate.rawMerchantText)
        return recentTransactions
            .asSequence()
            .filter { txn ->
                if (txn.verificationStatus == VerificationStatus.IGNORED) return@filter false
                if (txn.direction != TransactionDirection.DEBIT) return@filter false
                if (txn.currency != candidate.currency) return@filter false
                if (txn.occurredAtEpochMs > candidate.occurredAtEpochMs) return@filter false
                if ((candidate.occurredAtEpochMs - txn.occurredAtEpochMs) > REFUND_LOOKBACK_MS) return@filter false

                val isExactAmount = txn.amountMinor == candidate.amountMinor
                val isPartialAmount = candidate.amountMinor in 1L until txn.amountMinor
                if (!isExactAmount && !isPartialAmount) return@filter false

                if (isExactAmount) return@filter true

                // Partial refunds require either matching UTR/reference or same account + compatible merchant
                val refMatch = !candidate.referenceNumber.isNullOrBlank() &&
                    txn.referenceNumber.equals(candidate.referenceNumber, ignoreCase = true)
                val txnMerchNorm = MerchantNormalizer.normalizeDescriptor(txn.rawMerchantText ?: txn.recipientName)
                val merchantMatch = candidateMerchantNorm.isNotEmpty() && txnMerchNorm.isNotEmpty() &&
                    (txnMerchNorm == candidateMerchantNorm ||
                        txnMerchNorm.contains(candidateMerchantNorm) ||
                        candidateMerchantNorm.contains(txnMerchNorm))
                refMatch || (txn.accountId == accountId && merchantMatch)
            }
            .sortedByDescending { txn ->
                var rank = 0
                if (txn.amountMinor == candidate.amountMinor) rank += 30
                if (!candidate.referenceNumber.isNullOrBlank() &&
                    txn.referenceNumber.equals(candidate.referenceNumber, ignoreCase = true)
                ) {
                    rank += 100
                }
                if (txn.accountId == accountId) rank += 20
                val txnMerchNorm = MerchantNormalizer.normalizeDescriptor(txn.rawMerchantText ?: txn.recipientName)
                if (candidateMerchantNorm.isNotEmpty() && txnMerchNorm == candidateMerchantNorm) rank += 40
                rank
            }
            .firstOrNull()
    }
}
