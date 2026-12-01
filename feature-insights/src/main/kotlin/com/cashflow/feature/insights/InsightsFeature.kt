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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.FinancialInsightsSnapshot
import com.cashflow.core.finance.InsightSeverity
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.ui.charts.CategorySpendingDonutChart
import com.cashflow.core.ui.charts.IncomeVsExpenseBarChart
import com.cashflow.core.ui.charts.MonthlySpendingTrendChart
import com.cashflow.core.ui.charts.SavingsTrendChart
import com.cashflow.core.ui.charts.SubscriptionBreakdownChart
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class InsightsUiState(
    val selectedPeriod: InsightsPeriod = InsightsPeriod.MONTHLY,
    val snapshot: FinancialInsightsSnapshot = FinancialInsightsEngine.compute(emptyList()),
)

@HiltViewModel
class InsightsViewModel @Inject constructor(
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    subscriptionRepository: SubscriptionRepository,
    clarificationRepository: ClarificationRepository,
) : ViewModel() {

    private val periodFlow = MutableStateFlow(InsightsPeriod.MONTHLY)

    val uiState: StateFlow<InsightsUiState> = combine(
        periodFlow,
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        subscriptionRepository.observeSubscriptions(),
        clarificationRepository.observeOpenCount(),
    ) { values ->
        val period = values[0] as InsightsPeriod
        @Suppress("UNCHECKED_CAST")
        val txns = values[1] as List<com.cashflow.core.model.FinancialTransaction>
        @Suppress("UNCHECKED_CAST")
        val accounts = values[2] as List<com.cashflow.core.model.Account>
        @Suppress("UNCHECKED_CAST")
        val categories = values[3] as List<com.cashflow.core.model.TransactionCategory>
        @Suppress("UNCHECKED_CAST")
        val subs = values[4] as List<com.cashflow.core.model.Subscription>
        val pendingCount = values[5] as Int

        InsightsUiState(
            selectedPeriod = period,
            snapshot = FinancialInsightsEngine.compute(
                transactions = txns,
                accounts = accounts,
                categories = categories,
                subscriptions = subs,
                pendingClarificationsCount = pendingCount,
                period = period,
                anchorDate = LocalDate.now(),
            ),
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = InsightsUiState(),
    )

    fun selectPeriod(period: InsightsPeriod) {
        periodFlow.value = period
    }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinancialInsightsScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: InsightsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snap = state.snapshot

    FeatureShellScreen(
        title = "Financial Insights",
        subtitle = "Deterministic local analytics derived purely from stored ledger records.",
        badgeLabel = "${snap.startDate} -> ${snap.endDate}",
        onLockVault = onLockVault,
    ) {
        item(key = "period_selector") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InsightsPeriod.entries.forEach { period ->
                    FilterChip(
                        selected = state.selectedPeriod == period,
                        onClick = { viewModel.selectPeriod(period) },
                        label = { Text(period.name.lowercase().replaceFirstChar { it.uppercaseChar() }) },
                    )
                }
            }
        }

        item(key = "kpi_summary") {
            CashFlowCard {
                Text("Period Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                KpiRow("Total Income", snap.summary.grossIncome.formatDisplay())
                KpiRow("Net Expenses", snap.summary.netExpenses.formatDisplay())
                KpiRow("Net Savings", "${snap.summary.netCashFlow.formatDisplay()} (${snap.summary.savingsRatePercent.toPlainString()}%)")
                KpiRow("Total Credits / Debits", "${snap.totalCredits.formatDisplay()} / ${snap.totalDebits.formatDisplay()}")
                KpiRow(
                    "Month-over-Month Expense Delta",
                    snap.monthOverMonth.expenseDelta.formatDisplay() +
                        (snap.monthOverMonth.expenseChangePercent?.let { " (${it.toPlainString()}%)" } ?: ""),
                )
                KpiRow(
                    "Excluded Transfers / CC Settlements",
                    "${snap.summary.excludedTransferVolume.formatDisplay()} / ${snap.summary.excludedCardSettlementVolume.formatDisplay()}",
                )
            }
        }

        item(key = "budgets_cta") {
            CashFlowTonalButton(
                text = "Open Budgets & Financial Goals",
                onClick = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (snap.insights.isNotEmpty()) {
            item(key = "deterministic_insights_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Deterministic Insights")
            }
            itemsIndexed(
                items = snap.insights,
                key = { idx, insight -> "insight_${idx}_${insight.kind}_${insight.title}" },
                contentType = { _, _ -> "insight_card" },
            ) { _, insight ->
                val (containerColor, contentColor) = when (insight.severity) {
                    InsightSeverity.WARNING -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    InsightSeverity.POSITIVE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    InsightSeverity.INFO -> MaterialTheme.colorScheme.surfaceContainerLow to MaterialTheme.colorScheme.onSurface
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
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
                        Text(
                            text = insight.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor,
                        )
                        Text(
                            text = insight.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor,
                        )
                    }
                }
            }
        }

        item(key = "chart_income_vs_expense") {
            CashFlowCard {
                Text("Income vs Expense", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                IncomeVsExpenseBarChart(points = snap.monthlyTrends)
            }
        }

        item(key = "chart_category_donut") {
            CashFlowCard {
                Text("Category-Wise Spending", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                CategorySpendingDonutChart(categories = snap.categorySpending)
            }
        }

        item(key = "chart_monthly_trend") {
            CashFlowCard {
                Text("Monthly Spending Trend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                MonthlySpendingTrendChart(points = snap.monthlyTrends)
            }
        }

        item(key = "chart_savings_trend") {
            CashFlowCard {
                Text("Net Savings Trend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                SavingsTrendChart(points = snap.monthlyTrends)
            }
        }

        if (snap.subscriptionBreakdown.isNotEmpty()) {
            item(key = "chart_subscriptions") {
                CashFlowCard {
                    Text(
                        text = "Subscription Breakdown (${snap.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay()}/mo)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SubscriptionBreakdownChart(items = snap.subscriptionBreakdown)
                }
            }
        }
    }
}

@Composable
private fun KpiRow(label: String, value: String) {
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
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
