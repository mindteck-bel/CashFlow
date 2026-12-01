package com.cashflow.feature.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.FinancialInsightsSnapshot
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.ui.charts.CategorySpendingDonutChart
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.MoneySentiment
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class DashboardSummaryUiState(
    val snapshot: FinancialInsightsSnapshot = FinancialInsightsEngine.compute(emptyList()),
    val recentTransactions: List<FinancialTransaction> = emptyList(),
    val activeAccountCount: Int = 0,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    subscriptionRepository: SubscriptionRepository,
    clarificationRepository: ClarificationRepository,
) : ViewModel() {

    val uiState: StateFlow<DashboardSummaryUiState> = combine(
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        subscriptionRepository.observeSubscriptions(),
        clarificationRepository.observeOpenCount(),
    ) { txns, accounts, categories, subs, pendingCount ->
        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = accounts,
            categories = categories,
            subscriptions = subs,
            pendingClarificationsCount = pendingCount,
            period = InsightsPeriod.MONTHLY,
            anchorDate = LocalDate.now(),
        )
        DashboardSummaryUiState(
            snapshot = snapshot,
            recentTransactions = txns.take(5),
            activeAccountCount = accounts.count { !it.isArchived },
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardSummaryUiState(),
    )
}

fun NavGraphBuilder.dashboardNavGraph(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.HomeDashboard> {
        DashboardScreen(
            onNavigate = onNavigate,
            onLockVault = onLockVault,
        )
    }
}

@Composable
private fun DashboardScreen(
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snap = state.snapshot

    FeatureShellScreen(
        title = "CashFlow",
        subtitle = "Offline personal finance vault. Exact decimal minor-unit ledger.",
        badgeLabel = "Vault Active • Offline",
        onLockVault = onLockVault,
    ) {
        item(key = "hero_balance") {
            CashFlowHeroCard {
                CashFlowStatusBadge(
                    label = "Encrypted Local Ledger • ${snap.summary.savingsRatePercent.toPlainString()}% Savings Rate",
                    containerColor = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White,
                    icon = Icons.Rounded.Shield,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                Text(
                    text = "Net Savings (${snap.monthOverMonth.currentMonth})",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.78f),
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                MoneyText(
                    money = snap.summary.netCashFlow,
                    style = MaterialTheme.typography.displayMedium,
                    colorOverride = Color.White,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.lg))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.lg),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Income",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                        MoneyText(
                            money = snap.summary.grossIncome,
                            sentiment = MoneySentiment.INCOME,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Expenses",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                        MoneyText(
                            money = snap.summary.netExpenses,
                            sentiment = MoneySentiment.EXPENSE,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }

        if (snap.pendingClarificationsCount > 0) {
            item(key = "pending_clarifications_banner") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(CashFlowRoute.PendingClarifications) },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CashFlowTheme.spacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${snap.pendingClarificationsCount} Pending Clarifications",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Review uncategorized or low-confidence transactions",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("Review", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        item(key = "weekly_and_subs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
            ) {
                CashFlowCard(modifier = Modifier.weight(1f)) {
                    Text("Last 7 Days Spend", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(snap.weeklySummary.totalExpenses.formatDisplay(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${snap.weeklySummary.transactionCount} entries", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CashFlowCard(modifier = Modifier.weight(1f)) {
                    Text("Subscriptions/mo", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(snap.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${snap.subscriptionPortfolio.activeCount} active", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (snap.highestSpendingCategories.isNotEmpty()) {
            item(key = "top_categories_card") {
                CashFlowCard {
                    Text("Top Spending Categories", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    CategorySpendingDonutChart(categories = snap.highestSpendingCategories)
                }
            }
        }

        if (snap.insights.isNotEmpty()) {
            item(key = "insights_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Local Financial Insights")
            }
            itemsIndexed(
                items = snap.insights.take(3),
                key = { idx, insight -> "dash_insight_${idx}_${insight.kind}_${insight.title}" },
                contentType = { _, _ -> "insight_card" },
            ) { _, insight ->
                CashFlowCard {
                    Text(insight.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(insight.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (snap.upcomingRecurringPayments.isNotEmpty()) {
            item(key = "upcoming_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Upcoming Recurring Payments")
            }
            items(
                items = snap.upcomingRecurringPayments.take(3),
                key = { "dash_sub_${it.id}" },
                contentType = { "subscription_row" },
            ) { sub ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(CashFlowRoute.SubscriptionDetail(sub.id)) },
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(sub.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Due ${sub.nextDueDateLocal}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(sub.amount.formatDisplay(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "quick_actions") {
            CashFlowSectionHeader(title = "Quick Access")
        }
        item(key = "shortcuts_card") {
            CashFlowCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                ) {
                    CashFlowTonalButton(
                        text = "Accounts (${state.activeAccountCount})",
                        onClick = { onNavigate(CashFlowRoute.AccountManagement) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "Budgets & Goals",
                        onClick = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
                ) {
                    CashFlowTonalButton(
                        text = "Full Insights",
                        onClick = { onNavigate(CashFlowRoute.FinancialInsights) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "+ Add Transaction",
                        onClick = { onNavigate(CashFlowRoute.AddTransaction()) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (state.recentTransactions.isNotEmpty()) {
            item(key = "recent_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Recent Activity")
            }
            items(
                items = state.recentTransactions,
                key = { "recent_${it.id}" },
                contentType = { "recent_transaction_row" },
            ) { txn ->
                val sign = if (txn.direction == TransactionDirection.CREDIT) "+" else "-"
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(CashFlowRoute.TransactionDetail(txn.id)) },
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(txn.recipientName ?: txn.rawMerchantText ?: txn.transactionType.name, style = MaterialTheme.typography.titleSmall)
                            Text(txn.localDate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            text = "$sign${Money(txn.amountMinor, txn.currency).formatDisplay()}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
