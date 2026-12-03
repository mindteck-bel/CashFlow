package com.cashflow.feature.subscriptions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.cashflow.core.designsystem.theme.CashFlowTheme
import androidx.compose.ui.text.style.TextAlign
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.components.CashFlowMetricPair
import com.cashflow.core.ui.components.CashFlowChipLayout
import com.cashflow.core.ui.components.CashFlowChipGroup
import com.cashflow.core.designsystem.components.CashFlowSurfaceVariant
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.components.CashFlowListSurface
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.FinancialObligationKind
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import java.time.LocalDate

fun NavGraphBuilder.subscriptionsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.SubscriptionDashboard> {
        SubscriptionDashboardScreen(
            onLockVault = onLockVault,
            onOpenDetail = { id -> onNavigate(CashFlowRoute.SubscriptionDetail(id)) },
        )
    }
    composable<CashFlowRoute.SubscriptionDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.SubscriptionDetail>()
        SubscriptionDetailScreen(
            subscriptionId = args.subscriptionId,
            onBack = onBack,
            onOpenTransaction = { txnId -> onNavigate(CashFlowRoute.TransactionDetail(txnId)) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionDashboardScreen(
    onLockVault: () -> Unit,
    onOpenDetail: (String) -> Unit,
    viewModel: SubscriptionDashboardViewModel = hiltViewModel(),
    obligationsViewModel: ObligationsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val obligationsState by obligationsViewModel.uiState.collectAsStateWithLifecycle()
    var showAddForm by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var cycleInput by remember { mutableStateOf(BillingCycle.MONTHLY) }
    var customDaysInput by remember { mutableStateOf("28") }
    var nextDueInput by remember { mutableStateOf(LocalDate.now().plusMonths(1).toString()) }
    var showAddObligation by remember { mutableStateOf(false) }
    var obligationTitle by remember { mutableStateOf("") }
    var obligationAmount by remember { mutableStateOf("") }
    var obligationDue by remember { mutableStateOf(LocalDate.now().plusDays(7).toString()) }
    var obligationKind by remember { mutableStateOf(FinancialObligationKind.LOAN_EMI) }

    if (showAddObligation) {
        val selectableKinds = listOf(
            FinancialObligationKind.LOAN_EMI,
            FinancialObligationKind.CREDIT_CARD_PAYMENT,
            FinancialObligationKind.UTILITY_BILL,
            FinancialObligationKind.INSURANCE_PREMIUM,
            FinancialObligationKind.OTHER,
        )
        AlertDialog(
            onDismissRequest = { showAddObligation = false },
            title = { Text("Add bill or EMI reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Type", style = MaterialTheme.typography.labelLarge)
                    CashFlowChipGroup(
                        options = selectableKinds,
                        selectedPredicate = { it == obligationKind },
                        onToggle = { obligationKind = it },
                        label = { it.displayLabel() },
                        layout = CashFlowChipLayout.Scroll,
                    )
                    OutlinedTextField(
                        value = obligationTitle,
                        onValueChange = { obligationTitle = it },
                        label = { Text("Title (e.g. HDFC Card, Home Loan EMI)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = obligationAmount,
                        onValueChange = { obligationAmount = it },
                        label = { Text("Amount") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CashFlowDatePickerField(
                        isoDate = obligationDue,
                        onIsoDateSelected = { obligationDue = it },
                        label = "Due date",
                        allowFutureDates = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        obligationsViewModel.addObligation(
                            title = obligationTitle,
                            amountInput = obligationAmount,
                            dueDateLocal = obligationDue,
                            kind = obligationKind,
                        )
                        obligationTitle = ""
                        obligationAmount = ""
                        obligationDue = LocalDate.now().plusDays(7).toString()
                        obligationKind = FinancialObligationKind.LOAN_EMI
                        showAddObligation = false
                    },
                    enabled = obligationTitle.trim().length >= 2 && obligationAmount.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddObligation = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    FeatureShellScreen(
        title = "Subscriptions",
        isLoading = state.isLoading || obligationsState.isLoading,
        loadingMessage = "Loading subscriptions & dues...",
        onLockVault = onLockVault,
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            CashFlowSingleLineText(
                                text = "Monthly",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                allowEllipsis = true,
                            )
                            MoneyText(
                                money = state.portfolioSummary.monthlyNormalizedTotal,
                                style = MaterialTheme.typography.headlineSmall,
                                colorOverride = MaterialTheme.colorScheme.onPrimaryContainer,
                                allowEllipsis = true,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                            CashFlowSingleLineText(
                                text = "Yearly",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                allowEllipsis = true,
                                textAlign = TextAlign.End,
                            )
                            MoneyText(
                                money = state.portfolioSummary.yearlyNormalizedTotal,
                                style = MaterialTheme.typography.titleLarge,
                                colorOverride = MaterialTheme.colorScheme.onPrimaryContainer,
                                allowEllipsis = true,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                    Text(
                        text = "${state.portfolioSummary.activeCount} active • ${state.portfolioSummary.pausedCount} paused • ${state.portfolioSummary.cancelledCount} cancelled",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.weight(1f)) {
                    Text(if (showAddForm) "Close" else "+ Add")
                }
                OutlinedButton(onClick = viewModel::scanTransactions, modifier = Modifier.weight(1f)) {
                    Text("Find bills")
                }
            }
        }

        state.statusMessage?.let { msg ->
            item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(msg, modifier = Modifier.padding(12.dp))
                }
            }
        }
        obligationsState.statusMessage?.let { msg ->
            item(key = "obligation_status") {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(msg, modifier = Modifier.padding(12.dp))
                }
            }
        }

        item(key = "obligations_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Financial obligations (${obligationsState.upcoming.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { showAddObligation = true }) {
                    Text("+ Add")
                }
            }
        }
        if (obligationsState.upcoming.isEmpty()) {
            item(key = "obligations_empty") {
                Text(
                    text = "Track one-off bills, EMIs, and premiums due soon.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(
                items = obligationsState.upcoming,
                key = { "obl_${it.id}" },
                contentType = { "obligation_row" },
            ) { obligation ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(obligation.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${obligation.kind.displayLabel()} • Due ${CashFlowDateFormatter.formatDisplay(obligation.dueDateLocal)} • ${obligation.status.name.lowercase().replaceFirstChar { it.uppercaseChar() }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            MoneyText(
                                money = obligation.amount,
                                style = MaterialTheme.typography.titleSmall,
                                allowEllipsis = true,
                                textAlign = TextAlign.End,
                            )
                            TextButton(onClick = { obligationsViewModel.markPaid(obligation.id) }) {
                                Text("Paid")
                            }
                        }
                    }
                }
            }
        }

        if (showAddForm) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Add subscription", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("Service name (e.g. Netflix, Wi-Fi)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = amountInput,
                            onValueChange = { amountInput = it },
                            label = { Text("Amount") },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                BillingCycle.MONTHLY,
                                BillingCycle.QUARTERLY,
                                BillingCycle.HALF_YEARLY,
                                BillingCycle.ANNUAL,
                                BillingCycle.CUSTOM_DAYS,
                            ).forEach { cycle ->
                                FilterChip(
                                    selected = cycleInput == cycle,
                                    onClick = { cycleInput = cycle },
                                    label = { Text(cycle.displayLabel()) },
                                )
                            }
                        }
                        if (cycleInput == BillingCycle.CUSTOM_DAYS) {
                            OutlinedTextField(
                                value = customDaysInput,
                                onValueChange = { customDaysInput = it },
                                label = { Text("Repeats every (days)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        CashFlowDatePickerField(
                            isoDate = nextDueInput,
                            onIsoDateSelected = { nextDueInput = it },
                            label = "Next due date",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                viewModel.createManual(
                                    name = nameInput,
                                    amountInput = amountInput,
                                    cycle = cycleInput,
                                    customDays = customDaysInput.toIntOrNull(),
                                    nextDueDate = nextDueInput,
                                )
                                nameInput = ""
                                amountInput = ""
                                showAddForm = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save subscription")
                        }
                    }
                }
            }
        }

        if (state.pendingCandidates.isNotEmpty()) {
            item {
                Text(
                    text = "Detected Recurring Candidates (${state.pendingCandidates.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(
                items = state.pendingCandidates,
                key = { it.id },
                contentType = { "candidate_pattern_card" },
            ) { pattern ->
                CandidatePatternCard(
                    pattern = pattern,
                    onApprove = { viewModel.approveCandidate(pattern) },
                    onDismiss = { viewModel.dismissCandidate(pattern) },
                )
            }
        }

        if (state.upcomingPayments.isNotEmpty()) {
            item(key = "upcoming_subs_header", contentType = "section_header") {
                Text("Upcoming Payments", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(
                items = state.upcomingPayments,
                key = { "upcoming_${it.id}" },
                contentType = { "subscription_row" },
            ) { sub ->
                SubscriptionRowCard(sub = sub, onClick = { onOpenDetail(sub.id) })
            }
        }

        if (state.activeSubscriptions.isEmpty() && state.pausedSubscriptions.isEmpty() &&
            state.cancelledSubscriptions.isEmpty() && state.pendingCandidates.isEmpty()
        ) {
            item(key = "subs_empty_view", contentType = "empty_view") {
                CashFlowEmptyView(
                    title = "No tracked subscriptions yet",
                    subtitle = "Scan your local transactions to detect recurring payments or add one manually.",
                    actionLabel = "Scan Transactions",
                    onAction = viewModel::scanTransactions,
                )
            }
        }

        if (state.pausedSubscriptions.isNotEmpty()) {
            item(key = "paused_subs_header", contentType = "section_header") {
                Text("Paused (${state.pausedSubscriptions.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(
                items = state.pausedSubscriptions,
                key = { it.id },
                contentType = { "subscription_row" },
            ) { sub ->
                SubscriptionRowCard(sub = sub, onClick = { onOpenDetail(sub.id) })
            }
        }

        if (state.cancelledSubscriptions.isNotEmpty()) {
            item(key = "cancelled_subs_header", contentType = "section_header") {
                Text("Cancelled (${state.cancelledSubscriptions.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(
                items = state.cancelledSubscriptions,
                key = { it.id },
                contentType = { "subscription_row" },
            ) { sub ->
                SubscriptionRowCard(sub = sub, onClick = { onOpenDetail(sub.id) })
            }
        }
    }
}

@Composable
private fun CandidatePatternCard(
    pattern: RecurringPaymentPattern,
    onApprove: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pattern.normalizedDescriptor.replaceFirstChar { it.uppercaseChar() },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        text = "${pattern.detectedCadence.displayLabel()} • ${pattern.occurrenceCount} payments • Next: ${CashFlowDateFormatter.formatDisplay(pattern.nextExpectedDateLocal)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                MoneyText(
                    money = Money(pattern.expectedAmountMinor, CurrencyCode.INR),
                    style = MaterialTheme.typography.titleMedium,
                    colorOverride = MaterialTheme.colorScheme.onTertiaryContainer,
                    allowEllipsis = true,
                    textAlign = TextAlign.End,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onApprove, modifier = Modifier.weight(1f)) {
                    Text("Approve")
                }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Not a Subscription")
                }
            }
        }
    }
}

@Composable
private fun SubscriptionRowCard(sub: Subscription, onClick: () -> Unit) {
    CashFlowListSurface(
        onClick = onClick,
        variant = CashFlowSurfaceVariant.Dense,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CashFlowSingleLineText(
                    text = sub.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    allowEllipsis = true,
                )
                CashFlowSingleLineText(
                    text = "${sub.billingCycle.displayLabel()} • Next: ${CashFlowDateFormatter.formatDisplay(sub.nextDueDateLocal)} • ${sub.status.displayLabel()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    allowEllipsis = true,
                )
            }
            MoneyText(
                money = sub.amount,
                style = MaterialTheme.typography.titleMedium,
                allowEllipsis = true,
                textAlign = TextAlign.End,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionDetailScreen(
    subscriptionId: String,
    onBack: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    viewModel: SubscriptionDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(subscriptionId) {
        viewModel.load(subscriptionId)
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete subscription?") },
            text = { Text("Linked transactions will remain intact in your ledger.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }

    val sub = state.subscription
    var editName by remember(sub?.id, sub?.updatedAtEpochMs) { mutableStateOf(sub?.name.orEmpty()) }
    var editAmount by remember(sub?.id, sub?.updatedAtEpochMs) {
        mutableStateOf(sub?.amount?.toBigDecimal()?.toPlainString().orEmpty())
    }
    var editNextDue by remember(sub?.id, sub?.updatedAtEpochMs) { mutableStateOf(sub?.nextDueDateLocal.orEmpty()) }
    var editReminderDays by remember(sub?.id, sub?.updatedAtEpochMs) { mutableStateOf(sub?.reminderDaysBefore ?: 3) }
    var editRemindersEnabled by remember(sub?.id, sub?.updatedAtEpochMs) { mutableStateOf(sub?.remindersEnabled ?: true) }
    var editNotes by remember(sub?.id, sub?.updatedAtEpochMs) { mutableStateOf(sub?.notes.orEmpty()) }

    FeatureShellScreen(
        title = sub?.name ?: "Subscription",
        onBack = onBack,
    ) {
        if (!state.isLoading && sub == null) {
            item {
                CashFlowEmptyView(
                    title = "Subscription not found",
                    subtitle = "This subscription may have been deleted.",
                    actionLabel = "Back",
                    onAction = onBack,
                )
            }
            return@FeatureShellScreen
        }

        if (sub != null) {

            state.statusMessage?.let { msg ->
                item {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(msg, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(modifier = Modifier.padding(CashFlowTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(sub.billingCycle.displayLabel(), style = MaterialTheme.typography.labelLarge)
                        Text(sub.amount.formatDisplay(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Next bill: ${CashFlowDateFormatter.formatDisplay(sub.nextDueDateLocal)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Status", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubscriptionStatus.entries.forEach { st ->
                            FilterChip(
                                selected = sub.status == st,
                                onClick = { viewModel.changeStatus(st) },
                                label = { Text(st.displayLabel()) },
                            )
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Edit subscription", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text("Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editAmount,
                            onValueChange = { editAmount = it },
                            label = { Text("Amount") },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        CashFlowDatePickerField(
                            isoDate = editNextDue,
                            onIsoDateSelected = { editNextDue = it },
                            label = "Next due date",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Upcoming payment reminders", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = editRemindersEnabled, onCheckedChange = { editRemindersEnabled = it })
                        }
                        if (editRemindersEnabled) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1, 3, 7).forEach { days ->
                                    FilterChip(
                                        selected = editReminderDays == days,
                                        onClick = { editReminderDays = days },
                                        label = { Text("$days day${if (days > 1) "s" else ""} before") },
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = editNotes,
                            onValueChange = { editNotes = it },
                            label = { Text("Notes") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.saveEdits(
                                        name = editName,
                                        amountInput = editAmount,
                                        cycle = sub.billingCycle,
                                        customIntervalDays = sub.customIntervalDays,
                                        nextDueDate = editNextDue,
                                        reminderDaysBefore = editReminderDays,
                                        remindersEnabled = editRemindersEnabled,
                                        notes = editNotes,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Save Changes")
                            }
                            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Past payments (${state.linkedPayments.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (state.linkedPayments.isEmpty()) {
                item {
                    Text(
                        text = "No past payments linked yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.linkedPayments, key = { it.id }, contentType = { "linked_payment_row" }) { txn ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTransaction(txn.id) },
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(CashFlowDateFormatter.formatDisplay(txn.localDate), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = Money(txn.amountMinor, txn.currency).formatDisplay(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

fun BillingCycle.displayLabel(): String = when (this) {
    BillingCycle.WEEKLY -> "Weekly"
    BillingCycle.MONTHLY -> "Monthly"
    BillingCycle.QUARTERLY -> "Quarterly"
    BillingCycle.HALF_YEARLY -> "Half-Yearly"
    BillingCycle.ANNUAL -> "Annual"
    BillingCycle.CUSTOM_DAYS -> "Custom"
}

private fun SubscriptionStatus.displayLabel(): String = when (this) {
    SubscriptionStatus.ACTIVE -> "Active"
    SubscriptionStatus.PAUSED -> "Paused"
    SubscriptionStatus.CANCELLED -> "Cancelled"
}

private fun FinancialObligationKind.displayLabel(): String = when (this) {
    FinancialObligationKind.LOAN_EMI -> "Loan EMI"
    FinancialObligationKind.CREDIT_CARD_PAYMENT -> "Credit Card Bill"
    FinancialObligationKind.UTILITY_BILL -> "Utility Bill"
    FinancialObligationKind.INSURANCE_PREMIUM -> "Insurance"
    FinancialObligationKind.SUBSCRIPTION_RENEWAL -> "Subscription"
    FinancialObligationKind.OTHER -> "Other"
}
