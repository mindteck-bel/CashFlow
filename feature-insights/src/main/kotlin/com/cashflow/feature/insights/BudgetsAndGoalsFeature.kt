package com.cashflow.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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
import com.cashflow.core.time.WallClock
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
            return AppResult.Failure(AppError.Validation("Budget name cannot be blank."))
        }
        val limit = when (val parsed = Money.parse(limitInput, currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid decimal budget limit."))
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
            return AppResult.Failure(AppError.Validation("Goal name cannot be blank."))
        }
        val target = when (val parsed = Money.parse(targetInput, currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid target amount."))
        }
        if (target.amountMinor <= 0L) {
            return AppResult.Failure(AppError.Validation("Goal target must be greater than zero."))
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
        val cleanDate = targetDateLocal?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanDate != null && runCatching { LocalDate.parse(cleanDate) }.isFailure) {
            return AppResult.Failure(AppError.Validation("Target date must be formatted YYYY-MM-DD."))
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
            ?: return AppResult.Failure(AppError.NotFound("Savings goal not found."))
        val delta = when (val parsed = Money.parse(contributionInput, goal.currency)) {
            is AppResult.Success -> parsed.value
            is AppResult.Failure -> return AppResult.Failure(AppError.Validation("Enter a valid contribution amount."))
        }
        if (delta.amountMinor <= 0L) {
            return AppResult.Failure(AppError.Validation("Contribution must be greater than zero."))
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
            ?: return AppResult.Failure(AppError.NotFound("Savings goal not found."))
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
    ) {
        viewModelScope.launch {
            when (val res = useCase.saveBudget(null, name, categoryId, limitInput, warningThresholdPct, periodType)) {
                is AppResult.Success -> statusMessageFlow.value = "Saved budget \"${res.value.name}\"."
                is AppResult.Failure -> statusMessageFlow.value = res.error.message
            }
        }
    }

    fun deleteBudget(budgetId: String) {
        viewModelScope.launch {
            useCase.deleteBudget(budgetId)
            statusMessageFlow.value = "Budget removed."
        }
    }

    fun saveGoal(
        name: String,
        targetInput: String,
        initialSavedInput: String,
        targetDateLocal: String?,
        notes: String?,
    ) {
        viewModelScope.launch {
            when (val res = useCase.saveGoal(null, name, targetInput, initialSavedInput, targetDateLocal, notes)) {
                is AppResult.Success -> statusMessageFlow.value = "Saved goal \"${res.value.name}\"."
                is AppResult.Failure -> statusMessageFlow.value = res.error.message
            }
        }
    }

    fun addContribution(goalId: String, amountInput: String) {
        viewModelScope.launch {
            when (val res = useCase.addGoalContribution(goalId, amountInput)) {
                is AppResult.Success -> {
                    val done = if (res.value.status == FinancialGoalStatus.COMPLETED) " Goal completed!" else ""
                    statusMessageFlow.value = "Contribution recorded for \"${res.value.name}\".$done"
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetsAndGoalsScreen(
    onBack: () -> Unit,
    viewModel: BudgetsAndGoalsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val summary = state.summary

    var showBudgetForm by remember { mutableStateOf(false) }
    var budgetName by remember { mutableStateOf("") }
    var budgetLimit by remember { mutableStateOf("") }
    var budgetCategoryId by remember { mutableStateOf<String?>(null) }
    var budgetWarningPct by remember { mutableStateOf(80) }

    var showGoalForm by remember { mutableStateOf(false) }
    var goalName by remember { mutableStateOf("") }
    var goalTarget by remember { mutableStateOf("") }
    var goalSaved by remember { mutableStateOf("0") }
    var goalTargetDate by remember { mutableStateOf("") }

    FeatureShellScreen(
        title = "Budgets & Goals",
        subtitle = "Exact minor-unit spending limits and savings milestones.",
        badgeLabel = "${summary.allBudgets.size} budgets • ${summary.goals.size} goals",
        onBack = onBack,
    ) {
        state.statusMessage?.let { msg ->
            item(key = "status_msg") {
                CashFlowCard {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item(key = "overview_card") {
            CashFlowCard {
                Text("Planning Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Approaching Limit", style = MaterialTheme.typography.bodySmall)
                    Text("${summary.approachingCount}", fontWeight = FontWeight.SemiBold)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Exceeded Budgets", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${summary.exceededCount}",
                        fontWeight = FontWeight.SemiBold,
                        color = if (summary.exceededCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Goal Savings", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${summary.totalGoalSaved.formatDisplay()} / ${summary.totalGoalTarget.formatDisplay()}",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        item(key = "budgets_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CashFlowSectionHeader(title = "Monthly Budgets")
                TextButton(onClick = { showBudgetForm = !showBudgetForm }) {
                    Text(if (showBudgetForm) "Close" else "+ Add Budget")
                }
            }
        }

        if (showBudgetForm) {
            item(key = "add_budget_form") {
                CashFlowCard {
                    Text("Create Monthly Budget", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = budgetName,
                        onValueChange = { budgetName = it },
                        label = { Text("Budget name (e.g. Monthly Overall, Food)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = budgetLimit,
                        onValueChange = { budgetLimit = it },
                        label = { Text("Monthly limit (INR)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Text("Scope", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = budgetCategoryId == null,
                            onClick = { budgetCategoryId = null },
                            label = { Text("Overall") },
                        )
                        state.categories.take(10).forEach { cat ->
                            FilterChip(
                                selected = budgetCategoryId == cat.id,
                                onClick = {
                                    budgetCategoryId = cat.id
                                    if (budgetName.isBlank()) budgetName = "${cat.name} Budget"
                                },
                                label = { Text(cat.name) },
                            )
                        }
                    }
                    Text("Warning Threshold", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(70, 80, 90).forEach { pct ->
                            FilterChip(
                                selected = budgetWarningPct == pct,
                                onClick = { budgetWarningPct = pct },
                                label = { Text("$pct%") },
                            )
                        }
                    }
                    CashFlowPrimaryButton(
                        text = "Save Budget",
                        onClick = {
                            viewModel.saveBudget(
                                name = budgetName,
                                categoryId = budgetCategoryId,
                                limitInput = budgetLimit,
                                warningThresholdPct = budgetWarningPct,
                                periodType = BudgetPeriodType.MONTHLY,
                            )
                            budgetName = ""
                            budgetLimit = ""
                            showBudgetForm = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (summary.allBudgets.isEmpty()) {
            item(key = "budgets_empty") {
                CashFlowCard {
                    Text(
                        "No active budgets yet. Tap \"+ Add Budget\" to set an overall or category monthly limit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(summary.allBudgets, key = { it.budget.id }, contentType = { "budget_card" }) { item ->
                BudgetProgressCard(item = item, onDelete = { viewModel.deleteBudget(item.budget.id) })
            }
        }

        item(key = "goals_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CashFlowSectionHeader(title = "Savings Goals")
                TextButton(onClick = { showGoalForm = !showGoalForm }) {
                    Text(if (showGoalForm) "Close" else "+ Add Goal")
                }
            }
        }

        if (showGoalForm) {
            item(key = "add_goal_form") {
                CashFlowCard {
                    Text("Create Savings Goal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = goalName,
                        onValueChange = { goalName = it },
                        label = { Text("Goal name (e.g. Emergency Fund)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = goalTarget,
                        onValueChange = { goalTarget = it },
                        label = { Text("Target amount (INR)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = goalSaved,
                        onValueChange = { goalSaved = it },
                        label = { Text("Current saved amount (INR)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = goalTargetDate,
                        onValueChange = { goalTargetDate = it },
                        label = { Text("Target date (optional, YYYY-MM-DD)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    CashFlowPrimaryButton(
                        text = "Save Goal",
                        onClick = {
                            viewModel.saveGoal(
                                name = goalName,
                                targetInput = goalTarget,
                                initialSavedInput = goalSaved,
                                targetDateLocal = goalTargetDate.ifBlank { null },
                                notes = null,
                            )
                            goalName = ""
                            goalTarget = ""
                            goalSaved = "0"
                            goalTargetDate = ""
                            showGoalForm = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (summary.goals.isEmpty()) {
            item(key = "goals_empty") {
                CashFlowCard {
                    Text(
                        "No savings goals yet. Tap \"+ Add Goal\" to track a target amount and monthly pace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(summary.goals, key = { it.goal.id }, contentType = { "goal_card" }) { goalSnap ->
                SavingsGoalCard(
                    snapshot = goalSnap,
                    onContribute = { amount -> viewModel.addContribution(goalSnap.goal.id, amount) },
                    onDelete = { viewModel.deleteGoal(goalSnap.goal.id) },
                )
            }
        }
    }
}

@Composable
private fun BudgetProgressCard(
    item: BudgetProgressSnapshot,
    onDelete: () -> Unit,
) {
    val semantic = CashFlowTheme.semanticColors
    val (badgeLabel, badgeBg, badgeFg, barColor) = when (item.status) {
        BudgetHealthStatus.ON_TRACK -> Quad(
            "On Track",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            semantic.income,
        )
        BudgetHealthStatus.APPROACHING_LIMIT -> Quad(
            "Approaching Limit (${item.percentUsed}%)",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            semantic.warning,
        )
        BudgetHealthStatus.EXCEEDED -> Quad(
            "Exceeded (${item.percentUsed}%)",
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
                    "${item.categoryName} • ${item.periodLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CashFlowStatusBadge(label = badgeLabel, containerColor = badgeBg, contentColor = badgeFg)
        }
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Spent ${item.actualSpent.formatDisplay()} of ${item.plannedLimit.formatDisplay()}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                if (item.remaining.amountMinor >= 0L) "${item.remaining.formatDisplay()} left"
                else "${item.remaining.abs().formatDisplay()} over",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (item.remaining.amountMinor < 0L) semantic.expense else MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}

@Composable
private fun SavingsGoalCard(
    snapshot: GoalProgressSnapshot,
    onContribute: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var contributionInput by remember(snapshot.goal.id) { mutableStateOf("") }
    var showContribute by remember(snapshot.goal.id) { mutableStateOf(false) }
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
                    val paceText = snapshot.requiredMonthlyPace?.let { " • Pace ${it.formatDisplay()}/mo" } ?: ""
                    Text(
                        "Target $date$paceText",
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
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = CashFlowTheme.semanticColors.income,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Saved ${snapshot.savedAmount.formatDisplay()}", style = MaterialTheme.typography.bodySmall)
            Text("Target ${snapshot.targetAmount.formatDisplay()}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
        if (showContribute) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = contributionInput,
                    onValueChange = { contributionInput = it },
                    label = { Text("Add amount") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                CashFlowTonalButton(
                    text = "Add",
                    onClick = {
                        onContribute(contributionInput)
                        contributionInput = ""
                        showContribute = false
                    },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            if (!snapshot.isCompleted) {
                OutlinedButton(onClick = { showContribute = !showContribute }) {
                    Text(if (showContribute) "Cancel" else "+ Contribute")
                }
            }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
