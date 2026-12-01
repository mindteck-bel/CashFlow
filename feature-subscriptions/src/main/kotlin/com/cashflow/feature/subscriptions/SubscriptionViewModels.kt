package com.cashflow.feature.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.intelligence.SubscriptionPortfolioSummary
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.feature.subscriptions.domain.ManualSubscriptionInput
import com.cashflow.feature.subscriptions.domain.SubscriptionManagementUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SubscriptionDashboardUiState(
    val portfolioSummary: SubscriptionPortfolioSummary = SubscriptionDetectionEngine.summarizePortfolio(emptyList()),
    val pendingCandidates: List<RecurringPaymentPattern> = emptyList(),
    val activeSubscriptions: List<Subscription> = emptyList(),
    val pausedSubscriptions: List<Subscription> = emptyList(),
    val cancelledSubscriptions: List<Subscription> = emptyList(),
    val upcomingPayments: List<Subscription> = emptyList(),
    val statusMessage: String? = null,
)

@HiltViewModel
class SubscriptionDashboardViewModel @Inject constructor(
    subscriptionRepository: SubscriptionRepository,
    private val useCase: SubscriptionManagementUseCase,
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SubscriptionDashboardUiState> = combine(
        subscriptionRepository.observeSubscriptions(),
        subscriptionRepository.observePatterns(RecurringApprovalStatus.DETECTED_PENDING_REVIEW),
        messageFlow,
    ) { allSubs, pendingPatterns, msg ->
        val active = allSubs.filter { it.status == SubscriptionStatus.ACTIVE }.sortedBy { it.nextDueDateLocal }
        val paused = allSubs.filter { it.status == SubscriptionStatus.PAUSED }.sortedBy { it.name }
        val cancelled = allSubs.filter { it.status == SubscriptionStatus.CANCELLED }.sortedBy { it.name }
        SubscriptionDashboardUiState(
            portfolioSummary = SubscriptionDetectionEngine.summarizePortfolio(allSubs),
            pendingCandidates = pendingPatterns,
            activeSubscriptions = active,
            pausedSubscriptions = paused,
            cancelledSubscriptions = cancelled,
            upcomingPayments = active.take(5),
            statusMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SubscriptionDashboardUiState(),
    )

    fun scanTransactions() {
        viewModelScope.launch {
            val found = useCase.scanAndPersistCandidates()
            messageFlow.value = if (found.isEmpty()) {
                "No new recurring payment patterns detected"
            } else {
                "Detected ${found.size} recurring candidate(s) awaiting your approval"
            }
        }
    }

    fun approveCandidate(pattern: RecurringPaymentPattern) {
        viewModelScope.launch {
            when (val res = useCase.approvePattern(pattern)) {
                is AppResult.Success -> messageFlow.value = "Approved '${res.value.name}' as an active subscription"
                is AppResult.Failure -> messageFlow.value = res.error.message
            }
        }
    }

    fun dismissCandidate(pattern: RecurringPaymentPattern) {
        viewModelScope.launch {
            useCase.dismissPattern(pattern)
            messageFlow.value = "Dismissed '${pattern.normalizedDescriptor}' — won't prompt again"
        }
    }

    fun createManual(
        name: String,
        amountInput: String,
        cycle: BillingCycle,
        customDays: Int?,
        nextDueDate: String,
    ) {
        viewModelScope.launch {
            val res = useCase.createManualSubscription(
                ManualSubscriptionInput(
                    name = name,
                    amountInput = amountInput,
                    currency = CurrencyCode.INR,
                    billingCycle = cycle,
                    customIntervalDays = customDays,
                    nextDueDateLocal = nextDueDate,
                ),
            )
            messageFlow.value = when (res) {
                is AppResult.Success -> "Added '${res.value.name}'"
                is AppResult.Failure -> res.error.message
            }
        }
    }
}

data class SubscriptionDetailUiState(
    val isLoading: Boolean = true,
    val subscription: Subscription? = null,
    val linkedPayments: List<FinancialTransaction> = emptyList(),
    val statusMessage: String? = null,
    val deleted: Boolean = false,
)

@HiltViewModel
class SubscriptionDetailViewModel @Inject constructor(
    private val subscriptionRepository: SubscriptionRepository,
    private val transactionRepository: TransactionRepository,
    private val useCase: SubscriptionManagementUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SubscriptionDetailUiState())
    val uiState: StateFlow<SubscriptionDetailUiState> = _uiState.asStateFlow()

    fun load(subscriptionId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val sub = subscriptionRepository.getById(subscriptionId)
            val allTxns = transactionRepository.observeTransactions(TransactionQueryFilter()).first()
            val linked = allTxns.filter { it.subscriptionId == subscriptionId }
            _uiState.value = SubscriptionDetailUiState(
                isLoading = false,
                subscription = sub,
                linkedPayments = linked,
            )
        }
    }

    fun changeStatus(status: SubscriptionStatus) {
        val id = _uiState.value.subscription?.id ?: return
        viewModelScope.launch {
            when (val res = useCase.setStatus(id, status)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(subscription = res.value, statusMessage = "Status changed to ${status.name}")
                }
                is AppResult.Failure -> _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun saveEdits(
        name: String,
        amountInput: String,
        cycle: BillingCycle,
        customIntervalDays: Int?,
        nextDueDate: String,
        reminderDaysBefore: Int,
        remindersEnabled: Boolean,
        notes: String?,
    ) {
        val id = _uiState.value.subscription?.id ?: return
        viewModelScope.launch {
            when (
                val res = useCase.updateSubscription(
                    subscriptionId = id,
                    name = name,
                    amountInput = amountInput,
                    billingCycle = cycle,
                    customIntervalDays = customIntervalDays,
                    nextDueDateLocal = nextDueDate,
                    reminderDaysBefore = reminderDaysBefore,
                    remindersEnabled = remindersEnabled,
                    notes = notes,
                )
            ) {
                is AppResult.Success -> _uiState.update {
                    it.copy(subscription = res.value, statusMessage = "Subscription updated")
                }
                is AppResult.Failure -> _uiState.update { it.copy(statusMessage = res.error.message) }
            }
        }
    }

    fun delete() {
        val id = _uiState.value.subscription?.id ?: return
        viewModelScope.launch {
            useCase.deleteSubscription(id)
            _uiState.update { it.copy(deleted = true) }
        }
    }
}
