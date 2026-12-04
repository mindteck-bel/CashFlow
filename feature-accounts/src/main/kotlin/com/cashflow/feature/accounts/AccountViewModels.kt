package com.cashflow.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountOwnershipStatus
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.BalanceSnapshot
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BalanceSnapshotRepository
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.AccountManagementUseCase
import com.cashflow.feature.accounts.domain.AccountPortfolioSummary
import com.cashflow.feature.accounts.domain.ManualAdjustmentMode
import com.cashflow.feature.accounts.domain.PendingDetectedAccountGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AccountManagementUiState(
    val isLoading: Boolean = true,
    val activeAccounts: List<Account> = emptyList(),
    val archivedAccounts: List<Account> = emptyList(),
    val pendingDetectedAccounts: List<PendingDetectedAccountGroup> = emptyList(),
    val reconciliationsByAccountId: Map<String, AccountReconciliationResult> = emptyMap(),
    val customTypesById: Map<String, CustomAccountType> = emptyMap(),
    val portfolioSummary: AccountPortfolioSummary = AccountPortfolioSummary(
        currency = CurrencyCode.INR,
        netCalculatedBalance = Money(0L, CurrencyCode.INR),
        totalReportedBalance = null,
        reportedAccountCount = 0,
        activeAccountCount = 0,
        excludedTransferVolume = Money(0L, CurrencyCode.INR),
        excludedCardSettlementVolume = Money(0L, CurrencyCode.INR),
    ),
    val statusMessage: String? = null,
)

@HiltViewModel
class AccountManagementViewModel @Inject constructor(
    accountRepository: AccountRepository,
    transactionRepository: TransactionRepository,
    customAccountTypeRepository: CustomAccountTypeRepository,
    private val useCase: AccountManagementUseCase,
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AccountManagementUiState> = combine(
        accountRepository.observeAllAccounts(),
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        customAccountTypeRepository.observeAll(),
        messageFlow,
    ) { allAccounts, allTxns, customTypes, msg ->
        val customTypesById = customTypes.associateBy { it.id }
        val ownedAccounts = allAccounts.filter { it.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM }
        val reconciliations = AccountBalanceReconciler.reconcileAll(
            accounts = ownedAccounts,
            transactions = allTxns,
            customTypesById = customTypesById,
        ).associateBy { it.accountId }
        val summary = AccountManagementUseCase.summarizePortfolio(
            accounts = ownedAccounts,
            transactions = allTxns,
            reconciliationsByAccountId = reconciliations,
            customTypesById = customTypesById,
        )
        val pendingGroups = AccountManagementUseCase.buildPendingDetectedAccountGroups(allTxns)
        AccountManagementUiState(
            isLoading = false,
            activeAccounts = ownedAccounts.filterNot { it.isArchived },
            archivedAccounts = ownedAccounts.filter { it.isArchived },
            pendingDetectedAccounts = pendingGroups,
            reconciliationsByAccountId = reconciliations,
            customTypesById = customTypesById,
            portfolioSummary = summary,
            statusMessage = msg,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountManagementUiState(),
    )

    fun createAccount(input: AccountInput) {
        viewModelScope.launch {
            when (val res = useCase.createAccount(input)) {
                is AppResult.Success -> messageFlow.value = "Added '${res.value.name}'"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun setArchived(accountId: String, archived: Boolean) {
        viewModelScope.launch {
            useCase.setArchived(accountId, archived)
            messageFlow.value = if (archived) "Account archived" else "Account restored"
        }
    }

    fun linkPendingToExisting(detectedAccountHint: String, targetAccountId: String) {
        viewModelScope.launch {
            when (val res = useCase.linkStagedAccountToExisting(detectedAccountHint, targetAccountId = targetAccountId)) {
                is AppResult.Success -> messageFlow.value = "Linked ${res.value} transaction(s) to your account"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun confirmNewAccountFromPending(detectedAccountHint: String, input: AccountInput) {
        viewModelScope.launch {
            when (val res = useCase.confirmNewOwnedAccountFromStaged(detectedAccountHint, input = input)) {
                is AppResult.Success -> messageFlow.value = "Added '${res.value.name}' and moved pending transactions"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun ignorePendingAccount(detectedAccountHint: String) {
        viewModelScope.launch {
            when (val res = useCase.ignoreUnownedAccountReference(detectedAccountHint)) {
                is AppResult.Success -> messageFlow.value = "Ignored — future alerts for this account will be skipped"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun clearStatusMessage() {
        messageFlow.value = null
    }
}

data class AccountDetailUiState(
    val isLoading: Boolean = true,
    val account: Account? = null,
    val reconciliation: AccountReconciliationResult? = null,
    val snapshots: List<BalanceSnapshot> = emptyList(),
    val transactions: List<FinancialTransaction> = emptyList(),
    val mergeTargetCandidates: List<Account> = emptyList(),
    val mergedAndDeleted: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class AccountDetailViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val balanceSnapshotRepository: BalanceSnapshotRepository,
    private val useCase: AccountManagementUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AccountDetailUiState())
    val uiState: StateFlow<AccountDetailUiState> = _uiState.asStateFlow()

    fun load(accountId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val account = accountRepository.getById(accountId)
            if (account == null) {
                _uiState.value = AccountDetailUiState(isLoading = false)
                return@launch
            }
            val txns = transactionRepository.getByAccountId(accountId)
            val snapshots = balanceSnapshotRepository.observeForAccount(accountId).first()
            val rec = AccountBalanceReconciler.reconcile(account, txns, snapshots.firstOrNull())
            val candidates = accountRepository.getAll().filter { other ->
                other.id != accountId &&
                    !other.isArchived &&
                    other.ownershipStatus != AccountOwnershipStatus.UNASSIGNED_SYSTEM &&
                    other.currency == account.currency
            }
            _uiState.value = AccountDetailUiState(
                isLoading = false,
                account = account,
                reconciliation = rec,
                snapshots = snapshots,
                transactions = txns,
                mergeTargetCandidates = candidates,
            )
        }
    }

    fun applyManualAdjustment(targetBalanceInput: String, mode: ManualAdjustmentMode) {
        val id = _uiState.value.account?.id ?: return
        viewModelScope.launch {
            when (val res = useCase.applyManualBalanceAdjustment(id, targetBalanceInput, mode)) {
                is AppResult.Success -> {
                    load(id)
                    _uiState.update { it.copy(statusMessage = "Balance updated") }
                }
                is AppResult.Failure -> _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun updateAccountDetails(
        name: String,
        accountType: AccountType,
        institutionName: String,
        maskedSuffix: String,
        openingBalanceInput: String,
        creditLimitInput: String? = null,
        trackCardPurchasesIndividually: Boolean = true,
        loanOriginalPrincipalInput: String? = null,
        loanInterestRateInput: String? = null,
        loanEmiAmountInput: String? = null,
        loanEmiDay: Int? = null,
    ) {
        val existing = _uiState.value.account ?: return
        viewModelScope.launch {
            val res = useCase.updateAccount(
                accountId = existing.id,
                input = AccountInput(
                    name = name,
                    accountType = accountType,
                    institutionName = institutionName,
                    maskedNumberInput = maskedSuffix,
                    upiHandleSuffix = existing.upiHandleSuffix,
                    currency = existing.currency,
                    openingBalanceInput = openingBalanceInput,
                    creditLimitInput = creditLimitInput
                        ?: existing.creditLimitMinor?.let { Money(it, existing.currency).toBigDecimal().toPlainString() },
                    trackCardPurchasesIndividually = trackCardPurchasesIndividually,
                    billingCycleDay = existing.billingCycleDay,
                    loanOriginalPrincipalInput = loanOriginalPrincipalInput,
                    loanInterestRateInput = loanInterestRateInput,
                    loanEmiAmountInput = loanEmiAmountInput,
                    loanEmiDay = loanEmiDay ?: existing.loanEmiDay,
                ),
            )
            when (res) {
                is AppResult.Success -> {
                    load(existing.id)
                    _uiState.update { it.copy(statusMessage = "Account details saved") }
                }
                is AppResult.Failure -> _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun mergeInto(targetAccountId: String) {
        val sourceId = _uiState.value.account?.id ?: return
        viewModelScope.launch {
            when (val res = useCase.mergeAccounts(sourceId, targetAccountId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        mergedAndDeleted = true,
                        statusMessage = "Merged ${res.value.movedTransactionCount} transaction(s) into ${res.value.mergedTarget.name}",
                    )
                }
                is AppResult.Failure -> _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun toggleArchive() {
        val acc = _uiState.value.account ?: return
        viewModelScope.launch {
            useCase.setArchived(acc.id, !acc.isArchived)
            load(acc.id)
            _uiState.update {
                it.copy(statusMessage = if (!acc.isArchived) "Account archived" else "Account restored")
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}
