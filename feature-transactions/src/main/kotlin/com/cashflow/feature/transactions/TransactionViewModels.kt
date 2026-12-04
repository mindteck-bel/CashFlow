package com.cashflow.feature.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.FinancialSummary
import com.cashflow.core.finance.FinancialSummaryCalculator
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountPaymentCapability
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Merchant
import com.cashflow.core.model.MerchantAlias
import com.cashflow.core.model.MerchantRule
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.MerchantRuleMatchOperator
import com.cashflow.core.model.SmsMessageRecord
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionQuickFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.repository.MerchantRepository
import com.cashflow.core.repository.SmsAuditRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import com.cashflow.feature.transactions.domain.CategoryAndMerchantManagementUseCase
import com.cashflow.feature.transactions.domain.DateGroupedTransactions
import com.cashflow.feature.transactions.domain.ManualTransactionInput
import com.cashflow.feature.transactions.domain.TransactionExportFormat
import com.cashflow.feature.transactions.domain.TransactionExportRequest
import com.cashflow.feature.transactions.domain.TransactionExportResult
import com.cashflow.feature.transactions.domain.TransactionExportScope
import com.cashflow.feature.transactions.domain.TransactionExportUseCase
import com.cashflow.feature.transactions.domain.TransactionManagementUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class TransactionListUiState(
    val isLoading: Boolean = true,
    val filter: TransactionQueryFilter = TransactionQueryFilter(),
    val quickFilter: TransactionQuickFilter = TransactionQuickFilter.ALL,
    val groupedTransactions: List<DateGroupedTransactions> = emptyList(),
    val possibleDuplicateIds: Set<String> = emptySet(),
    val pendingClarificationCount: Int = 0,
    val accounts: List<Account> = emptyList(),
    val categories: List<TransactionCategory> = emptyList(),
    val accountsById: Map<String, Account> = emptyMap(),
    val categoriesById: Map<String, TransactionCategory> = emptyMap(),
    val summary: FinancialSummary = FinancialSummaryCalculator.summarize(emptyList()),
    val filtersExpanded: Boolean = false,
    val exportSheetVisible: Boolean = false,
    val isExporting: Boolean = false,
    val exportMessage: String? = null,
) {
    val activeFilterCount: Int
        get() {
            val quickDriven = quickFilter != TransactionQuickFilter.ALL
            return listOfNotNull(
                filter.accountId,
                filter.categoryId,
                filter.fromLocalDate,
                filter.toLocalDate,
                filter.minAmountMinor,
                filter.maxAmountMinor,
            ).size +
                (if (quickDriven) 1 else 0) +
                (if (!quickDriven && filter.transactionTypes.isNotEmpty()) 1 else 0) +
                (if (!quickDriven && filter.verificationStatuses.isNotEmpty()) 1 else 0) +
                (if (!quickDriven && filter.accountTypes.isNotEmpty()) 1 else 0)
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TransactionListViewModel @Inject constructor(
    private val transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    clarificationRepository: ClarificationRepository,
    private val transactionExportUseCase: TransactionExportUseCase,
) : ViewModel() {

    private val filterFlow = MutableStateFlow(TransactionQueryFilter())
    private val quickFilterFlow = MutableStateFlow(TransactionQuickFilter.ALL)
    private val filtersExpandedFlow = MutableStateFlow(false)
    private val exportSheetVisibleFlow = MutableStateFlow(false)
    private val isExportingFlow = MutableStateFlow(false)
    private val exportMessageFlow = MutableStateFlow<String?>(null)

    private val filteredTxnsFlow = filterFlow.flatMapLatest { filter ->
        transactionRepository.observeTransactions(filter)
    }

    val uiState: StateFlow<TransactionListUiState> = combine(
        filterFlow,
        filteredTxnsFlow,
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        clarificationRepository.observeOpenCount(),
        filtersExpandedFlow,
        quickFilterFlow,
        exportSheetVisibleFlow,
        isExportingFlow,
        exportMessageFlow,
    ) { values ->
        val filter = values[0] as TransactionQueryFilter
        @Suppress("UNCHECKED_CAST")
        val txns = values[1] as List<FinancialTransaction>
        @Suppress("UNCHECKED_CAST")
        val accounts = values[2] as List<Account>
        @Suppress("UNCHECKED_CAST")
        val categories = values[3] as List<TransactionCategory>
        val pendingCount = values[4] as Int
        val expanded = values[5] as Boolean
        val quickFilter = values[6] as TransactionQuickFilter
        val exportSheetVisible = values[7] as Boolean
        val isExporting = values[8] as Boolean
        val exportMessage = values[9] as String?

        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }

        TransactionListUiState(
            isLoading = false,
            filter = filter,
            quickFilter = quickFilter,
            groupedTransactions = TransactionManagementUseCase.groupByDate(txns),
            possibleDuplicateIds = TransactionManagementUseCase.detectPossibleDuplicateIds(txns),
            pendingClarificationCount = pendingCount,
            accounts = accounts,
            categories = categories,
            accountsById = accountsById,
            categoriesById = categoriesById,
            summary = FinancialSummaryCalculator.summarize(
                transactions = txns,
                accountsById = accountsById,
            ),
            filtersExpanded = expanded,
            exportSheetVisible = exportSheetVisible,
            isExporting = isExporting,
            exportMessage = exportMessage,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TransactionListUiState(),
    )

    fun setSearchQuery(query: String) {
        filterFlow.update { it.copy(searchQuery = query.takeIf { q -> q.isNotBlank() }) }
    }

    fun applyInitialFilter(
        searchQuery: String? = null,
        categoryId: String? = null,
        accountId: String? = null,
        fromLocalDate: String? = null,
        toLocalDate: String? = null,
    ) {
        if (searchQuery.isNullOrBlank() &&
            categoryId.isNullOrBlank() &&
            accountId.isNullOrBlank() &&
            fromLocalDate.isNullOrBlank() &&
            toLocalDate.isNullOrBlank()
        ) {
            return
        }
        filterFlow.value = TransactionQueryFilter(
            searchQuery = searchQuery?.takeIf { it.isNotBlank() },
            categoryId = categoryId?.takeIf { it.isNotBlank() },
            accountId = accountId?.takeIf { it.isNotBlank() },
            fromLocalDate = fromLocalDate?.takeIf { it.isNotBlank() }?.let(CashFlowDateFormatter::parseToIso),
            toLocalDate = toLocalDate?.takeIf { it.isNotBlank() }?.let(CashFlowDateFormatter::parseToIso),
        )
    }

    fun toggleFiltersExpanded() {
        filtersExpandedFlow.update { !it }
    }

    fun selectAccount(accountId: String?) {
        filterFlow.update { it.copy(accountId = accountId) }
    }

    fun selectCategory(categoryId: String?) {
        filterFlow.update { it.copy(categoryId = categoryId) }
    }

    fun toggleTransactionType(type: TransactionType) {
        filterFlow.update { current ->
            val next = if (type in current.transactionTypes) {
                current.transactionTypes - type
            } else {
                current.transactionTypes + type
            }
            current.copy(transactionTypes = next)
        }
    }

    fun toggleVerificationStatus(status: VerificationStatus) {
        filterFlow.update { current ->
            val next = if (status in current.verificationStatuses) {
                current.verificationStatuses - status
            } else {
                current.verificationStatuses + status
            }
            current.copy(verificationStatuses = next)
        }
    }

    fun setDateRange(fromDate: String?, toDate: String?) {
        filterFlow.update {
            it.copy(
                fromLocalDate = fromDate?.let(CashFlowDateFormatter::parseToIso),
                toLocalDate = toDate?.let(CashFlowDateFormatter::parseToIso),
            )
        }
    }

    fun setAmountBounds(minMajorText: String, maxMajorText: String) {
        val minMinor = minMajorText.trim().takeIf { it.isNotEmpty() }
            ?.let { (Money.parse(it) as? AppResult.Success)?.value?.amountMinor }
        val maxMinor = maxMajorText.trim().takeIf { it.isNotEmpty() }
            ?.let { (Money.parse(it) as? AppResult.Success)?.value?.amountMinor }
        filterFlow.update { it.copy(minAmountMinor = minMinor, maxAmountMinor = maxMinor) }
    }

    fun selectQuickFilter(quickFilter: TransactionQuickFilter) {
        quickFilterFlow.value = quickFilter
        filterFlow.update { current ->
            when (quickFilter) {
                TransactionQuickFilter.ALL -> current.copy(
                    transactionTypes = emptySet(),
                    verificationStatuses = emptySet(),
                    accountTypes = emptySet(),
                )
                TransactionQuickFilter.EXPENSES -> current.copy(
                    transactionTypes = setOf(TransactionType.EXPENSE),
                    verificationStatuses = emptySet(),
                    accountTypes = emptySet(),
                )
                TransactionQuickFilter.INCOME -> current.copy(
                    transactionTypes = setOf(TransactionType.INCOME),
                    verificationStatuses = emptySet(),
                    accountTypes = emptySet(),
                )
                TransactionQuickFilter.TRANSFERS -> current.copy(
                    transactionTypes = setOf(
                        TransactionType.INTERNAL_TRANSFER,
                        TransactionType.CREDIT_CARD_PAYMENT,
                    ),
                    verificationStatuses = emptySet(),
                    accountTypes = emptySet(),
                )
                TransactionQuickFilter.EMI -> current.copy(
                    transactionTypes = setOf(
                        TransactionType.EMI,
                        TransactionType.LOAN_REPAYMENT,
                    ),
                    verificationStatuses = emptySet(),
                    accountTypes = emptySet(),
                )
                TransactionQuickFilter.CREDIT_CARD -> current.copy(
                    transactionTypes = emptySet(),
                    verificationStatuses = emptySet(),
                    accountTypes = setOf(AccountType.CREDIT_CARD),
                )
                TransactionQuickFilter.NEEDS_REVIEW -> current.copy(
                    transactionTypes = emptySet(),
                    accountTypes = emptySet(),
                    verificationStatuses = setOf(VerificationStatus.PENDING_CLARIFICATION),
                )
            }
        }
    }

    fun clearAllFilters() {
        quickFilterFlow.value = TransactionQuickFilter.ALL
        filterFlow.value = TransactionQueryFilter()
    }

    fun openExportSheet() {
        exportMessageFlow.value = null
        exportSheetVisibleFlow.value = true
    }

    fun dismissExportSheet() {
        if (!isExportingFlow.value) {
            exportSheetVisibleFlow.value = false
        }
    }

    fun clearExportMessage() {
        exportMessageFlow.value = null
    }

    /**
     * Builds export bytes on a background dispatcher. Caller writes bytes via SAF.
     */
    fun prepareExport(
        scope: TransactionExportScope,
        format: TransactionExportFormat,
        fromLocalDate: String?,
        toLocalDate: String?,
        onReady: (TransactionExportResult) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (isExportingFlow.value) return
        viewModelScope.launch {
            isExportingFlow.value = true
            exportMessageFlow.value = "Preparing export…"
            try {
                val result = withContext(Dispatchers.Default) {
                    transactionExportUseCase.export(
                        TransactionExportRequest(
                            scope = scope,
                            format = format,
                            fromLocalDate = fromLocalDate,
                            toLocalDate = toLocalDate,
                            activeFilter = filterFlow.value,
                        ),
                    )
                }
                exportMessageFlow.value = "Ready to save ${result.recordCount} transactions"
                onReady(result)
            } catch (t: Throwable) {
                val message = t.message?.takeIf { it.isNotBlank() } ?: "Export failed"
                exportMessageFlow.value = message
                onError(message)
            } finally {
                isExportingFlow.value = false
            }
        }
    }

    fun markExportSaved(recordCount: Int) {
        exportSheetVisibleFlow.value = false
        exportMessageFlow.value = "Exported $recordCount transactions"
    }

    fun markExportFailed(message: String) {
        exportMessageFlow.value = message
    }
}

data class TransactionDetailUiState(
    val isLoading: Boolean = true,
    val transaction: FinancialTransaction? = null,
    val account: Account? = null,
    val counterpartyAccount: Account? = null,
    val category: TransactionCategory? = null,
    val merchant: Merchant? = null,
    val sourceSms: SmsMessageRecord? = null,
    val linkedTransaction: FinancialTransaction? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class TransactionDetailViewModel @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val merchantRepository: MerchantRepository,
    private val smsAuditRepository: SmsAuditRepository,
    private val managementUseCase: TransactionManagementUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TransactionDetailUiState())
    val uiState: StateFlow<TransactionDetailUiState> = _uiState.asStateFlow()

    fun load(transactionId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val txn = transactionRepository.getById(transactionId)
            if (txn == null) {
                _uiState.value = TransactionDetailUiState(isLoading = false)
                return@launch
            }
            val account = accountRepository.getById(txn.accountId)
            val counterpartyAccount = txn.counterpartyAccountId?.let { accountRepository.getById(it) }
            val category = txn.categoryId?.let { categoryRepository.getById(it) }
            val merchant = txn.merchantId?.let { merchantRepository.getMerchantById(it) }
            val sms = txn.sourceSmsId?.let { smsAuditRepository.getById(it) }
            val linked = txn.linkedTransactionId?.let { transactionRepository.getById(it) }
            _uiState.value = TransactionDetailUiState(
                isLoading = false,
                transaction = txn,
                account = account,
                counterpartyAccount = counterpartyAccount,
                category = category,
                merchant = merchant,
                sourceSms = sms,
                linkedTransaction = linked,
            )
        }
    }

    fun deleteCurrent() {
        val id = _uiState.value.transaction?.id ?: return
        viewModelScope.launch {
            if (managementUseCase.deleteTransaction(id)) {
                _uiState.update { it.copy(deleted = true) }
            }
        }
    }
}

data class AddEditTransactionUiState(
    val isEditMode: Boolean = false,
    val editingTransactionId: String? = null,
    val amountInput: String = "",
    val selectedAccountId: String? = null,
    val selectedCounterpartyAccountId: String? = null,
    val transactionType: TransactionType = TransactionType.EXPENSE,
    val direction: TransactionDirection = TransactionDirection.DEBIT,
    val localDate: String = LocalDate.now().toString(),
    val selectedCategoryId: String? = null,
    val merchantOrRecipient: String = "",
    val description: String = "",
    val userNote: String = "",
    val upiNarration: String? = null,
    val principalInput: String = "",
    val interestInput: String = "",
    val referenceNumber: String = "",
    val rememberMerchantRule: Boolean = false,
    val learningEligibility: LearningEligibility? = null,
    /** All non-system accounts (used for Income/Transfer/Loan/Investment selectors). */
    val accounts: List<Account> = emptyList(),
    val customTypesById: Map<String, CustomAccountType> = emptyMap(),
    val categories: List<TransactionCategory> = emptyList(),
    val errorMessage: String? = null,
    val savedTransactionId: String? = null,
) {
    /**
     * Primary account chips for the current transaction type.
     * Expense shows only payment-capable sources; other types keep their own selectors.
     */
    val selectablePrimaryAccounts: List<Account>
        get() = if (transactionType == TransactionType.EXPENSE) {
            AccountPaymentCapability.filterExpensePaymentSources(accounts, customTypesById)
        } else {
            accounts
        }
}

@HiltViewModel
class AddEditTransactionViewModel @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val customAccountTypeRepository: CustomAccountTypeRepository,
    private val categoryRepository: CategoryRepository,
    private val managementUseCase: TransactionManagementUseCase,
    private val wallClock: WallClock,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AddEditTransactionUiState())
    val uiState: StateFlow<AddEditTransactionUiState> = _uiState.asStateFlow()

    fun initForAdd(prefillAccountId: String?) {
        viewModelScope.launch {
            val accounts = accountRepository.getAll()
                .filterNot { it.isArchived || it.ownershipStatus == com.cashflow.core.model.AccountOwnershipStatus.UNASSIGNED_SYSTEM }
            val customTypesById = customAccountTypeRepository.getAll().associateBy { it.id }
            val categories = categoryRepository.getAll().filterNot { it.isArchived }
            val draft = AddEditTransactionUiState(
                isEditMode = false,
                selectedCategoryId = categories.firstOrNull { it.kind == CategoryKind.EXPENSE }?.id,
                accounts = accounts,
                customTypesById = customTypesById,
                categories = categories,
            )
            val selectable = draft.selectablePrimaryAccounts
            val preferred = prefillAccountId?.takeIf { id -> selectable.any { it.id == id } }
                ?: selectable.firstOrNull()?.id
            _uiState.value = draft.copy(selectedAccountId = preferred)
        }
    }

    fun initForEdit(transactionId: String) {
        viewModelScope.launch {
            val accounts = accountRepository.getAll()
                .filterNot { it.ownershipStatus == com.cashflow.core.model.AccountOwnershipStatus.UNASSIGNED_SYSTEM }
            val customTypesById = customAccountTypeRepository.getAll().associateBy { it.id }
            val categories = categoryRepository.getAll().filterNot { it.isArchived }
            val txn = transactionRepository.getById(transactionId)
            if (txn == null) {
                _uiState.update {
                    it.copy(
                        errorMessage = "Transaction not found",
                        accounts = accounts,
                        customTypesById = customTypesById,
                        categories = categories,
                    )
                }
                return@launch
            }
            val eligibility = managementUseCase.evaluateLearningEligibility(txn)
            val draft = AddEditTransactionUiState(
                isEditMode = true,
                editingTransactionId = txn.id,
                amountInput = Money(txn.amountMinor, txn.currency).toBigDecimal().toPlainString(),
                selectedAccountId = txn.accountId,
                selectedCounterpartyAccountId = txn.counterpartyAccountId,
                transactionType = txn.transactionType,
                direction = txn.direction,
                localDate = txn.localDate,
                selectedCategoryId = txn.categoryId,
                merchantOrRecipient = txn.matchedContactName ?: txn.counterpartyName ?: txn.recipientName ?: txn.rawMerchantText.orEmpty(),
                description = txn.description.orEmpty(),
                userNote = txn.userNote.orEmpty(),
                upiNarration = txn.upiNarration,
                principalInput = txn.principalMinor?.let { Money(it, txn.currency).toBigDecimal().toPlainString() }.orEmpty(),
                interestInput = txn.interestMinor?.let { Money(it, txn.currency).toBigDecimal().toPlainString() }.orEmpty(),
                referenceNumber = txn.referenceNumber.orEmpty(),
                rememberMerchantRule = false,
                learningEligibility = eligibility,
                accounts = accounts,
                customTypesById = customTypesById,
                categories = categories,
            )
            // Expense edit: drop a stale primary account id that is no longer payment-eligible
            // so chips stay honest and save cannot post an id that fails validateExpensePaymentSource.
            val selectable = draft.selectablePrimaryAccounts
            val selectedAccountId = draft.selectedAccountId?.takeIf { id -> selectable.any { it.id == id } }
            _uiState.value = draft.copy(selectedAccountId = selectedAccountId)
        }
    }

    fun updateAmount(value: String) = _uiState.update { it.copy(amountInput = value, errorMessage = null) }
    fun selectAccount(accountId: String) = _uiState.update { current ->
        current.copy(
            selectedAccountId = accountId,
            selectedCounterpartyAccountId = current.selectedCounterpartyAccountId?.takeIf { it != accountId },
            errorMessage = null,
        )
    }
    fun selectCounterpartyAccount(accountId: String?) =
        _uiState.update { it.copy(selectedCounterpartyAccountId = accountId, errorMessage = null) }
    fun selectCategory(categoryId: String) = _uiState.update { it.copy(selectedCategoryId = categoryId) }
    fun updateDate(value: String) = _uiState.update { it.copy(localDate = value, errorMessage = null) }
    fun updateMerchant(value: String) = _uiState.update { it.copy(merchantOrRecipient = value) }
    fun updateDescription(value: String) = _uiState.update { it.copy(description = value) }
    fun updateUserNote(value: String) = _uiState.update { it.copy(userNote = value) }
    fun updatePrincipal(value: String) = _uiState.update { it.copy(principalInput = value, errorMessage = null) }
    fun updateInterest(value: String) = _uiState.update { it.copy(interestInput = value, errorMessage = null) }
    fun updateReference(value: String) = _uiState.update { it.copy(referenceNumber = value) }
    fun setRememberRule(enabled: Boolean) = _uiState.update { it.copy(rememberMerchantRule = enabled) }

    fun selectType(type: TransactionType) {
        _uiState.update { current ->
            val desiredKind = preferredCategoryKindFor(type)
            val currentCat = current.categories.firstOrNull { it.id == current.selectedCategoryId }
            val nextCategoryId = if (currentCat != null && currentCat.kind == desiredKind) {
                current.selectedCategoryId
            } else {
                current.categories.firstOrNull { it.kind == desiredKind }?.id
                    ?: current.selectedCategoryId
            }
            val next = current.copy(
                transactionType = type,
                direction = TransactionManagementUseCase.defaultDirectionFor(type),
                selectedCategoryId = nextCategoryId,
                errorMessage = null,
            )
            val selectable = next.selectablePrimaryAccounts
            val keepSelection = next.selectedAccountId != null &&
                selectable.any { it.id == next.selectedAccountId }
            next.copy(
                selectedAccountId = if (keepSelection) {
                    next.selectedAccountId
                } else {
                    selectable.firstOrNull()?.id
                },
                selectedCounterpartyAccountId = next.selectedCounterpartyAccountId
                    ?.takeIf { cpId -> next.accounts.any { it.id == cpId } && cpId != next.selectedAccountId },
            )
        }
    }

    fun createQuickCashAccount() {
        viewModelScope.launch {
            val customTypesById = customAccountTypeRepository.getAll().associateBy { it.id }
            val existing = accountRepository.getAll().filterNot { it.isArchived }
            if (existing.isNotEmpty()) {
                _uiState.update { current ->
                    val next = current.copy(
                        accounts = existing,
                        customTypesById = customTypesById,
                        errorMessage = null,
                    )
                    next.copy(
                        selectedAccountId = current.selectedAccountId
                            ?.takeIf { id -> next.selectablePrimaryAccounts.any { it.id == id } }
                            ?: next.selectablePrimaryAccounts.firstOrNull()?.id,
                    )
                }
                return@launch
            }
            val now = wallClock.nowEpochMs()
            val cashAccount = Account(
                id = "acc_cash_default",
                name = "Cash",
                accountType = AccountType.CASH,
                currency = CurrencyCode.INR,
                openingBalanceMinor = 0L,
                calculatedBalanceMinor = 0L,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            accountRepository.upsert(cashAccount)
            val refreshed = accountRepository.getAll().filterNot { it.isArchived }
            _uiState.update {
                it.copy(
                    accounts = refreshed,
                    customTypesById = customTypesById,
                    selectedAccountId = cashAccount.id,
                    errorMessage = null,
                )
            }
        }
    }

    fun save() {
        val current = _uiState.value
        val accountId = current.selectedAccountId
        if (accountId == null) {
            _uiState.update { it.copy(errorMessage = "Please add or pick an account first") }
            return
        }
        val input = ManualTransactionInput(
            amountInput = current.amountInput,
            accountId = accountId,
            transactionType = current.transactionType,
            direction = current.direction,
            localDate = current.localDate,
            categoryId = current.selectedCategoryId,
            merchantOrRecipient = current.merchantOrRecipient,
            description = current.description.ifBlank { current.userNote },
            referenceNumber = current.referenceNumber,
            rememberMerchantRule = current.rememberMerchantRule,
            counterpartyAccountId = current.selectedCounterpartyAccountId,
            principalInput = current.principalInput.takeIf { it.isNotBlank() },
            interestInput = current.interestInput.takeIf { it.isNotBlank() },
            userNote = current.userNote.takeIf { it.isNotBlank() },
        )
        viewModelScope.launch {
            val result = if (current.isEditMode && current.editingTransactionId != null) {
                managementUseCase.updateTransaction(current.editingTransactionId, input)
            } else {
                managementUseCase.createManualTransaction(input)
            }
            when (result) {
                is AppResult.Success -> _uiState.update { it.copy(savedTransactionId = result.value.id, errorMessage = null) }
                is AppResult.Failure -> _uiState.update { it.copy(errorMessage = result.error.message) }
            }
        }
    }
}

internal fun preferredCategoryKindFor(type: TransactionType): CategoryKind = when (type) {
    TransactionType.INCOME, TransactionType.REFUND, TransactionType.REVERSAL -> CategoryKind.INCOME
    TransactionType.INTERNAL_TRANSFER,
    TransactionType.CREDIT_CARD_PAYMENT,
    TransactionType.LOAN_DISBURSEMENT,
    TransactionType.EMPLOYER_BENEFIT,
    -> CategoryKind.TRANSFER
    else -> CategoryKind.EXPENSE
}

data class CategoryManagementUiState(
    val categories: List<TransactionCategory> = emptyList(),
    val statusMessage: String? = null,
)

@HiltViewModel
class CategoryManagementViewModel @Inject constructor(
    categoryRepository: CategoryRepository,
    private val useCase: CategoryAndMerchantManagementUseCase,
) : ViewModel() {
    private val status = MutableStateFlow<String?>(null)

    val uiState: StateFlow<CategoryManagementUiState> = combine(
        categoryRepository.observeActiveCategories(),
        status,
    ) { cats, msg ->
        CategoryManagementUiState(categories = cats, statusMessage = msg)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryManagementUiState())

    fun createCategory(name: String, kind: CategoryKind) {
        viewModelScope.launch {
            when (val res = useCase.createCustomCategory(name = name, kind = kind)) {
                is AppResult.Success -> status.value = "Created '${res.value.name}'"
                is AppResult.Failure -> status.value = res.error.message
            }
        }
    }

    fun renameCategory(category: TransactionCategory, newName: String) {
        viewModelScope.launch {
            when (val res = useCase.updateCustomCategory(category.id, newName, category.kind, category.colorToken)) {
                is AppResult.Success -> status.value = "Updated '${res.value.name}'"
                is AppResult.Failure -> status.value = res.error.message
            }
        }
    }

    fun deleteCustomCategory(categoryId: String) {
        viewModelScope.launch {
            if (useCase.deleteCustomCategory(categoryId)) {
                status.value = "Removed custom category"
            } else {
                status.value = "System default categories cannot be deleted"
            }
        }
    }

    fun clearStatusMessage() {
        status.value = null
    }
}

data class MerchantManagementUiState(
    val merchants: List<Merchant> = emptyList(),
    val aliasesByMerchantId: Map<String, List<MerchantAlias>> = emptyMap(),
    val rules: List<MerchantRule> = emptyList(),
    val categoriesById: Map<String, TransactionCategory> = emptyMap(),
    val statusMessage: String? = null,
)

@HiltViewModel
class MerchantManagementViewModel @Inject constructor(
    private val merchantRepository: MerchantRepository,
    categoryRepository: CategoryRepository,
    private val useCase: CategoryAndMerchantManagementUseCase,
) : ViewModel() {

    private val aliasesFlow = MutableStateFlow<Map<String, List<MerchantAlias>>>(emptyMap())
    private val status = MutableStateFlow<String?>(null)

    init {
        refreshAliases()
    }

    val uiState: StateFlow<MerchantManagementUiState> = combine(
        merchantRepository.observeAllMerchants(),
        merchantRepository.observeAllRules(),
        categoryRepository.observeActiveCategories(),
        aliasesFlow,
        status,
    ) { merchants, rules, categories, aliasesMap, msg ->
        MerchantManagementUiState(
            merchants = merchants,
            aliasesByMerchantId = aliasesMap,
            rules = rules,
            categoriesById = categories.associateBy { it.id },
            statusMessage = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MerchantManagementUiState())

    fun refreshAliases() {
        viewModelScope.launch {
            aliasesFlow.value = merchantRepository.getAllAliases().groupBy { it.merchantId }
        }
    }

    fun createRule(pattern: String, matchField: MerchantRuleMatchField, categoryId: String?) {
        viewModelScope.launch {
            when (
                val res = useCase.createOrUpdateRule(
                    existingRuleId = null,
                    ruleName = "Rule: $pattern",
                    matchField = matchField,
                    matchOperator = MerchantRuleMatchOperator.EQUALS,
                    matchPattern = pattern,
                    targetMerchantId = null,
                    targetCategoryId = categoryId,
                )
            ) {
                is AppResult.Success -> status.value = "Saved rule '${res.value.ruleName}'"
                is AppResult.Failure -> status.value = res.error.message
            }
        }
    }

    fun toggleRule(rule: MerchantRule, enabled: Boolean) {
        viewModelScope.launch {
            useCase.setRuleEnabled(rule, enabled)
            status.value = if (enabled) "Rule enabled" else "Rule paused"
        }
    }

    fun deleteRule(ruleId: String) {
        viewModelScope.launch {
            useCase.deleteRule(ruleId)
            status.value = "Deleted merchant rule"
        }
    }

    fun addMerchant(name: String, categoryId: String?) {
        viewModelScope.launch {
            when (val res = useCase.saveMerchant(null, name, categoryId)) {
                is AppResult.Success -> {
                    refreshAliases()
                    status.value = "Saved merchant '${res.value.canonicalName}'"
                }
                is AppResult.Failure -> status.value = res.error.message
            }
        }
    }

    fun clearStatusMessage() {
        status.value = null
    }
}
