package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.FinancialMessageCategory
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.SmsSourceChannel
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.money.CurrencyCode

enum class DltCategory {
    TRANSACTIONAL,
    SERVICE,
    PROMOTIONAL,
    GOVERNMENT,
    UNKNOWN,
}

data class RawSmsInput(
    val senderAddress: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val androidSmsId: Long? = null,
    val sourceChannel: SmsSourceChannel = SmsSourceChannel.SMS_INBOX,
)

enum class SmsSenderCategory {
    BANK,
    CREDIT_CARD,
    UPI_APP,
    WALLET,
    NBFC_LENDER,
    UNKNOWN,
}

data class CanonicalSenderInfo(
    val rawSender: String,
    val normalizedCode: String,
    val bankName: String?,
    val category: SmsSenderCategory,
    val defaultAccountType: AccountType,
    val canonicalInstitutionKey: String? = null,
    val dltCategory: DltCategory = DltCategory.UNKNOWN,
)

enum class SmsSignalFlag {
    UPI,
    CREDIT_CARD,
    DEBIT_CARD,
    BANK_TRANSFER,
    WALLET,
    ATM_CASH,
    EMI_MANDATE,
    SUBSCRIPTION_HINT,
    REFUND_REVERSAL,
    SALARY_HINT,
    CREDIT_CARD_SETTLEMENT_HINT,
    CREDIT_CARD_PURCHASE_HINT,
    LOAN_DISBURSEMENT_HINT,
    LOAN_REPAYMENT_HINT,
    SELF_TRANSFER_HINT,
    PERSONAL_P2P_HINT,
    MEAL_BENEFIT_HINT,
}

data class ParsedTransactionCandidate(
    val amountMinor: Long,
    val currency: CurrencyCode,
    val transactionType: TransactionType,
    val direction: TransactionDirection,
    val occurredAtEpochMs: Long,
    val localDate: String,
    val bankName: String?,
    val accountTypeHint: AccountType,
    val maskedAccountSuffix: String?,
    val rawMerchantText: String?,
    val upiVpa: String?,
    val referenceNumber: String?,
    val availableBalanceMinor: Long?,
    val description: String?,
    val parserRuleId: String,
    val isGenericFallback: Boolean = false,
    val signalFlags: Set<SmsSignalFlag> = emptySet(),
    val availableCreditLimitMinor: Long? = null,
    val upiNarration: String? = null,
    val counterpartyName: String? = null,
    val beneficiaryAccountMask: String? = null,
    val principalMinor: Long? = null,
    val interestMinor: Long? = null,
    val detectedAccountHint: String? = null,
    val messageCategory: FinancialMessageCategory = FinancialMessageCategory.TRANSACTION_ALERT,
) {
    init {
        require(amountMinor > 0L) { "Parsed transaction amount must be positive minor units" }
        require(maskedAccountSuffix == null || maskedAccountSuffix.length <= 4) {
            "maskedAccountSuffix must be at most 4 characters"
        }
        require(beneficiaryAccountMask == null || beneficiaryAccountMask.length <= 4) {
            "beneficiaryAccountMask must be at most 4 characters"
        }
    }
}

sealed interface SmsParseOutcome {
    val senderInfo: CanonicalSenderInfo
    val bodySha256: String
    val messageCategory: FinancialMessageCategory

    data class ParsedTransactions(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val maskedAccountSuffix: String?,
        val redactedSnippet: String,
        val candidates: List<ParsedTransactionCandidate>,
        val reportedBalanceMinor: Long? = null,
        val reportedBalanceCurrency: CurrencyCode = CurrencyCode.INR,
        val reportedAccountTypeHint: AccountType = senderInfo.defaultAccountType,
        override val messageCategory: FinancialMessageCategory = FinancialMessageCategory.TRANSACTION_ALERT,
        val reportedAvailableCreditLimitMinor: Long? = null,
    ) : SmsParseOutcome

    data class BalanceAlertOnly(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val maskedAccountSuffix: String?,
        val redactedSnippet: String,
        val reportedBalanceMinor: Long,
        val currency: CurrencyCode,
        val accountTypeHint: AccountType,
        override val messageCategory: FinancialMessageCategory = FinancialMessageCategory.BALANCE_ALERT,
        val isCreditLimitAlert: Boolean = false,
    ) : SmsParseOutcome

    data class RejectedNonTransaction(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val classificationOutcome: SmsClassificationOutcome,
        val reason: String,
        override val messageCategory: FinancialMessageCategory = FinancialMessageCategory.NON_FINANCIAL_INFO,
    ) : SmsParseOutcome
}
