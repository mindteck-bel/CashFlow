package com.cashflow.feature.accounts.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.DepositTerms
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.InstrumentKind
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.RetirementSchemeDetails
import com.cashflow.core.model.SipSchedule
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.ValuationSource
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.InvestmentPortfolioRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Models investment / retirement contributions as transfers into asset accounts — never as
 * ordinary consumption expenses. Valuations are recorded only from explicit user/imported data.
 */
@Singleton
class InvestmentLedgerUseCase @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val portfolioRepository: InvestmentPortfolioRepository,
    private val wallClock: WallClock,
) {
    /**
     * Records a contribution from [fundingAccountId] into [destinationAccountId]
     * (investment or retirement) as paired ledger legs using [TransactionType.INVESTMENT].
     * Operating P&L treats INVESTMENT as non-expense cash movement.
     */
    suspend fun recordContributionTransfer(
        fundingAccountId: String,
        destinationAccountId: String,
        amountInput: String,
        description: String,
        localDate: String,
        categoryId: String? = null,
    ): AppResult<Pair<FinancialTransaction, FinancialTransaction>> {
        val funding = accountRepository.getById(fundingAccountId)
            ?: return AppResult.Failure(AppError.NotFound("Funding account not found"))
        val destination = accountRepository.getById(destinationAccountId)
            ?: return AppResult.Failure(AppError.NotFound("Destination account not found"))
        if (!destination.accountType.isInvestment && !destination.accountType.isRetirement &&
            !destination.accountType.isDeposit
        ) {
            return AppResult.Failure(
                AppError.ValidationError(
                    "INVALID_DESTINATION",
                    "Destination must be an investment, retirement, or deposit account",
                ),
            )
        }
        if (funding.accountType.isLiability) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_FUNDING", "Fund contributions from an asset account"),
            )
        }
        val amount = when (val parsed = Money.parse(amountInput, funding.currency)) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (amount.amountMinor <= 0L) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Amount must be positive"))
        }
        if (destination.currency != funding.currency) {
            return AppResult.Failure(
                AppError.ValidationError("CURRENCY_MISMATCH", "Both accounts must use the same currency"),
            )
        }

        val now = wallClock.nowEpochMs()
        val debitId = "txn_${UUID.randomUUID().toString().take(12)}"
        val creditId = "txn_${UUID.randomUUID().toString().take(12)}"
        val cleanDescription = description.trim().ifBlank { "Investment contribution" }

        val debit = FinancialTransaction(
            id = debitId,
            amountMinor = amount.amountMinor,
            currency = funding.currency,
            transactionType = TransactionType.INVESTMENT,
            direction = TransactionDirection.DEBIT,
            occurredAtEpochMs = now,
            localDate = localDate,
            accountId = funding.id,
            counterpartyAccountId = destination.id,
            categoryId = categoryId,
            description = cleanDescription,
            linkedTransactionId = creditId,
            sourceType = TransactionSourceType.MANUAL,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = VerificationStatus.MANUALLY_ENTERED,
            dedupFingerprint = "inv_contrib_${debitId}",
            isExcludedFromTotals = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val credit = FinancialTransaction(
            id = creditId,
            amountMinor = amount.amountMinor,
            currency = destination.currency,
            transactionType = TransactionType.INVESTMENT,
            direction = TransactionDirection.CREDIT,
            occurredAtEpochMs = now,
            localDate = localDate,
            accountId = destination.id,
            counterpartyAccountId = funding.id,
            categoryId = categoryId,
            description = cleanDescription,
            linkedTransactionId = debitId,
            sourceType = TransactionSourceType.MANUAL,
            confidenceLevel = ConfidenceLevel.HIGH,
            confidenceScore = 100,
            verificationStatus = VerificationStatus.MANUALLY_ENTERED,
            dedupFingerprint = "inv_contrib_${creditId}",
            isExcludedFromTotals = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        transactionRepository.upsert(debit)
        transactionRepository.upsert(credit)
        reconcileAccount(funding.id, now)
        reconcileAccount(destination.id, now)
        return AppResult.Success(debit to credit)
    }

    suspend fun upsertHolding(
        accountId: String,
        displayName: String,
        instrumentKind: InstrumentKind,
        quantityMicro: Long = 0L,
        costBasisMinor: Long = 0L,
        symbolOrIsin: String? = null,
        folioOrDematRef: String? = null,
        currency: CurrencyCode = CurrencyCode.INR,
    ): AppResult<InvestmentHolding> {
        val account = accountRepository.getById(accountId)
            ?: return AppResult.Failure(AppError.NotFound("Account not found"))
        if (!account.accountType.isInvestment && account.accountType != com.cashflow.core.model.AccountType.BROKERAGE) {
            // Allow mutual fund / brokerage / other investment containers
            if (!account.accountType.isInvestment) {
                return AppResult.Failure(
                    AppError.ValidationError("INVALID_ACCOUNT", "Holdings belong under an investment account"),
                )
            }
        }
        val cleanName = displayName.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Holding name is too short"))
        }
        if (quantityMicro < 0L || costBasisMinor < 0L) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Quantity and cost must be non-negative"))
        }
        val now = wallClock.nowEpochMs()
        val holding = InvestmentHolding(
            id = "hold_${UUID.randomUUID().toString().take(12)}",
            accountId = accountId,
            instrumentKind = instrumentKind,
            displayName = cleanName,
            symbolOrIsin = symbolOrIsin?.trim()?.takeIf { it.isNotEmpty() },
            folioOrDematRef = folioOrDematRef?.trim()?.takeIf { it.isNotEmpty() },
            quantityMicro = quantityMicro,
            costBasisMinor = costBasisMinor,
            currency = currency,
            isArchived = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        portfolioRepository.upsertHolding(holding)
        return AppResult.Success(holding)
    }

    suspend fun recordManualValuation(
        holdingId: String,
        valueInput: String,
        asOfEpochMs: Long,
        unitPriceInput: String? = null,
        notes: String? = null,
    ): AppResult<HoldingValuation> {
        val holding = portfolioRepository.getHoldingById(holdingId)
            ?: return AppResult.Failure(AppError.NotFound("Holding not found"))
        val value = when (val parsed = Money.parse(valueInput, holding.currency)) {
            is AppResult.Failure -> return parsed
            is AppResult.Success -> parsed.value
        }
        if (value.amountMinor < 0L) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Value must be non-negative"))
        }
        val unitPriceMinor = if (unitPriceInput.isNullOrBlank()) {
            null
        } else {
            when (val parsed = Money.parse(unitPriceInput, holding.currency)) {
                is AppResult.Failure -> return parsed
                is AppResult.Success -> parsed.value.amountMinor
            }
        }
        val now = wallClock.nowEpochMs()
        val valuation = HoldingValuation(
            id = "hval_${UUID.randomUUID().toString().take(12)}",
            holdingId = holdingId,
            asOfEpochMs = asOfEpochMs,
            valueMinor = value.amountMinor,
            unitPriceMinor = unitPriceMinor,
            source = ValuationSource.MANUAL,
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            currency = holding.currency,
            recordedAtEpochMs = now,
        )
        portfolioRepository.insertValuation(valuation)
        return AppResult.Success(valuation)
    }

    suspend fun upsertDepositTerms(terms: DepositTerms): AppResult<DepositTerms> {
        val account = accountRepository.getById(terms.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Account not found"))
        if (!account.accountType.isDeposit) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_ACCOUNT", "Deposit terms apply only to FD/RD accounts"),
            )
        }
        portfolioRepository.upsertDepositTerms(terms)
        return AppResult.Success(terms)
    }

    suspend fun upsertRetirementDetails(details: RetirementSchemeDetails): AppResult<RetirementSchemeDetails> {
        val account = accountRepository.getById(details.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Account not found"))
        if (!account.accountType.isRetirement) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_ACCOUNT", "Scheme details apply only to retirement accounts"),
            )
        }
        portfolioRepository.upsertRetirementDetails(details)
        return AppResult.Success(details)
    }

    suspend fun upsertSipSchedule(schedule: SipSchedule): AppResult<SipSchedule> {
        if (schedule.amountMinor <= 0L) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "SIP amount must be positive"))
        }
        val account = accountRepository.getById(schedule.accountId)
            ?: return AppResult.Failure(AppError.NotFound("Investment account not found"))
        if (!account.accountType.isInvestment) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_ACCOUNT", "SIP schedules link to an investment account"),
            )
        }
        portfolioRepository.upsertSipSchedule(schedule)
        return AppResult.Success(schedule)
    }

    private suspend fun reconcileAccount(accountId: String, nowEpochMs: Long) {
        AccountBalanceReconciler.reconcileAndPersistAccountBalance(
            accountId = accountId,
            accountRepository = accountRepository,
            transactionRepository = transactionRepository,
            nowEpochMs = nowEpochMs,
        )
    }
}
