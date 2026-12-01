package com.cashflow.feature.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.intelligence.LearningEligibility
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.core.money.Money
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute

fun NavGraphBuilder.transactionsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    onLockVault: () -> Unit,
) {
    composable<CashFlowRoute.TransactionList> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.TransactionList>()
        TransactionListScreen(
            initialSearchQuery = args.filterQuery,
            onLockVault = onLockVault,
            onNavigate = onNavigate,
        )
    }
    composable<CashFlowRoute.TransactionDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.TransactionDetail>()
        TransactionDetailScreen(
            transactionId = args.transactionId,
            onBack = onBack,
            onEdit = { onNavigate(CashFlowRoute.EditTransaction(args.transactionId)) },
            onOpenLinked = { linkedId -> onNavigate(CashFlowRoute.TransactionDetail(linkedId)) },
        )
    }
    composable<CashFlowRoute.AddTransaction> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.AddTransaction>()
        AddEditTransactionScreen(
            editingTransactionId = null,
            prefillAccountId = args.prefillAccountId,
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.EditTransaction> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.EditTransaction>()
        AddEditTransactionScreen(
            editingTransactionId = args.transactionId,
            prefillAccountId = null,
            onBack = onBack,
        )
    }
    composable<CashFlowRoute.CategoryManagement> {
        CategoryManagementScreen(onBack = onBack)
    }
    composable<CashFlowRoute.MerchantManagement> {
        MerchantManagementScreen(onBack = onBack)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionListScreen(
    initialSearchQuery: String?,
    onLockVault: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    viewModel: TransactionListViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var searchText by remember { mutableStateOf(initialSearchQuery.orEmpty()) }
    var fromDateText by remember { mutableStateOf("") }
    var toDateText by remember { mutableStateOf("") }
    var minAmountText by remember { mutableStateOf("") }
    var maxAmountText by remember { mutableStateOf("") }

    LaunchedEffect(initialSearchQuery) {
        if (!initialSearchQuery.isNullOrBlank()) {
            viewModel.setSearchQuery(initialSearchQuery)
        }
    }

    FeatureShellScreen(
        title = "Transactions",
        subtitle = "Encrypted local ledger with date grouping, multi-facet filters, and duplicate guards.",
        badgeLabel = "${state.groupedTransactions.sumOf { it.transactions.size }} Records",
        onLockVault = onLockVault,
    ) {
        if (state.pendingClarificationCount > 0) {
            item {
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
                                text = "${state.pendingClarificationCount} Pending Clarifications",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = "Tap to review uncertain transactions",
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

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = {
                        searchText = it
                        viewModel.setSearchQuery(it)
                    },
                    label = { Text("Search merchant, note, ref") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { onNavigate(CashFlowRoute.AddTransaction()) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("+ Add", maxLines = 1)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = viewModel::toggleFiltersExpanded,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        if (state.activeFilterCount > 0) {
                            "Filters (${state.activeFilterCount})"
                        } else {
                            "Filters"
                        },
                    )
                }
                if (state.activeFilterCount > 0 || searchText.isNotBlank()) {
                    TextButton(
                        onClick = {
                            searchText = ""
                            fromDateText = ""
                            toDateText = ""
                            minAmountText = ""
                            maxAmountText = ""
                            viewModel.clearAllFilters()
                        },
                    ) {
                        Text("Clear all")
                    }
                }
            }
        }

        if (state.filtersExpanded) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Status", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VerificationStatus.entries.forEach { status ->
                                FilterChip(
                                    selected = status in state.filter.verificationStatuses,
                                    onClick = { viewModel.toggleVerificationStatus(status) },
                                    label = { Text(status.displayLabel()) },
                                )
                            }
                        }

                        Text("Type", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                TransactionType.EXPENSE,
                                TransactionType.INCOME,
                                TransactionType.INTERNAL_TRANSFER,
                                TransactionType.CREDIT_CARD_PAYMENT,
                                TransactionType.REFUND,
                                TransactionType.EMI,
                            ).forEach { type ->
                                FilterChip(
                                    selected = type in state.filter.transactionTypes,
                                    onClick = { viewModel.toggleTransactionType(type) },
                                    label = { Text(type.name.replace('_', ' ')) },
                                )
                            }
                        }

                        if (state.accounts.isNotEmpty()) {
                            Text("Account", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.accounts.forEach { acc ->
                                    FilterChip(
                                        selected = state.filter.accountId == acc.id,
                                        onClick = {
                                            viewModel.selectAccount(if (state.filter.accountId == acc.id) null else acc.id)
                                        },
                                        label = { Text(acc.name) },
                                    )
                                }
                            }
                        }

                        if (state.categories.isNotEmpty()) {
                            Text("Category", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.categories.take(10).forEach { cat ->
                                    FilterChip(
                                        selected = state.filter.categoryId == cat.id,
                                        onClick = {
                                            viewModel.selectCategory(if (state.filter.categoryId == cat.id) null else cat.id)
                                        },
                                        label = { Text(cat.name) },
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = fromDateText,
                                onValueChange = {
                                    fromDateText = it
                                    viewModel.setDateRange(it, toDateText)
                                },
                                label = { Text("From YYYY-MM-DD") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = toDateText,
                                onValueChange = {
                                    toDateText = it
                                    viewModel.setDateRange(fromDateText, it)
                                },
                                label = { Text("To YYYY-MM-DD") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = minAmountText,
                                onValueChange = {
                                    minAmountText = it
                                    viewModel.setAmountBounds(it, maxAmountText)
                                },
                                label = { Text("Min Amount") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = maxAmountText,
                                onValueChange = {
                                    maxAmountText = it
                                    viewModel.setAmountBounds(minAmountText, it)
                                },
                                label = { Text("Max Amount") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        if (state.groupedTransactions.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "No matching transactions",
                    subtitle = "Transactions parsed from SMS or entered manually will appear here.",
                    actionLabel = "Add Transaction",
                    onAction = { onNavigate(CashFlowRoute.AddTransaction()) },
                )
            }
        } else {
            state.groupedTransactions.forEach { group ->
                item(key = "header_${group.localDate}", contentType = "date_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatReadableDateHeader(group.localDate),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${group.transactions.size} ${if (group.transactions.size == 1) "entry" else "entries"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(
                    items = group.transactions,
                    key = { it.id },
                    contentType = { "transaction_row" },
                ) { txn ->
                    TransactionRowCard(
                        txn = txn,
                        accountName = state.accountsById[txn.accountId]?.name ?: "Account",
                        categoryName = txn.categoryId?.let { state.categoriesById[it]?.name } ?: "Uncategorized",
                        isPossibleDuplicate = txn.id in state.possibleDuplicateIds,
                        onClick = { onNavigate(CashFlowRoute.TransactionDetail(txn.id)) },
                    )
                }
            }
        }
    }
}

private val DATE_HEADER_FORMATTER = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)

internal fun formatReadableDateHeader(localDateIso: String): String =
    runCatching { java.time.LocalDate.parse(localDateIso).format(DATE_HEADER_FORMATTER) }
        .getOrElse { localDateIso }

@Composable
private fun TransactionRowCard(
    txn: FinancialTransaction,
    accountName: String,
    categoryName: String,
    isPossibleDuplicate: Boolean,
    onClick: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    val sign = if (txn.direction == TransactionDirection.CREDIT) "+" else "-"
    val formatted = "$sign${Money(txn.amountMinor, txn.currency).formatDisplay()}"
    val title = txn.recipientName ?: txn.rawMerchantText ?: categoryName
    val amountColor = when {
        txn.isExcludedFromTotals || txn.verificationStatus == VerificationStatus.IGNORED ->
            MaterialTheme.colorScheme.onSurfaceVariant
        txn.direction == TransactionDirection.CREDIT -> semantics.income
        else -> semantics.expense
    }
    val (statusContainer, statusContent) = when (txn.verificationStatus) {
        VerificationStatus.USER_VERIFIED -> semantics.securityVerifiedContainer to semantics.securityVerified
        VerificationStatus.PENDING_CLARIFICATION -> semantics.pendingContainer to semantics.pending
        VerificationStatus.MANUALLY_ENTERED -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        VerificationStatus.IGNORED -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        VerificationStatus.AUTO_CATEGORIZED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$categoryName • $accountName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                    fontWeight = FontWeight.Bold,
                    color = amountColor,
                    maxLines = 1,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusBadgeChip(
                    label = txn.verificationStatus.displayLabel(),
                    containerColor = statusContainer,
                    contentColor = statusContent,
                )
                if (isPossibleDuplicate) {
                    StatusBadgeChip(
                        label = "Possible duplicate",
                        containerColor = semantics.warningContainer,
                        contentColor = semantics.warning,
                    )
                }
                if (txn.isExcludedFromTotals) {
                    StatusBadgeChip(
                        label = "Excluded from totals",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadgeChip(
    label: String,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(
        color = containerColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun TransactionDetailScreen(
    transactionId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenLinked: (String) -> Unit,
    viewModel: TransactionDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(transactionId) {
        viewModel.load(transactionId)
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete transaction?") },
            text = { Text("This removes the transaction and adjusts the account's calculated balance.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteCurrent()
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

    FeatureShellScreen(
        title = "Transaction Details",
        subtitle = "Encrypted ledger record with verification status and audit trail.",
        badgeLabel = state.transaction?.verificationStatus?.displayLabel() ?: "Details",
        onBack = onBack,
    ) {
        val txn = state.transaction
        if (!state.isLoading && txn == null) {
            item {
                CashFlowEmptyView(
                    title = "Transaction not found",
                    subtitle = "This record may have been deleted.",
                    actionLabel = "Go Back",
                    onAction = onBack,
                )
            }
            return@FeatureShellScreen
        }

        if (txn != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = txn.transactionType.name.replace('_', ' '),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = Money(txn.amountMinor, txn.currency).formatDisplay(),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "${txn.verificationStatus.displayLabel()} • Confidence ${txn.confidenceScore}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DetailLine("Date", txn.localDate)
                        DetailLine("Account", state.account?.name ?: txn.accountId)
                        DetailLine("Category", state.category?.name ?: "Uncategorized")
                        DetailLine("Merchant / Recipient", state.merchant?.canonicalName ?: txn.recipientName ?: txn.rawMerchantText ?: "—")
                        txn.recipientUpiVpa?.let { DetailLine("UPI VPA", it) }
                        txn.referenceNumber?.let { DetailLine("Reference / UTR", it) }
                        txn.description?.let { DetailLine("Description", it) }
                        DetailLine("Source", txn.sourceType.name.replace('_', ' '))
                        if (txn.isExcludedFromTotals) {
                            DetailLine("Totals Impact", "Excluded (prevents double counting)")
                        }
                    }
                }
            }

            state.linkedTransaction?.let { linked ->
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenLinked(linked.id) },
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Column(modifier = Modifier.padding(CashFlowTheme.spacing.md)) {
                            Text("Paired Counterparty Transaction", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${linked.transactionType.name.replace('_', ' ')} • ${Money(linked.amountMinor, linked.currency).formatDisplay()} (${state.counterpartyAccount?.name ?: linked.accountId})",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            state.sourceSms?.let { sms ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Column(
                            modifier = Modifier.padding(CashFlowTheme.spacing.md),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Redacted SMS Audit Source", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            DetailLine("Sender", sms.senderAddress)
                            sms.maskedAccountSuffix?.let { DetailLine("Masked Suffix", "••••$it") }
                            Text(
                                text = sms.redactedSnippet ?: "Snippet purged per retention settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onEdit, modifier = Modifier.weight(1f)) {
                        Text("Edit Transaction")
                    }
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddEditTransactionScreen(
    editingTransactionId: String?,
    prefillAccountId: String?,
    onBack: () -> Unit,
    viewModel: AddEditTransactionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(editingTransactionId, prefillAccountId) {
        if (editingTransactionId != null) {
            viewModel.initForEdit(editingTransactionId)
        } else {
            viewModel.initForAdd(prefillAccountId)
        }
    }
    LaunchedEffect(state.savedTransactionId) {
        if (state.savedTransactionId != null) onBack()
    }

    FeatureShellScreen(
        title = if (state.isEditMode) "Edit Transaction" else "Add Transaction",
        subtitle = "Decimal-safe minor-unit currency entry with local validation.",
        badgeLabel = if (state.isEditMode) "User Verified on Save" else "Manual Entry",
        onBack = onBack,
    ) {
        state.errorMessage?.let { error ->
            item {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.amountInput,
                onValueChange = viewModel::updateAmount,
                label = { Text("Amount (e.g. 350.00)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Transaction Type", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        TransactionType.EXPENSE,
                        TransactionType.INCOME,
                        TransactionType.INTERNAL_TRANSFER,
                        TransactionType.CREDIT_CARD_PAYMENT,
                        TransactionType.EMI,
                        TransactionType.INVESTMENT,
                        TransactionType.REFUND,
                    ).forEach { type ->
                        FilterChip(
                            selected = state.transactionType == type,
                            onClick = { viewModel.selectType(type) },
                            label = { Text(type.name.replace('_', ' ')) },
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Account", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.accounts.forEach { acc ->
                        FilterChip(
                            selected = state.selectedAccountId == acc.id,
                            onClick = { viewModel.selectAccount(acc.id) },
                            label = { Text(acc.name) },
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Category", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.categories.forEach { cat ->
                        FilterChip(
                            selected = state.selectedCategoryId == cat.id,
                            onClick = { viewModel.selectCategory(cat.id) },
                            label = { Text(cat.name) },
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.localDate,
                    onValueChange = viewModel::updateDate,
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.merchantOrRecipient,
                    onValueChange = viewModel::updateMerchant,
                    label = { Text("Merchant / Recipient") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.description,
                    onValueChange = viewModel::updateDescription,
                    label = { Text("Description / Notes") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.referenceNumber,
                    onValueChange = viewModel::updateReference,
                    label = { Text("Reference / UTR (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            val blocked = state.learningEligibility is LearningEligibility.BlockedAggregator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Remember local merchant rule", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (blocked) {
                            "Disabled for payment aggregators to prevent over-generalization"
                        } else {
                            "Apply this category to future matching transactions locally"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.rememberMerchantRule && !blocked,
                    onCheckedChange = viewModel::setRememberRule,
                    enabled = !blocked,
                )
            }
        }

        item {
            Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.isEditMode) "Save Changes" else "Save Transaction")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryManagementScreen(
    onBack: () -> Unit,
    viewModel: CategoryManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var newName by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf(CategoryKind.EXPENSE) }

    FeatureShellScreen(
        title = "Category Management",
        subtitle = "Create, rename, and remove custom transaction categories.",
        badgeLabel = "${state.categories.size} Categories",
        onBack = onBack,
    ) {
        state.statusMessage?.let { msg ->
            item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(msg, modifier = Modifier.padding(12.dp))
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Add Custom Category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Category Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(CategoryKind.EXPENSE, CategoryKind.INCOME, CategoryKind.TRANSFER).forEach { kind ->
                            FilterChip(
                                selected = selectedKind == kind,
                                onClick = { selectedKind = kind },
                                label = { Text(kind.name) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.createCategory(newName, selectedKind)
                            newName = ""
                        },
                        enabled = newName.trim().length >= 2,
                    ) {
                        Text("Create Category")
                    }
                }
            }
        }

        items(state.categories, key = { it.id }, contentType = { "category_row" }) { cat ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cat.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${cat.kind.name} • ${if (cat.isSystemDefault) "System" else "Custom"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!cat.isSystemDefault) {
                        TextButton(onClick = { viewModel.deleteCustomCategory(cat.id) }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MerchantManagementScreen(
    onBack: () -> Unit,
    viewModel: MerchantManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var rulePattern by remember { mutableStateOf("") }
    var ruleField by remember { mutableStateOf(MerchantRuleMatchField.MERCHANT_NORMALIZED) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }

    FeatureShellScreen(
        title = "Merchants & Local Rules",
        subtitle = "Inspect seeded & learned merchants, aliases, and deterministic local rules.",
        badgeLabel = "${state.rules.size} Rules • ${state.merchants.size} Merchants",
        onBack = onBack,
    ) {
        state.statusMessage?.let { msg ->
            item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(msg, modifier = Modifier.padding(12.dp))
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Create Local Rule", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = rulePattern,
                        onValueChange = { rulePattern = it },
                        label = { Text("Merchant or UPI VPA pattern") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MerchantRuleMatchField.MERCHANT_NORMALIZED, MerchantRuleMatchField.UPI_VPA).forEach { field ->
                            FilterChip(
                                selected = ruleField == field,
                                onClick = { ruleField = field },
                                label = { Text(field.name.replace('_', ' ')) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.categoriesById.values.take(8).forEach { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = { Text(cat.name) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.createRule(rulePattern, ruleField, selectedCategoryId)
                            rulePattern = ""
                        },
                        enabled = rulePattern.trim().length >= 2,
                    ) {
                        Text("Save Rule")
                    }
                }
            }
        }

        item {
            Text("Learned & Custom Rules (${state.rules.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        items(state.rules, key = { it.id }, contentType = { "merchant_rule_row" }) { rule ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.ruleName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${rule.matchField.name}: '${rule.matchPattern}' -> ${state.categoriesById[rule.targetCategoryId]?.name ?: "Unassigned"} (${rule.hitCount} hits)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = rule.isEnabled, onCheckedChange = { viewModel.toggleRule(rule, it) })
                    TextButton(onClick = { viewModel.deleteRule(rule.id) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Merchants (${state.merchants.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        items(state.merchants, key = { it.id }, contentType = { "merchant_row" }) { merch ->
            val aliases = state.aliasesByMerchantId[merch.id].orEmpty().joinToString(", ") { it.normalizedAlias }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = merch.canonicalName + if (merch.isAggregator) " (Aggregator — guarded)" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = (state.categoriesById[merch.defaultCategoryId]?.name ?: "No default category") +
                            if (aliases.isNotEmpty()) " • Aliases: $aliases" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun VerificationStatus.displayLabel(): String = when (this) {
    VerificationStatus.AUTO_CATEGORIZED -> "Automatically categorised"
    VerificationStatus.USER_VERIFIED -> "User verified"
    VerificationStatus.PENDING_CLARIFICATION -> "Pending clarification"
    VerificationStatus.MANUALLY_ENTERED -> "Manually entered"
    VerificationStatus.IGNORED -> "Ignored"
}
