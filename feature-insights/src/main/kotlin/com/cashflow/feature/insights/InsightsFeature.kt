package com.cashflow.feature.insights

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.finance.AccountSpendBreakdown
import com.cashflow.core.finance.BudgetAndGoalCalculator
import com.cashflow.core.finance.BudgetHealthStatus
import com.cashflow.core.finance.BudgetProgressSnapshot
import com.cashflow.core.finance.BudgetsAndGoalsSummary
import com.cashflow.core.finance.CategorySpendBreakdown
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.designsystem.components.CashFlowSurfaceVariant
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.ui.components.CashFlowPeriodSelector
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.finance.ResolvedFinancialPeriod
import com.cashflow.core.finance.FinancialPeriodResolver
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialInsightsSnapshot
import com.cashflow.core.finance.InsightSeverity
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.finance.LargestTransactionHighlight
import com.cashflow.core.finance.MerchantSpendBreakdown
import com.cashflow.core.finance.MonthlyTrendPoint
import com.cashflow.core.model.Account
import com.cashflow.core.model.Budget
import com.cashflow.core.model.FinancialGoal
import com.cashflow.core.model.FinancialObligation
import com.cashflow.core.model.FinancialObligationStatus
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.TransactionCategory
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.BudgetGoalRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.FinancialObligationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.ui.charts.CategorySpendingDonutChart
import com.cashflow.core.ui.charts.DailySpendingBarChart
import com.cashflow.core.ui.charts.IncomeVsExpenseBarChart
import com.cashflow.core.ui.charts.MonthlySpendingTrendChart
import com.cashflow.core.ui.charts.SavingsTrendChart
import com.cashflow.core.ui.charts.SubscriptionBreakdownChart
import com.cashflow.core.ui.charts.formatShortMonthLabel
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.CashFlowHorizontalFilterRow
import com.cashflow.core.ui.components.CashFlowSegmentedControl
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.insightsSkeleton
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

private val MONTH_YEAR_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

enum class InsightsFocusSection(val label: String) {
    ALL("All"),
    SPENDING("Spending"),
    TRENDS("Trends"),
    ACCOUNTS_BUDGETS("Accounts & Budgets"),
}

data class InsightsUiState(
    val isLoading: Boolean = true,
    val periodPreferences: FinancialPeriodPreferences = FinancialPeriodPreferences(),
    val resolvedPeriod: ResolvedFinancialPeriod = FinancialPeriodResolver.resolve(FinancialPeriodPreferences()),
    val periodOffset: Int = 0,
    val periodLabel: String = "",
    val canStepForward: Boolean = false,
    val snapshot: FinancialInsightsSnapshot = FinancialInsightsEngine.compute(emptyList()),
    val budgetsAndGoals: BudgetsAndGoalsSummary = BudgetAndGoalCalculator.evaluate(emptyList(), emptyList(), emptyList()),
    val upcomingObligationsCount: Int = 0,
    val upcomingObligationsTotal: Money = Money.zero(CurrencyCode.INR),
)

private enum class InsightsChartSelection {
    INCOME_VS_EXPENSE,
    CATEGORY,
    DAILY,
    MONTHLY_TREND,
    SAVINGS,
    SUBSCRIPTION,
    MERCHANT,
    ACCOUNT,
}

private data class InsightsDrillDown(
    val chart: InsightsChartSelection,
    val index: Int,
    val title: String,
    val primaryAmount: String,
    val subtitle: String,
    val details: List<Pair<String, String>> = emptyList(),
    val primaryActionLabel: String? = null,
    val primaryRoute: CashFlowRoute? = null,
    val secondaryActionLabel: String? = null,
    val secondaryRoute: CashFlowRoute? = null,
    val jumpToMonth: YearMonth? = null,
)

@HiltViewModel
class InsightsViewModel @Inject constructor(
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    subscriptionRepository: SubscriptionRepository,
    clarificationRepository: ClarificationRepository,
    budgetGoalRepository: BudgetGoalRepository,
    financialObligationRepository: FinancialObligationRepository,
    private val appPreferencesStore: AppPreferencesStore,
) : ViewModel() {

    private val periodOffsetFlow = MutableStateFlow(0)

    private val coreInputsFlow = combine(
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        subscriptionRepository.observeSubscriptions(),
        clarificationRepository.observeOpenCount(),
    ) { txns, accounts, categories, subs, pendingCount ->
        CoreInsightsInputs(txns, accounts, categories, subs, pendingCount)
    }

    private val planningInputsFlow = combine(
        budgetGoalRepository.observeActiveBudgets(),
        budgetGoalRepository.observeGoals(),
        financialObligationRepository.observeAll(),
    ) { budgets, goals, obligations ->
        PlanningInsightsInputs(budgets, goals, obligations)
    }

    val uiState: StateFlow<InsightsUiState> = combine(
        appPreferencesStore.financialPeriod,
        periodOffsetFlow,
        coreInputsFlow,
        planningInputsFlow,
    ) { periodPrefs, offset, core, planning ->
        val today = LocalDate.now()
        val resolved = FinancialPeriodResolver.resolve(
            preferences = periodPrefs,
            anchorDate = today,
            offset = offset,
        )
        val snapshot = FinancialInsightsEngine.compute(
            transactions = core.transactions,
            accounts = core.accounts,
            categories = core.categories,
            subscriptions = core.subscriptions,
            pendingClarificationsCount = core.pendingClarificationsCount,
            period = InsightsPeriod.MONTHLY,
            anchorDate = today,
            resolvedPeriod = resolved,
        )
        val budgetsAndGoals = BudgetAndGoalCalculator.evaluate(
            budgets = planning.budgets,
            goals = planning.goals,
            transactions = core.transactions,
            accounts = core.accounts,
            categories = core.categories,
            anchorDate = today,
        )
        val openObligations = planning.obligations.filter {
            it.status == FinancialObligationStatus.UPCOMING || it.status == FinancialObligationStatus.OVERDUE
        }
        val obligationsTotalMinor = openObligations.fold(0L) { acc, item ->
            Math.addExact(acc, item.amountMinor)
        }

        InsightsUiState(
            isLoading = false,
            periodPreferences = periodPrefs,
            resolvedPeriod = resolved,
            periodOffset = offset,
            periodLabel = resolved.compactRangeLabel,
            canStepForward = offset < 0,
            snapshot = snapshot,
            budgetsAndGoals = budgetsAndGoals,
            upcomingObligationsCount = openObligations.size,
            upcomingObligationsTotal = Money(obligationsTotalMinor, CurrencyCode.INR),
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = InsightsUiState(
            periodLabel = FinancialPeriodResolver.resolve(FinancialPeriodPreferences()).compactRangeLabel,
        ),
    )

    fun stepPeriod(delta: Int) {
        periodOffsetFlow.value = (periodOffsetFlow.value + delta).coerceAtMost(0)
    }

    fun setPeriodKind(kind: FinancialPeriodKind) {
        appPreferencesStore.updateFinancialPeriod { it.copy(kind = kind) }
        periodOffsetFlow.value = 0
    }

    fun jumpToMonth(targetMonth: YearMonth) {
        val currentMonth = YearMonth.now()
        val monthDiff = ((targetMonth.year - currentMonth.year) * 12) +
            (targetMonth.monthValue - currentMonth.monthValue)
        periodOffsetFlow.value = monthDiff.coerceAtMost(0)
    }

    fun resetToCurrentPeriod() {
        periodOffsetFlow.value = 0
    }

    private data class CoreInsightsInputs(
        val transactions: List<FinancialTransaction>,
        val accounts: List<Account>,
        val categories: List<TransactionCategory>,
        val subscriptions: List<Subscription>,
        val pendingClarificationsCount: Int,
    )

    private data class PlanningInsightsInputs(
        val budgets: List<Budget>,
        val goals: List<FinancialGoal>,
        val obligations: List<FinancialObligation>,
    )
}

fun NavGraphBuilder.insightsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.FinancialInsights> {
        FinancialInsightsScreen(
            onNavigate = onNavigate,
            onLockVault = onLockVault,
        )
    }
    composable<CashFlowRoute.BudgetsAndGoals> {
        BudgetsAndGoalsScreen(onBack = onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinancialInsightsScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: InsightsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snap = state.snapshot
    var focusSection by remember { mutableStateOf(InsightsFocusSection.ALL) }
    var activeDrillDown by remember(state.resolvedPeriod, state.periodOffset) {
        mutableStateOf<InsightsDrillDown?>(null)
    }
    var showAllCategories by remember(state.resolvedPeriod, state.periodOffset) {
        mutableStateOf(false)
    }

    val chartMonthLimit = if (state.resolvedPeriod.dayCount >= 300) 12 else 6

    activeDrillDown?.let { selection ->
        InsightsDrillDownSheet(
            selection = selection,
            onDismiss = { activeDrillDown = null },
            onNavigate = { route ->
                activeDrillDown = null
                onNavigate(route)
            },
            onJumpToMonth = { ym ->
                activeDrillDown = null
                viewModel.jumpToMonth(ym)
            },
        )
    }

    FeatureShellScreen(
        title = "Insights",
        isLoading = state.isLoading,
        loadingMessage = "Analyzing your cashflow...",
        loadingContent = { insightsSkeleton() },
        onLockVault = onLockVault,
    ) {
        item(key = "period_selector") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CashFlowPeriodSelector(
                    kind = state.periodPreferences.kind,
                    rangeLabel = state.periodLabel,
                    canGoForward = state.canStepForward,
                    onPrevious = {
                        activeDrillDown = null
                        viewModel.stepPeriod(-1)
                    },
                    onNext = {
                        activeDrillDown = null
                        viewModel.stepPeriod(1)
                    },
                    onKindSelected = { kind ->
                        activeDrillDown = null
                        if (kind == FinancialPeriodKind.CUSTOM_RANGE &&
                            (state.periodPreferences.customStartIso.isNullOrBlank() ||
                                state.periodPreferences.customEndIso.isNullOrBlank())
                        ) {
                            onNavigate(CashFlowRoute.FinancialPeriodSettings)
                        }
                        viewModel.setPeriodKind(kind)
                    },
                    onOpenSettings = { onNavigate(CashFlowRoute.FinancialPeriodSettings) },
                )
                CashFlowHorizontalFilterRow(
                    options = InsightsFocusSection.entries,
                    selectedPredicate = { focusSection == it },
                    onToggle = { focusSection = it },
                    label = { it.label },
                )
            }
        }

        val showOverview = focusSection == InsightsFocusSection.ALL
        val showSpending = focusSection == InsightsFocusSection.ALL || focusSection == InsightsFocusSection.SPENDING
        val showTrends = focusSection == InsightsFocusSection.ALL || focusSection == InsightsFocusSection.TRENDS
        val showAccountsBudgets =
            focusSection == InsightsFocusSection.ALL || focusSection == InsightsFocusSection.ACCOUNTS_BUDGETS

        if (snap.summary.includedTransactionCount == 0 && snap.portfolio.ownedAccountCount == 0) {
            item(key = "insights_empty") {
                CashFlowEmptyView(
                    title = "No activity in ${state.periodLabel}",
                    subtitle = "Add a transaction or step back to an earlier period to inspect spending trends.",
                    actionLabel = "Add transaction",
                    onAction = { onNavigate(CashFlowRoute.AddTransaction()) },
                )
            }
        }

        if (showOverview || showSpending) {
            snap.cashflowPace?.let { pace ->
                item(key = "cashflow_pulse") {
                    CashflowPulseCard(
                        snapshot = snap,
                        pace = pace,
                        periodLabel = state.periodLabel,
                        onOpenPeakDay = { peak ->
                            onNavigate(
                                CashFlowRoute.TransactionList(
                                    fromLocalDate = peak.localDate,
                                    toLocalDate = peak.localDate,
                                ),
                            )
                        },
                        onViewAllPeriodTxns = {
                            onNavigate(
                                CashFlowRoute.TransactionList(
                                    fromLocalDate = snap.startDate,
                                    toLocalDate = snap.endDate,
                                ),
                            )
                        },
                    )
                }
            }
        }

        if (showOverview && snap.insights.isNotEmpty()) {
            item(key = "deterministic_insights_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Smart Takeaways")
            }
            itemsIndexed(
                items = snap.insights,
                key = { idx, insight -> "insight_${idx}_${insight.kind}_${insight.title}" },
                contentType = { _, _ -> "insight_card" },
            ) { _, insight ->
                InsightCalloutCard(
                    title = insight.title,
                    detail = insight.detail,
                    severity = insight.severity,
                    onClick = {
                        when (insight.kind) {
                            com.cashflow.core.finance.InsightKind.PENDING_CLARIFICATIONS ->
                                onNavigate(CashFlowRoute.PendingClarifications)
                            com.cashflow.core.finance.InsightKind.SUBSCRIPTION_SUMMARY,
                            com.cashflow.core.finance.InsightKind.UPCOMING_RECURRING ->
                                onNavigate(CashFlowRoute.SubscriptionDashboard)
                            com.cashflow.core.finance.InsightKind.TOP_CATEGORY,
                            com.cashflow.core.finance.InsightKind.SAVINGS_OPPORTUNITY,
                            com.cashflow.core.finance.InsightKind.CATEGORY_CHANGE ->
                                focusSection = InsightsFocusSection.SPENDING
                            else -> Unit
                        }
                    },
                )
            }
        }

        if (showAccountsBudgets) {
            if (snap.portfolio.ownedAccountCount > 0) {
                item(key = "portfolio_summary") {
                    val portfolio = snap.portfolio
                    CashFlowCard(onClick = { onNavigate(CashFlowRoute.AccountManagement) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Net worth & balances", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Accounts →", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        KpiRow("Net worth", portfolio.netWorth.formatDisplay())
                        KpiRow("Total assets", portfolio.totalAssets.formatDisplay())
                        if (portfolio.totalLiabilities.amountMinor > 0L) {
                            KpiRow("Total liabilities (cards & loans)", portfolio.totalLiabilities.formatDisplay())
                        }
                        if (portfolio.totalAvailableCreditLimit.amountMinor > 0L) {
                            KpiRow("Available credit limit", portfolio.totalAvailableCreditLimit.formatDisplay())
                        }
                    }
                }
            }

            item(key = "budget_pace_section") {
                BudgetPaceCard(
                    summary = state.budgetsAndGoals,
                    obligationsCount = state.upcomingObligationsCount,
                    obligationsTotal = state.upcomingObligationsTotal,
                    onOpenBudgets = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                    onOpenObligations = { onNavigate(CashFlowRoute.SubscriptionDashboard) },
                )
            }

            if (snap.accountSpending.isNotEmpty()) {
                item(key = "account_spend_breakdown") {
                    AccountSpendCard(
                        accounts = snap.accountSpending,
                        selectedIndex = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.ACCOUNT }?.index,
                        onSelectAccount = { idx, acc ->
                            activeDrillDown = InsightsDrillDown(
                                chart = InsightsChartSelection.ACCOUNT,
                                index = idx,
                                title = acc.accountName,
                                primaryAmount = acc.spent.formatDisplay(),
                                subtitle = "${acc.sharePercent.toPlainString()}% of account spend • ${state.periodLabel}",
                                details = buildList {
                                    add("Account type" to acc.accountType.name.replace('_', ' '))
                                    add("Transactions" to acc.transactionCount.toString())
                                    acc.creditUtilizationPercent?.let { util ->
                                        add("Credit utilization" to "${util.toPlainString()}%")
                                    }
                                },
                                primaryActionLabel = "View transactions",
                                primaryRoute = CashFlowRoute.TransactionList(
                                    accountId = acc.accountId,
                                    fromLocalDate = snap.startDate,
                                    toLocalDate = snap.endDate,
                                ),
                                secondaryActionLabel = "Open account",
                                secondaryRoute = CashFlowRoute.AccountDetail(acc.accountId),
                            )
                        },
                    )
                }
            }
        }

        if (showSpending) {
            snap.fixedVsDiscretionary?.let { split ->
                if (split.essentialsAndFixed.amountMinor > 0L || split.discretionary.amountMinor > 0L) {
                    item(key = "fixed_vs_discretionary_card") {
                        FixedVsDiscretionaryCard(split = split)
                    }
                }
            }

            item(key = "chart_category_donut") {
                val categories = snap.categorySpending
                val visibleCategories = if (showAllCategories) categories else categories.take(6)
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.CATEGORY }?.index
                CashFlowCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("By category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (categories.size > 6) {
                            TextButton(onClick = { showAllCategories = !showAllCategories }) {
                                Text(if (showAllCategories) "Show top 6" else "All (${categories.size})")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    CategorySpendingDonutChart(
                        categories = categories,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            if (idx == null) {
                                activeDrillDown = null
                            } else {
                                val top = categories.filter { it.spent.amountMinor > 0L }.take(6)
                                val cat = top.getOrNull(idx) ?: return@CategorySpendingDonutChart
                                activeDrillDown = buildCategoryDrillDown(
                                    index = idx,
                                    category = cat,
                                    periodLabel = state.periodLabel,
                                    startDate = snap.startDate,
                                    endDate = snap.endDate,
                                    budgets = state.budgetsAndGoals.categoryBudgets,
                                )
                            }
                        },
                    )
                    if (visibleCategories.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(6.dp))
                        visibleCategories.forEachIndexed { idx, cat ->
                            CategoryMoverRow(
                                category = cat,
                                selected = selectedIdx == idx,
                                onClick = {
                                    activeDrillDown = buildCategoryDrillDown(
                                        index = idx,
                                        category = cat,
                                        periodLabel = state.periodLabel,
                                        startDate = snap.startDate,
                                        endDate = snap.endDate,
                                        budgets = state.budgetsAndGoals.categoryBudgets,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (snap.merchantSpending.isNotEmpty()) {
                item(key = "merchant_spend") {
                    val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.MERCHANT }?.index
                    MerchantSpendCard(
                        merchants = snap.merchantSpending.take(8),
                        selectedIndex = selectedIdx,
                        onSelectMerchant = { idx, merchant ->
                            activeDrillDown = InsightsDrillDown(
                                chart = InsightsChartSelection.MERCHANT,
                                index = idx,
                                title = merchant.displayName,
                                primaryAmount = merchant.spent.formatDisplay(),
                                subtitle = "${merchant.sharePercent.toPlainString()}% of payee spend • ${state.periodLabel}",
                                details = listOf(
                                    "Transactions" to merchant.transactionCount.toString(),
                                    "Period" to "${CashFlowDateFormatter.formatDisplay(snap.startDate)} – ${CashFlowDateFormatter.formatDisplay(snap.endDate)}",
                                ),
                                primaryActionLabel = "View ${merchant.transactionCount} transaction(s)",
                                primaryRoute = CashFlowRoute.TransactionList(
                                    filterQuery = merchant.displayName,
                                    fromLocalDate = snap.startDate,
                                    toLocalDate = snap.endDate,
                                ),
                            )
                        },
                    )
                }
            }

            if (snap.largestExpenses.isNotEmpty()) {
                item(key = "largest_expenses") {
                    LargestExpensesCard(
                        expenses = snap.largestExpenses,
                        onOpenTransaction = { txnId ->
                            onNavigate(CashFlowRoute.TransactionDetail(txnId))
                        },
                    )
                }
            }
        }

        if (showTrends) {
            item(key = "chart_daily_spend") {
                val visibleDays = snap.dailySpendingTrend.takeLast(31)
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.DAILY }?.index
                CashFlowCard {
                    Text("Daily spending rhythm", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    DailySpendingBarChart(
                        days = visibleDays,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            if (idx == null) {
                                activeDrillDown = null
                            } else {
                                val pt = visibleDays.getOrNull(idx) ?: return@DailySpendingBarChart
                                activeDrillDown = InsightsDrillDown(
                                    chart = InsightsChartSelection.DAILY,
                                    index = idx,
                                    title = CashFlowDateFormatter.formatDisplay(pt.localDate),
                                    primaryAmount = pt.spent.formatDisplay(),
                                    subtitle = "Net expenses on ${CashFlowDateFormatter.formatDisplay(pt.localDate)}",
                                    primaryActionLabel = "View day's transactions",
                                    primaryRoute = CashFlowRoute.TransactionList(
                                        fromLocalDate = pt.localDate,
                                        toLocalDate = pt.localDate,
                                    ),
                                )
                            }
                        },
                    )
                }
            }

            item(key = "chart_income_vs_expense") {
                val visible = snap.monthlyTrends.takeLast(chartMonthLimit)
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.INCOME_VS_EXPENSE }?.index
                CashFlowCard {
                    Text(
                        text = if (chartMonthLimit == 12) "Income vs expenses (12M)" else "Income vs expenses",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    IncomeVsExpenseBarChart(
                        points = snap.monthlyTrends,
                        maxVisiblePoints = chartMonthLimit,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            activeDrillDown = if (idx == null) {
                                null
                            } else {
                                val pt = visible.getOrNull(idx) ?: return@IncomeVsExpenseBarChart
                                buildMonthTrendDrillDown(InsightsChartSelection.INCOME_VS_EXPENSE, idx, pt)
                            }
                        },
                    )
                }
            }

            item(key = "chart_monthly_trend") {
                val visible = snap.monthlyTrends.takeLast(chartMonthLimit)
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.MONTHLY_TREND }?.index
                CashFlowCard {
                    Text(
                        text = if (chartMonthLimit == 12) "Monthly spending (12M)" else "Monthly spending",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    MonthlySpendingTrendChart(
                        points = snap.monthlyTrends,
                        maxVisiblePoints = chartMonthLimit,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            activeDrillDown = if (idx == null) {
                                null
                            } else {
                                val pt = visible.getOrNull(idx) ?: return@MonthlySpendingTrendChart
                                buildMonthTrendDrillDown(InsightsChartSelection.MONTHLY_TREND, idx, pt)
                            }
                        },
                    )
                }
            }

            item(key = "chart_savings_trend") {
                val visible = snap.monthlyTrends.takeLast(chartMonthLimit)
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.SAVINGS }?.index
                CashFlowCard {
                    Text("Net savings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    SavingsTrendChart(
                        points = snap.monthlyTrends,
                        maxVisiblePoints = chartMonthLimit,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            activeDrillDown = if (idx == null) {
                                null
                            } else {
                                val pt = visible.getOrNull(idx) ?: return@SavingsTrendChart
                                buildMonthTrendDrillDown(InsightsChartSelection.SAVINGS, idx, pt)
                            }
                        },
                    )
                }
            }
        }

        if ((showOverview || showAccountsBudgets) && snap.subscriptionBreakdown.isNotEmpty()) {
            item(key = "chart_subscriptions") {
                val selectedIdx = activeDrillDown?.takeIf { it.chart == InsightsChartSelection.SUBSCRIPTION }?.index
                CashFlowCard {
                    Text(
                        text = "Subscriptions (${snap.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay()}/mo)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SubscriptionBreakdownChart(
                        items = snap.subscriptionBreakdown,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            if (idx == null) {
                                activeDrillDown = null
                            } else {
                                val top = snap.subscriptionBreakdown.filter { it.monthlyNormalized.amountMinor > 0L }.take(5)
                                val item = top.getOrNull(idx) ?: return@SubscriptionBreakdownChart
                                activeDrillDown = InsightsDrillDown(
                                    chart = InsightsChartSelection.SUBSCRIPTION,
                                    index = idx,
                                    title = item.name,
                                    primaryAmount = "${item.monthlyNormalized.formatDisplay()}/mo",
                                    subtitle = "${item.sharePercent.toPlainString()}% of recurring total",
                                    primaryActionLabel = "Open subscription",
                                    primaryRoute = CashFlowRoute.SubscriptionDetail(item.subscriptionId),
                                    secondaryActionLabel = "View matching transactions",
                                    secondaryRoute = CashFlowRoute.TransactionList(filterQuery = item.name),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodStepperBar(
    periodLabel: String,
    canStepForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onResetCurrent: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPrevious) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Previous period",
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = canStepForward, onClick = onResetCurrent),
            ) {
                Text(
                    text = periodLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (canStepForward) {
                    Text(
                        text = "Tap to return to current",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onNext, enabled = canStepForward) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Next period",
                )
            }
        }
    }
}

@Composable
private fun CashflowPulseCard(
    snapshot: FinancialInsightsSnapshot,
    pace: com.cashflow.core.finance.CashflowPaceSummary,
    periodLabel: String,
    onOpenPeakDay: (com.cashflow.core.finance.DailySpendPoint) -> Unit,
    onViewAllPeriodTxns: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    val savingsPct = snapshot.summary.savingsRatePercent.stripTrailingZeros().toPlainString()
    CashFlowCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Summary • $periodLabel",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            CashFlowStatusBadge(
                label = "$savingsPct% saved",
                containerColor = if (snapshot.summary.netCashFlow.amountMinor >= 0L) {
                    semantics.incomeContainer
                } else {
                    semantics.expenseContainer
                },
                contentColor = if (snapshot.summary.netCashFlow.amountMinor >= 0L) {
                    semantics.income
                } else {
                    semantics.expense
                },
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        KpiRow("Income", snapshot.summary.grossIncome.formatDisplay(), valueColor = semantics.income)
        KpiRow("Spent (net)", snapshot.summary.netExpenses.formatDisplay(), valueColor = semantics.expense)
        KpiRow(
            "Net saved",
            snapshot.summary.netCashFlow.formatDisplay(showPositiveSign = true),
        )
        KpiRow("Avg daily spend", "${pace.averageDailySpend.formatDisplay()}/day (${pace.elapsedDays}/${pace.totalDays}d)")
        pace.projectedPeriodSpend?.let { projected ->
            KpiRow("Projected period spend", projected.formatDisplay())
        }
        if (pace.weekdaySpend.amountMinor > 0L || pace.weekendSpend.amountMinor > 0L) {
            KpiRow(
                "Weekday / weekend",
                "${pace.weekdaySpend.formatDisplay()} / ${pace.weekendSpend.formatDisplay()}",
            )
        }
        pace.peakSpendDay?.let { peak ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenPeakDay(peak) }
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Peak day (${CashFlowDateFormatter.formatDisplay(peak.localDate)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${peak.spent.formatDisplay()} →",
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (snapshot.summary.totalRefundsAndReversals.amountMinor > 0L) {
            KpiRow("Refunds netted", snapshot.summary.totalRefundsAndReversals.formatDisplay())
        }
        if (snapshot.summary.excludedTransferVolume.amountMinor > 0L ||
            snapshot.summary.excludedCardSettlementVolume.amountMinor > 0L
        ) {
            KpiRow(
                "Transfers / card bills",
                "${snapshot.summary.excludedTransferVolume.formatDisplay()} / ${snapshot.summary.excludedCardSettlementVolume.formatDisplay()}",
            )
        }
        if (snapshot.summary.uncategorizedTransactionCount > 0) {
            KpiRow(
                "Uncategorized spend",
                "${snapshot.summary.uncategorizedExpenseTotal.formatDisplay()} (${snapshot.summary.uncategorizedTransactionCount})",
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        CashFlowTonalButton(
            text = "Browse period transactions",
            onClick = onViewAllPeriodTxns,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun InsightCalloutCard(
    title: String,
    detail: String,
    severity: InsightSeverity,
    onClick: () -> Unit,
) {
    val (containerColor, contentColor) = when (severity) {
        InsightSeverity.WARNING -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        InsightSeverity.POSITIVE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        InsightSeverity.INFO -> MaterialTheme.colorScheme.surfaceContainerLow to MaterialTheme.colorScheme.onSurface
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CashFlowSingleLineText(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                allowEllipsis = true,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BudgetPaceCard(
    summary: BudgetsAndGoalsSummary,
    obligationsCount: Int,
    obligationsTotal: Money,
    onOpenBudgets: () -> Unit,
    onOpenObligations: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    CashFlowCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Budgets & commitments", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onOpenBudgets) {
                Text("Manage")
            }
        }
        if (summary.allBudgets.isEmpty()) {
            Text(
                text = "Set monthly category or overall budgets to track pace directly in Insights.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            CashFlowTonalButton(
                text = "Set up budgets & goals",
                onClick = onOpenBudgets,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                summary.allBudgets.take(4).forEach { b ->
                    val progress = (b.percentUsed.toFloat() / 100f).coerceIn(0f, 1f)
                    val barColor = when (b.status) {
                        BudgetHealthStatus.EXCEEDED -> semantics.expense
                        BudgetHealthStatus.APPROACHING_LIMIT -> semantics.warning
                        BudgetHealthStatus.ON_TRACK -> MaterialTheme.colorScheme.primary
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenBudgets),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = b.categoryName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${b.actualSpent.formatDisplay()} / ${b.plannedLimit.formatDisplay()} (${b.percentUsed.toPlainString()}%)",
                                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                color = barColor,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                        )
                    }
                }
            }
        }
        if (obligationsCount > 0) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenObligations),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Open bills & EMIs ($obligationsCount)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${obligationsTotal.formatDisplay()} →",
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun FixedVsDiscretionaryCard(
    split: com.cashflow.core.finance.FixedVsDiscretionarySplit,
) {
    val totalCategorized = split.essentialsAndFixed.amountMinor + split.discretionary.amountMinor
    val discretionaryFraction = if (totalCategorized > 0L) {
        (split.discretionary.amountMinor.toFloat() / totalCategorized.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    CashFlowCard {
        Text("Essentials vs discretionary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { discretionaryFraction },
            color = CashFlowTheme.semanticColors.warning,
            trackColor = MaterialTheme.colorScheme.primary,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        KpiRow("Essentials & fixed bills", split.essentialsAndFixed.formatDisplay())
        KpiRow(
            "Discretionary (${split.discretionarySharePercent.toPlainString()}%)",
            split.discretionary.formatDisplay(),
        )
        if (split.uncategorized.amountMinor > 0L) {
            KpiRow("Uncategorized", split.uncategorized.formatDisplay())
        }
    }
}

@Composable
private fun CategoryMoverRow(
    category: CategorySpendBreakdown,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.categoryName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${category.transactionCount} txn • ${category.sharePercent.toPlainString()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        category.changePercent?.let { delta ->
            val sign = if (delta > BigDecimal.ZERO) "↑" else if (delta < BigDecimal.ZERO) "↓" else ""
            val badgeColor = when {
                delta > BigDecimal.ZERO -> semantics.expenseContainer to semantics.expense
                delta < BigDecimal.ZERO -> semantics.incomeContainer to semantics.income
                else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
            }
            CashFlowStatusBadge(
                label = "$sign${delta.abs().setScale(0, java.math.RoundingMode.HALF_UP)}%",
                containerColor = badgeColor.first,
                contentColor = badgeColor.second,
            )
        }
        Text(
            text = category.spent.formatDisplay(),
            style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun AccountSpendCard(
    accounts: List<AccountSpendBreakdown>,
    selectedIndex: Int?,
    onSelectAccount: (Int, AccountSpendBreakdown) -> Unit,
) {
    CashFlowCard {
        Text("Spend by account & card", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            accounts.forEachIndexed { idx, acc ->
                val selected = selectedIndex == idx
                val fraction = (acc.sharePercent.toFloat() / 100f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectAccount(idx, acc) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = acc.accountName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append("${acc.transactionCount} txn • ${acc.sharePercent.toPlainString()}%")
                                    acc.creditUtilizationPercent?.let { util ->
                                        append(" • ${util.toPlainString()}% limit used")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = acc.spent.formatDisplay(),
                            style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MerchantSpendCard(
    merchants: List<MerchantSpendBreakdown>,
    selectedIndex: Int?,
    onSelectMerchant: (Int, MerchantSpendBreakdown) -> Unit,
) {
    CashFlowCard {
        Text("Top merchants & contacts", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(4.dp))
        merchants.forEachIndexed { idx, merchant ->
            val selected = selectedIndex == idx
            if (idx > 0) HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectMerchant(idx, merchant) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${idx + 1}. ${merchant.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${merchant.transactionCount} txn • ${merchant.sharePercent.toPlainString()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${merchant.spent.formatDisplay()} ›",
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LargestExpensesCard(
    expenses: List<LargestTransactionHighlight>,
    onOpenTransaction: (String) -> Unit,
) {
    CashFlowCard {
        Text("Largest expenses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(4.dp))
        expenses.forEachIndexed { idx, item ->
            if (idx > 0) HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTransaction(item.transactionId) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${CashFlowDateFormatter.formatDisplay(item.localDate)} • ${item.categoryName} • ${item.accountName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${item.amount.formatDisplay()} ›",
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    color = CashFlowTheme.semanticColors.expense,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InsightsDrillDownSheet(
    selection: InsightsDrillDown,
    onDismiss: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onJumpToMonth: (YearMonth) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = CashFlowTheme.spacing.screenHorizontal, vertical = CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = selection.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = selection.primaryAmount,
                style = MaterialTheme.typography.headlineSmall.withTabularNumerals(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = selection.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (selection.details.isNotEmpty()) {
                HorizontalDivider()
                selection.details.forEach { (k, v) ->
                    KpiRow(label = k, value = v)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            selection.primaryRoute?.let { route ->
                CashFlowPrimaryButton(
                    text = selection.primaryActionLabel ?: "View details",
                    onClick = { onNavigate(route) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            selection.jumpToMonth?.let { ym ->
                CashFlowTonalButton(
                    text = "Inspect ${formatShortMonthLabel(ym.toString())} ${ym.year}",
                    onClick = { onJumpToMonth(ym) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            selection.secondaryRoute?.let { route ->
                CashFlowTonalButton(
                    text = selection.secondaryActionLabel ?: "More",
                    onClick = { onNavigate(route) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun buildCategoryDrillDown(
    index: Int,
    category: CategorySpendBreakdown,
    periodLabel: String,
    startDate: String,
    endDate: String,
    budgets: List<BudgetProgressSnapshot>,
): InsightsDrillDown {
    val matchingBudget = budgets.firstOrNull { it.budget.categoryId == category.categoryId }
    val details = buildList {
        add("Share of spend" to "${category.sharePercent.toPlainString()}%")
        add("Transactions" to category.transactionCount.toString())
        if (category.previousPeriodSpent.amountMinor > 0L) {
            val changeStr = category.changePercent?.let { pct ->
                val sign = if (pct > BigDecimal.ZERO) "+" else ""
                " ($sign${pct.toPlainString()}%)"
            }.orEmpty()
            add("Previous period" to "${category.previousPeriodSpent.formatDisplay()}$changeStr")
        }
        matchingBudget?.let { b ->
            add("Budget pace" to "${b.actualSpent.formatDisplay()} / ${b.plannedLimit.formatDisplay()} (${b.percentUsed.toPlainString()}%)")
        }
    }
    return InsightsDrillDown(
        chart = InsightsChartSelection.CATEGORY,
        index = index,
        title = category.categoryName,
        primaryAmount = category.spent.formatDisplay(),
        subtitle = "Category breakdown • $periodLabel",
        details = details,
        primaryActionLabel = "View ${category.transactionCount} transaction(s)",
        primaryRoute = CashFlowRoute.TransactionList(
            categoryId = category.categoryId,
            fromLocalDate = startDate,
            toLocalDate = endDate,
        ),
        secondaryActionLabel = if (matchingBudget != null) "Manage budgets" else null,
        secondaryRoute = if (matchingBudget != null) CashFlowRoute.BudgetsAndGoals else null,
    )
}

private fun buildMonthTrendDrillDown(
    chart: InsightsChartSelection,
    index: Int,
    point: MonthlyTrendPoint,
): InsightsDrillDown {
    val ym = runCatching { YearMonth.parse(point.yearMonth) }.getOrNull()
    val startIso = ym?.atDay(1)?.toString()
    val endIso = ym?.atEndOfMonth()?.toString()
    val primaryAmount = when (chart) {
        InsightsChartSelection.INCOME_VS_EXPENSE ->
            "In ${point.income.formatDisplay()} · Out ${point.expenses.formatDisplay()}"
        InsightsChartSelection.SAVINGS ->
            point.savings.formatDisplay(showPositiveSign = true)
        else -> point.expenses.formatDisplay()
    }
    return InsightsDrillDown(
        chart = chart,
        index = index,
        title = ym?.format(MONTH_YEAR_FMT) ?: formatShortMonthLabel(point.yearMonth),
        primaryAmount = primaryAmount,
        subtitle = "Monthly ledger breakdown",
        details = listOf(
            "Income" to point.income.formatDisplay(),
            "Expenses" to point.expenses.formatDisplay(),
            "Net savings" to point.savings.formatDisplay(showPositiveSign = true),
        ),
        primaryActionLabel = "View month transactions",
        primaryRoute = CashFlowRoute.TransactionList(
            fromLocalDate = startIso,
            toLocalDate = endIso,
        ),
        jumpToMonth = ym,
    )
}

@Composable
private fun KpiRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
        )
    }
}
