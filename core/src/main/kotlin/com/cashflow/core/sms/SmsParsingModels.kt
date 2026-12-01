package com.cashflow.core.sms

import com.cashflow.core.model.AccountType
import com.cashflow.core.model.SmsClassificationOutcome
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.money.CurrencyCode

data class RawSmsInput(
    val senderAddress: String,
    val body: String,
    val receivedAtEpochMs: Long,
    val androidSmsId: Long? = null,
)

enum class SmsSenderCategory {
    BANK,
    CREDIT_CARD,
    UPI_APP,
    WALLET,
    UNKNOWN,
}

data class CanonicalSenderInfo(
    val rawSender: String,
    val normalizedCode: String,
    val bankName: String?,
    val category: SmsSenderCategory,
    val defaultAccountType: AccountType,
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
    SELF_TRANSFER_HINT,
    PERSONAL_P2P_HINT,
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
) {
    init {
        require(amountMinor > 0L) { "Parsed transaction amount must be positive minor units" }
        require(maskedAccountSuffix == null || maskedAccountSuffix.length <= 4) {
            "maskedAccountSuffix must be at most 4 characters"
        }
    }
}

sealed interface SmsParseOutcome {
    val senderInfo: CanonicalSenderInfo
    val bodySha256: String

    data class ParsedTransactions(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val maskedAccountSuffix: String?,
        val redactedSnippet: String,
        val candidates: List<ParsedTransactionCandidate>,
        val reportedBalanceMinor: Long? = null,
        val reportedBalanceCurrency: CurrencyCode = CurrencyCode.INR,
        val reportedAccountTypeHint: AccountType = senderInfo.defaultAccountType,
    ) : SmsParseOutcome

    data class BalanceAlertOnly(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val maskedAccountSuffix: String?,
        val redactedSnippet: String,
        val reportedBalanceMinor: Long,
        val currency: CurrencyCode,
        val accountTypeHint: AccountType,
    ) : SmsParseOutcome

    data class RejectedNonTransaction(
        override val senderInfo: CanonicalSenderInfo,
        override val bodySha256: String,
        val classificationOutcome: SmsClassificationOutcome,
        val reason: String,
    ) : SmsParseOutcome
}
