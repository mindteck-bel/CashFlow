package com.cashflow.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.cashflow.core.designsystem.components.CashFlowHeroCard
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.finance.FinancialInsightsEngine
import com.cashflow.core.finance.FinancialInsightsSnapshot
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.finance.FinancialPeriodResolver
import com.cashflow.core.finance.InsightKind
import com.cashflow.core.finance.InsightSeverity
import com.cashflow.core.finance.InsightsPeriod
import com.cashflow.core.finance.ResolvedFinancialPeriod
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQueryFilter
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money
import com.cashflow.core.repository.AccountRepository
import com.cashflow.core.repository.CategoryRepository
import com.cashflow.core.repository.ClarificationRepository
import com.cashflow.core.repository.SubscriptionRepository
import com.cashflow.core.repository.TransactionRepository
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.time.WallClock
import com.cashflow.core.ui.charts.CategorySpendingDonutChart
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.CashFlowSegmentedControl
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.MoneySentiment
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.components.dashboardSkeleton
import com.cashflow.core.ui.navigation.CashFlowRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class DashboardSummaryUiState(
    val isLoading: Boolean = true,
    val snapshot: FinancialInsightsSnapshot = FinancialInsightsEngine.compute(emptyList()),
    val recentTransactions: List<FinancialTransaction> = emptyList(),
    val categoryNamesById: Map<String, String> = emptyMap(),
    val activeAccountCount: Int = 0,
    val periodPreferences: FinancialPeriodPreferences = FinancialPeriodPreferences(),
    val resolvedPeriod: ResolvedFinancialPeriod = FinancialPeriodResolver.resolve(FinancialPeriodPreferences()),
    val periodOffset: Int = 0,
    val today: LocalDate = LocalDate.now(),
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    transactionRepository: TransactionRepository,
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    subscriptionRepository: SubscriptionRepository,
    clarificationRepository: ClarificationRepository,
    private val appPreferencesStore: AppPreferencesStore,
    private val wallClock: WallClock,
) : ViewModel() {

    private val periodOffsetFlow = MutableStateFlow(0)

    val uiState: StateFlow<DashboardSummaryUiState> = combine(
        transactionRepository.observeTransactions(TransactionQueryFilter()),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeActiveCategories(),
        subscriptionRepository.observeSubscriptions(),
        clarificationRepository.observeOpenCount(),
        appPreferencesStore.financialPeriod,
        periodOffsetFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val txns = values[0] as List<FinancialTransaction>
        @Suppress("UNCHECKED_CAST")
        val accounts = values[1] as List<com.cashflow.core.model.Account>
        @Suppress("UNCHECKED_CAST")
        val categories = values[2] as List<com.cashflow.core.model.TransactionCategory>
        @Suppress("UNCHECKED_CAST")
        val subs = values[3] as List<com.cashflow.core.model.Subscription>
        val pendingCount = values[4] as Int
        val periodPrefs = values[5] as FinancialPeriodPreferences
        val offset = values[6] as Int

        val today = Instant.ofEpochMilli(wallClock.nowEpochMs())
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val resolved = FinancialPeriodResolver.resolve(
            preferences = periodPrefs,
            anchorDate = today,
            offset = offset,
        )
        val snapshot = FinancialInsightsEngine.compute(
            transactions = txns,
            accounts = accounts,
            categories = categories,
            subscriptions = subs,
            pendingClarificationsCount = pendingCount,
            period = InsightsPeriod.MONTHLY,
            anchorDate = today,
            resolvedPeriod = resolved,
        )
        val recent = txns
            .asSequence()
            .filter { it.verificationStatus != VerificationStatus.IGNORED }
            .filterNot { isDuplicateLinkedLeg(it, txns) }
            .take(5)
            .toList()
        DashboardSummaryUiState(
            isLoading = false,
            snapshot = snapshot,
            recentTransactions = recent,
            categoryNamesById = categories.associate { it.id to it.name },
            activeAccountCount = snapshot.portfolio.ownedAccountCount,
            periodPreferences = periodPrefs,
            resolvedPeriod = resolved,
            periodOffset = offset,
            today = today,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardSummaryUiState(),
    )

    fun shiftPeriod(delta: Int) {
        periodOffsetFlow.value = periodOffsetFlow.value + delta
    }

    fun resetPeriodOffset() {
        periodOffsetFlow.value = 0
    }

    fun setPeriodKind(kind: FinancialPeriodKind) {
        appPreferencesStore.updateFinancialPeriod { it.copy(kind = kind) }
        periodOffsetFlow.value = 0
    }

    fun setSalaryCycleStartDay(day: Int) {
        appPreferencesStore.updateFinancialPeriod {
            it.copy(salaryCycleStartDay = day.coerceIn(1, 28))
        }
        periodOffsetFlow.value = 0
    }

    fun setCustomRange(startIso: String?, endIso: String?) {
        appPreferencesStore.updateFinancialPeriod {
            it.copy(
                kind = FinancialPeriodKind.CUSTOM_RANGE,
                customStartIso = startIso,
                customEndIso = endIso,
            )
        }
        periodOffsetFlow.value = 0
    }
}

/**
 * Hide the secondary leg of a linked transfer / CC settlement pair so the home feed
 * does not show the same movement twice.
 */
private fun isDuplicateLinkedLeg(
    txn: FinancialTransaction,
    all: List<FinancialTransaction>,
): Boolean {
    val linkId = txn.linkedTransactionId ?: return false
    if (txn.transactionType != TransactionType.INTERNAL_TRANSFER &&
        txn.transactionType != TransactionType.CREDIT_CARD_PAYMENT
    ) {
        return false
    }
    // Prefer keeping the debit / primary bank-side row; drop the paired credit leg.
    if (txn.direction == TransactionDirection.CREDIT) {
        return all.any { it.id == linkId }
    }
    return false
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
    var periodSheetOpen by remember { mutableStateOf(false) }
    var showAllCategories by remember { mutableStateOf(false) }
    val highlights = remember(snap.insights) { selectDashboardHighlights(snap) }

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
        item(key = "greeting") {
            GreetingHeader()
        }

        item(key = "period_selector") {
            PeriodSelectorRow(
                kindLabel = FinancialPeriodResolver.kindLabel(state.periodPreferences.kind),
                rangeLabel = state.resolvedPeriod.rangeLabel,
                canGoForward = state.periodOffset < 0,
                onOpenPicker = { periodSheetOpen = true },
                onPrevious = { viewModel.shiftPeriod(-1) },
                onNext = { viewModel.shiftPeriod(1) },
            )
        }

        item(key = "savings_overview") {
            SavingsOverviewCard(snapshot = snap)
        }

        if (state.activeAccountCount > 0) {
            item(key = "net_worth") {
                NetWorthCard(
                    snapshot = snap,
                    onClick = { onNavigate(CashFlowRoute.AccountManagement) },
                )
            }
        }

        if (snap.pendingClarificationsCount > 0 || snap.pendingAccountConfirmationsCount > 0) {
            item(key = "pending_banner") {
                PendingReviewBanner(
                    clarifications = snap.pendingClarificationsCount,
                    accountConfirmations = snap.pendingAccountConfirmationsCount,
                    onClick = {
                        onNavigate(
                            if (snap.pendingClarificationsCount > 0) {
                                CashFlowRoute.PendingClarifications
                            } else {
                                CashFlowRoute.AccountManagement
                            },
                        )
                    },
                )
            }
        }

        if (snap.highestSpendingCategories.isNotEmpty()) {
            item(key = "spending_overview") {
                SpendingOverviewCard(
                    snapshot = snap,
                    showAll = showAllCategories,
                    onToggleShowAll = { showAllCategories = !showAllCategories },
                    onOpenInsights = { onNavigate(CashFlowRoute.FinancialInsights) },
                )
            }
        }

        if (highlights.isNotEmpty()) {
            item(key = "highlights") {
                HighlightsCard(insights = highlights)
            }
        }

        if (snap.upcomingRecurringPayments.isNotEmpty()) {
            item(key = "upcoming_bills") {
                UpcomingBillsCard(
                    payments = snap.upcomingRecurringPayments.take(3),
                    today = state.today,
                    onViewAll = { onNavigate(CashFlowRoute.SubscriptionDashboard) },
                    onOpen = { id -> onNavigate(CashFlowRoute.SubscriptionDetail(id)) },
                )
            }
        }

        if (state.recentTransactions.isNotEmpty()) {
            item(key = "recent_transactions") {
                RecentTransactionsCard(
                    transactions = state.recentTransactions,
                    categoryNamesById = state.categoryNamesById,
                    onViewAll = { onNavigate(CashFlowRoute.TransactionList()) },
                    onOpen = { id -> onNavigate(CashFlowRoute.TransactionDetail(id)) },
                )
            }
        }

        item(key = "quick_actions") {
            QuickActionsRow(
                onAdd = { onNavigate(CashFlowRoute.AddTransaction()) },
                onAccounts = { onNavigate(CashFlowRoute.AccountManagement) },
                onBudgets = { onNavigate(CashFlowRoute.BudgetsAndGoals) },
                onInsights = { onNavigate(CashFlowRoute.FinancialInsights) },
            )
        }
    }

    if (periodSheetOpen) {
        PeriodSettingsSheet(
            preferences = state.periodPreferences,
            onDismiss = { periodSheetOpen = false },
            onKindSelected = viewModel::setPeriodKind,
            onSalaryDaySelected = viewModel::setSalaryCycleStartDay,
            onCustomRange = viewModel::setCustomRange,
            onResetOffset = viewModel::resetPeriodOffset,
        )
    }
}

@Composable
private fun GreetingHeader() {
    val hour = LocalTime.now().hour
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = greeting,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Here's your financial summary.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PeriodSelectorRow(
    kindLabel: String,
    rangeLabel: String,
    canGoForward: Boolean,
    onOpenPicker: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onOpenPicker,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.heightIn(min = 44.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = kindLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = "Change financial period",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous period")
        }
        Text(
            text = rangeLabel,
            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(2f, fill = false),
        )
        IconButton(onClick = onNext, enabled = canGoForward) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next period")
        }
    }
}

@Composable
private fun SavingsOverviewCard(snapshot: FinancialInsightsSnapshot) {
    val semantics = CashFlowTheme.semanticColors
    val summary = snapshot.summary
    val badge = savingsBadgeLabel(summary.grossIncome, summary.netCashFlow, summary.savingsRatePercent)

    CashFlowHeroCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Net savings",
                    style = MaterialTheme.typography.labelLarge,
                    color = semantics.heroContentMuted,
                )
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Income minus expenses for the selected period",
                    tint = semantics.heroContentMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            CashFlowStatusBadge(
                label = badge.label,
                containerColor = badge.container.copy(alpha = 0.18f),
                contentColor = badge.content,
                icon = badge.icon,
            )
        }
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.xs))
        MoneyText(
            money = summary.netCashFlow,
            style = MaterialTheme.typography.displayMedium,
            colorOverride = semantics.heroContent,
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        // Subtle wave accent
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            semantics.heroContent.copy(alpha = 0.05f),
                            semantics.heroContent.copy(alpha = 0.35f),
                            semantics.heroContent.copy(alpha = 0.05f),
                        ),
                    ),
                ),
        )
        Spacer(modifier = Modifier.height(CashFlowTheme.spacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Income", style = MaterialTheme.typography.labelMedium, color = semantics.heroContentMuted)
                MoneyText(
                    money = summary.grossIncome,
                    sentiment = MoneySentiment.INCOME,
                    style = MaterialTheme.typography.titleMedium,
                    colorOverride = semantics.heroIncome,
                    showPositiveSign = true,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Expenses", style = MaterialTheme.typography.labelMedium, color = semantics.heroContentMuted)
                MoneyText(
                    money = summary.netExpenses,
                    sentiment = MoneySentiment.EXPENSE,
                    style = MaterialTheme.typography.titleMedium,
                    colorOverride = semantics.heroExpense,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Balance", style = MaterialTheme.typography.labelMedium, color = semantics.heroContentMuted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = semantics.heroContentMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    MoneyText(
                        money = summary.netCashFlow,
                        style = MaterialTheme.typography.titleMedium,
                        colorOverride = semantics.heroContent,
                    )
                }
            }
        }
    }
}

private data class SavingsBadge(
    val label: String,
    val container: Color,
    val content: Color,
    val icon: ImageVector?,
)

@Composable
private fun savingsBadgeLabel(
    income: Money,
    netCashFlow: Money,
    savingsRatePercent: BigDecimal,
): SavingsBadge {
    val semantics = CashFlowTheme.semanticColors
    val minIncomeForRate = 10_000L // ₹100.00 — below this, % is noisy
    return when {
        income.amountMinor <= 0L || income.amountMinor < minIncomeForRate -> {
            if (netCashFlow.amountMinor < 0L) {
                SavingsBadge(
                    label = "Deficit ${Money(-netCashFlow.amountMinor, netCashFlow.currency).formatDisplay()}",
                    container = semantics.expense,
                    content = semantics.expense,
                    icon = Icons.AutoMirrored.Rounded.TrendingDown,
                )
            } else if (income.amountMinor <= 0L) {
                SavingsBadge(
                    label = "No income recorded",
                    container = semantics.warning,
                    content = semantics.warning,
                    icon = Icons.Rounded.Info,
                )
            } else {
                SavingsBadge(
                    label = "Low income period",
                    container = semantics.warning,
                    content = semantics.warning,
                    icon = Icons.Rounded.Info,
                )
            }
        }
        netCashFlow.amountMinor < 0L -> {
            SavingsBadge(
                label = "Deficit ${Money(-netCashFlow.amountMinor, netCashFlow.currency).formatDisplay()}",
                container = semantics.expense,
                content = semantics.expense,
                icon = Icons.AutoMirrored.Rounded.TrendingDown,
            )
        }
        else -> {
            val pct = savingsRatePercent.stripTrailingZeros().toPlainString()
            SavingsBadge(
                label = "$pct% savings rate",
                container = semantics.income,
                content = semantics.income,
                icon = Icons.AutoMirrored.Rounded.TrendingUp,
            )
        }
    }
}

@Composable
private fun NetWorthCard(
    snapshot: FinancialInsightsSnapshot,
    onClick: () -> Unit,
) {
    val portfolio = snapshot.portfolio
    val assets = portfolio.totalAssets.amountMinor.coerceAtLeast(0L)
    val liabilities = portfolio.totalLiabilities.amountMinor.coerceAtLeast(0L)
    val total = (assets + liabilities).coerceAtLeast(1L)
    val assetFraction = assets.toFloat() / total.toFloat()
    val semantics = CashFlowTheme.semanticColors

    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Net worth", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = "Open accounts",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = portfolio.netWorth.formatDisplay(),
                style = MaterialTheme.typography.headlineSmall.withTabularNumerals(),
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(semantics.expense.copy(alpha = 0.85f)),
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth(assetFraction.coerceIn(0f, 1f))
                        .height(8.dp)
                        .background(semantics.income.copy(alpha = 0.95f)),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LegendAmount(
                    color = semantics.income,
                    label = "Assets  ${portfolio.totalAssets.formatDisplay()}",
                )
                LegendAmount(
                    color = semantics.expense,
                    label = "Liabilities  ${portfolio.totalLiabilities.formatDisplay()}",
                )
            }
        }
    }
}

@Composable
private fun LegendAmount(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PendingReviewBanner(
    clarifications: Int,
    accountConfirmations: Int,
    onClick: () -> Unit,
) {
    val titleText = when {
        accountConfirmations > 0 && clarifications > 0 ->
            "$clarifications need review • $accountConfirmations new account(s)"
        accountConfirmations > 0 ->
            "$accountConfirmations new account(s) to confirm"
        else -> "$clarifications need review"
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick),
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
                    text = if (accountConfirmations > 0) {
                        "Confirm detected accounts or categorize pending entries"
                    } else {
                        "Tap to categorize"
                    },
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

@Composable
private fun SpendingOverviewCard(
    snapshot: FinancialInsightsSnapshot,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
    onOpenInsights: () -> Unit,
) {
    val categories = if (showAll) {
        snapshot.categorySpending.filter { it.spent.amountMinor > 0L }
    } else {
        snapshot.highestSpendingCategories.take(4)
    }
    var selectedIndex by remember(categories) { mutableStateOf<Int?>(null) }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenInsights),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.PieChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Spending by category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "This period",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CategorySpendingDonutChart(
                categories = categories,
                selectedIndex = selectedIndex,
                onSelect = { selectedIndex = it },
            )
            if (snapshot.categorySpending.count { it.spent.amountMinor > 0L } > 4) {
                TextButton(onClick = onToggleShowAll) {
                    Text(if (showAll) "Show less" else "View all categories")
                }
            }
        }
    }
}

@Composable
private fun HighlightsCard(
    insights: List<com.cashflow.core.finance.DeterministicInsight>,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Highlights", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            insights.forEachIndexed { index, insight ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                val icon = when (insight.severity) {
                    InsightSeverity.POSITIVE -> Icons.AutoMirrored.Rounded.TrendingUp
                    InsightSeverity.WARNING -> Icons.Rounded.WarningAmber
                    InsightSeverity.INFO -> Icons.Rounded.Schedule
                }
                val tint = when (insight.severity) {
                    InsightSeverity.POSITIVE -> CashFlowTheme.semanticColors.income
                    InsightSeverity.WARNING -> CashFlowTheme.semanticColors.warning
                    InsightSeverity.INFO -> MaterialTheme.colorScheme.primary
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(insight.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            insight.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingBillsCard(
    payments: List<com.cashflow.core.model.Subscription>,
    today: LocalDate,
    onViewAll: () -> Unit,
    onOpen: (String) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(CashFlowTheme.spacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Upcoming bills", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onViewAll) { Text("View all") }
            }
            payments.forEachIndexed { index, sub ->
                if (index > 0) Spacer(modifier = Modifier.height(10.dp))
                val due = CashFlowDateFormatter.parseLocalDate(sub.nextDueDateLocal)
                val daysUntil = due?.let { ChronoUnit.DAYS.between(today, it).toInt() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(sub.id) }
                        .heightIn(min = 48.dp),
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
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = buildString {
                                    append("Due ${CashFlowDateFormatter.formatDisplay(sub.nextDueDateLocal)}")
                                    when {
                                        daysUntil == null -> Unit
                                        daysUntil < 0 -> append(" • Overdue")
                                        daysUntil == 0 -> Unit
                                        daysUntil == 1 -> append(" • In 1 day")
                                        else -> append(" • In $daysUntil days")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            when {
                                daysUntil != null && daysUntil < 0 -> {
                                    CashFlowStatusBadge(
                                        label = "Overdue",
                                        containerColor = CashFlowTheme.semanticColors.expense.copy(alpha = 0.18f),
                                        contentColor = CashFlowTheme.semanticColors.expense,
                                    )
                                }
                                daysUntil == 0 -> {
                                    CashFlowStatusBadge(
                                        label = "Today",
                                        containerColor = CashFlowTheme.semanticColors.expense.copy(alpha = 0.18f),
                                        contentColor = CashFlowTheme.semanticColors.expense,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        sub.amount.formatDisplay(),
                        style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentTransactionsCard(
    transactions: List<FinancialTransaction>,
    categoryNamesById: Map<String, String>,
    onViewAll: () -> Unit,
    onOpen: (String) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(CashFlowTheme.spacing.lg)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Recent transactions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onViewAll) { Text("View all") }
            }
            transactions.forEachIndexed { index, txn ->
                if (index > 0) Spacer(modifier = Modifier.height(8.dp))
                val categoryName = txn.categoryId?.let { categoryNamesById[it] } ?: "Uncategorized"
                val (sentiment, signedMinor, typeLabel) = transactionDisplayMeta(txn, categoryName)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(txn.id) }
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val displayTitle = txn.matchedContactName
                            ?: txn.counterpartyName
                            ?: txn.recipientName
                            ?: txn.rawMerchantText
                            ?: categoryName
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$typeLabel • ${CashFlowDateFormatter.formatRelativeOrDisplay(txn.localDate)}",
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
                        showPositiveSign = sentiment != MoneySentiment.EXPENSE,
                    )
                }
            }
        }
    }
}

private fun transactionDisplayMeta(
    txn: FinancialTransaction,
    categoryName: String,
): Triple<MoneySentiment, Long, String> {
    val absMinor = kotlin.math.abs(txn.amountMinor)
    return when {
        txn.isExcludedFromTotals ||
            txn.transactionType == TransactionType.INTERNAL_TRANSFER -> {
            val signed = if (txn.direction == TransactionDirection.CREDIT) absMinor else -absMinor
            Triple(MoneySentiment.NEUTRAL, signed, "Transfer")
        }
        txn.transactionType == TransactionType.CREDIT_CARD_PAYMENT -> {
            val signed = if (txn.direction == TransactionDirection.CREDIT) absMinor else -absMinor
            Triple(MoneySentiment.NEUTRAL, signed, "Credit card payment")
        }
        txn.direction == TransactionDirection.CREDIT ->
            Triple(MoneySentiment.INCOME, absMinor, categoryName)
        else ->
            Triple(MoneySentiment.EXPENSE, -absMinor, categoryName)
    }
}

@Composable
private fun QuickActionsRow(
    onAdd: () -> Unit,
    onAccounts: () -> Unit,
    onBudgets: () -> Unit,
    onInsights: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Savings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Quick actions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
        ) {
            QuickActionTile(
                label = "Add",
                icon = Icons.Rounded.Add,
                emphasized = true,
                onClick = onAdd,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                label = "Accounts",
                icon = Icons.Rounded.AccountBalanceWallet,
                onClick = onAccounts,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                label = "Budgets",
                icon = Icons.Rounded.Savings,
                onClick = onBudgets,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                label = "Insights",
                icon = Icons.Rounded.Insights,
                onClick = onInsights,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 72.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        if (emphasized) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (emphasized) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSettingsSheet(
    preferences: FinancialPeriodPreferences,
    onDismiss: () -> Unit,
    onKindSelected: (FinancialPeriodKind) -> Unit,
    onSalaryDaySelected: (Int) -> Unit,
    onCustomRange: (String?, String?) -> Unit,
    onResetOffset: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var customStart by remember(preferences.customStartIso) {
        mutableStateOf(preferences.customStartIso.orEmpty())
    }
    var customEnd by remember(preferences.customEndIso) {
        mutableStateOf(preferences.customEndIso.orEmpty())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Financial period", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Choose how the Home dashboard groups income and expenses.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CashFlowSegmentedControl(
                options = FinancialPeriodKind.entries,
                selected = preferences.kind,
                onSelected = {
                    onKindSelected(it)
                    onResetOffset()
                },
                label = { FinancialPeriodResolver.kindLabel(it) },
            )
            when (preferences.kind) {
                FinancialPeriodKind.SALARY_CYCLE -> {
                    Text("Cycle starts on day", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 5, 15, 25, 28).forEach { day ->
                            val selected = preferences.salaryCycleStartDay == day
                            Surface(
                                onClick = { onSalaryDaySelected(day) },
                                shape = CircleShape,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = day.toString(),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
                FinancialPeriodKind.CALENDAR_MONTH -> {
                    Text(
                        "Uses the 1st through the last day of each calendar month.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FinancialPeriodKind.CUSTOM_RANGE -> {
                    CashFlowDatePickerField(
                        label = "From",
                        isoDate = customStart,
                        onIsoDateSelected = {
                            customStart = it
                            onCustomRange(it.ifBlank { null }, customEnd.ifBlank { null })
                        },
                    )
                    CashFlowDatePickerField(
                        label = "To",
                        isoDate = customEnd,
                        onIsoDateSelected = {
                            customEnd = it
                            onCustomRange(customStart.ifBlank { null }, it.ifBlank { null })
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * Prefer unusual spending, savings trends, upcoming obligations, and warnings.
 * Drop incomplete-data noise and avoid repeating headline savings figures.
 */
private fun selectDashboardHighlights(
    snapshot: FinancialInsightsSnapshot,
): List<com.cashflow.core.finance.DeterministicInsight> {
    val preferredOrder = listOf(
        InsightKind.EXPENSES_EXCEED_INCOME,
        InsightKind.UNUSUALLY_HIGH_SPEND,
        InsightKind.CATEGORY_CHANGE,
        InsightKind.WEEKEND_SPEND_SPIKE,
        InsightKind.UPCOMING_RECURRING,
        InsightKind.SAVINGS_OPPORTUNITY,
        InsightKind.PENDING_CLARIFICATIONS,
        InsightKind.TOP_CATEGORY,
        InsightKind.FIXED_VS_DISCRETIONARY,
        InsightKind.SUBSCRIPTION_SUMMARY,
        InsightKind.MERCHANT_TOP,
    )
    return snapshot.insights
        .asSequence()
        .filter { it.kind != InsightKind.INCOMPLETE_DATA }
        .sortedBy { preferredOrder.indexOf(it.kind).let { idx -> if (idx < 0) 99 else idx } }
        .take(3)
        .toList()
}
