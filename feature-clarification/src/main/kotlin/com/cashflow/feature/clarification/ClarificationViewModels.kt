package com.cashflow.feature.clarification

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.intelligence.TransactionClassificationEngine
import com.cashflow.core.model.Account
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.PendingClarification
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.feature.clarification.domain.ClarificationResolutionUseCase
import com.cashflow.feature.clarification.notification.SmartClarificationNotifier
import com.cashflow.feature.clarification.policy.ClarificationInteractionMode
import com.cashflow.feature.clarification.policy.ClarificationSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QuickCategoryOption(
    val id: String,
    val label: String,
)

object SmartQuickCategories {
    /**
     * Exact 8 quick category options mandated for the Smart Clarification Sheet.
     */
    val ALL_EIGHT: List<QuickCategoryOption> = listOf(
        QuickCategoryOption(TransactionClassificationEngine.CAT_FOOD_DINING, "Food & Dining"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_SHOPPING, "Shopping"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_TRANSPORTATION, "Transportation"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_BILLS_UTILITIES, "Bills & Utilities"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_ENTERTAINMENT, "Entertainment"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_HEALTHCARE, "Healthcare"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_PERSONAL_TRANSFER, "Personal Transfer"),
        QuickCategoryOption(TransactionClassificationEngine.CAT_OTHER_EXPENSE, "Other"),
    )
}

data class PendingClarificationItemUi(
    val clarificationId: String,
    val transactionId: String,
    val formattedAmount: String,
    val directionLabel: String,
    val accountLabel: String,
    val merchantOrRawText: String,
    val upiVpa: String?,
    val confidenceLevel: ConfidenceLevel,
    val confidenceScore: Int,
    val status: ClarificationStatus,
    val promptReason: ClarificationPromptReason,
    val suggestedCategoryIds: List<String>,
)

data class PendingClarificationsUiState(
    val items: List<PendingClarificationItemUi> = emptyList(),
    val interactionMode: ClarificationInteractionMode = ClarificationInteractionMode.SMART_NOTIFICATION,
    val feedbackBanner: String? = null,
)

@HiltViewModel
class PendingClarificationsViewModel @Inject constructor(
    clarificationRepository: ClarificationRepository,
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    private val settingsStore: ClarificationSettingsStore,
    private val resolutionUseCase: ClarificationResolutionUseCase,
    private val notifier: SmartClarificationNotifier,
) : ViewModel() {

    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<PendingClarificationsUiState> = combine(
        clarificationRepository.observeActionableQueue(),
        transactionRepository.observeTransactions(),
        accountRepository.observeAllAccounts(),
        settingsStore.settings,
        feedback,
    ) { queue, txns, accounts, settings, banner ->
        val txnById = txns.associateBy { it.id }
        val accountById = accounts.associateBy { it.id }
        val mapped = queue.mapNotNull { clar ->
            val txn = txnById[clar.transactionId] ?: return@mapNotNull null
            val account = accountById[txn.accountId]
            toItemUi(clar, txn, account)
        }
        PendingClarificationsUiState(
            items = mapped,
            interactionMode = settings.interactionMode,
            feedbackBanner = banner,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PendingClarificationsUiState(),
    )

    fun setInteractionMode(mode: ClarificationInteractionMode) {
        settingsStore.setInteractionMode(mode)
        feedback.value = "Assistant mode set to ${mode.displayName}"
    }

    fun quickCategorize(clarificationId: String, categoryId: String, categoryLabel: String) {
        viewModelScope.launch {
            val outcome = resolutionUseCase.resolveClarification(
                clarificationId = clarificationId,
                selectedCategoryId = categoryId,
                rememberLocally = false,
            )
            if (outcome.resolved) {
                notifier.cancelNotification(clarificationId)
                feedback.value = "Categorized as $categoryLabel"
            }
        }
    }

    fun remindLater(clarificationId: String) {
        viewModelScope.launch {
            if (resolutionUseCase.remindLater(clarificationId)) {
                notifier.cancelNotification(clarificationId)
                feedback.value = "Snoozed — still waiting in Pending Clarifications"
            }
        }
    }

    fun ignoreTransaction(clarificationId: String) {
        viewModelScope.launch {
            if (resolutionUseCase.ignoreTransaction(clarificationId)) {
                notifier.cancelNotification(clarificationId)
                feedback.value = "Transaction ignored and excluded from totals"
            }
        }
    }

    private fun toItemUi(
        clarification: PendingClarification,
        txn: FinancialTransaction,
        account: Account?,
    ): PendingClarificationItemUi {
        val bank = account?.institutionName?.takeIf { it.isNotBlank() } ?: account?.name ?: "Account"
        val mask = account?.maskedNumber?.takeIf { it.isNotBlank() }?.let { " ••••$it" }.orEmpty()
        return PendingClarificationItemUi(
            clarificationId = clarification.id,
            transactionId = txn.id,
            formattedAmount = Money(txn.amountMinor, txn.currency).formatDisplay(),
            directionLabel = if (txn.direction == TransactionDirection.DEBIT) "debited" else "credited",
            accountLabel = "$bank$mask",
            merchantOrRawText = txn.recipientName ?: txn.rawMerchantText ?: "Unknown Merchant",
            upiVpa = txn.recipientUpiVpa,
            confidenceLevel = txn.confidenceLevel,
            confidenceScore = txn.confidenceScore,
            status = clarification.status,
            promptReason = clarification.promptReason,
            suggestedCategoryIds = clarification.suggestedCategoryIds,
        )
    }
}

data class SmartClarificationSheetUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val clarificationId: String = "",
    val formattedAmountHeader: String = "",
    val accountDisplay: String = "",
    val confidenceLevel: ConfidenceLevel = ConfidenceLevel.MEDIUM,
    val confidenceScore: Int = 50,
    val selectedCategoryId: String? = null,
    val merchantOrRecipient: String = "",
    val upiVpa: String? = null,
    val description: String = "",
    val allCategories: List<TransactionCategory> = emptyList(),
    val showAllCategoriesPicker: Boolean = false,
    val learningEligibility: LearningEligibility? = null,
    val rememberLocally: Boolean = false,
    val completed: Boolean = false,
    val statusMessage: String? = null,
)

@HiltViewModel
class SmartClarificationSheetViewModel @Inject constructor(
    private val clarificationRepository: ClarificationRepository,
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val resolutionUseCase: ClarificationResolutionUseCase,
    private val notifier: SmartClarificationNotifier,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SmartClarificationSheetUiState())
    val uiState: StateFlow<SmartClarificationSheetUiState> = _uiState.asStateFlow()

    fun load(clarificationId: String) {
        if (_uiState.value.clarificationId == clarificationId && !_uiState.value.isLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, clarificationId = clarificationId, notFound = false) }
            val clarification = clarificationRepository.getById(clarificationId)
            val txn = clarification?.let { transactionRepository.getById(it.transactionId) }
            if (clarification == null || txn == null) {
                _uiState.update { it.copy(isLoading = false, notFound = true) }
                return@launch
            }
            val account = accountRepository.getById(txn.accountId)
            val categories = categoryRepository.getAll().filterNot { it.isArchived }
            val eligibility = resolutionUseCase.evaluateLearningEligibility(txn)
            val defaultRemember = when (eligibility) {
                is LearningEligibility.Eligible -> eligibility.defaultRememberChecked
                else -> false
            }
            val formattedMoney = Money(txn.amountMinor, txn.currency).formatDisplay()
            val verb = if (txn.direction == TransactionDirection.DEBIT) "debited" else "credited"
            val bank = account?.institutionName?.takeIf { it.isNotBlank() } ?: account?.name ?: "Account"
            val mask = account?.maskedNumber?.takeIf { it.isNotBlank() }?.let { " ••••$it" }.orEmpty()

            _uiState.value = SmartClarificationSheetUiState(
                isLoading = false,
                notFound = false,
                clarificationId = clarification.id,
                formattedAmountHeader = "$formattedMoney $verb",
                accountDisplay = "$bank$mask",
                confidenceLevel = txn.confidenceLevel,
                confidenceScore = txn.confidenceScore,
                selectedCategoryId = txn.categoryId ?: clarification.suggestedCategoryIds.firstOrNull(),
                merchantOrRecipient = txn.recipientName ?: txn.rawMerchantText.orEmpty(),
                upiVpa = txn.recipientUpiVpa,
                description = txn.description.orEmpty(),
                allCategories = categories,
                learningEligibility = eligibility,
                rememberLocally = defaultRemember,
            )
        }
    }

    fun selectCategory(categoryId: String) {
        _uiState.update { it.copy(selectedCategoryId = categoryId, showAllCategoriesPicker = false) }
    }

    fun toggleAllCategoriesPicker() {
        _uiState.update { it.copy(showAllCategoriesPicker = !it.showAllCategoriesPicker) }
    }

    fun updateMerchantOrRecipient(value: String) {
        _uiState.update { it.copy(merchantOrRecipient = value) }
    }

    fun updateDescription(value: String) {
        _uiState.update { it.copy(description = value) }
    }

    fun setRememberLocally(enabled: Boolean) {
        val eligibility = _uiState.value.learningEligibility
        if (eligibility is LearningEligibility.BlockedAggregator || eligibility is LearningEligibility.NotEligible) {
            return
        }
        _uiState.update { it.copy(rememberLocally = enabled) }
    }

    fun saveAndCategorize() {
        val current = _uiState.value
        val categoryId = current.selectedCategoryId ?: return
        viewModelScope.launch {
            val outcome = resolutionUseCase.resolveClarification(
                clarificationId = current.clarificationId,
                selectedCategoryId = categoryId,
                merchantOrRecipientName = current.merchantOrRecipient,
                description = current.description,
                rememberLocally = current.rememberLocally,
            )
            if (outcome.resolved) {
                notifier.cancelNotification(current.clarificationId)
                _uiState.update {
                    it.copy(
                        completed = true,
                        statusMessage = if (outcome.learningResult?.createdRule != null) {
                            "Saved & remembered locally"
                        } else {
                            "Saved transaction category"
                        },
                    )
                }
            }
        }
    }

    fun remindLater() {
        val id = _uiState.value.clarificationId
        if (id.isBlank()) return
        viewModelScope.launch {
            resolutionUseCase.remindLater(id)
            notifier.cancelNotification(id)
            _uiState.update { it.copy(completed = true, statusMessage = "Kept in Pending Clarifications") }
        }
    }

    fun ignoreTransaction() {
        val id = _uiState.value.clarificationId
        if (id.isBlank()) return
        viewModelScope.launch {
            resolutionUseCase.ignoreTransaction(id)
            notifier.cancelNotification(id)
            _uiState.update { it.copy(completed = true, statusMessage = "Transaction ignored") }
        }
    }

    fun dismissKeepingInQueue() {
        val id = _uiState.value.clarificationId
        if (id.isBlank()) return
        viewModelScope.launch {
            resolutionUseCase.preserveOnDismiss(id)
        }
    }
}
