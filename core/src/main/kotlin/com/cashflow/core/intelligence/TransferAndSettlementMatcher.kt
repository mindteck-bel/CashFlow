package com.cashflow.core.intelligence

import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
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
     * Unpaired self-transfer hint detected on a single leg (e.g. "self transfer" or
     * destination mask matches another owned account without the opposite leg present yet).
     */
    data class InternalTransferSingleLeg(
        val counterpartyAccountId: String? = null,
    ) : TransferSettlementMatch

    /**
     * Credit card bill payment from a bank account to a credit card, OR card-side receipt
     * acknowledging a bill payment. `excludeFromTotals` defaults to `true` unless explicitly
     * linked to a card with `trackCardPurchasesIndividually = false`.
     */
    data class CreditCardSettlement(
        val counterpartyTransaction: FinancialTransaction?,
        val creditCardAccountId: String?,
        val excludeFromTotals: Boolean,
    ) : TransferSettlementMatch

    /**
     * Loan disbursement or loan EMI/principal repayment matched to a user's LOAN account
     * (and optionally a paired counterparty transaction).
     */
    data class LoanSettlement(
        val counterpartyTransaction: FinancialTransaction?,
        val loanAccountId: String?,
        val isDisbursement: Boolean,
    ) : TransferSettlementMatch

    /**
     * Refund or reversal credit matched to a prior debit transaction within 30 days.
     */
    data class RefundOrReversalLinked(
        val originalDebit: FinancialTransaction,
    ) : TransferSettlementMatch
}

/**
 * Deterministic Transfer Pairing, Credit Card Settlement Anti-Double-Count, Loan Matching,
 * and Refund/Reversal Linking Engine (Section 6 Stage 7).
 */
object TransferAndSettlementMatcher {

    /** Immediate transfer pairing window (±15 minutes). */
    const val IMMEDIATE_TRANSFER_WINDOW_MS: Long = 15L * 60L * 1000L

    /** Extended NEFT/IMPS/RTGS transfer pairing window (±24 hours). */
    const val INTERNAL_TRANSFER_WINDOW_MS: Long = 24L * 60L * 60L * 1000L

    /** Credit card and loan settlement pairing window (±24 hours). */
    const val CC_SETTLEMENT_WINDOW_MS: Long = 24L * 60L * 60L * 1000L

    /** Refund/reversal lookback window (30 days). */
    const val REFUND_LOOKBACK_MS: Long = 30L * 24L * 60L * 60L * 1000L

    fun match(
        candidate: ParsedTransactionCandidate,
        resolvedAccount: Account,
        allAccountsById: Map<String, Account>,
        recentTransactions: List<FinancialTransaction>,
    ): TransferSettlementMatch {
        val ownedAccountsById = allAccountsById.filterValues {
            !it.isArchived && it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM
        }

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

        // Resolve own-account destination match via beneficiary mask (e.g. "to A/c XX9876")
        val beneficiaryOwnAccount = findOwnedAccountByBeneficiaryMask(
            beneficiaryMask = candidate.beneficiaryAccountMask,
            resolvedAccountId = resolvedAccount.id,
            ownedAccounts = ownedAccountsById.values,
        )

        // 2. Credit Card Settlement (Bank DEBIT <-> Credit Card CREDIT, or explicit CC bill payment on either leg)
        val isExplicitCcPayment = candidate.transactionType == TransactionType.CREDIT_CARD_PAYMENT ||
            SmsSignalFlag.CREDIT_CARD_SETTLEMENT_HINT in candidate.signalFlags ||
            beneficiaryOwnAccount?.accountType == AccountType.CREDIT_CARD

        if (resolvedAccount.accountType != AccountType.CREDIT_CARD && candidate.direction == TransactionDirection.DEBIT) {
            val pairedCardCredit = findPairedCreditCardLeg(
                candidate = candidate,
                targetCardId = beneficiaryOwnAccount?.takeIf { it.accountType == AccountType.CREDIT_CARD }?.id,
                ownedAccountsById = ownedAccountsById,
                recentTransactions = recentTransactions,
                expectCardDirection = TransactionDirection.CREDIT,
            )
            if (pairedCardCredit != null) {
                val cardAccount = ownedAccountsById[pairedCardCredit.accountId]
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = pairedCardCredit,
                    creditCardAccountId = pairedCardCredit.accountId,
                    excludeFromTotals = cardAccount?.trackCardPurchasesIndividually ?: true,
                )
            }
            if (isExplicitCcPayment) {
                val matchingCard = beneficiaryOwnAccount?.takeIf { it.accountType == AccountType.CREDIT_CARD }
                    ?: findMatchingCardByHint(candidate, ownedAccountsById.values)
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = null,
                    creditCardAccountId = matchingCard?.id,
                    excludeFromTotals = matchingCard?.trackCardPurchasesIndividually ?: true,
                )
            }
        }

        if (resolvedAccount.accountType == AccountType.CREDIT_CARD && candidate.direction == TransactionDirection.CREDIT) {
            val pairedBankDebit = findPairedBankLegForCardCredit(
                candidate = candidate,
                ownedAccountsById = ownedAccountsById,
                recentTransactions = recentTransactions,
            )
            if (pairedBankDebit != null) {
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = pairedBankDebit,
                    creditCardAccountId = resolvedAccount.id,
                    excludeFromTotals = resolvedAccount.trackCardPurchasesIndividually,
                )
            }
            if (isExplicitCcPayment) {
                return TransferSettlementMatch.CreditCardSettlement(
                    counterpartyTransaction = null,
                    creditCardAccountId = resolvedAccount.id,
                    excludeFromTotals = true,
                )
            }
        }

        // 3. Loan Disbursement & Loan Repayment / EMI Matching
        val isLoanDisbursement = candidate.transactionType == TransactionType.LOAN_DISBURSEMENT ||
            SmsSignalFlag.LOAN_DISBURSEMENT_HINT in candidate.signalFlags
        val isLoanRepayment = candidate.transactionType == TransactionType.LOAN_REPAYMENT ||
            candidate.transactionType == TransactionType.EMI ||
            SmsSignalFlag.LOAN_REPAYMENT_HINT in candidate.signalFlags ||
            SmsSignalFlag.EMI_MANDATE in candidate.signalFlags ||
            beneficiaryOwnAccount?.accountType == AccountType.LOAN

        if (isLoanDisbursement) {
            val loanAccount = beneficiaryOwnAccount?.takeIf { it.accountType == AccountType.LOAN }
                ?: findMatchingLoanAccount(candidate, ownedAccountsById.values)
            val pairedLoanTxn = loanAccount?.let { loan ->
                recentTransactions.firstOrNull { other ->
                    other.verificationStatus != VerificationStatus.IGNORED &&
                        other.accountId == loan.id &&
                        other.currency == candidate.currency &&
                        other.amountMinor == candidate.amountMinor &&
                        other.linkedTransactionId == null &&
                        matchesWindowOrReference(candidate, other, CC_SETTLEMENT_WINDOW_MS)
                }
            }
            return TransferSettlementMatch.LoanSettlement(
                counterpartyTransaction = pairedLoanTxn,
                loanAccountId = loanAccount?.id,
                isDisbursement = true,
            )
        }

        if (isLoanRepayment && candidate.direction == TransactionDirection.DEBIT) {
            val loanAccount = beneficiaryOwnAccount?.takeIf { it.accountType == AccountType.LOAN }
                ?: findMatchingLoanAccount(candidate, ownedAccountsById.values)
            if (loanAccount != null) {
                val pairedLoanCredit = recentTransactions.firstOrNull { other ->
                    other.verificationStatus != VerificationStatus.IGNORED &&
                        other.accountId == loanAccount.id &&
                        other.direction == TransactionDirection.CREDIT &&
                        other.currency == candidate.currency &&
                        other.amountMinor == candidate.amountMinor &&
                        other.linkedTransactionId == null &&
                        matchesWindowOrReference(candidate, other, CC_SETTLEMENT_WINDOW_MS)
                }
                return TransferSettlementMatch.LoanSettlement(
                    counterpartyTransaction = pairedLoanCredit,
                    loanAccountId = loanAccount.id,
                    isDisbursement = false,
                )
            }
        }

        // 4. Internal Transfer pairing across user's own asset/bank accounts
        //    Priority: exact UTR (±24h) > beneficiary own-account mask (±24h) >
        //    immediate window (±15m) > extended NEFT/IMPS window (±24h) with transfer compatibility
        val oppositeDirection = if (candidate.direction == TransactionDirection.DEBIT) {
            TransactionDirection.CREDIT
        } else {
            TransactionDirection.DEBIT
        }
        val pairedTransfer = findPairedInternalTransfer(
            candidate = candidate,
            resolvedAccount = resolvedAccount,
            beneficiaryOwnAccount = beneficiaryOwnAccount?.takeIf {
                it.accountType != AccountType.CREDIT_CARD && it.accountType != AccountType.LOAN
            },
            oppositeDirection = oppositeDirection,
            ownedAccountsById = ownedAccountsById,
            recentTransactions = recentTransactions,
        )
        if (pairedTransfer != null) {
            return TransferSettlementMatch.InternalTransferPaired(
                counterpartyTransaction = pairedTransfer,
                counterpartyAccountId = pairedTransfer.accountId,
            )
        }

        if (beneficiaryOwnAccount != null &&
            beneficiaryOwnAccount.accountType != AccountType.CREDIT_CARD &&
            beneficiaryOwnAccount.accountType != AccountType.LOAN
        ) {
            return TransferSettlementMatch.InternalTransferSingleLeg(
                counterpartyAccountId = beneficiaryOwnAccount.id,
            )
        }

        if (candidate.transactionType == TransactionType.INTERNAL_TRANSFER ||
            SmsSignalFlag.SELF_TRANSFER_HINT in candidate.signalFlags
        ) {
            return TransferSettlementMatch.InternalTransferSingleLeg(counterpartyAccountId = null)
        }

        return TransferSettlementMatch.None
    }

    private fun findOwnedAccountByBeneficiaryMask(
        beneficiaryMask: String?,
        resolvedAccountId: String,
        ownedAccounts: Collection<Account>,
    ): Account? {
        val cleanMask = beneficiaryMask?.filter { it.isDigit() }?.takeLast(4)?.takeIf { it.length >= 3 }
            ?: return null
        val matches = ownedAccounts.filter { acc ->
            acc.id != resolvedAccountId &&
                acc.maskedNumber != null &&
                acc.maskedNumber == cleanMask
        }
        return if (matches.size == 1) matches.first() else null
    }

    private fun findMatchingCardByHint(
        candidate: ParsedTransactionCandidate,
        ownedAccounts: Collection<Account>,
    ): Account? {
        val cards = ownedAccounts.filter { it.accountType == AccountType.CREDIT_CARD }
        if (cards.isEmpty()) return null
        val haystack = listOfNotNull(
            candidate.rawMerchantText,
            candidate.description,
            candidate.counterpartyName,
            candidate.bankName,
        ).joinToString(" ").lowercase()
        val instMatches = cards.filter { card ->
            val inst = card.institutionName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            val key = card.canonicalInstitutionKey?.replace('_', ' ')?.lowercase()
            (inst != null && haystack.contains(inst)) ||
                (key != null && haystack.contains(key))
        }
        if (instMatches.size == 1) return instMatches.first()
        if (cards.size == 1 && instMatches.isEmpty()) return null
        return instMatches.firstOrNull()
    }

    private fun findMatchingLoanAccount(
        candidate: ParsedTransactionCandidate,
        ownedAccounts: Collection<Account>,
    ): Account? {
        val loans = ownedAccounts.filter { it.accountType == AccountType.LOAN }
        if (loans.isEmpty()) return null

        val mask = candidate.beneficiaryAccountMask ?: candidate.maskedAccountSuffix
        if (!mask.isNullOrBlank()) {
            loans.firstOrNull { it.maskedNumber == mask }?.let { return it }
        }
        val candidateKey = com.cashflow.core.sms.SmsSenderClassifier.canonicalizeInstitutionKey(candidate.bankName)
        val instMatches = loans.filter { loan ->
            val loanKey = loan.canonicalInstitutionKey
                ?: com.cashflow.core.sms.SmsSenderClassifier.canonicalizeInstitutionKey(loan.institutionName)
            if (!candidateKey.isNullOrBlank() && !loanKey.isNullOrBlank() && candidateKey == loanKey) {
                true
            } else {
                val inst = loan.institutionName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                val hay = listOfNotNull(candidate.rawMerchantText, candidate.description, candidate.bankName)
                    .joinToString(" ").lowercase()
                inst != null && hay.contains(inst)
            }
        }
        if (instMatches.size == 1) return instMatches.first()
        if (loans.size == 1 && candidate.loanEmiAmountMatches(loans.first())) return loans.first()
        return null
    }

    private fun ParsedTransactionCandidate.loanEmiAmountMatches(loan: Account): Boolean {
        val emi = loan.loanEmiAmountMinor ?: return false
        return abs(emi - amountMinor) <= 10_000L // within ₹100 tolerance
    }

    private fun findPairedCreditCardLeg(
        candidate: ParsedTransactionCandidate,
        targetCardId: String?,
        ownedAccountsById: Map<String, Account>,
        recentTransactions: List<FinancialTransaction>,
        expectCardDirection: TransactionDirection,
    ): FinancialTransaction? {
        return recentTransactions
            .asSequence()
            .filter { other ->
                val otherAcc = ownedAccountsById[other.accountId]
                other.verificationStatus != VerificationStatus.IGNORED &&
                    otherAcc?.accountType == AccountType.CREDIT_CARD &&
                    (targetCardId == null || other.accountId == targetCardId) &&
                    other.direction == expectCardDirection &&
                    other.currency == candidate.currency &&
                    other.amountMinor == candidate.amountMinor &&
                    other.linkedTransactionId == null &&
                    matchesWindowOrReference(candidate, other, CC_SETTLEMENT_WINDOW_MS)
            }
            .sortedByDescending { other -> scoreTransferCandidate(candidate, other) }
            .firstOrNull()
    }

    private fun findPairedBankLegForCardCredit(
        candidate: ParsedTransactionCandidate,
        ownedAccountsById: Map<String, Account>,
        recentTransactions: List<FinancialTransaction>,
    ): FinancialTransaction? {
        return recentTransactions
            .asSequence()
            .filter { other ->
                val otherAcc = ownedAccountsById[other.accountId]
                other.verificationStatus != VerificationStatus.IGNORED &&
                    otherAcc != null &&
                    otherAcc.accountType != AccountType.CREDIT_CARD &&
                    otherAcc.accountType != AccountType.LOAN &&
                    other.direction == TransactionDirection.DEBIT &&
                    other.currency == candidate.currency &&
                    other.amountMinor == candidate.amountMinor &&
                    other.linkedTransactionId == null &&
                    matchesWindowOrReference(candidate, other, CC_SETTLEMENT_WINDOW_MS)
            }
            .sortedByDescending { other -> scoreTransferCandidate(candidate, other) }
            .firstOrNull()
    }

    private fun findPairedInternalTransfer(
        candidate: ParsedTransactionCandidate,
        resolvedAccount: Account,
        beneficiaryOwnAccount: Account?,
        oppositeDirection: TransactionDirection,
        ownedAccountsById: Map<String, Account>,
        recentTransactions: List<FinancialTransaction>,
    ): FinancialTransaction? {
        val isTransferHinted = candidate.transactionType == TransactionType.INTERNAL_TRANSFER ||
            SmsSignalFlag.SELF_TRANSFER_HINT in candidate.signalFlags ||
            beneficiaryOwnAccount != null

        return recentTransactions
            .asSequence()
            .filter { other ->
                val otherAcc = ownedAccountsById[other.accountId]
                if (otherAcc == null) return@filter false
                if (otherAcc.accountType == AccountType.CREDIT_CARD || otherAcc.accountType == AccountType.LOAN) {
                    return@filter false
                }
                if (other.verificationStatus == VerificationStatus.IGNORED) return@filter false
                if (other.accountId == resolvedAccount.id) return@filter false
                if (other.direction != oppositeDirection) return@filter false
                if (other.currency != candidate.currency) return@filter false
                if (other.amountMinor != candidate.amountMinor) return@filter false
                if (other.linkedTransactionId != null) return@filter false

                val exactRef = hasExactReferenceMatch(candidate, other)
                val deltaMs = abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs)
                if (deltaMs > INTERNAL_TRANSFER_WINDOW_MS) return@filter false

                when {
                    exactRef -> true
                    beneficiaryOwnAccount != null && other.accountId == beneficiaryOwnAccount.id -> true
                    deltaMs <= IMMEDIATE_TRANSFER_WINDOW_MS -> true
                    // Extended ±24h NEFT/IMPS window without exact UTR: require transfer signal or non-conflicting merchants
                    else -> {
                        val otherIsTransfer = other.transactionType == TransactionType.INTERNAL_TRANSFER ||
                            hasTransferKeyword(other.description) ||
                            hasTransferKeyword(other.rawMerchantText)
                        val candidateHasTransferKeyword = isTransferHinted ||
                            hasTransferKeyword(candidate.description) ||
                            hasTransferKeyword(candidate.rawMerchantText)
                        val distinctRetailMerchants = hasDistinctRetailMerchants(candidate, other)
                        (candidateHasTransferKeyword || otherIsTransfer) && !distinctRetailMerchants
                    }
                }
            }
            .sortedByDescending { other ->
                var score = scoreTransferCandidate(candidate, other)
                if (beneficiaryOwnAccount != null && other.accountId == beneficiaryOwnAccount.id) score += 60
                score
            }
            .firstOrNull()
    }

    private fun hasExactReferenceMatch(
        candidate: ParsedTransactionCandidate,
        other: FinancialTransaction,
    ): Boolean {
        val cRef = candidate.referenceNumber?.trim()?.takeIf { it.length >= 6 } ?: return false
        val oRef = other.referenceNumber?.trim()?.takeIf { it.length >= 6 } ?: return false
        return cRef.equals(oRef, ignoreCase = true)
    }

    private fun matchesWindowOrReference(
        candidate: ParsedTransactionCandidate,
        other: FinancialTransaction,
        windowMs: Long,
    ): Boolean {
        val deltaMs = abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs)
        return (hasExactReferenceMatch(candidate, other) && deltaMs <= INTERNAL_TRANSFER_WINDOW_MS) ||
            deltaMs <= windowMs
    }

    private fun scoreTransferCandidate(
        candidate: ParsedTransactionCandidate,
        other: FinancialTransaction,
    ): Int {
        var score = 0
        if (hasExactReferenceMatch(candidate, other)) score += 100
        val deltaMs = abs(other.occurredAtEpochMs - candidate.occurredAtEpochMs)
        if (deltaMs <= IMMEDIATE_TRANSFER_WINDOW_MS) score += 30
        if (other.transactionType == TransactionType.INTERNAL_TRANSFER ||
            other.transactionType == TransactionType.CREDIT_CARD_PAYMENT
        ) {
            score += 20
        }
        return score
    }

    private fun hasTransferKeyword(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        return lower.contains("neft") ||
            lower.contains("imps") ||
            lower.contains("rtgs") ||
            lower.contains("self") ||
            lower.contains("transfer") ||
            lower.contains("own a/c")
    }

    private fun hasDistinctRetailMerchants(
        candidate: ParsedTransactionCandidate,
        other: FinancialTransaction,
    ): Boolean {
        val cNorm = MerchantNormalizer.normalizeDescriptor(candidate.rawMerchantText)
        val oNorm = MerchantNormalizer.normalizeDescriptor(other.rawMerchantText ?: other.recipientName)
        if (cNorm.isEmpty() || oNorm.isEmpty()) return false
        if (cNorm == oNorm || cNorm.contains(oNorm) || oNorm.contains(cNorm)) return false
        return !hasTransferKeyword(cNorm) && !hasTransferKeyword(oNorm)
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
