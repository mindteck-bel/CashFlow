package com.cashflow.feature.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.intelligence.SubscriptionDetectionEngine
import com.cashflow.core.intelligence.SubscriptionPortfolioSummary
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.RecurringApprovalStatus
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.FinancialObligationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import com.cashflow.feature.subscriptions.domain.ManualSubscriptionInput
import com.cashflow.feature.subscriptions.domain.SubscriptionManagementUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class SubscriptionDashboardUiState(
    val isLoading: Boolean = true,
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
            isLoading = false,
            portfolioSummary = SubscriptionDetectionEngine.summarizePortfolio(allSubs),
            pendingCandidates = pendingPatterns,
            activeSubscriptions = active,
            pausedSubscriptions = paused,
            cancelledSubscriptions = cancelled,
            upcomingPayments = active.take(5),
            statusMessage = msg,
        )
    }.flowOn(Dispatchers.Default).stateIn(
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

    fun clearStatusMessage() {
        messageFlow.value = null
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
            val linked = transactionRepository.getBySubscriptionId(subscriptionId)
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

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }
}

data class ObligationsUiState(
    val isLoading: Boolean = true,
    val upcoming: List<FinancialObligation> = emptyList(),
    val statusMessage: String? = null,
)

@HiltViewModel
class ObligationsViewModel @Inject constructor(
    private val obligationRepository: FinancialObligationRepository,
    private val wallClock: WallClock,
) : ViewModel() {

    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ObligationsUiState> = combine(
        obligationRepository.observeAll(),
        messageFlow,
    ) { all, msg ->
        val upcoming = all
            .filter {
                it.status == FinancialObligationStatus.UPCOMING ||
                    it.status == FinancialObligationStatus.OVERDUE
            }
            .sortedWith(compareBy({ it.dueDateLocal }, { it.title }))
        ObligationsUiState(isLoading = false, upcoming = upcoming, statusMessage = msg)
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ObligationsUiState(),
    )

    fun addObligation(
        title: String,
        amountInput: String,
        dueDateLocal: String,
        kind: FinancialObligationKind = FinancialObligationKind.OTHER,
    ) {
        viewModelScope.launch {
            when (val result = createObligation(title, amountInput, dueDateLocal, kind)) {
                is AppResult.Success -> messageFlow.value = "Added obligation '${result.value.title}'"
                is AppResult.Failure -> messageFlow.value = result.error.message
            }
        }
    }

    fun markPaid(obligationId: String) {
        viewModelScope.launch {
            val existing = obligationRepository.getById(obligationId) ?: return@launch
            val now = wallClock.nowEpochMs()
            obligationRepository.upsert(
                existing.copy(
                    status = FinancialObligationStatus.PAID,
                    paidAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
            messageFlow.value = "Marked '${existing.title}' as paid"
        }
    }

    fun clearStatusMessage() {
        messageFlow.value = null
    }

    private suspend fun createObligation(
        title: String,
        amountInput: String,
        dueDateLocal: String,
        kind: FinancialObligationKind,
    ): AppResult<FinancialObligation> {
        val cleanTitle = title.trim()
        if (cleanTitle.length < 2) {
            return AppResult.Failure(AppError.ValidationError("INVALID_TITLE", "Title must be at least 2 characters"))
        }
        val parsedMoney = when (val res = Money.parse(amountInput, CurrencyCode.INR)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        if (parsedMoney.amountMinor < 0L) {
            return AppResult.Failure(AppError.ValidationError("INVALID_AMOUNT", "Amount cannot be negative"))
        }
        val dueIso = CashFlowDateFormatter.parseToIso(dueDateLocal)
            ?: return AppResult.Failure(AppError.ValidationError("INVALID_DATE", "Pick a valid due date"))
        val now = wallClock.nowEpochMs()
        val obligation = FinancialObligation(
            id = "obl_${UUID.randomUUID().toString().take(12)}",
            title = cleanTitle,
            kind = kind,
            status = FinancialObligationStatus.UPCOMING,
            amountMinor = parsedMoney.amountMinor,
            currency = CurrencyCode.INR,
            dueDateLocal = dueIso,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        obligationRepository.upsert(obligation)
        return AppResult.Success(obligation)
    }
}
