package com.cashflow.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.finance.BudgetAndGoalCalculator
import com.cashflow.core.finance.BudgetHealthStatus
import com.cashflow.core.finance.BudgetProgressSnapshot
import com.cashflow.core.finance.BudgetsAndGoalsSummary
import com.cashflow.core.finance.GoalProgressSnapshot
import com.cashflow.core.model.Budget
import com.cashflow.core.model.BudgetPeriodType
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialGoalStatus
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BudgetGoalRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BudgetsAndGoalsUseCase @Inject constructor(
    private val budgetGoalRepository: BudgetGoalRepository,
    private val clock: WallClock,
) {

    suspend fun saveBudget(
        budgetId: String? = null,
        name: String,
        categoryId: String?,
        limitInput: String,
        warningThresholdPct: Int = 80,
        periodType: BudgetPeriodType = BudgetPeriodType.MONTHLY,
        currency: CurrencyCode = CurrencyCode.INR,
    ): AppResult<Budget> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            return AppResult.Failure(AppError.Validation("Enter a budget name."))
        }
        val limit = when (val parsed = Money.parse(limitInput, currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid budget limit."))
        }
        if (limit.amountMinor <= 0L) {
            return AppResult.Failure(AppError.Validation("Budget limit must be greater than zero."))
        }
        if (warningThresholdPct !in 1..100) {
            return AppResult.Failure(AppError.Validation("Warning threshold must be between 1% and 100%."))
        }

        val now = clock.nowEpochMs()
        val existing = budgetId?.let { budgetGoalRepository.getBudgetById(it) }
        val budget = Budget(
            id = existing?.id ?: "bud_${UUID.randomUUID()}",
            name = trimmedName,
            categoryId = categoryId,
            periodType = periodType,
            periodKey = existing?.periodKey,
            isRecurringTemplate = existing?.isRecurringTemplate ?: true,
            limitAmountMinor = limit.amountMinor,
            currency = currency,
            warningThresholdPct = warningThresholdPct,
            alertsEnabled = existing?.alertsEnabled ?: true,
            isActive = true,
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now,
        )
        budgetGoalRepository.upsertBudget(budget)
        return AppResult.Success(budget)
    }

    suspend fun deleteBudget(budgetId: String): AppResult<Unit> {
        budgetGoalRepository.deleteBudget(budgetId)
        return AppResult.Success(Unit)
    }

    suspend fun saveGoal(
        goalId: String? = null,
        name: String,
        targetInput: String,
        initialSavedInput: String = "0",
        targetDateLocal: String? = null,
        notes: String? = null,
        currency: CurrencyCode = CurrencyCode.INR,
    ): AppResult<FinancialGoal> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            return AppResult.Failure(AppError.Validation("Enter a goal name."))
        }
        val target = when (val parsed = Money.parse(targetInput, currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid target amount."))
        }
        if (target.amountMinor <= 0L) {
            return AppResult.Failure(AppError.Validation("Target amount must be greater than zero."))
        }
        val saved = if (initialSavedInput.isBlank()) {
            Money.zero(currency)
        } else {
            when (val parsed = Money.parse(initialSavedInput, currency)) {
                is AppResult.Success -> parsed.value
                is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid saved amount."))
            }
        }
        if (saved.amountMinor < 0L) {
            return AppResult.Failure(AppError.Validation("Saved amount cannot be negative."))
        }
        val rawDate = targetDateLocal?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDate = if (rawDate == null) {
            null
        } else {
            CashFlowDateFormatter.parseToIso(rawDate)
                ?: return AppResult.Failure(AppError.Validation("Pick a valid target date (dd/mm/yyyy)."))
        }

        val now = clock.nowEpochMs()
        val existing = goalId?.let { budgetGoalRepository.getGoalById(it) }
        val status = when {
            saved.amountMinor >= target.amountMinor -> FinancialGoalStatus.COMPLETED
            existing != null && existing.status == FinancialGoalStatus.PAUSED -> FinancialGoalStatus.PAUSED
            else -> FinancialGoalStatus.ACTIVE
        }
        val goal = FinancialGoal(
            id = existing?.id ?: "goal_${UUID.randomUUID()}",
            name = trimmedName,
            targetAmountMinor = target.amountMinor,
            currentAmountMinor = saved.amountMinor,
            currency = currency,
            linkedAccountId = existing?.linkedAccountId,
            targetDateLocal = cleanDate,
            status = status,
            iconKey = existing?.iconKey ?: "savings",
            colorToken = existing?.colorToken ?: "primary",
            notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            createdAtEpochMs = existing?.createdAtEpochMs ?: now,
            updatedAtEpochMs = now,
        )
        budgetGoalRepository.upsertGoal(goal)
        return AppResult.Success(goal)
    }

    suspend fun addGoalContribution(
        goalId: String,
        contributionInput: String,
    ): AppResult<FinancialGoal> {
        val goal = budgetGoalRepository.getGoalById(goalId)
            ?: return AppResult.Failure(AppError.NotFound("Goal not found."))
        val delta = when (val parsed = Money.parse(contributionInput, goal.currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid amount."))
        }
        if (delta.amountMinor <= 0L) {
            return AppResult.Failure(AppError.Validation("Amount must be greater than zero."))
        }

        val newSavedMinor = Math.addExact(goal.currentAmountMinor, delta.amountMinor)
        val newStatus = if (newSavedMinor >= goal.targetAmountMinor) {
            FinancialGoalStatus.COMPLETED
        } else {
            goal.status
        }
        val updated = goal.copy(
            currentAmountMinor = newSavedMinor,
            status = newStatus,
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        budgetGoalRepository.upsertGoal(updated)
        return AppResult.Success(updated)
    }

    suspend fun updateGoalStatus(
        goalId: String,
        status: FinancialGoalStatus,
    ): AppResult<FinancialGoal> {
        val goal = budgetGoalRepository.getGoalById(goalId)
            ?: return AppResult.Failure(AppError.NotFound("Goal not found."))
        val updated = goal.copy(
            status = status,
            updatedAtEpochMs = clock.nowEpochMs(),
        )
        budgetGoalRepository.upsertGoal(updated)
        return AppResult.Success(updated)
    }

    suspend fun deleteGoal(goalId: String): AppResult<Unit> {
        budgetGoalRepository.deleteGoal(goalId)
        return AppResult.Success(Unit)
    }
}

data class BudgetsAndGoalsUiState(
    val isLoading: Boolean = true,
    val summary: BudgetsAndGoalsSummary = BudgetAndGoalCalculator.evaluate(
        budgets = emptyList(),
        goals = emptyList(),
        transactions = emptyList(),
    ),
    val categories: List<TransactionCategory> = emptyList(),
    val statusMessage: String? = null,
)

@HiltViewModel
class BudgetsAndGoalsViewModel @Inject constructor(
    budgetGoalRepository: BudgetGoalRepository,
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    private val useCase: BudgetsAndGoalsUseCase,
) : ViewModel() {

    private val statusMessageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<BudgetsAndGoalsUiState> = combine(
        budgetGoalRepository.observeActiveBudgets(),
        budgetGoalRepository.observeGoals(),
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        statusMessageFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val budgets = values[0] as List<Budget>
        @Suppress("UNCHECKED_CAST")
        val goals = values[1] as List<FinancialGoal>
        @Suppress("UNCHECKED_CAST")
        val txns = values[2] as List<com.cashflow.core.model.FinancialTransaction>
        @Suppress("UNCHECKED_CAST")
        val accounts = values[3] as List<com.cashflow.core.model.Account>
        @Suppress("UNCHECKED_CAST")
        val categories = values[4] as List<TransactionCategory>
        val message = values[5] as String?

        BudgetsAndGoalsUiState(
            isLoading = false,
            summary = BudgetAndGoalCalculator.evaluate(
                budgets = budgets,
                goals = goals,
                transactions = txns,
                accounts = accounts,
                categories = categories,
                anchorDate = LocalDate.now(),
            ),
            categories = categories.filter { !it.isSystemDefault || !it.id.contains("transfer") },
            statusMessage = message,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BudgetsAndGoalsUiState(),
    )

    fun saveBudget(
        name: String,
        categoryId: String?,
        limitInput: String,
        warningThresholdPct: Int,
        periodType: BudgetPeriodType,
        budgetId: String? = null,
    ) {
        viewModelScope.launch {
            when (val res = useCase.saveBudget(budgetId, name, categoryId, limitInput, warningThresholdPct, periodType)) {
                is AppResult.Success -> {
                    val action = if (budgetId == null) "Added" else "Updated"
                    statusMessageFlow.value = "$action budget \"${res.value.name}\"."
                }
                is AppResult.Failure -> statusMessageFlow.value = res.error.message
            }
        }
    }

    fun deleteBudget(budgetId: String) {
        viewModelScope.launch {
            useCase.deleteBudget(budgetId)
            statusMessageFlow.value = "Budget deleted."
        }
    }

    fun saveGoal(
        name: String,
        targetInput: String,
        initialSavedInput: String,
        targetDateLocal: String?,
        notes: String?,
        goalId: String? = null,
    ) {
        viewModelScope.launch {
            when (val res = useCase.saveGoal(goalId, name, targetInput, initialSavedInput, targetDateLocal, notes)) {
                is AppResult.Success -> {
                    val action = if (goalId == null) "Added" else "Updated"
                    statusMessageFlow.value = "$action goal \"${res.value.name}\"."
                }
                is AppResult.Failure -> statusMessageFlow.value = res.error.message
            }
        }
    }

    fun addContribution(goalId: String, amountInput: String) {
        viewModelScope.launch {
            when (val res = useCase.addGoalContribution(goalId, amountInput)) {
                is AppResult.Success -> {
                    val done = if (res.value.status == FinancialGoalStatus.COMPLETED) " Goal completed." else ""
                    statusMessageFlow.value = "Updated \"${res.value.name}\".$done"
                }
                is AppResult.Failure -> statusMessageFlow.value = res.error.message
            }
        }
    }

    fun deleteGoal(goalId: String) {
        viewModelScope.launch {
            useCase.deleteGoal(goalId)
            statusMessageFlow.value = "Goal deleted."
        }
    }

    fun clearStatusMessage() {
        statusMessageFlow.value = null
    }
}

private sealed interface BudgetEditorState {
    data object Create : BudgetEditorState
    data class Edit(val budget: Budget) : BudgetEditorState
}

private sealed interface GoalEditorState {
    data object Create : GoalEditorState
    data class Edit(val goal: FinancialGoal) : GoalEditorState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetsAndGoalsScreen(
    onBack: () -> Unit,
    viewModel: BudgetsAndGoalsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val summary = state.summary

    var budgetEditor by remember { mutableStateOf<BudgetEditorState?>(null) }
    var goalEditor by remember { mutableStateOf<GoalEditorState?>(null) }
    var contributingGoal by remember { mutableStateOf<FinancialGoal?>(null) }
    var pendingDeleteBudget by remember { mutableStateOf<Budget?>(null) }
    var pendingDeleteGoal by remember { mutableStateOf<FinancialGoal?>(null) }

    FeatureShellScreen(
        title = "Budgets & Goals",
        isLoading = state.isLoading,
        loadingMessage = "Calculating budgets & goals...",
        onBack = onBack,
    ) {
        state.statusMessage?.let { msg ->
            item(key = "status_msg") {
                CashFlowCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::clearStatusMessage) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }

        item(key = "quick_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CashFlowPrimaryButton(
                    text = "Add budget",
                    icon = Icons.Rounded.Add,
                    onClick = { budgetEditor = BudgetEditorState.Create },
                    modifier = Modifier.weight(1f),
                )
                CashFlowTonalButton(
                    text = "Add goal",
                    icon = Icons.Rounded.Add,
                    onClick = { goalEditor = GoalEditorState.Create },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (summary.allBudgets.isNotEmpty() || summary.goals.isNotEmpty()) {
            item(key = "overview_card") {
                CashFlowCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "Budgets",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${summary.allBudgets.size} active",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (summary.exceededCount > 0 || summary.approachingCount > 0) {
                                Text(
                                    text = buildString {
                                        if (summary.exceededCount > 0) append("${summary.exceededCount} over")
                                        if (summary.exceededCount > 0 && summary.approachingCount > 0) append(" • ")
                                        if (summary.approachingCount > 0) append("${summary.approachingCount} near limit")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (summary.exceededCount > 0) {
                                        CashFlowTheme.semanticColors.expense
                                    } else {
                                        CashFlowTheme.semanticColors.warning
                                    },
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Goal savings",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = summary.totalGoalSaved.formatDisplay(),
                                style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (summary.totalGoalTarget.amountMinor > 0L) {
                                Text(
                                    text = "of ${summary.totalGoalTarget.formatDisplay()}",
                                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "budgets_header") {
            CashFlowSectionHeader(
                title = "Budgets",
                actionLabel = "Add budget",
                onActionClick = { budgetEditor = BudgetEditorState.Create },
            )
        }

        if (summary.allBudgets.isEmpty()) {
            item(key = "budgets_empty") {
                CashFlowCard {
                    CashFlowEmptyView(
                        title = "No budgets yet",
                        subtitle = "Set a monthly or category spending limit.",
                        icon = Icons.Rounded.AccountBalanceWallet,
                        actionLabel = "Add budget",
                        onAction = { budgetEditor = BudgetEditorState.Create },
                    )
                }
            }
        } else {
            items(summary.allBudgets, key = { it.budget.id }, contentType = { "budget_card" }) { item ->
                BudgetProgressCard(
                    item = item,
                    onEdit = { budgetEditor = BudgetEditorState.Edit(item.budget) },
                    onDelete = { pendingDeleteBudget = item.budget },
                )
            }
        }

        item(key = "goals_header") {
            CashFlowSectionHeader(
                title = "Goals",
                actionLabel = "Add goal",
                onActionClick = { goalEditor = GoalEditorState.Create },
            )
        }

        if (summary.goals.isEmpty()) {
            item(key = "goals_empty") {
                CashFlowCard {
                    CashFlowEmptyView(
                        title = "No savings goals yet",
                        subtitle = "Track progress toward an emergency fund or target.",
                        icon = Icons.Rounded.Flag,
                        actionLabel = "Add goal",
                        onAction = { goalEditor = GoalEditorState.Create },
                    )
                }
            }
        } else {
            items(summary.goals, key = { it.goal.id }, contentType = { "goal_card" }) { goalSnap ->
                SavingsGoalCard(
                    snapshot = goalSnap,
                    onContribute = { contributingGoal = goalSnap.goal },
                    onEdit = { goalEditor = GoalEditorState.Edit(goalSnap.goal) },
                    onDelete = { pendingDeleteGoal = goalSnap.goal },
                )
            }
        }
    }

    budgetEditor?.let { editor ->
        val existing = (editor as? BudgetEditorState.Edit)?.budget
        BudgetEditorBottomSheet(
            existing = existing,
            categories = state.categories,
            onDismiss = { budgetEditor = null },
            onSave = { name, categoryId, limitInput, warningPct, periodType ->
                viewModel.saveBudget(
                    name = name,
                    categoryId = categoryId,
                    limitInput = limitInput,
                    warningThresholdPct = warningPct,
                    periodType = periodType,
                    budgetId = existing?.id,
                )
                budgetEditor = null
            },
        )
    }

    goalEditor?.let { editor ->
        val existing = (editor as? GoalEditorState.Edit)?.goal
        GoalEditorBottomSheet(
            existing = existing,
            onDismiss = { goalEditor = null },
            onSave = { name, targetInput, savedInput, targetDate, notes ->
                viewModel.saveGoal(
                    name = name,
                    targetInput = targetInput,
                    initialSavedInput = savedInput,
                    targetDateLocal = targetDate,
                    notes = notes,
                    goalId = existing?.id,
                )
                goalEditor = null
            },
        )
    }

    contributingGoal?.let { goal ->
        GoalContributionDialog(
            goal = goal,
            onDismiss = { contributingGoal = null },
            onConfirm = { amountInput ->
                viewModel.addContribution(goal.id, amountInput)
                contributingGoal = null
            },
        )
    }

    pendingDeleteBudget?.let { budget ->
        AlertDialog(
            onDismissRequest = { pendingDeleteBudget = null },
            title = { Text("Delete budget?") },
            text = { Text("Remove \"${budget.name}\"? Your transactions stay untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBudget(budget.id)
                        pendingDeleteBudget = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBudget = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingDeleteGoal?.let { goal ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGoal = null },
            title = { Text("Delete goal?") },
            text = { Text("Remove \"${goal.name}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteGoal(goal.id)
                        pendingDeleteGoal = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGoal = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BudgetEditorBottomSheet(
    existing: Budget?,
    categories: List<TransactionCategory>,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        categoryId: String?,
        limitInput: String,
        warningThresholdPct: Int,
        periodType: BudgetPeriodType,
    ) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var limitInput by remember(existing?.id) {
        mutableStateOf(
            existing?.let { formatMinorForInput(it.limitAmountMinor, it.currency) }.orEmpty(),
        )
    }
    var categoryId by remember(existing?.id) { mutableStateOf(existing?.categoryId) }
    var warningPct by remember(existing?.id) { mutableIntStateOf(existing?.warningThresholdPct ?: 80) }
    var periodType by remember(existing?.id) { mutableStateOf(existing?.periodType ?: BudgetPeriodType.MONTHLY) }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (existing == null) "Add budget" else "Edit budget",
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    validationError = null
                },
                label = { Text("Budget name") },
                placeholder = { Text("e.g. Monthly overall, Food") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = limitInput,
                onValueChange = {
                    limitInput = it
                    validationError = null
                },
                label = { Text("Limit (INR)") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            Text("Period", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BudgetPeriodType.entries.forEach { period ->
                    FilterChip(
                        selected = periodType == period,
                        onClick = { periodType = period },
                        label = { Text(period.displayLabel()) },
                    )
                }
            }

            Text("Category", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = categoryId == null,
                    onClick = {
                        categoryId = null
                        if (name.isBlank()) name = "Monthly overall"
                    },
                    label = { Text("Overall") },
                )
                categories.forEach { cat ->
                    FilterChip(
                        selected = categoryId == cat.id,
                        onClick = {
                            categoryId = cat.id
                            if (name.isBlank()) name = cat.name
                        },
                        label = { Text(cat.name) },
                    )
                }
            }

            Text("Warning alert at", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(70, 80, 90).forEach { pct ->
                    FilterChip(
                        selected = warningPct == pct,
                        onClick = { warningPct = pct },
                        label = { Text("$pct%") },
                    )
                }
            }

            validationError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                CashFlowPrimaryButton(
                    text = if (existing == null) "Save" else "Update",
                    onClick = {
                        val trimmed = name.trim()
                        val parsed = Money.parse(limitInput, CurrencyCode.INR)
                        when {
                            trimmed.isEmpty() -> validationError = "Enter a budget name."
                            parsed !is AppResult.Success || parsed.value.amountMinor <= 0L ->
                                validationError = "Enter a limit greater than zero."
                            else -> onSave(trimmed, categoryId, limitInput, warningPct, periodType)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalEditorBottomSheet(
    existing: FinancialGoal?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        targetInput: String,
        savedInput: String,
        targetDateLocal: String?,
        notes: String?,
    ) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var targetInput by remember(existing?.id) {
        mutableStateOf(
            existing?.let { formatMinorForInput(it.targetAmountMinor, it.currency) }.orEmpty(),
        )
    }
    var savedInput by remember(existing?.id) {
        mutableStateOf(
            existing?.let { formatMinorForInput(it.currentAmountMinor, it.currency) } ?: "0",
        )
    }
    var targetDate by remember(existing?.id) { mutableStateOf(existing?.targetDateLocal.orEmpty()) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (existing == null) "Add goal" else "Edit goal",
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    validationError = null
                },
                label = { Text("Goal name") },
                placeholder = { Text("e.g. Emergency fund, Vacation") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = targetInput,
                onValueChange = {
                    targetInput = it
                    validationError = null
                },
                label = { Text("Target amount (INR)") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = savedInput,
                onValueChange = {
                    savedInput = it
                    validationError = null
                },
                label = { Text("Saved so far (INR)") },
                prefix = { Text("₹") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            CashFlowDatePickerField(
                isoDate = targetDate,
                onIsoDateSelected = {
                    targetDate = it
                    validationError = null
                },
                label = "Target date (optional)",
                allowClear = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
            )

            validationError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                CashFlowPrimaryButton(
                    text = if (existing == null) "Save" else "Update",
                    onClick = {
                        val trimmedName = name.trim()
                        val parsedTarget = Money.parse(targetInput, CurrencyCode.INR)
                        val parsedSaved = if (savedInput.isBlank()) {
                            AppResult.Success(Money.zero(CurrencyCode.INR))
                        } else {
                            Money.parse(savedInput, CurrencyCode.INR)
                        }
                        val rawDate = targetDate.trim().takeIf { it.isNotEmpty() }
                        val cleanDate = rawDate?.let(CashFlowDateFormatter::parseToIso)
                        val dateValid = rawDate == null || cleanDate != null
                        when {
                            trimmedName.isEmpty() -> validationError = "Enter a goal name."
                            parsedTarget !is AppResult.Success || parsedTarget.value.amountMinor <= 0L ->
                                validationError = "Enter a target amount greater than zero."
                            parsedSaved !is AppResult.Success || parsedSaved.value.amountMinor < 0L ->
                                validationError = "Enter a valid saved amount."
                            !dateValid -> validationError = "Pick a valid target date (dd/mm/yyyy)."
                            else -> onSave(
                                trimmedName,
                                targetInput,
                                savedInput.ifBlank { "0" },
                                cleanDate,
                                notes.trim().takeIf { it.isNotEmpty() },
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalContributionDialog(
    goal: FinancialGoal,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var amountInput by remember(goal.id) { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to ${goal.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Saved ${Money(goal.currentAmountMinor, goal.currency).formatDisplay()} of ${Money(goal.targetAmountMinor, goal.currency).formatDisplay()}",
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = {
                        amountInput = it
                        error = null
                    },
                    label = { Text("Amount (INR)") },
                    prefix = { Text("₹") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1_000L, 5_000L, 10_000L).forEach { preset ->
                        FilterChip(
                            selected = amountInput == preset.toString(),
                            onClick = {
                                amountInput = preset.toString()
                                error = null
                            },
                            label = {
                                Text("+${Money.ofMajor(preset, goal.currency).formatDisplay()}")
                            },
                        )
                    }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = Money.parse(amountInput, goal.currency)
                    if (parsed is AppResult.Success && parsed.value.amountMinor > 0L) {
                        onConfirm(amountInput)
                    } else {
                        error = "Enter an amount greater than zero."
                    }
                },
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun BudgetProgressCard(
    item: BudgetProgressSnapshot,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val semantic = CashFlowTheme.semanticColors
    val (badgeLabel, badgeBg, badgeFg, barColor) = when (item.status) {
        BudgetHealthStatus.ON_TRACK -> Quad(
            "On track",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            semantic.income,
        )
        BudgetHealthStatus.APPROACHING_LIMIT -> Quad(
            "${item.percentUsed}% used",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            semantic.warning,
        )
        BudgetHealthStatus.EXCEEDED -> Quad(
            "Over limit (${item.percentUsed}%)",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            semantic.expense,
        )
    }

    val progress = (item.percentUsed.toFloat() / 100f).coerceIn(0f, 1f)

    CashFlowCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.budget.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${item.categoryName} • ${item.periodLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CashFlowStatusBadge(label = badgeLabel, containerColor = badgeBg, contentColor = badgeFg)
        }
        Spacer(modifier = Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "${item.actualSpent.formatDisplay()} of ${item.plannedLimit.formatDisplay()}",
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (item.remaining.amountMinor >= 0L) {
                    "${item.remaining.formatDisplay()} left"
                } else {
                    "${item.remaining.abs().formatDisplay()} over"
                },
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                fontWeight = FontWeight.SemiBold,
                color = if (item.remaining.amountMinor < 0L) semantic.expense else MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit budget",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete budget",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SavingsGoalCard(
    snapshot: GoalProgressSnapshot,
    onContribute: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val progress = (snapshot.progressPercent.toFloat() / 100f).coerceIn(0f, 1f)

    CashFlowCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(snapshot.goal.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                snapshot.goal.targetDateLocal?.let { date ->
                    val paceText = snapshot.requiredMonthlyPace?.let { " • ${it.formatDisplay()}/mo" } ?: ""
                    Text(
                        text = "Target ${CashFlowDateFormatter.formatDisplay(date)}$paceText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                snapshot.goal.notes?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            CashFlowStatusBadge(
                label = if (snapshot.isCompleted) "Completed" else "${snapshot.progressPercent}%",
                containerColor = if (snapshot.isCompleted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (snapshot.isCompleted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            color = CashFlowTheme.semanticColors.income,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Saved ${snapshot.savedAmount.formatDisplay()}",
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Target ${snapshot.targetAmount.formatDisplay()}",
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!snapshot.isCompleted) {
                OutlinedButton(onClick = onContribute) {
                    Text("Add funds")
                }
            } else {
                Spacer(modifier = Modifier.height(1.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit goal",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete goal",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

private fun BudgetPeriodType.displayLabel(): String = when (this) {
    BudgetPeriodType.MONTHLY -> "Monthly"
    BudgetPeriodType.QUARTERLY -> "Quarterly"
    BudgetPeriodType.YEARLY -> "Yearly"
}

private fun formatMinorForInput(amountMinor: Long, currency: CurrencyCode): String {
    val bd = Money(amountMinor, currency).toBigDecimal().stripTrailingZeros()
    return if (bd.scale() <= 0) bd.toBigInteger().toString() else bd.toPlainString()
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
