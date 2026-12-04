package com.cashflow.feature.accounts.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.finance.PortfolioOverviewCalculator
import com.cashflow.core.finance.ValueProvenance
import com.cashflow.core.intelligence.AccountIdentityResolver
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.BalanceSnapshotSource
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.HoldingValuation
import com.cashflow.core.model.IgnoredAccountReference
import com.cashflow.core.model.InvestmentHolding
import com.cashflow.core.model.LoanKind
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountMaintenanceStore
import com.cashflow.core.repository.AccountMergeResult
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.IgnoredAccountReferenceRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.sms.SmsSenderClassifier
import com.cashflow.core.time.WallClock
import java.math.BigDecimal
import java.math.RoundingMode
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
    val loanOriginalPrincipalInput: String? = null,
    val loanInterestRateInput: String? = null,
    val loanEmiAmountInput: String? = null,
    val loanEmiDay: Int? = null,
    val loanKind: LoanKind? = null,
    val customAccountTypeId: String? = null,
)

enum class ManualAdjustmentMode {
    /** Records a manual reported balance snapshot without mutating the transaction ledger. */
    RECORD_REPORTED_SNAPSHOT,

    /** Adjusts the account opening balance so calculated balance equals the verified balance cleanly. */
    ALIGN_OPENING_BALANCE,
}

data class PendingDetectedAccountGroup(
    val detectedAccountHint: String,
    val institutionName: String?,
    val maskedNumber: String?,
    val suggestedAccountType: AccountType,
    val transactionIds: List<String>,
    val transactionCount: Int,
    val sampleAmountDisplay: String,
    val latestLocalDate: String,
)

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
    val totalCreditLimit: Money = Money.zero(currency),
    val investmentValue: Money = Money.zero(currency),
    val retirementSavings: Money = Money.zero(currency),
    val bankAndCashBalances: Money = Money.zero(currency),
    val mealBenefitBalances: Money = Money.zero(currency),
    val creditCardOutstanding: Money = Money.zero(currency),
    val loanPrincipalOutstanding: Money = Money.zero(currency),
    val investmentProvenance: ValueProvenance = ValueProvenance.NONE,
    val bankAndCashAccountCount: Int = 0,
    val mealBenefitAccountCount: Int = 0,
    val investmentAccountCount: Int = 0,
    val retirementAccountCount: Int = 0,
    val creditCardAccountCount: Int = 0,
    val loanAccountCount: Int = 0,
)

/**
 * Manages bank, credit card, loan, wallet, cash, UPI-linked, and custom accounts while strictly
 * distinguishing ledger-calculated balances from bank-reported balance snapshots, preventing
 * duplicate auto-creation via ownership confirmation, and supporting atomic duplicate merging.
 */
@Singleton
class AccountManagementUseCase @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val balanceSnapshotRepository: BalanceSnapshotRepository,
    private val accountMaintenanceStore: AccountMaintenanceStore,
    private val ignoredAccountReferenceRepository: IgnoredAccountReferenceRepository,
    private val clarificationRepository: ClarificationRepository,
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
        val creditLimit = parseOptionalMoneyMinor(input.creditLimitInput, input.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanOriginalPrincipal = parseOptionalMoneyMinor(input.loanOriginalPrincipalInput, input.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanEmiAmount = parseOptionalMoneyMinor(input.loanEmiAmountInput, input.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanInterestRateBps = parseOptionalInterestRateBps(input.loanInterestRateInput)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }

        val cleanInstitution = input.institutionName?.trim()?.takeIf { it.isNotEmpty() }
        val canonicalKey = SmsSenderClassifier.canonicalizeInstitutionKey(cleanInstitution ?: cleanName)
        val cleanMask = sanitizeMaskedSuffix(input.maskedNumberInput)
        val now = wallClock.nowEpochMs()

        val draft = Account(
            id = "acc_${UUID.randomUUID().toString().take(12)}",
            name = cleanName,
            accountType = input.accountType,
            institutionName = cleanInstitution,
            canonicalInstitutionKey = canonicalKey,
            maskedNumber = cleanMask,
            upiHandleSuffix = input.upiHandleSuffix?.trim()?.takeIf { it.isNotEmpty() },
            currency = input.currency,
            openingBalanceMinor = opening.amountMinor,
            calculatedBalanceMinor = opening.amountMinor,
            creditLimitMinor = if (input.accountType == AccountType.CREDIT_CARD) creditLimit else null,
            trackCardPurchasesIndividually = input.trackCardPurchasesIndividually,
            billingCycleDay = input.billingCycleDay?.takeIf { it in 1..31 },
            loanOriginalPrincipalMinor = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanOriginalPrincipal ?: kotlin.math.abs(opening.amountMinor).takeIf { it > 0L }
            } else {
                null
            },
            loanInterestRateBps = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanInterestRateBps
            } else {
                null
            },
            loanEmiAmountMinor = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanEmiAmount
            } else {
                null
            },
            loanEmiDay = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                input.loanEmiDay?.takeIf { it in 1..31 }
            } else {
                null
            },
            loanKind = if (input.accountType == AccountType.LOAN) {
                input.loanKind ?: LoanKind.OTHER
            } else {
                null
            },
            customAccountTypeId = if (input.accountType == AccountType.CUSTOM) {
                input.customAccountTypeId
            } else {
                null
            },
            ownershipStatus = AccountOwnershipStatus.CONFIRMED,
            isAutoCreated = false,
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
        val creditLimit = parseOptionalMoneyMinor(input.creditLimitInput, existing.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanOriginalPrincipal = parseOptionalMoneyMinor(input.loanOriginalPrincipalInput, existing.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanEmiAmount = parseOptionalMoneyMinor(input.loanEmiAmountInput, existing.currency)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }
        val loanInterestRateBps = parseOptionalInterestRateBps(input.loanInterestRateInput)
            .let { if (it is AppResult.Failure) return it else (it as AppResult.Success).value }

        val cleanInstitution = input.institutionName?.trim()?.takeIf { it.isNotEmpty() }
        val canonicalKey = SmsSenderClassifier.canonicalizeInstitutionKey(cleanInstitution ?: cleanName)
        val cleanMask = sanitizeMaskedSuffix(input.maskedNumberInput)
        val now = wallClock.nowEpochMs()

        val draft = existing.copy(
            name = cleanName,
            accountType = input.accountType,
            institutionName = cleanInstitution,
            canonicalInstitutionKey = canonicalKey,
            maskedNumber = cleanMask,
            upiHandleSuffix = input.upiHandleSuffix?.trim()?.takeIf { it.isNotEmpty() },
            openingBalanceMinor = opening.amountMinor,
            creditLimitMinor = if (input.accountType == AccountType.CREDIT_CARD) creditLimit else null,
            trackCardPurchasesIndividually = input.trackCardPurchasesIndividually,
            billingCycleDay = input.billingCycleDay?.takeIf { it in 1..31 },
            loanOriginalPrincipalMinor = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanOriginalPrincipal ?: existing.loanOriginalPrincipalMinor
            } else {
                null
            },
            loanInterestRateBps = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanInterestRateBps ?: existing.loanInterestRateBps
            } else {
                null
            },
            loanEmiAmountMinor = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                loanEmiAmount ?: existing.loanEmiAmountMinor
            } else {
                null
            },
            loanEmiDay = if (input.accountType == AccountType.LOAN ||
                input.accountType == AccountType.OTHER_BORROWING
            ) {
                input.loanEmiDay?.takeIf { it in 1..31 } ?: existing.loanEmiDay
            } else {
                null
            },
            loanKind = if (input.accountType == AccountType.LOAN) {
                input.loanKind ?: existing.loanKind ?: LoanKind.OTHER
            } else {
                null
            },
            customAccountTypeId = if (input.accountType == AccountType.CUSTOM) {
                input.customAccountTypeId ?: existing.customAccountTypeId
            } else {
                null
            },
            ownershipStatus = AccountOwnershipStatus.CONFIRMED,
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
     * Atomically consolidates [sourceAccountId] into [targetAccountId], moving 100% of transactions,
     * counterparty links, balance snapshots, subscriptions, recurring patterns, and goal links,
     * preserving missing metadata on the target, recomputing target balances, and deleting the source.
     */
    suspend fun mergeAccounts(
        sourceAccountId: String,
        targetAccountId: String,
    ): AppResult<AccountMergeResult> {
        if (sourceAccountId == targetAccountId) {
            return AppResult.Failure(AppError.ValidationError("SAME_ACCOUNT", "Choose two different accounts to merge"))
        }
        if (sourceAccountId == AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID ||
            targetAccountId == AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID
        ) {
            return AppResult.Failure(AppError.ValidationError("SYSTEM_ACCOUNT", "System staging account cannot be merged"))
        }
        val source = accountRepository.getById(sourceAccountId)
            ?: return AppResult.Failure(AppError.NotFound("Source account not found"))
        val target = accountRepository.getById(targetAccountId)
            ?: return AppResult.Failure(AppError.NotFound("Target account not found"))
        if (source.currency != target.currency) {
            return AppResult.Failure(AppError.ValidationError("CURRENCY_MISMATCH", "Accounts must use the same currency"))
        }
        val result = accountMaintenanceStore.mergeAccountsAtomic(
            sourceAccountId = sourceAccountId,
            targetAccountId = targetAccountId,
            nowEpochMs = wallClock.nowEpochMs(),
        ) ?: return AppResult.Failure(AppError.Storage("Could not merge accounts"))
        return AppResult.Success(result)
    }

    /**
     * Ownership Action 1: Link staged transaction(s) matching [detectedAccountHint] (or [sourceTransactionId])
     * to an existing confirmed owned account, backfilling missing bank/mask metadata if blank and
     * reconciling the target account balance.
     */
    suspend fun linkStagedAccountToExisting(
        detectedAccountHint: String?,
        sourceTransactionId: String? = null,
        targetAccountId: String,
    ): AppResult<Int> {
        val target = accountRepository.getById(targetAccountId)
            ?: return AppResult.Failure(AppError.NotFound("Target account not found"))
        if (target.ownershipStatus == AccountOwnershipStatus.UNASSIGNED_SYSTEM) {
            return AppResult.Failure(AppError.ValidationError("INVALID_TARGET", "Choose one of your own accounts"))
        }
        val stagedTxns = findMatchingStagedTransactions(detectedAccountHint, sourceTransactionId)
        if (stagedTxns.isEmpty()) return AppResult.Success(0)

        val now = wallClock.nowEpochMs()
        val parsedRef = AccountIdentityResolver.parseDetectedAccountHint(
            detectedAccountHint ?: stagedTxns.firstOrNull()?.detectedAccountHint,
        )
        val enrichedTarget = target.copy(
            institutionName = target.institutionName?.takeIf { it.isNotBlank() } ?: parsedRef?.institutionName,
            canonicalInstitutionKey = target.canonicalInstitutionKey?.takeIf { it.isNotBlank() }
                ?: parsedRef?.canonicalInstitutionKey
                ?: AccountIdentityResolver.canonicalKeyForAccount(target),
            maskedNumber = target.maskedNumber?.takeIf { it.isNotBlank() } ?: parsedRef?.maskedNumber,
            ownershipStatus = AccountOwnershipStatus.CONFIRMED,
            updatedAtEpochMs = now,
        )

        val moved = accountMaintenanceStore.reassignStagedTransactionsAtomic(
            transactionIds = stagedTxns.map { it.id },
            targetAccountId = target.id,
            updatedTargetAccount = enrichedTarget,
            nowEpochMs = now,
        )
        finalizeStagedOwnershipClarifications(stagedTxns, now)
        return AppResult.Success(moved)
    }

    /**
     * Ownership Action 2: Confirm a newly detected account reference as the user's own account,
     * creating a `CONFIRMED` account and moving all matching staged transactions onto it atomically.
     */
    suspend fun confirmNewOwnedAccountFromStaged(
        detectedAccountHint: String?,
        sourceTransactionId: String? = null,
        input: AccountInput,
    ): AppResult<Account> {
        val created = when (val res = createAccount(input)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        val stagedTxns = findMatchingStagedTransactions(detectedAccountHint, sourceTransactionId)
        if (stagedTxns.isNotEmpty()) {
            val now = wallClock.nowEpochMs()
            accountMaintenanceStore.reassignStagedTransactionsAtomic(
                transactionIds = stagedTxns.map { it.id },
                targetAccountId = created.id,
                updatedTargetAccount = created,
                nowEpochMs = now,
            )
            finalizeStagedOwnershipClarifications(stagedTxns, now)
        }
        return AppResult.Success(accountRepository.getById(created.id) ?: created)
    }

    /**
     * Ownership Action 3: Mark a detected account reference as "Not my account" — marks staged
     * transactions as `IGNORED`, records the reference in `ignored_account_references` so future
     * alerts are suppressed cleanly, and never creates an owned account.
     */
    suspend fun ignoreUnownedAccountReference(
        detectedAccountHint: String?,
        sourceTransactionId: String? = null,
    ): AppResult<Int> {
        val stagedTxns = findMatchingStagedTransactions(detectedAccountHint, sourceTransactionId)
        val effectiveHint = detectedAccountHint?.takeIf { it.isNotBlank() }
            ?: stagedTxns.firstOrNull()?.detectedAccountHint
        val parsedRef = AccountIdentityResolver.parseDetectedAccountHint(effectiveHint)
        val now = wallClock.nowEpochMs()

        if (parsedRef != null && (parsedRef.canonicalInstitutionKey != null || parsedRef.maskedNumber != null)) {
            ignoredAccountReferenceRepository.upsert(
                IgnoredAccountReference(
                    id = "ign_${UUID.randomUUID().toString().take(12)}",
                    canonicalInstitutionKey = parsedRef.canonicalInstitutionKey,
                    maskedNumber = parsedRef.maskedNumber,
                    accountType = parsedRef.accountType,
                    createdAtEpochMs = now,
                ),
            )
        }

        for (txn in stagedTxns) {
            transactionRepository.upsert(
                txn.copy(
                    verificationStatus = VerificationStatus.IGNORED,
                    isExcludedFromTotals = true,
                    updatedAtEpochMs = now,
                ),
            )
            val clarification = clarificationRepository.getByTransactionId(txn.id)
            if (clarification != null && clarification.status != ClarificationStatus.DISMISSED) {
                clarificationRepository.updateStatus(
                    clarificationId = clarification.id,
                    status = ClarificationStatus.DISMISSED,
                    snoozeUntilEpochMs = null,
                    resolvedAtEpochMs = now,
                )
            }
        }
        return AppResult.Success(stagedTxns.size)
    }

    private suspend fun findMatchingStagedTransactions(
        detectedAccountHint: String?,
        sourceTransactionId: String?,
    ): List<FinancialTransaction> {
        val stagedAll = transactionRepository
            .getByAccountId(AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID)
            .filter { it.verificationStatus != VerificationStatus.IGNORED }
        val cleanHint = detectedAccountHint?.trim()?.takeIf { it.isNotEmpty() }
        val matchedByHint = if (cleanHint != null) {
            stagedAll.filter { it.detectedAccountHint.equals(cleanHint, ignoreCase = true) }
        } else {
            emptyList()
        }
        if (matchedByHint.isNotEmpty()) return matchedByHint
        if (sourceTransactionId != null) {
            val single = stagedAll.firstOrNull { it.id == sourceTransactionId }
            if (single != null) return listOf(single)
        }
        return emptyList()
    }

    private suspend fun finalizeStagedOwnershipClarifications(
        stagedTxns: List<FinancialTransaction>,
        now: Long,
    ) {
        for (txn in stagedTxns) {
            val fresh = transactionRepository.getById(txn.id) ?: continue
            val clarification = clarificationRepository.getByTransactionId(txn.id)
            val needsCategoryReview = fresh.categoryId == null || fresh.confidenceScore < 85
            if (needsCategoryReview) {
                if (clarification != null && clarification.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP) {
                    clarificationRepository.upsert(
                        clarification.copy(
                            promptReason = ClarificationPromptReason.LOW_CONFIDENCE_CATEGORY,
                            status = ClarificationStatus.OPEN,
                        ),
                    )
                }
            } else {
                transactionRepository.upsert(
                    fresh.copy(
                        verificationStatus = VerificationStatus.AUTO_CATEGORIZED,
                        updatedAtEpochMs = now,
                    ),
                )
                if (clarification != null && clarification.status != ClarificationStatus.RESOLVED) {
                    clarificationRepository.updateStatus(
                        clarificationId = clarification.id,
                        status = ClarificationStatus.RESOLVED,
                        snoozeUntilEpochMs = null,
                        resolvedAtEpochMs = now,
                    )
                }
            }
        }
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

    private fun parseOptionalMoneyMinor(raw: String?, currency: CurrencyCode): AppResult<Long?> {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return AppResult.Success(null)
        return when (val parsed = Money.parse(trimmed, currency)) {
            is AppResult.Failure -> parsed
            is AppResult.Success -> AppResult.Success(parsed.value.amountMinor)
        }
    }

    private fun parseOptionalInterestRateBps(raw: String?): AppResult<Int?> {
        val trimmed = raw?.trim()?.removeSuffix("%")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return AppResult.Success(null)
        val parsed = trimmed.toBigDecimalOrNull()
            ?: return AppResult.Failure(AppError.ValidationError("INVALID_RATE", "Enter a valid interest rate (e.g. 8.75)"))
        if (parsed < BigDecimal.ZERO || parsed > BigDecimal(100)) {
            return AppResult.Failure(AppError.ValidationError("INVALID_RATE", "Interest rate must be between 0% and 100%"))
        }
        val bps = parsed.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toInt()
        return AppResult.Success(bps)
    }

    companion object {
        fun sanitizeMaskedSuffix(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val digits = raw.filter { it.isDigit() }
            return digits.takeLast(4).takeIf { it.isNotEmpty() }
        }

        fun buildPendingDetectedAccountGroups(
            allTransactions: List<FinancialTransaction>,
        ): List<PendingDetectedAccountGroup> {
            val staged = allTransactions.filter {
                it.accountId == AccountIdentityResolver.UNASSIGNED_STAGING_ACCOUNT_ID &&
                    it.verificationStatus != VerificationStatus.IGNORED
            }
            if (staged.isEmpty()) return emptyList()
            return staged
                .groupBy { it.detectedAccountHint?.takeIf { h -> h.isNotBlank() } ?: "Unconfirmed Account" }
                .map { (hint, txns) ->
                    val sorted = txns.sortedByDescending { it.occurredAtEpochMs }
                    val latest = sorted.first()
                    val parsed = AccountIdentityResolver.parseDetectedAccountHint(hint)
                    PendingDetectedAccountGroup(
                        detectedAccountHint = hint,
                        institutionName = parsed?.institutionName,
                        maskedNumber = parsed?.maskedNumber,
                        suggestedAccountType = parsed?.accountType ?: AccountType.BANK,
                        transactionIds = sorted.map { it.id },
                        transactionCount = sorted.size,
                        sampleAmountDisplay = Money(latest.amountMinor, latest.currency).formatDisplay(),
                        latestLocalDate = latest.localDate,
                    )
                }
                .sortedByDescending { it.transactionCount }
        }

        /**
         * Pure deterministic SMS account suffix matcher:
         * 1. Exact canonical institution + exact masked suffix.
         * 2. Unique masked suffix across all active confirmed accounts.
         * 3. Unique canonical institution match when suffix is absent.
         */
        fun matchAccountInList(
            activeAccounts: List<Account>,
            institutionName: String?,
            maskedSuffix: String?,
        ): Account? {
            val cleanSuffix = sanitizeMaskedSuffix(maskedSuffix)
            val cleanKey = SmsSenderClassifier.canonicalizeInstitutionKey(institutionName)
            val confirmed = activeAccounts.filter {
                !it.isArchived && it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM
            }

            if (cleanSuffix != null && cleanKey != null) {
                confirmed.firstOrNull { acc ->
                    acc.maskedNumber == cleanSuffix &&
                        AccountIdentityResolver.canonicalKeyForAccount(acc) == cleanKey
                }?.let { return it }
            }

            if (cleanSuffix != null) {
                val suffixMatches = confirmed.filter { it.maskedNumber == cleanSuffix }
                if (suffixMatches.size == 1) return suffixMatches.first()
            }

            if (cleanKey != null && cleanSuffix == null) {
                val instMatches = confirmed.filter { acc ->
                    AccountIdentityResolver.canonicalKeyForAccount(acc) == cleanKey
                }
                if (instMatches.size == 1) return instMatches.first()
            }

            return null
        }

        /**
         * Computes portfolio Assets, Liabilities, Net Worth, and Available Credit Limit across
         * active owned accounts without double-counting internal transfers or credit card bill
         * settlements and never adding credit limits to cash assets or net worth.
         */
        fun summarizePortfolio(
            accounts: List<Account>,
            transactions: List<FinancialTransaction>,
            reconciliationsByAccountId: Map<String, AccountReconciliationResult>,
            currency: CurrencyCode = CurrencyCode.INR,
            holdings: List<InvestmentHolding> = emptyList(),
            latestValuationsByHoldingId: Map<String, HoldingValuation> = emptyMap(),
            customTypesById: Map<String, CustomAccountType> = emptyMap(),
        ): AccountPortfolioSummary {
            val active = accounts.filter {
                !it.isArchived &&
                    it.currency == currency &&
                    it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM
            }
            var totalReportedMinor = 0L
            var reportedCount = 0
            for (acc in active) {
                if (AccountBalanceReconciler.isLiabilityAccount(acc, customTypesById)) continue
                val rec = reconciliationsByAccountId[acc.id]
                val reportedMinor = rec?.reportedBalance?.amountMinor ?: acc.lastReportedBalanceMinor
                if (reportedMinor != null) {
                    totalReportedMinor = Math.addExact(totalReportedMinor, reportedMinor)
                    reportedCount++
                }
            }

            val overview = PortfolioOverviewCalculator.summarize(
                accounts = accounts,
                transactions = transactions,
                holdings = holdings,
                latestValuationsByHoldingId = latestValuationsByHoldingId,
                currency = currency,
                customTypesById = customTypesById,
            )
            val financialSummary = FinancialSummaryCalculator.summarize(
                transactions = transactions,
                currency = currency,
                accountsById = accounts.associateBy { it.id },
            )

            return AccountPortfolioSummary(
                currency = currency,
                netCalculatedBalance = overview.netWorth.amount,
                totalReportedBalance = if (reportedCount > 0) Money(totalReportedMinor, currency) else null,
                reportedAccountCount = reportedCount,
                activeAccountCount = overview.ownedAccountCount,
                excludedTransferVolume = financialSummary.excludedTransferVolume,
                excludedCardSettlementVolume = financialSummary.excludedCardSettlementVolume,
                totalAssets = overview.totalAssets.amount,
                totalLiabilities = overview.totalLiabilities.amount,
                netWorth = overview.netWorth.amount,
                totalAvailableCreditLimit = overview.totalAvailableCreditLimit,
                totalCreditLimit = overview.totalCreditLimit,
                investmentValue = overview.investmentValue.amount,
                retirementSavings = overview.retirementSavings.amount,
                bankAndCashBalances = overview.bankAndCashBalances.amount,
                mealBenefitBalances = overview.mealBenefitBalances.amount,
                creditCardOutstanding = overview.creditCardOutstanding.amount,
                loanPrincipalOutstanding = overview.loanPrincipalOutstanding.amount,
                investmentProvenance = overview.investmentValue.provenance,
                bankAndCashAccountCount = overview.bankAndCashAccountCount,
                mealBenefitAccountCount = overview.mealBenefitAccountCount,
                investmentAccountCount = overview.investmentAccountCount,
                retirementAccountCount = overview.retirementAccountCount,
                creditCardAccountCount = overview.creditCardAccountCount,
                loanAccountCount = overview.loanAccountCount,
            )
        }
    }
}
