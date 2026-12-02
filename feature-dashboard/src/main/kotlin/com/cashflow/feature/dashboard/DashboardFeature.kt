package com.cashflow.feature.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowSectionHeader
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowTonalButton
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.FinancialInsightsSnapshot
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.ui.charts.CategorySpendingDonutChart
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.MoneySentiment
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.components.dashboardSkeleton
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
    val isLoading: Boolean = true,
    val snapshot: FinancialInsightsSnapshot = FinancialInsightsEngine.compute(emptyList()),
    val recentTransactions: List<FinancialTransaction> = emptyList(),
    val categoryNamesById: Map<String, String> = emptyMap(),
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
            isLoading = false,
            snapshot = snapshot,
            recentTransactions = txns
                .filter { it.verificationStatus != VerificationStatus.IGNORED }
                .take(5),
            categoryNamesById = categories.associate { it.id to it.name },
            activeAccountCount = snapshot.portfolio.ownedAccountCount,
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
        isLoading = state.isLoading,
        loadingMessage = "Loading your CashFlow ledger...",
        loadingContent = { dashboardSkeleton() },
        onLockVault = onLockVault,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(CashFlowRoute.AddTransaction()) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add transaction")
            }
        },
    ) {
        item(key = "hero_balance") {
            val semantics = CashFlowTheme.semanticColors
            val savingsPct = snap.summary.savingsRatePercent.stripTrailingZeros().toPlainString()
            CashFlowHeroCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Net savings • ${snap.monthOverMonth.currentMonth}",
                        style = MaterialTheme.typography.labelLarge,
                        color = semantics.heroContentMuted,
                    )
                    CashFlowStatusBadge(
                        label = "$savingsPct% saved",
                        containerColor = semantics.heroContent.copy(alpha = 0.14f),
                        contentColor = semantics.heroContent,
                    )
                }
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                MoneyText(
                    money = snap.summary.netCashFlow,
                    style = MaterialTheme.typography.displayMedium,
                    colorOverride = semantics.heroContent,
                )
                Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.lg),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Income",
                            style = MaterialTheme.typography.labelMedium,
                            color = semantics.heroContentMuted,
                        )
                        MoneyText(
                            money = snap.summary.grossIncome,
                            sentiment = MoneySentiment.INCOME,
                            style = MaterialTheme.typography.titleMedium,
                            colorOverride = semantics.heroIncome,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Spent",
                            style = MaterialTheme.typography.labelMedium,
                            color = semantics.heroContentMuted,
                        )
                        MoneyText(
                            money = snap.summary.netExpenses,
                            sentiment = MoneySentiment.EXPENSE,
                            style = MaterialTheme.typography.titleMedium,
                            colorOverride = semantics.heroExpense,
                        )
                    }
                }
            }
        }

        if (state.activeAccountCount > 0) {
            item(key = "portfolio_net_worth") {
                val portfolio = snap.portfolio
                CashFlowCard(onClick = { onNavigate(CashFlowRoute.AccountManagement) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Net worth",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = portfolio.netWorth.formatDisplay(),
                                style = MaterialTheme.typography.titleLarge.withTabularNumerals(),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "${state.activeAccountCount} accounts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Assets",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = portfolio.totalAssets.formatDisplay(),
                                style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Liabilities",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = portfolio.totalLiabilities.formatDisplay(),
                                style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (portfolio.totalAvailableCreditLimit.amountMinor > 0L) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Available credit limit: ${portfolio.totalAvailableCreditLimit.formatDisplay()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (snap.pendingClarificationsCount > 0 || snap.pendingAccountConfirmationsCount > 0) {
            item(key = "pending_clarifications_banner") {
                val targetRoute = if (snap.pendingClarificationsCount > 0) {
                    CashFlowRoute.PendingClarifications
                } else {
                    CashFlowRoute.AccountManagement
                }
                val titleText = when {
                    snap.pendingAccountConfirmationsCount > 0 && snap.pendingClarificationsCount > 0 ->
                        "${snap.pendingClarificationsCount} need review • ${snap.pendingAccountConfirmationsCount} new account(s)"
                    snap.pendingAccountConfirmationsCount > 0 ->
                        "${snap.pendingAccountConfirmationsCount} new account(s) to confirm"
                    else -> "${snap.pendingClarificationsCount} need review"
                }
                val subtitleText = if (snap.pendingAccountConfirmationsCount > 0) {
                    "Confirm detected accounts or categorize pending entries"
                } else {
                    "Tap to categorize"
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { onNavigate(targetRoute) },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Text(
                            text = "Review",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        item(key = "weekly_and_subs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
            ) {
                CashFlowCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CashFlowRoute.FinancialInsights) },
                ) {
                    Text(
                        "Last 7 days",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        snap.weeklySummary.totalExpenses.formatDisplay(),
                        style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        "${snap.weeklySummary.transactionCount} entries",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                CashFlowCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(CashFlowRoute.SubscriptionDashboard) },
                ) {
                    Text(
                        "Subscriptions",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${snap.subscriptionPortfolio.monthlyNormalizedTotal.formatDisplay()}/mo",
                        style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        "${snap.subscriptionPortfolio.activeCount} active",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (snap.highestSpendingCategories.isNotEmpty()) {
            item(key = "top_categories_card") {
                CashFlowCard {
                    Text("Top spending", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    CategorySpendingDonutChart(categories = snap.highestSpendingCategories)
                }
            }
        }

        if (snap.insights.isNotEmpty()) {
            item(key = "insights_header", contentType = "section_header") {
                CashFlowSectionHeader(title = "Highlights")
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
                CashFlowSectionHeader(
                    title = "Upcoming bills",
                    actionLabel = "All",
                    onActionClick = { onNavigate(CashFlowRoute.SubscriptionDashboard) },
                )
            }
            items(
                items = snap.upcomingRecurringPayments.take(3),
                key = { "dash_sub_${it.id}" },
                contentType = { "subscription_row" },
            ) { sub ->
                CashFlowCard(onClick = { onNavigate(CashFlowRoute.SubscriptionDetail(sub.id)) }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                sub.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "Due ${CashFlowDateFormatter.formatDisplay(sub.nextDueDateLocal)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            sub.amount.formatDisplay(),
                            style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        item(key = "quick_actions") {
            CashFlowSectionHeader(title = "Quick access")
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
                        text = "Insights",
                        onClick = { onNavigate(CashFlowRoute.FinancialInsights) },
                        modifier = Modifier.weight(1f),
                    )
                    CashFlowTonalButton(
                        text = "+ Add entry",
                        onClick = { onNavigate(CashFlowRoute.AddTransaction()) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (state.recentTransactions.isNotEmpty()) {
            item(key = "recent_header", contentType = "section_header") {
                CashFlowSectionHeader(
                    title = "Recent transactions",
                    actionLabel = "View all",
                    onActionClick = { onNavigate(CashFlowRoute.TransactionList()) },
                )
            }
            items(
                items = state.recentTransactions,
                key = { "recent_${it.id}" },
                contentType = { "recent_transaction_row" },
            ) { txn ->
                val sentiment = when {
                    txn.isExcludedFromTotals -> MoneySentiment.NEUTRAL
                    txn.direction == TransactionDirection.CREDIT -> MoneySentiment.INCOME
                    else -> MoneySentiment.EXPENSE
                }
                val signedMinor = if (txn.direction == TransactionDirection.CREDIT) {
                    kotlin.math.abs(txn.amountMinor)
                } else {
                    -kotlin.math.abs(txn.amountMinor)
                }
                val categoryName = txn.categoryId?.let { state.categoryNamesById[it] } ?: "Uncategorized"
                CashFlowCard(onClick = { onNavigate(CashFlowRoute.TransactionDetail(txn.id)) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val displayTitle = txn.matchedContactName
                                ?: txn.counterpartyName
                                ?: txn.recipientName
                                ?: txn.rawMerchantText
                                ?: categoryName
                            val notePreview = txn.userNote?.takeIf { it.isNotBlank() }
                                ?: txn.upiNarration?.takeIf { it.isNotBlank() }
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(categoryName)
                                    append(" • ")
                                    append(CashFlowDateFormatter.formatRelativeOrDisplay(txn.localDate))
                                    if (notePreview != null) {
                                        append(" • ")
                                        append(notePreview)
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        MoneyText(
                            money = Money(signedMinor, txn.currency),
                            sentiment = sentiment,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}
