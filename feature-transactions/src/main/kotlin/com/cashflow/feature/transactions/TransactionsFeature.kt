package com.cashflow.feature.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.cashflow.core.intelligence.UpiAppAttribution
import com.cashflow.core.ui.branding.InstitutionBrandIcon
import com.cashflow.core.model.CategoryKind
import com.cashflow.core.model.FinancialTransaction
import com.cashflow.core.model.MerchantRuleMatchField
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.model.TransactionQuickFilter
import com.cashflow.core.model.TransactionSourceType
import com.cashflow.core.model.TransactionType
import com.cashflow.core.model.VerificationStatus
import com.cashflow.feature.transactions.domain.TransactionExportFormat
import com.cashflow.feature.transactions.domain.TransactionExportResult
import com.cashflow.feature.transactions.domain.TransactionExportScope
import com.cashflow.core.money.Money
import com.cashflow.core.time.CashFlowDateFormatter
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.ui.text.style.TextAlign
import com.cashflow.core.designsystem.components.CashFlowListSurface
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.components.CashFlowStatusBadge
import com.cashflow.core.designsystem.components.CashFlowSurfaceVariant
import com.cashflow.core.ui.components.CashFlowCompactSelectField
import com.cashflow.core.ui.components.MoneySentiment
import com.cashflow.core.ui.components.MoneyText
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.CashFlowHorizontalFilterRow
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.transactionsSkeleton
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
            initialCategoryId = args.categoryId,
            initialAccountId = args.accountId,
            initialFromLocalDate = args.fromLocalDate,
            initialToLocalDate = args.toLocalDate,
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
    initialCategoryId: String? = null,
    initialAccountId: String? = null,
    initialFromLocalDate: String? = null,
    initialToLocalDate: String? = null,
    onLockVault: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
    viewModel: TransactionListViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var searchText by remember { mutableStateOf(initialSearchQuery.orEmpty()) }
    var fromDateText by remember { mutableStateOf(initialFromLocalDate.orEmpty()) }
    var toDateText by remember { mutableStateOf(initialToLocalDate.orEmpty()) }
    var minAmountText by remember { mutableStateOf("") }
    var maxAmountText by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<TransactionExportResult?>(null) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri: Uri? ->
        val export = pendingExport
        pendingExport = null
        if (uri == null || export == null) {
            if (export != null) {
                viewModel.markExportFailed("Save cancelled")
            }
            return@rememberLauncherForActivityResult
        }
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(export.bytes)
                stream.flush()
            } ?: error("Could not open save location")
            viewModel.markExportSaved(export.recordCount)
        }.onFailure { error ->
            viewModel.markExportFailed(error.message ?: "Failed to write export file")
        }
    }

    LaunchedEffect(
        initialSearchQuery,
        initialCategoryId,
        initialAccountId,
        initialFromLocalDate,
        initialToLocalDate,
    ) {
        viewModel.applyInitialFilter(
            searchQuery = initialSearchQuery,
            categoryId = initialCategoryId,
            accountId = initialAccountId,
            fromLocalDate = initialFromLocalDate,
            toLocalDate = initialToLocalDate,
        )
    }

    FeatureShellScreen(
        title = "Transactions",
        isLoading = state.isLoading,
        loadingMessage = "Loading transactions...",
        loadingContent = { transactionsSkeleton() },
        onLockVault = onLockVault,
        topBarActions = {
            IconButton(onClick = viewModel::openExportSheet) {
                Icon(Icons.Rounded.FileDownload, contentDescription = "Export transactions")
            }
        },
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
                                text = "${state.pendingClarificationCount} need review",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = "Tap to categorize",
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        placeholder = { Text("Search name or note") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    )
                    OutlinedButton(
                        onClick = viewModel::toggleFiltersExpanded,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(
                            text = if (state.activeFilterCount > 0) {
                                "Filters (${state.activeFilterCount})"
                            } else {
                                "Filters"
                            },
                            maxLines = 1,
                        )
                    }
                }
                CashFlowHorizontalFilterRow(
                    options = TransactionQuickFilter.entries,
                    selectedPredicate = { it == state.quickFilter },
                    onToggle = { viewModel.selectQuickFilter(it) },
                    label = { it.label },
                )
                if (state.activeFilterCount > 0 || searchText.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
        }

        if (state.groupedTransactions.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "No transactions yet",
                    subtitle = "Add an entry or turn on notification access to track new alerts.",
                    actionLabel = "Add transaction",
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

    if (state.filtersExpanded) {
        TransactionFiltersSheet(
            state = state,
            fromDateText = fromDateText,
            toDateText = toDateText,
            minAmountText = minAmountText,
            maxAmountText = maxAmountText,
            onFromDate = {
                fromDateText = it
                viewModel.setDateRange(it, toDateText)
            },
            onToDate = {
                toDateText = it
                viewModel.setDateRange(fromDateText, it)
            },
            onMinAmount = {
                minAmountText = it
                viewModel.setAmountBounds(it, maxAmountText)
            },
            onMaxAmount = {
                maxAmountText = it
                viewModel.setAmountBounds(minAmountText, it)
            },
            onDismiss = viewModel::toggleFiltersExpanded,
            viewModel = viewModel,
        )
    }

    if (state.exportSheetVisible) {
        TransactionExportDialog(
            isExporting = state.isExporting,
            statusMessage = state.exportMessage,
            hasActiveFilters = state.activeFilterCount > 0 || searchText.isNotBlank(),
            onDismiss = viewModel::dismissExportSheet,
            onExport = { scope, format, fromDate, toDate ->
                viewModel.prepareExport(
                    scope = scope,
                    format = format,
                    fromLocalDate = fromDate,
                    toLocalDate = toDate,
                    onReady = { result ->
                        pendingExport = result
                        createDocumentLauncher.launch(result.suggestedFileName)
                    },
                    onError = { /* message already on state */ },
                )
            },
        )
    } else if (!state.exportMessage.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = viewModel::clearExportMessage,
            title = { Text("Export") },
            text = { Text(state.exportMessage.orEmpty()) },
            confirmButton = {
                TextButton(onClick = viewModel::clearExportMessage) { Text("OK") }
            },
        )
    }
}

@Composable
private fun TransactionExportDialog(
    isExporting: Boolean,
    statusMessage: String?,
    hasActiveFilters: Boolean,
    onDismiss: () -> Unit,
    onExport: (
        scope: TransactionExportScope,
        format: TransactionExportFormat,
        fromDate: String?,
        toDate: String?,
    ) -> Unit,
) {
    var scope by remember {
        mutableStateOf(
            if (hasActiveFilters) TransactionExportScope.CURRENT_FILTERS else TransactionExportScope.ALL,
        )
    }
    var format by remember { mutableStateOf(TransactionExportFormat.CSV) }
    var allTime by remember { mutableStateOf(true) }
    var fromDate by remember { mutableStateOf("") }
    var toDate by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = { Text("Export transactions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Scope", style = MaterialTheme.typography.labelLarge)
                ExportRadioRow(
                    selected = scope == TransactionExportScope.ALL,
                    label = "All transactions",
                    enabled = !isExporting,
                    onClick = { scope = TransactionExportScope.ALL },
                )
                ExportRadioRow(
                    selected = scope == TransactionExportScope.CURRENT_FILTERS,
                    label = "Currently filtered transactions",
                    enabled = !isExporting,
                    onClick = { scope = TransactionExportScope.CURRENT_FILTERS },
                )

                Text("Date range", style = MaterialTheme.typography.labelLarge)
                ExportRadioRow(
                    selected = allTime,
                    label = "All time",
                    enabled = !isExporting,
                    onClick = { allTime = true },
                )
                ExportRadioRow(
                    selected = !allTime,
                    label = "Custom range",
                    enabled = !isExporting,
                    onClick = { allTime = false },
                )
                if (!allTime) {
                    CashFlowDatePickerField(
                        label = "From",
                        isoDate = fromDate,
                        onIsoDateSelected = { fromDate = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CashFlowDatePickerField(
                        label = "To",
                        isoDate = toDate,
                        onIsoDateSelected = { toDate = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text("Format", style = MaterialTheme.typography.labelLarge)
                ExportRadioRow(
                    selected = format == TransactionExportFormat.CSV,
                    label = "CSV",
                    enabled = !isExporting,
                    onClick = { format = TransactionExportFormat.CSV },
                )
                ExportRadioRow(
                    selected = format == TransactionExportFormat.XLSX,
                    label = "Excel (.xlsx)",
                    enabled = !isExporting,
                    onClick = { format = TransactionExportFormat.XLSX },
                )
                ExportRadioRow(
                    selected = format == TransactionExportFormat.PDF,
                    label = "PDF report",
                    enabled = !isExporting,
                    onClick = { format = TransactionExportFormat.PDF },
                )

                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isExporting,
                onClick = {
                    onExport(
                        scope,
                        format,
                        fromDate.takeUnless { allTime || it.isBlank() },
                        toDate.takeUnless { allTime || it.isBlank() },
                    )
                },
            ) {
                Text(if (isExporting) "Working…" else "Export")
            }
        },
        dismissButton = {
            TextButton(enabled = !isExporting, onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun ExportRadioRow(
    selected: Boolean,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

internal fun formatReadableDateHeader(localDateIso: String): String =
    CashFlowDateFormatter.formatRelativeOrDisplay(localDateIso)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionFiltersSheet(
    state: TransactionListUiState,
    fromDateText: String,
    toDateText: String,
    minAmountText: String,
    maxAmountText: String,
    onFromDate: (String) -> Unit,
    onToDate: (String) -> Unit,
    onMinAmount: (String) -> Unit,
    onMaxAmount: (String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: TransactionListViewModel,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CashFlowTheme.spacing.md)
                .padding(bottom = CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Filters", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Status", style = MaterialTheme.typography.labelLarge)
            CashFlowHorizontalFilterRow(
                options = VerificationStatus.entries,
                selectedPredicate = { it in state.filter.verificationStatuses },
                onToggle = { viewModel.toggleVerificationStatus(it) },
                label = { it.displayLabel() },
            )
            Text("Type", style = MaterialTheme.typography.labelLarge)
            CashFlowHorizontalFilterRow(
                options = listOf(
                    TransactionType.EXPENSE,
                    TransactionType.INCOME,
                    TransactionType.INTERNAL_TRANSFER,
                    TransactionType.CREDIT_CARD_PAYMENT,
                    TransactionType.REFUND,
                    TransactionType.EMI,
                ),
                selectedPredicate = { it in state.filter.transactionTypes },
                onToggle = { viewModel.toggleTransactionType(it) },
                label = { it.displayLabel() },
            )
            if (state.accounts.isNotEmpty()) {
                CashFlowCompactSelectField(
                    label = "Account",
                    selected = state.accounts.firstOrNull { it.id == state.filter.accountId },
                    options = state.accounts,
                    optionLabel = { it.name },
                    onSelected = { viewModel.selectAccount(it.id) },
                    placeholder = "All accounts",
                )
                if (state.filter.accountId != null) {
                    TextButton(onClick = { viewModel.selectAccount(null) }) { Text("Clear account") }
                }
            }
            if (state.categories.isNotEmpty()) {
                CashFlowCompactSelectField(
                    label = "Category",
                    selected = state.categories.firstOrNull { it.id == state.filter.categoryId },
                    options = state.categories,
                    optionLabel = { it.name },
                    onSelected = { viewModel.selectCategory(it.id) },
                    placeholder = "All categories",
                )
                if (state.filter.categoryId != null) {
                    TextButton(onClick = { viewModel.selectCategory(null) }) { Text("Clear category") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CashFlowDatePickerField(
                    isoDate = fromDateText,
                    onIsoDateSelected = onFromDate,
                    label = "From",
                    allowClear = true,
                    allowFutureDates = false,
                    modifier = Modifier.weight(1f),
                )
                CashFlowDatePickerField(
                    isoDate = toDateText,
                    onIsoDateSelected = onToDate,
                    label = "To",
                    allowClear = true,
                    allowFutureDates = false,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minAmountText,
                    onValueChange = onMinAmount,
                    label = { Text("Min amount") },
                    prefix = { Text("₹") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = maxAmountText,
                    onValueChange = onMaxAmount,
                    label = { Text("Max amount") },
                    prefix = { Text("₹") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun TransactionRowCard(
    txn: FinancialTransaction,
    accountName: String,
    categoryName: String,
    isPossibleDuplicate: Boolean,
    onClick: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    val signedMinor = if (txn.direction == TransactionDirection.CREDIT) {
        kotlin.math.abs(txn.amountMinor)
    } else {
        -kotlin.math.abs(txn.amountMinor)
    }
    val title = txn.matchedContactName
        ?: txn.counterpartyName
        ?: txn.recipientName
        ?: txn.rawMerchantText
        ?: categoryName
    val notePreview = txn.userNote?.takeIf { it.isNotBlank() }
        ?: txn.upiNarration?.takeIf { it.isNotBlank() }
    val sentiment = when {
        txn.isExcludedFromTotals || txn.verificationStatus == VerificationStatus.IGNORED -> MoneySentiment.NEUTRAL
        txn.direction == TransactionDirection.CREDIT -> MoneySentiment.INCOME
        else -> MoneySentiment.EXPENSE
    }
    val amountColor = when {
        txn.isExcludedFromTotals || txn.verificationStatus == VerificationStatus.IGNORED ->
            MaterialTheme.colorScheme.onSurfaceVariant
        else -> null
    }
    val cardBadge = txn.verificationStatus.cardBadgeLabel()
    val (statusContainer, statusContent) = when (txn.verificationStatus) {
        VerificationStatus.PENDING_CLARIFICATION -> semantics.pendingContainer to semantics.pending
        VerificationStatus.IGNORED -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    val hasAnyBadge = cardBadge != null || isPossibleDuplicate || txn.isExcludedFromTotals
    val accountLabel = UpiAppAttribution.formatAccountWithApp(accountName, txn.sourceAppCode)
    val subtitle = buildString {
        append(categoryName)
        append(" • ")
        append(accountLabel)
        notePreview?.let {
            append(" • ")
            append(it)
        }
    }

    CashFlowListSurface(
        onClick = onClick,
        variant = CashFlowSurfaceVariant.Dense,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstitutionBrandIcon(
                institutionName = accountName,
                senderOrSourceCode = txn.sourceAppCode,
                size = 36.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CashFlowSingleLineText(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    allowEllipsis = true,
                )
                CashFlowSingleLineText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    allowEllipsis = true,
                )
                if (hasAnyBadge) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        cardBadge?.let { label ->
                            CashFlowStatusBadge(
                                label = label,
                                containerColor = statusContainer,
                                contentColor = statusContent,
                                compact = true,
                            )
                        }
                        if (isPossibleDuplicate) {
                            CashFlowStatusBadge(
                                label = "Possible duplicate",
                                containerColor = semantics.warningContainer,
                                contentColor = semantics.warning,
                                compact = true,
                            )
                        }
                        if (txn.isExcludedFromTotals) {
                            CashFlowStatusBadge(
                                label = "Excluded",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                compact = true,
                            )
                        }
                    }
                }
            }
            MoneyText(
                money = Money(signedMinor, txn.currency),
                style = MaterialTheme.typography.titleMedium,
                sentiment = sentiment,
                showPositiveSign = txn.direction == TransactionDirection.CREDIT,
                colorOverride = amountColor,
                allowEllipsis = true,
                textAlign = TextAlign.End,
            )
        }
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
            text = { Text("This removes the transaction and updates your account balance.") },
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
        title = "Transaction",
        onBack = onBack,
    ) {
        val txn = state.transaction
        if (!state.isLoading && txn == null) {
            item {
                CashFlowEmptyView(
                    title = "Transaction not found",
                    subtitle = "This record may have been deleted.",
                    actionLabel = "Go back",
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
                            text = txn.transactionType.displayLabel(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = Money(txn.amountMinor, txn.currency).formatDisplay(),
                            style = MaterialTheme.typography.headlineMedium.withTabularNumerals(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        txn.verificationStatus.cardBadgeLabel()?.let { badge ->
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DetailLine("Date", CashFlowDateFormatter.formatDisplay(txn.localDate))
                        DetailLine(
                            "Account",
                            UpiAppAttribution.formatAccountWithApp(
                                state.account?.name ?: txn.accountId,
                                txn.sourceAppCode,
                            ),
                        )
                        DetailLine("Category", state.category?.name ?: "Uncategorized")
                        DetailLine(
                            if (txn.direction == TransactionDirection.CREDIT) "From" else "Paid to",
                            txn.matchedContactName
                                ?: state.merchant?.canonicalName
                                ?: txn.counterpartyName
                                ?: txn.recipientName
                                ?: txn.rawMerchantText
                                ?: "—",
                        )
                        if (!txn.matchedContactName.isNullOrBlank() &&
                            !txn.rawMerchantText.isNullOrBlank() &&
                            !txn.matchedContactName.equals(txn.rawMerchantText, ignoreCase = true)
                        ) {
                            DetailLine("Bank / UPI name", txn.rawMerchantText!!)
                        }
                        txn.recipientUpiVpa?.let { DetailLine("UPI ID", it) }
                        txn.upiNarration?.takeIf { it.isNotBlank() }?.let { DetailLine("UPI remark", it) }
                        txn.userNote?.takeIf { it.isNotBlank() }?.let { DetailLine("Your note", it) }
                        txn.principalMinor?.let { p ->
                            DetailLine("Principal", Money(p, txn.currency).formatDisplay())
                        }
                        txn.interestMinor?.let { i ->
                            DetailLine("Interest", Money(i, txn.currency).formatDisplay())
                        }
                        txn.referenceNumber?.let { DetailLine("Reference", it) }
                        if (txn.userNote.isNullOrBlank() && !txn.description.isNullOrBlank()) {
                            DetailLine("Details", txn.description!!)
                        }
                        DetailLine("Added via", txn.sourceType.displayLabel())
                        if (txn.isExcludedFromTotals) {
                            DetailLine("Counted in totals", "No")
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
                        Column(modifier = Modifier.padding(CashFlowTheme.spacing.lg)) {
                            Text("Linked transaction", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${linked.transactionType.displayLabel()} • ${Money(linked.amountMinor, linked.currency).formatDisplay()} (${state.counterpartyAccount?.name ?: linked.accountId})",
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
                            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Bank alert details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            DetailLine("Sender", sms.senderAddress)
                            sms.maskedAccountSuffix?.let { DetailLine("Account", "••••$it") }
                            Text(
                                text = sms.redactedSnippet ?: "Snippet cleared",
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(onClick = onEdit, modifier = Modifier.weight(1f)) {
                        Text("Edit")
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AddEditTransactionScreen(
    editingTransactionId: String?,
    prefillAccountId: String?,
    onBack: () -> Unit,
    viewModel: AddEditTransactionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val primaryTypes = remember {
        listOf(
            TransactionType.EXPENSE,
            TransactionType.INCOME,
            TransactionType.INTERNAL_TRANSFER,
        )
    }
    val extraTypes = remember {
        listOf(
            TransactionType.CREDIT_CARD_PAYMENT,
            TransactionType.EMI,
            TransactionType.LOAN_REPAYMENT,
            TransactionType.LOAN_DISBURSEMENT,
            TransactionType.INVESTMENT,
            TransactionType.EMPLOYER_BENEFIT,
            TransactionType.REFUND,
        )
    }
    var showMoreTypesMenu by rememberSaveable { mutableStateOf(false) }
    var categoryMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var showMoreOptions by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(editingTransactionId, prefillAccountId) {
        if (editingTransactionId != null) {
            viewModel.initForEdit(editingTransactionId)
        } else {
            viewModel.initForAdd(prefillAccountId)
        }
    }
    LaunchedEffect(state.referenceNumber) {
        if (state.referenceNumber.isNotBlank()) {
            showMoreOptions = true
        }
    }
    LaunchedEffect(state.savedTransactionId) {
        if (state.savedTransactionId != null) onBack()
    }

    val desiredCategoryKind = preferredCategoryKindFor(state.transactionType)
    val visibleCategories = remember(state.categories, desiredCategoryKind) {
        val matching = state.categories.filter { it.kind == desiredCategoryKind }
        if (matching.isNotEmpty()) matching else state.categories
    }
    val payeeLabel = when (state.transactionType) {
        TransactionType.INCOME,
        TransactionType.EMPLOYER_BENEFIT,
        TransactionType.REFUND,
        TransactionType.REVERSAL,
        -> "Received from"
        TransactionType.INTERNAL_TRANSFER -> "Transfer note"
        TransactionType.CREDIT_CARD_PAYMENT -> "Card name"
        else -> "Paid to"
    }
    val payeePlaceholder = when (state.transactionType) {
        TransactionType.INCOME,
        TransactionType.EMPLOYER_BENEFIT,
        TransactionType.REFUND,
        TransactionType.REVERSAL,
        -> "e.g. Salary, Freelance"
        TransactionType.INTERNAL_TRANSFER -> "e.g. Savings account"
        TransactionType.CREDIT_CARD_PAYMENT -> "e.g. HDFC Credit Card"
        else -> "e.g. Swiggy, Groceries, Rent"
    }
    val saveButtonLabel = when {
        state.isEditMode -> "Save changes"
        state.transactionType == TransactionType.INCOME -> "Save income"
        state.transactionType == TransactionType.INTERNAL_TRANSFER -> "Save transfer"
        else -> "Save expense"
    }

    FeatureShellScreen(
        title = if (state.isEditMode) "Edit transaction" else "Add transaction",
        onBack = onBack,
    ) {
        state.errorMessage?.let { error ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    primaryTypes.forEachIndexed { index, type ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = primaryTypes.size),
                            selected = state.transactionType == type,
                            onClick = { viewModel.selectType(type) },
                            label = { Text(type.displayLabel(), maxLines = 1) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.transactionType in extraTypes) {
                        FilterChip(
                            selected = true,
                            onClick = { showMoreTypesMenu = true },
                            label = { Text("Type: ${state.transactionType.displayLabel()}") },
                            trailingIcon = { Icon(Icons.Rounded.ExpandMore, contentDescription = null) },
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Box {
                        TextButton(onClick = { showMoreTypesMenu = true }) {
                            Text(
                                if (state.transactionType in extraTypes) {
                                    "Change type"
                                } else {
                                    "More types (EMI, Card bill, Refund)"
                                },
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreTypesMenu,
                            onDismissRequest = { showMoreTypesMenu = false },
                        ) {
                            extraTypes.forEach { type ->
                                DropdownMenuItem(
                                    text = { Text(type.displayLabel()) },
                                    onClick = {
                                        viewModel.selectType(type)
                                        showMoreTypesMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.amountInput,
                onValueChange = viewModel::updateAmount,
                label = { Text("Amount") },
                placeholder = { Text("0") },
                prefix = {
                    Text(
                        text = "₹ ",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                },
                textStyle = MaterialTheme.typography.headlineSmall.withTabularNumerals(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            OutlinedTextField(
                value = state.merchantOrRecipient,
                onValueChange = viewModel::updateMerchant,
                label = { Text(payeeLabel) },
                placeholder = { Text(payeePlaceholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            val selectedCategoryName = visibleCategories
                .firstOrNull { it.id == state.selectedCategoryId }
                ?.name
                ?: state.categories.firstOrNull { it.id == state.selectedCategoryId }?.name
                ?: "Select category"
            ExposedDropdownMenuBox(
                expanded = categoryMenuExpanded,
                onExpandedChange = { categoryMenuExpanded = !categoryMenuExpanded },
            ) {
                OutlinedTextField(
                    value = selectedCategoryName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Category") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryMenuExpanded) },
                    singleLine = true,
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false },
                ) {
                    visibleCategories.forEach { cat ->
                        DropdownMenuItem(
                            text = { Text(cat.name) },
                            onClick = {
                                viewModel.selectCategory(cat.id)
                                categoryMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }

        item {
            CashFlowDatePickerField(
                isoDate = state.localDate,
                onIsoDateSelected = viewModel::updateDate,
                label = "Date",
                showQuickPresets = true,
                allowFutureDates = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (state.transactionType == TransactionType.EXPENSE) {
                        "Paid from"
                    } else {
                        "Account"
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
                val primaryAccounts = state.selectablePrimaryAccounts
                if (primaryAccounts.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (state.transactionType == TransactionType.EXPENSE && state.accounts.isNotEmpty()) {
                                    "No payment account yet. Add a bank, cash, card, or meal card."
                                } else {
                                    "No account added yet"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.accounts.isEmpty()) {
                                TextButton(onClick = viewModel::createQuickCashAccount) {
                                    Text("Use Cash")
                                }
                            }
                        }
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        primaryAccounts.forEach { acc ->
                            FilterChip(
                                selected = state.selectedAccountId == acc.id,
                                onClick = { viewModel.selectAccount(acc.id) },
                                label = { Text(acc.name) },
                            )
                        }
                    }
                }
            }
        }

        val supportsCounterpartyAccount = state.transactionType in setOf(
            TransactionType.INTERNAL_TRANSFER,
            TransactionType.CREDIT_CARD_PAYMENT,
            TransactionType.EMI,
            TransactionType.LOAN_REPAYMENT,
            TransactionType.LOAN_DISBURSEMENT,
        )
        val counterpartyCandidates = state.accounts.filter { it.id != state.selectedAccountId }
        if (supportsCounterpartyAccount && counterpartyCandidates.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val cpHeading = when (state.transactionType) {
                        TransactionType.CREDIT_CARD_PAYMENT -> "Credit card account (optional)"
                        TransactionType.EMI, TransactionType.LOAN_REPAYMENT -> "Loan account (optional)"
                        TransactionType.LOAN_DISBURSEMENT -> "Loan source account (optional)"
                        else -> "To account (optional)"
                    }
                    Text(cpHeading, style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.selectedCounterpartyAccountId == null,
                            onClick = { viewModel.selectCounterpartyAccount(null) },
                            label = { Text("None") },
                        )
                        counterpartyCandidates.forEach { acc ->
                            FilterChip(
                                selected = state.selectedCounterpartyAccountId == acc.id,
                                onClick = { viewModel.selectCounterpartyAccount(acc.id) },
                                label = { Text(acc.name) },
                            )
                        }
                    }
                }
            }
        }

        if (state.transactionType == TransactionType.EMI || state.transactionType == TransactionType.LOAN_REPAYMENT) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.principalInput,
                        onValueChange = viewModel::updatePrincipal,
                        label = { Text("Principal (optional)") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = state.interestInput,
                        onValueChange = viewModel::updateInterest,
                        label = { Text("Interest (optional)") },
                        prefix = { Text("₹") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        state.upiNarration?.takeIf { it.isNotBlank() }?.let { narration ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "UPI remark from bank alert",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = narration,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.userNote,
                onValueChange = viewModel::updateUserNote,
                label = { Text("Your note (optional)") },
                placeholder = { Text("Add a short personal note") },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    onClick = { showMoreOptions = !showMoreOptions },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (showMoreOptions) "Hide extra options" else "More options (Reference, Auto-category)")
                    Icon(
                        imageVector = if (showMoreOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                    )
                }

                if (showMoreOptions) {
                    OutlinedTextField(
                        value = state.referenceNumber,
                        onValueChange = viewModel::updateReference,
                        label = { Text("Reference / UTR (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val blocked = state.learningEligibility is LearningEligibility.BlockedAggregator
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Remember category", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (blocked) {
                                    "Not available for payment gateways"
                                } else {
                                    "Use this category for future payments to this name"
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
            }
        }

        item {
            Button(
                onClick = viewModel::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Text(saveButtonLabel)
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
        title = "Categories",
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
                    Text("Add category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Category name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(CategoryKind.EXPENSE, CategoryKind.INCOME, CategoryKind.TRANSFER).forEach { kind ->
                            FilterChip(
                                selected = selectedKind == kind,
                                onClick = { selectedKind = kind },
                                label = { Text(kind.displayLabel()) },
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
                        Text("Add category")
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
                            text = "${cat.kind.displayLabel()} • ${if (cat.isSystemDefault) "Built-in" else "Custom"}",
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
        title = "Saved payees",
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
                    Text("Add category rule", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = rulePattern,
                        onValueChange = { rulePattern = it },
                        label = { Text("Name or UPI ID") },
                        placeholder = { Text("e.g. Swiggy or name@upi") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MerchantRuleMatchField.MERCHANT_NORMALIZED, MerchantRuleMatchField.UPI_VPA).forEach { field ->
                            FilterChip(
                                selected = ruleField == field,
                                onClick = { ruleField = field },
                                label = { Text(if (field == MerchantRuleMatchField.UPI_VPA) "UPI ID" else "Payee name") },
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
                        Text("Save rule")
                    }
                }
            }
        }

        item {
            Text("Category rules (${state.rules.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
                            text = "'${rule.matchPattern}' -> ${state.categoriesById[rule.targetCategoryId]?.name ?: "Uncategorized"}",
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
            Text("Saved payees (${state.merchants.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
                        text = merch.canonicalName + if (merch.isAggregator) " (Payment app)" else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = (state.categoriesById[merch.defaultCategoryId]?.name ?: "No default category") +
                            if (aliases.isNotEmpty()) " • Also seen as: $aliases" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun TransactionType.displayLabel(): String = when (this) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.INTERNAL_TRANSFER -> "Transfer"
    TransactionType.CREDIT_CARD_PAYMENT -> "Card bill"
    TransactionType.EMI -> "EMI"
    TransactionType.LOAN_DISBURSEMENT -> "Loan disbursement"
    TransactionType.LOAN_REPAYMENT -> "Loan repayment"
    TransactionType.INVESTMENT -> "Investment"
    TransactionType.EMPLOYER_BENEFIT -> "Employer benefit"
    TransactionType.REFUND -> "Refund"
    TransactionType.REVERSAL -> "Reversal"
    TransactionType.OTHER -> "Other"
}

fun TransactionSourceType.displayLabel(): String = when (this) {
    TransactionSourceType.MANUAL -> "Added manually"
    TransactionSourceType.SMS_AUTO -> "Bank / UPI alert"
    TransactionSourceType.SMS_IMPORT -> "Alert import"
}

fun CategoryKind.displayLabel(): String = when (this) {
    CategoryKind.EXPENSE -> "Expense"
    CategoryKind.INCOME -> "Income"
    CategoryKind.TRANSFER -> "Transfer"
    CategoryKind.SYSTEM -> "System"
}

/**
 * Status badge shown on transaction cards. Only actionable/notable states show a chip;
 * normal categorized, verified, and manual rows stay uncluttered.
 */
fun VerificationStatus.cardBadgeLabel(): String? = when (this) {
    VerificationStatus.PENDING_CLARIFICATION -> "Needs review"
    VerificationStatus.IGNORED -> "Ignored"
    VerificationStatus.AUTO_CATEGORIZED,
    VerificationStatus.USER_VERIFIED,
    VerificationStatus.MANUALLY_ENTERED,
    -> null
}

fun VerificationStatus.displayLabel(): String = when (this) {
    VerificationStatus.AUTO_CATEGORIZED -> "Categorized"
    VerificationStatus.USER_VERIFIED -> "Verified"
    VerificationStatus.PENDING_CLARIFICATION -> "Needs review"
    VerificationStatus.MANUALLY_ENTERED -> "Manual"
    VerificationStatus.IGNORED -> "Ignored"
}
