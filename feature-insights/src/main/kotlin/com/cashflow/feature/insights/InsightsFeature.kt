package com.cashflow.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.cashflow.core.designsystem.components.CashFlowPrimaryButton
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
import com.cashflow.core.ui.charts.formatShortMonthLabel
import com.cashflow.core.ui.components.CashFlowSegmentedControl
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

private enum class InsightsChartSelection {
    INCOME_VS_EXPENSE,
    CATEGORY,
    MONTHLY_TREND,
    SAVINGS,
    SUBSCRIPTION,
    MERCHANT,
}

private data class ChartDetailSelection(
    val chart: InsightsChartSelection,
    val index: Int,
    val title: String,
    val amountLabel: String,
    val periodOrCategory: String,
    val transactionCount: Int?,
    val filterQuery: String?,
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

@Composable
fun FinancialInsightsScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: InsightsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snap = state.snapshot
    var chartDetail by remember(state.selectedPeriod, snap.startDate, snap.endDate) {
        mutableStateOf<ChartDetailSelection?>(null)
    }

    fun selectChart(detail: ChartDetailSelection?) {
        chartDetail = detail
    }

    FeatureShellScreen(
        title = "Insights",
        onLockVault = onLockVault,
    ) {
        item(key = "period_selector") {
            CashFlowSegmentedControl(
                options = InsightsPeriod.entries,
                selected = state.selectedPeriod,
                onSelected = {
                    chartDetail = null
                    viewModel.selectPeriod(it)
                },
                label = { period ->
                    period.name.lowercase().replaceFirstChar { it.uppercaseChar() }
                },
            )
        }

        if (snap.portfolio.ownedAccountCount > 0) {
            item(key = "portfolio_summary") {
                val portfolio = snap.portfolio
                CashFlowCard(onClick = { onNavigate(CashFlowRoute.AccountManagement) }) {
                    Text("Net worth & balances", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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

        item(key = "kpi_summary") {
            CashFlowCard {
                Text("Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                KpiRow("Income", snap.summary.grossIncome.formatDisplay())
                KpiRow("Spent", snap.summary.netExpenses.formatDisplay())
                KpiRow("Saved", "${snap.summary.netCashFlow.formatDisplay()} (${snap.summary.savingsRatePercent.stripTrailingZeros().toPlainString()}%)")
                KpiRow("Money in / out", "${snap.totalCredits.formatDisplay()} / ${snap.totalDebits.formatDisplay()}")
                KpiRow(
                    "vs last month",
                    snap.monthOverMonth.expenseDelta.formatDisplay(showPositiveSign = true) +
                        (snap.monthOverMonth.expenseChangePercent?.let { " (${it.stripTrailingZeros().toPlainString()}%)" } ?: ""),
                )
                if (snap.summary.totalRefundsAndReversals.amountMinor > 0L) {
                    KpiRow("Refunds netted", snap.summary.totalRefundsAndReversals.formatDisplay())
                }
                if (snap.summary.loanPrincipalRepaymentOutflow.amountMinor > 0L) {
                    KpiRow("Loan principal repaid", snap.summary.loanPrincipalRepaymentOutflow.formatDisplay())
                }
                if (snap.summary.investmentOutflow.amountMinor > 0L || snap.summary.investmentInflow.amountMinor > 0L) {
                    KpiRow(
                        "Investments (in / out)",
                        "${snap.summary.investmentOutflow.formatDisplay()} / ${snap.summary.investmentInflow.formatDisplay()}",
                    )
                }
                KpiRow(
                    "Transfers / card bills",
                    "${snap.summary.excludedTransferVolume.formatDisplay()} / ${snap.summary.excludedCardSettlementVolume.formatDisplay()}",
                )
                if (snap.summary.uncategorizedTransactionCount > 0) {
                    KpiRow(
                        "Uncategorized spend",
                        "${snap.summary.uncategorizedExpenseTotal.formatDisplay()} (${snap.summary.uncategorizedTransactionCount})",
                    )
                }
            }
        }

        item(key = "budgets_cta") {
            CashFlowTonalButton(
                text = "Budgets & Goals",
                onClick = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (snap.insights.isNotEmpty()) {
            item(key = "deterministic_insights_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Highlights")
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

        chartDetail?.let { detail ->
            item(key = "chart_detail_card") {
                CashFlowCard {
                    Text("Selection detail", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    KpiRow("Label", detail.title)
                    KpiRow("Amount", detail.amountLabel)
                    KpiRow("Period / category", detail.periodOrCategory)
                    detail.transactionCount?.let { count ->
                        KpiRow("Transactions", count.toString())
                    }
                    if (!detail.filterQuery.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        CashFlowPrimaryButton(
                            text = "View in Transactions",
                            onClick = {
                                onNavigate(CashFlowRoute.TransactionList(filterQuery = detail.filterQuery))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        item(key = "chart_income_vs_expense") {
            CashFlowCard {
                Text("Income vs expenses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                val selectedIdx = chartDetail?.takeIf { it.chart == InsightsChartSelection.INCOME_VS_EXPENSE }?.index
                IncomeVsExpenseBarChart(
                    points = snap.monthlyTrends,
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        if (idx == null) {
                            selectChart(null)
                        } else {
                            val visible = snap.monthlyTrends.takeLast(6)
                            val pt = visible.getOrNull(idx) ?: return@IncomeVsExpenseBarChart
                            selectChart(
                                ChartDetailSelection(
                                    chart = InsightsChartSelection.INCOME_VS_EXPENSE,
                                    index = idx,
                                    title = formatShortMonthLabel(pt.yearMonth),
                                    amountLabel = "In ${pt.income.formatDisplay()} · Out ${pt.expenses.formatDisplay()}",
                                    periodOrCategory = pt.yearMonth,
                                    transactionCount = null,
                                    filterQuery = null,
                                ),
                            )
                        }
                    },
                )
            }
        }

        item(key = "chart_category_donut") {
            CashFlowCard {
                Text("By category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                val selectedIdx = chartDetail?.takeIf { it.chart == InsightsChartSelection.CATEGORY }?.index
                CategorySpendingDonutChart(
                    categories = snap.categorySpending,
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        if (idx == null) {
                            selectChart(null)
                        } else {
                            val top = snap.categorySpending.filter { it.spent.amountMinor > 0L }.take(6)
                            val cat = top.getOrNull(idx) ?: return@CategorySpendingDonutChart
                            selectChart(
                                ChartDetailSelection(
                                    chart = InsightsChartSelection.CATEGORY,
                                    index = idx,
                                    title = cat.categoryName,
                                    amountLabel = cat.spent.formatDisplay(),
                                    periodOrCategory = "${snap.startDate} → ${snap.endDate}",
                                    transactionCount = cat.transactionCount,
                                    filterQuery = cat.categoryName,
                                ),
                            )
                        }
                    },
                )
            }
        }

        if (snap.merchantSpending.isNotEmpty()) {
            item(key = "merchant_spend") {
                CashFlowCard {
                    Text("Top merchants / contacts", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    snap.merchantSpending.take(5).forEachIndexed { idx, merchant ->
                        val selected = chartDetail?.chart == InsightsChartSelection.MERCHANT && chartDetail?.index == idx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = merchant.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${merchant.spent.formatDisplay()} (${merchant.transactionCount})",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        CashFlowTonalButton(
                            text = if (selected) "Selected · open detail" else "Select",
                            onClick = {
                                selectChart(
                                    ChartDetailSelection(
                                        chart = InsightsChartSelection.MERCHANT,
                                        index = idx,
                                        title = merchant.displayName,
                                        amountLabel = merchant.spent.formatDisplay(),
                                        periodOrCategory = "${snap.startDate} → ${snap.endDate}",
                                        transactionCount = merchant.transactionCount,
                                        filterQuery = merchant.displayName,
                                    ),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        item(key = "chart_monthly_trend") {
            CashFlowCard {
                Text("Monthly spending", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                val selectedIdx = chartDetail?.takeIf { it.chart == InsightsChartSelection.MONTHLY_TREND }?.index
                MonthlySpendingTrendChart(
                    points = snap.monthlyTrends,
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        if (idx == null) {
                            selectChart(null)
                        } else {
                            val visible = snap.monthlyTrends.takeLast(6)
                            val pt = visible.getOrNull(idx) ?: return@MonthlySpendingTrendChart
                            selectChart(
                                ChartDetailSelection(
                                    chart = InsightsChartSelection.MONTHLY_TREND,
                                    index = idx,
                                    title = formatShortMonthLabel(pt.yearMonth),
                                    amountLabel = pt.expenses.formatDisplay(),
                                    periodOrCategory = pt.yearMonth,
                                    transactionCount = null,
                                    filterQuery = null,
                                ),
                            )
                        }
                    },
                )
            }
        }

        item(key = "chart_savings_trend") {
            CashFlowCard {
                Text("Net savings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                val selectedIdx = chartDetail?.takeIf { it.chart == InsightsChartSelection.SAVINGS }?.index
                SavingsTrendChart(
                    points = snap.monthlyTrends,
                    selectedIndex = selectedIdx,
                    onSelect = { idx ->
                        if (idx == null) {
                            selectChart(null)
                        } else {
                            val visible = snap.monthlyTrends.takeLast(6)
                            val pt = visible.getOrNull(idx) ?: return@SavingsTrendChart
                            selectChart(
                                ChartDetailSelection(
                                    chart = InsightsChartSelection.SAVINGS,
                                    index = idx,
                                    title = formatShortMonthLabel(pt.yearMonth),
                                    amountLabel = pt.savings.formatDisplay(showPositiveSign = true),
                                    periodOrCategory = pt.yearMonth,
                                    transactionCount = null,
                                    filterQuery = null,
                                ),
                            )
                        }
                    },
                )
            }
        }

        if (snap.subscriptionBreakdown.isNotEmpty()) {
            item(key = "chart_subscriptions") {
                CashFlowCard {
                    Text(
                        text = "Subscriptions (${snap.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay()}/mo)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val selectedIdx = chartDetail?.takeIf { it.chart == InsightsChartSelection.SUBSCRIPTION }?.index
                    SubscriptionBreakdownChart(
                        items = snap.subscriptionBreakdown,
                        selectedIndex = selectedIdx,
                        onSelect = { idx ->
                            if (idx == null) {
                                selectChart(null)
                            } else {
                                val top = snap.subscriptionBreakdown.filter { it.monthlyNormalized.amountMinor > 0L }.take(5)
                                val item = top.getOrNull(idx) ?: return@SubscriptionBreakdownChart
                                selectChart(
                                    ChartDetailSelection(
                                        chart = InsightsChartSelection.SUBSCRIPTION,
                                        index = idx,
                                        title = item.name,
                                        amountLabel = "${item.monthlyNormalized.formatDisplay()}/mo",
                                        periodOrCategory = "Active subscription",
                                        transactionCount = null,
                                        filterQuery = item.name,
                                    ),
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
