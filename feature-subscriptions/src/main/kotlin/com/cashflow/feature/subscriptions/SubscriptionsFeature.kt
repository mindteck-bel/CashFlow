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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.model.BillingCycle
import com.cashflow.core.model.RecurringPaymentPattern
import com.cashflow.core.model.Subscription
import com.cashflow.core.model.SubscriptionStatus
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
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
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddForm by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var cycleInput by remember { mutableStateOf(BillingCycle.MONTHLY) }
    var customDaysInput by remember { mutableStateOf("28") }
    var nextDueInput by remember { mutableStateOf(LocalDate.now().plusMonths(1).toString()) }

    FeatureShellScreen(
        title = "Subscriptions",
        subtitle = "Deterministic recurring detection with mandatory user approval.",
        badgeLabel = "${state.portfolioSummary.activeCount} Active",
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
                    Text(
                        text = "Active Recurring Commitment",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Monthly Normalized", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = state.portfolioSummary.monthlyNormalizedTotal.formatDisplay(),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Yearly Normalized", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = state.portfolioSummary.yearlyNormalizedTotal.formatDisplay(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Text(
                        text = "${state.portfolioSummary.activeCount} active • ${state.portfolioSummary.pausedCount} paused • ${state.portfolioSummary.cancelledCount} cancelled (paused & cancelled excluded)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.weight(1f)) {
                    Text(if (showAddForm) "Close Form" else "+ Add Subscription")
                }
                OutlinedButton(onClick = viewModel::scanTransactions, modifier = Modifier.weight(1f)) {
                    Text("Scan Recurring")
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
                        Text("New Manual Subscription", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("Service Name (e.g. Netflix)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = amountInput,
                            onValueChange = { amountInput = it },
                            label = { Text("Amount (e.g. 649.00)") },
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
                                label = { Text("Custom Interval (days)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedTextField(
                            value = nextDueInput,
                            onValueChange = { nextDueInput = it },
                            label = { Text("Next Due Date (YYYY-MM-DD)") },
                            singleLine = true,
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
                            Text("Save Subscription")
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
                        text = "${pattern.detectedCadence.displayLabel()} (every ~${pattern.intervalDaysMedian}d) • ${pattern.occurrenceCount} payments • Next: ${pattern.nextExpectedDateLocal}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                Text(
                    text = Money(pattern.expectedAmountMinor, CurrencyCode.INR).formatDisplay(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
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
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CashFlowTheme.spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(sub.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${sub.billingCycle.displayLabel()} • Next: ${sub.nextDueDateLocal} • ${sub.status.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = sub.amount.formatDisplay(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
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
        title = sub?.name ?: "Subscription Details",
        subtitle = "Schedule, reminders, status controls, and linked payment history.",
        badgeLabel = sub?.status?.name ?: "Details",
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
                        Text("Next Expected Payment: ${sub.nextDueDateLocal}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Lifecycle State", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubscriptionStatus.entries.forEach { st ->
                            FilterChip(
                                selected = sub.status == st,
                                onClick = { viewModel.changeStatus(st) },
                                label = { Text(st.name) },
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
                        Text("Edit & Reminder Configuration", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editNextDue,
                            onValueChange = { editNextDue = it },
                            label = { Text("Next Due Date (YYYY-MM-DD)") },
                            singleLine = true,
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
                    text = "Linked Payment History (${state.linkedPayments.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (state.linkedPayments.isEmpty()) {
                item {
                    Text(
                        text = "No historical transactions linked yet.",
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
                            Text(txn.localDate, style = MaterialTheme.typography.bodyMedium)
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
