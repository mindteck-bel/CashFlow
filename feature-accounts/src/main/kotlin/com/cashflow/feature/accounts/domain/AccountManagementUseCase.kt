package com.cashflow.feature.accounts.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AccountInput(
    val name: String,
    val accountType: AccountType,
    val institutionName: String? = null,
    val maskedNumberInput: String? = null,
    val upiHandleSuffix: String? = null,
    val currency: CurrencyCode = CurrencyCode.INR,
    val openingBalanceInput: String = "0.00",
    val creditLimitInput: String? = null,
    val trackCardPurchasesIndividually: Boolean = true,
    val billingCycleDay: Int? = null,
)

enum class ManualAdjustmentMode {
    /** Records a manual reported balance snapshot without mutating the transaction ledger. */
    RECORD_REPORTED_SNAPSHOT,

    /** Adjusts the account opening balance so calculated balance equals the verified balance cleanly. */
    ALIGN_OPENING_BALANCE,
}

data class AccountPortfolioSummary(
    val currency: CurrencyCode,
    val netCalculatedBalance: Money,
    val totalReportedBalance: Money?,
    val reportedAccountCount: Int,
    val activeAccountCount: Int,
    val excludedTransferVolume: Money,
    val excludedCardSettlementVolume: Money,
    val totalAssets: Money = netCalculatedBalance,
    val totalLiabilities: Money = Money.zero(currency),
    val netWorth: Money = netCalculatedBalance,
    val totalAvailableCreditLimit: Money = Money.zero(currency),
)

/**
 * Manages bank, credit card, cash, UPI-linked, and custom accounts while strictly distinguishing
 * ledger-calculated balances from bank-reported balance snapshots and avoiding transfer/CC double counting.
 */
@Singleton
class AccountManagementUseCase @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val balanceSnapshotRepository: BalanceSnapshotRepository,
    private val wallClock: WallClock,
) {
    suspend fun createAccount(input: AccountInput): AppResult<Account> {
        val cleanName = input.name.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Account name must be at least 2 characters"))
        }
        val opening = when (val res = Money.parse(input.openingBalanceInput.ifBlank { "0.00" }, input.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        val creditLimit = input.creditLimitInput?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            when (val res = Money.parse(raw, input.currency)) {
                is AppResult.Failure -> return res
                is AppResult.Success -> res.value.amountMinor
            }
        }
        val cleanMask = sanitizeMaskedSuffix(input.maskedNumberInput)
        val now = wallClock.nowEpochMs()
        val draft = Account(
            id = "acc_${UUID.randomUUID().toString().take(12)}",
            name = cleanName,
            accountType = input.accountType,
            institutionName = input.institutionName?.trim()?.takeIf { it.isNotEmpty() },
            maskedNumber = cleanMask,
            upiHandleSuffix = input.upiHandleSuffix?.trim()?.takeIf { it.isNotEmpty() },
            currency = input.currency,
            openingBalanceMinor = opening.amountMinor,
            calculatedBalanceMinor = opening.amountMinor,
            creditLimitMinor = if (input.accountType == AccountType.CREDIT_CARD) creditLimit else null,
            trackCardPurchasesIndividually = input.trackCardPurchasesIndividually,
            billingCycleDay = input.billingCycleDay?.takeIf { it in 1..31 },
            isArchived = false,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val initialRec = AccountBalanceReconciler.reconcile(draft, emptyList())
        val account = draft.copy(
            calculatedBalanceMinor = initialRec.calculatedBalance.amountMinor,
            creditCardOutstandingMinor = if (draft.accountType == AccountType.CREDIT_CARD) {
                initialRec.outstandingLiability?.amountMinor
            } else {
                null
            },
            availableCreditLimitMinor = if (draft.accountType == AccountType.CREDIT_CARD) {
                initialRec.availableCreditLimit?.amountMinor
            } else {
                null
            },
        )
        accountRepository.upsert(account)
        return AppResult.Success(account)
    }

    suspend fun updateAccount(accountId: String, input: AccountInput): AppResult<Account> {
        val existing = accountRepository.getById(accountId)
            ?: return AppResult.Failure(AppError.NotFound("Account not found"))
        val cleanName = input.name.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_NAME", "Account name must be at least 2 characters"))
        }
        val opening = when (val res = Money.parse(input.openingBalanceInput.ifBlank { "0.00" }, existing.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        val creditLimit = input.creditLimitInput?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            when (val res = Money.parse(raw, existing.currency)) {
                is AppResult.Failure -> return res
                is AppResult.Success -> res.value.amountMinor
            }
        }
        val cleanMask = sanitizeMaskedSuffix(input.maskedNumberInput)
        val now = wallClock.nowEpochMs()

        val draft = existing.copy(
            name = cleanName,
            accountType = input.accountType,
            institutionName = input.institutionName?.trim()?.takeIf { it.isNotEmpty() },
            maskedNumber = cleanMask,
            upiHandleSuffix = input.upiHandleSuffix?.trim()?.takeIf { it.isNotEmpty() },
            openingBalanceMinor = opening.amountMinor,
            creditLimitMinor = if (input.accountType == AccountType.CREDIT_CARD) creditLimit else null,
            trackCardPurchasesIndividually = input.trackCardPurchasesIndividually,
            billingCycleDay = input.billingCycleDay?.takeIf { it in 1..31 },
            updatedAtEpochMs = now,
        )
        val txns = transactionRepository.getByAccountId(accountId)
        val reconciled = AccountBalanceReconciler.reconcile(draft, txns)
        val updated = draft.copy(
            calculatedBalanceMinor = reconciled.calculatedBalance.amountMinor,
            creditCardOutstandingMinor = if (draft.accountType == AccountType.CREDIT_CARD) {
                reconciled.outstandingLiability?.amountMinor
            } else {
                null
            },
            availableCreditLimitMinor = if (draft.accountType == AccountType.CREDIT_CARD) {
                if (draft.creditLimitMinor != null) {
                    reconciled.availableCreditLimit?.amountMinor
                } else {
                    draft.availableCreditLimitMinor
                }
            } else {
                null
            },
        )
        accountRepository.upsert(updated)
        return AppResult.Success(updated)
    }

    suspend fun setArchived(accountId: String, archived: Boolean) {
        accountRepository.setArchived(accountId, archived, wallClock.nowEpochMs())
    }

    /**
     * Applies a manual balance reconciliation either by recording a verified manual snapshot
     * (leaving calculated ledger untouched so delta is transparent) or by aligning the
     * opening balance so calculated == verified reported balance cleanly without distorting
     * income/expense totals.
     */
    suspend fun applyManualBalanceAdjustment(
        accountId: String,
        targetBalanceInput: String,
        mode: ManualAdjustmentMode,
    ): AppResult<AccountReconciliationResult> {
        val account = accountRepository.getById(accountId)
            ?: return AppResult.Failure(AppError.NotFound("Account not found"))
        val targetMoney = when (val res = Money.parse(targetBalanceInput, account.currency)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        val now = wallClock.nowEpochMs()
        val txns = transactionRepository.getByAccountId(accountId)
        val currentReconciliation = AccountBalanceReconciler.reconcile(account, txns)

        val effectiveAccount = when (mode) {
            ManualAdjustmentMode.RECORD_REPORTED_SNAPSHOT -> {
                account.copy(
                    calculatedBalanceMinor = currentReconciliation.calculatedBalance.amountMinor,
                    creditCardOutstandingMinor = if (account.accountType == AccountType.CREDIT_CARD) {
                        currentReconciliation.outstandingLiability?.amountMinor
                    } else {
                        account.creditCardOutstandingMinor
                    },
                    lastReportedBalanceMinor = targetMoney.amountMinor,
                    lastReportedBalanceAtEpochMs = now,
                    updatedAtEpochMs = now,
                )
            }
            ManualAdjustmentMode.ALIGN_OPENING_BALANCE -> {
                val alignedDraft = if (AccountBalanceReconciler.isLiabilityAccount(account.accountType)) {
                    val currentOutstanding = currentReconciliation.outstandingLiability?.amountMinor ?: 0L
                    val delta = Math.subtractExact(targetMoney.amountMinor, currentOutstanding)
                    val newOpening = maxOf(0L, Math.addExact(kotlin.math.abs(account.openingBalanceMinor), delta))
                    account.copy(
                        openingBalanceMinor = newOpening,
                        lastReportedBalanceMinor = targetMoney.amountMinor,
                        lastReportedBalanceAtEpochMs = now,
                        updatedAtEpochMs = now,
                    )
                } else {
                    val delta = Math.subtractExact(
                        targetMoney.amountMinor,
                        currentReconciliation.calculatedBalance.amountMinor,
                    )
                    account.copy(
                        openingBalanceMinor = Math.addExact(account.openingBalanceMinor, delta),
                        lastReportedBalanceMinor = targetMoney.amountMinor,
                        lastReportedBalanceAtEpochMs = now,
                        updatedAtEpochMs = now,
                    )
                }
                val alignedRec = AccountBalanceReconciler.reconcile(alignedDraft, txns)
                alignedDraft.copy(
                    calculatedBalanceMinor = alignedRec.calculatedBalance.amountMinor,
                    creditCardOutstandingMinor = if (alignedDraft.accountType == AccountType.CREDIT_CARD) {
                        alignedRec.outstandingLiability?.amountMinor
                    } else {
                        alignedDraft.creditCardOutstandingMinor
                    },
                    availableCreditLimitMinor = if (alignedDraft.accountType == AccountType.CREDIT_CARD &&
                        alignedDraft.creditLimitMinor != null
                    ) {
                        alignedRec.availableCreditLimit?.amountMinor
                    } else {
                        alignedDraft.availableCreditLimitMinor
                    },
                )
            }
        }

        accountRepository.upsert(effectiveAccount)

        val snapshot = BalanceSnapshot(
            id = "bs_manual_${UUID.randomUUID().toString().take(12)}",
            accountId = accountId,
            reportedBalanceMinor = targetMoney.amountMinor,
            calculatedBalanceAtTimeMinor = effectiveAccount.calculatedBalanceMinor,
            currency = account.currency,
            source = BalanceSnapshotSource.MANUAL_ADJUSTMENT,
            recordedAtEpochMs = now,
        )
        balanceSnapshotRepository.insert(snapshot)

        return AppResult.Success(
            AccountBalanceReconciler.reconcile(effectiveAccount, txns, snapshot),
        )
    }

    /**
     * Matches an incoming SMS account hint (institution name + masked 4-digit suffix)
     * against active local accounts deterministically.
     */
    suspend fun matchAccountBySmsHints(
        institutionName: String?,
        maskedSuffix: String?,
    ): Account? {
        val accounts = accountRepository.getAll().filterNot { it.isArchived }
        return matchAccountInList(accounts, institutionName, maskedSuffix)
    }

    companion object {
        fun sanitizeMaskedSuffix(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val digits = raw.filter { it.isDigit() }
            return digits.takeLast(4).takeIf { it.isNotEmpty() }
        }

        /**
         * Pure deterministic SMS account suffix matcher:
         * 1. Exact institution (case-insensitive substring) + exact masked suffix.
         * 2. Unique masked suffix across all active accounts.
         * 3. Unique institution match when suffix is absent.
         */
        fun matchAccountInList(
            activeAccounts: List<Account>,
            institutionName: String?,
            maskedSuffix: String?,
        ): Account? {
            val cleanSuffix = sanitizeMaskedSuffix(maskedSuffix)
            val cleanInst = institutionName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

            if (cleanSuffix != null && cleanInst != null) {
                activeAccounts.firstOrNull { acc ->
                    acc.maskedNumber == cleanSuffix &&
                        acc.institutionName?.lowercase()?.let { inst ->
                            inst.contains(cleanInst) || cleanInst.contains(inst)
                        } == true
                }?.let { return it }
            }

            if (cleanSuffix != null) {
                val suffixMatches = activeAccounts.filter { it.maskedNumber == cleanSuffix }
                if (suffixMatches.size == 1) return suffixMatches.first()
            }

            if (cleanInst != null && cleanSuffix == null) {
                val instMatches = activeAccounts.filter { acc ->
                    acc.institutionName?.lowercase()?.let { inst ->
                        inst.contains(cleanInst) || cleanInst.contains(inst)
                    } == true
                }
                if (instMatches.size == 1) return instMatches.first()
            }

            return null
        }

        /**
         * Computes net balances across active accounts without double-counting internal transfers
         * or credit card bill settlements:
         * - Each internal transfer debits Account A and credits Account B by the exact same amount,
         *   so net sum across accounts remains invariant.
         * - Each credit card bill settlement debits Bank A and credits Credit Card B by the exact
         *   same amount, keeping net worth invariant while FinancialSummaryCalculator excludes both
         *   from spending totals.
         */
        fun summarizePortfolio(
            accounts: List<Account>,
            transactions: List<FinancialTransaction>,
            reconciliationsByAccountId: Map<String, AccountReconciliationResult>,
            currency: CurrencyCode = CurrencyCode.INR,
        ): AccountPortfolioSummary {
            val active = accounts.filter {
                !it.isArchived &&
                    it.currency == currency &&
                    it.ownershipStatus != com.cashflow.core.model.AccountOwnershipStatus.UNASSIGNED_SYSTEM
            }
            var totalAssetsMinor = 0L
            var totalLiabilitiesMinor = 0L
            var totalAvailableCreditMinor = 0L
            var totalReportedMinor = 0L
            var reportedCount = 0

            for (acc in active) {
                val rec = reconciliationsByAccountId[acc.id]
                if (AccountBalanceReconciler.isLiabilityAccount(acc.accountType)) {
                    val liabilityMinor = rec?.outstandingLiability?.amountMinor
                        ?: if (acc.accountType == AccountType.CREDIT_CARD && acc.creditCardOutstandingMinor != null) {
                            acc.creditCardOutstandingMinor!!
                        } else {
                            kotlin.math.abs(minOf(0L, rec?.calculatedBalance?.amountMinor ?: acc.calculatedBalanceMinor))
                        }
                    totalLiabilitiesMinor = Math.addExact(totalLiabilitiesMinor, liabilityMinor)

                    if (acc.accountType == AccountType.CREDIT_CARD) {
                        val availLimit = rec?.availableCreditLimit?.amountMinor ?: acc.availableCreditLimitMinor
                        if (availLimit != null && availLimit > 0L) {
                            totalAvailableCreditMinor = Math.addExact(totalAvailableCreditMinor, availLimit)
                        }
                    }
                } else {
                    val calcMinor = rec?.calculatedBalance?.amountMinor ?: acc.calculatedBalanceMinor
                    totalAssetsMinor = Math.addExact(totalAssetsMinor, calcMinor)

                    val reportedMinor = rec?.reportedBalance?.amountMinor ?: acc.lastReportedBalanceMinor
                    if (reportedMinor != null) {
                        totalReportedMinor = Math.addExact(totalReportedMinor, reportedMinor)
                        reportedCount++
                    }
                }
            }

            val netWorthMinor = Math.subtractExact(totalAssetsMinor, totalLiabilitiesMinor)
            val financialSummary = FinancialSummaryCalculator.summarize(
                transactions = transactions,
                currency = currency,
                accountsById = accounts.associateBy { it.id },
            )

            return AccountPortfolioSummary(
                currency = currency,
                netCalculatedBalance = Money(netWorthMinor, currency),
                totalReportedBalance = if (reportedCount > 0) Money(totalReportedMinor, currency) else null,
                reportedAccountCount = reportedCount,
                activeAccountCount = active.size,
                excludedTransferVolume = financialSummary.excludedTransferVolume,
                excludedCardSettlementVolume = financialSummary.excludedCardSettlementVolume,
                totalAssets = Money(totalAssetsMinor, currency),
                totalLiabilities = Money(totalLiabilitiesMinor, currency),
                netWorth = Money(netWorthMinor, currency),
                totalAvailableCreditLimit = Money(totalAvailableCreditMinor, currency),
            )
        }
    }
}
