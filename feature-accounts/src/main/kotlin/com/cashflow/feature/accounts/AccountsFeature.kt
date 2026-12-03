package com.cashflow.feature.accounts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableStateMapOf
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
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.finance.ReconciliationStatus
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.AccountsListGroup
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.finance.PortfolioOverviewCalculator
import com.cashflow.core.ui.components.CashFlowCompactSelectField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.ManualAdjustmentMode
import com.cashflow.feature.accounts.domain.PendingDetectedAccountGroup
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CREATABLE_ACCOUNT_TYPES: List<AccountType> = listOf(
    AccountType.SAVINGS,
    AccountType.SALARY,
    AccountType.CURRENT,
    AccountType.FIXED_DEPOSIT,
    AccountType.RECURRING_DEPOSIT,
    AccountType.UPI_LINKED,
    AccountType.CREDIT_CARD,
    AccountType.LOAN,
    AccountType.OTHER_BORROWING,
    AccountType.EPF,
    AccountType.VPF,
    AccountType.PPF,
    AccountType.NPS,
    AccountType.APY,
    AccountType.SSY,
    AccountType.OTHER_PENSION,
    AccountType.MUTUAL_FUND,
    AccountType.BROKERAGE,
    AccountType.BOND,
    AccountType.SGB,
    AccountType.GOLD,
    AccountType.FNO_DERIVATIVES,
    AccountType.OTHER_INVESTMENT,
    AccountType.MEAL_BENEFIT,
    AccountType.WALLET,
    AccountType.CASH,
    AccountType.CUSTOM,
)

fun NavGraphBuilder.accountsNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
) {
    composable<CashFlowRoute.AccountManagement> {
        AccountManagementScreen(
            onBack = onBack,
            onOpenDetail = { id -> onNavigate(CashFlowRoute.AccountDetail(id)) },
        )
    }
    composable<CashFlowRoute.AccountDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.AccountDetail>()
        AccountDetailScreen(
            accountId = args.accountId,
            onBack = onBack,
            onOpenTransaction = { txnId -> onNavigate(CashFlowRoute.TransactionDetail(txnId)) },
            onAddTransaction = { onNavigate(CashFlowRoute.AddTransaction(prefillAccountId = args.accountId)) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountManagementScreen(
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    viewModel: AccountManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddForm by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var typeInput by remember { mutableStateOf(AccountType.SAVINGS) }
    var institutionInput by remember { mutableStateOf("") }
    var suffixInput by remember { mutableStateOf("") }
    var openingInput by remember { mutableStateOf("0.00") }
    var creditLimitInput by remember { mutableStateOf("") }
    var trackIndividually by remember { mutableStateOf(true) }
    var loanOriginalPrincipalInput by remember { mutableStateOf("") }
    var loanInterestRateInput by remember { mutableStateOf("") }
    var loanEmiAmountInput by remember { mutableStateOf("") }
    var loanEmiDayInput by remember { mutableStateOf("") }
    var activePendingGroup by remember { mutableStateOf<PendingDetectedAccountGroup?>(null) }
    val groupedActiveAccounts = remember(state.activeAccounts, state.reconciliationsByAccountId) {
        groupActiveAccounts(state.activeAccounts, state.reconciliationsByAccountId)
    }
    val expandedGroups = remember {
        mutableStateMapOf(
            AccountsListGroup.BANK_AND_CASH.name to true,
            AccountsListGroup.MEAL_AND_BENEFIT.name to false,
            AccountsListGroup.CREDIT_AND_LOANS.name to false,
            AccountsListGroup.RETIREMENT_AND_INVESTMENTS.name to false,
        )
    }

    activePendingGroup?.let { group ->
        PendingAccountConfirmationDialog(
            group = group,
            existingAccounts = state.activeAccounts,
            onDismiss = { activePendingGroup = null },
            onLinkExisting = { targetId ->
                viewModel.linkPendingToExisting(group.detectedAccountHint, targetId)
                activePendingGroup = null
            },
            onCreateAccount = { input ->
                viewModel.confirmNewAccountFromPending(group.detectedAccountHint, input)
                activePendingGroup = null
            },
            onIgnore = {
                viewModel.ignorePendingAccount(group.detectedAccountHint)
                activePendingGroup = null
            },
        )
    }

    FeatureShellScreen(
        title = "Accounts",
        isLoading = state.isLoading,
        loadingMessage = "Loading accounts & balances...",
        onBack = onBack,
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Net worth overview",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = state.portfolioSummary.netWorth.formatDisplay(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "Assets",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = state.portfolioSummary.totalAssets.formatDisplay(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Liabilities",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = state.portfolioSummary.totalLiabilities.formatDisplay(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Text(
                        text = buildString {
                            append("Bank & cash ${state.portfolioSummary.bankAndCashBalances.formatDisplay()}")
                            if (state.portfolioSummary.mealBenefitBalances.amountMinor > 0L) {
                                append(" • Meal cards ${state.portfolioSummary.mealBenefitBalances.formatDisplay()}")
                            }
                            append(" • Investments ${state.portfolioSummary.investmentValue.formatDisplay()}")
                            append(" • Retirement ${state.portfolioSummary.retirementSavings.formatDisplay()}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Bank reported ${state.portfolioSummary.totalReportedBalance?.formatDisplay() ?: "—"} • Investment values: ${
                            with(PortfolioOverviewCalculator) {
                                state.portfolioSummary.investmentProvenance.displayLabel()
                            }
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (state.portfolioSummary.excludedTransferVolume.amountMinor > 0L ||
                        state.portfolioSummary.excludedCardSettlementVolume.amountMinor > 0L
                    ) {
                        Text(
                            text = "Transfers: ${state.portfolioSummary.excludedTransferVolume.formatDisplay()} • Card bills: ${state.portfolioSummary.excludedCardSettlementVolume.formatDisplay()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        if (state.portfolioSummary.totalAvailableCreditLimit.amountMinor > 0L) {
            item(key = "available_credit_separate") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Available credit limit",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Not counted in assets or net worth",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = state.portfolioSummary.totalAvailableCreditLimit.formatDisplay(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (state.pendingDetectedAccounts.isNotEmpty()) {
            item(key = "pending_accounts_banner") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(CashFlowTheme.spacing.md),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Accounts waiting for confirmation (${state.pendingDetectedAccounts.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = "Confirm whether these detected accounts belong to you before adding them to your balances.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        state.pendingDetectedAccounts.forEach { group ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activePendingGroup = group },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.detectedAccountHint,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${group.transactionCount} transaction(s) • Latest ${group.sampleAmountDisplay} on ${CashFlowDateFormatter.formatDisplay(group.latestLocalDate)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { activePendingGroup = group }) {
                                        Text("Review")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Button(onClick = { showAddForm = !showAddForm }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showAddForm) "Close" else "+ Add account")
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
                        Text("New Account", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = {
                                Text(
                                    if (typeInput == AccountType.MEAL_BENEFIT) {
                                        "Card name (e.g. HDFC FoodPlus, Zeta, Meal Card)"
                                    } else {
                                        "Account Name (e.g. HDFC Savings)"
                                    },
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        CashFlowCompactSelectField(
                            label = "Account type",
                            selected = typeInput,
                            options = CREATABLE_ACCOUNT_TYPES,
                            optionLabel = { it.displayLabel() },
                            onSelected = { typeInput = it },
                            searchable = true,
                        )
                        OutlinedTextField(
                            value = institutionInput,
                            onValueChange = { institutionInput = it },
                            label = {
                                Text(
                                    when (typeInput) {
                                        AccountType.LOAN -> "Lender / bank name (optional)"
                                        AccountType.MEAL_BENEFIT -> "Issuer / bank (e.g. HDFC, ICICI, Zeta, Pluxee)"
                                        else -> "Bank name (optional)"
                                    },
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = suffixInput,
                            onValueChange = { suffixInput = it },
                            label = { Text("Last 4 digits (optional)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = openingInput,
                            onValueChange = { openingInput = it },
                            label = {
                                Text(
                                    when (typeInput) {
                                        AccountType.CREDIT_CARD -> "Starting outstanding due"
                                        AccountType.LOAN -> "Current principal remaining"
                                        else -> "Starting balance"
                                    },
                                )
                            },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (typeInput == AccountType.CREDIT_CARD) {
                            OutlinedTextField(
                                value = creditLimitInput,
                                onValueChange = { creditLimitInput = it },
                                label = { Text("Credit limit (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Track card purchases individually (exclude bill payments)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Switch(checked = trackIndividually, onCheckedChange = { trackIndividually = it })
                            }
                        }
                        if (typeInput == AccountType.LOAN) {
                            OutlinedTextField(
                                value = loanOriginalPrincipalInput,
                                onValueChange = { loanOriginalPrincipalInput = it },
                                label = { Text("Original loan amount (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = loanInterestRateInput,
                                    onValueChange = { loanInterestRateInput = it },
                                    label = { Text("Interest % p.a.") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = loanEmiDayInput,
                                    onValueChange = { loanEmiDayInput = it },
                                    label = { Text("EMI day (1–31)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            OutlinedTextField(
                                value = loanEmiAmountInput,
                                onValueChange = { loanEmiAmountInput = it },
                                label = { Text("Monthly EMI (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.createAccount(
                                    AccountInput(
                                        name = nameInput,
                                        accountType = typeInput,
                                        institutionName = institutionInput,
                                        maskedNumberInput = suffixInput,
                                        openingBalanceInput = openingInput,
                                        creditLimitInput = creditLimitInput,
                                        trackCardPurchasesIndividually = trackIndividually,
                                        loanOriginalPrincipalInput = loanOriginalPrincipalInput,
                                        loanInterestRateInput = loanInterestRateInput,
                                        loanEmiAmountInput = loanEmiAmountInput,
                                        loanEmiDay = loanEmiDayInput.trim().toIntOrNull(),
                                    ),
                                )
                                nameInput = ""
                                institutionInput = ""
                                suffixInput = ""
                                openingInput = "0.00"
                                creditLimitInput = ""
                                loanOriginalPrincipalInput = ""
                                loanInterestRateInput = ""
                                loanEmiAmountInput = ""
                                loanEmiDayInput = ""
                                showAddForm = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save Account")
                        }
                    }
                }
            }
        }

        if (state.activeAccounts.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "No active accounts yet",
                    subtitle = "Add your bank, credit card, loan, wallet, or cash accounts.",
                    actionLabel = "Add Account",
                    onAction = { showAddForm = true },
                )
            }
        } else {
            groupedActiveAccounts.forEach { section ->
                val expanded = expandedGroups[section.key] == true
                item(key = "account_section_${section.key}", contentType = "account_group") {
                    AccountGroupCard(
                        section = section,
                        expanded = expanded,
                        onToggle = {
                            expandedGroups[section.key] = !expanded
                        },
                        reconciliationsByAccountId = state.reconciliationsByAccountId,
                        onOpenDetail = onOpenDetail,
                        onToggleArchive = { id -> viewModel.setArchived(id, archived = true) },
                    )
                }
            }
        }

        if (state.archivedAccounts.isNotEmpty()) {
            item(key = "archived_accounts_header", contentType = "section_header") {
                Text("Archived Accounts (${state.archivedAccounts.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(
                items = state.archivedAccounts,
                key = { it.id },
                contentType = { "account_card" },
            ) { account ->
                AccountCard(
                    account = account,
                    reconciliation = state.reconciliationsByAccountId[account.id],
                    onClick = { onOpenDetail(account.id) },
                    onToggleArchive = { viewModel.setArchived(account.id, archived = false) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingAccountConfirmationDialog(
    group: PendingDetectedAccountGroup,
    existingAccounts: List<Account>,
    onDismiss: () -> Unit,
    onLinkExisting: (String) -> Unit,
    onCreateAccount: (AccountInput) -> Unit,
    onIgnore: () -> Unit,
) {
    var mode by remember { mutableStateOf(if (existingAccounts.isNotEmpty()) 0 else 1) }
    var selectedExistingId by remember { mutableStateOf(existingAccounts.firstOrNull()?.id) }
    var newName by remember {
        mutableStateOf(
            buildString {
                append(group.institutionName ?: "My Account")
                group.maskedNumber?.let { append(" ••••$it") }
            },
        )
    }
    var newType by remember { mutableStateOf(group.suggestedAccountType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirm account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${group.detectedAccountHint} (${group.transactionCount} transaction(s))",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (existingAccounts.isNotEmpty()) {
                        FilterChip(
                            selected = mode == 0,
                            onClick = { mode = 0 },
                            label = { Text("Link existing") },
                        )
                    }
                    FilterChip(
                        selected = mode == 1,
                        onClick = { mode = 1 },
                        label = { Text("Add as new") },
                    )
                }

                if (mode == 0 && existingAccounts.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        existingAccounts.forEach { acc ->
                            FilterChip(
                                selected = selectedExistingId == acc.id,
                                onClick = { selectedExistingId = acc.id },
                                label = { Text(acc.name) },
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Account name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CashFlowCompactSelectField(
                        label = "Account type",
                        selected = newType,
                        options = CREATABLE_ACCOUNT_TYPES,
                        optionLabel = { it.displayLabel() },
                        onSelected = { newType = it },
                        searchable = true,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (mode == 0 && selectedExistingId != null) {
                        onLinkExisting(selectedExistingId!!)
                    } else {
                        onCreateAccount(
                            AccountInput(
                                name = newName,
                                accountType = newType,
                                institutionName = group.institutionName,
                                maskedNumberInput = group.maskedNumber,
                            ),
                        )
                    }
                },
                enabled = (mode == 0 && selectedExistingId != null) || (mode == 1 && newName.trim().length >= 2),
            ) {
                Text(if (mode == 0) "Link account" else "Add account")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onIgnore) {
                    Text("Not my account", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@Composable
private fun AccountGroupCard(
    section: AccountSection,
    expanded: Boolean,
    onToggle: () -> Unit,
    reconciliationsByAccountId: Map<String, AccountReconciliationResult>,
    onOpenDetail: (String) -> Unit,
    onToggleArchive: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${section.accounts.size} account${if (section.accounts.size == 1) "" else "s"} • ${section.aggregateLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = section.aggregateAmount.formatDisplay(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(22.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    section.accounts.forEachIndexed { index, account ->
                        AccountCard(
                            account = account,
                            reconciliation = reconciliationsByAccountId[account.id],
                            onClick = { onOpenDetail(account.id) },
                            onToggleArchive = { onToggleArchive(account.id) },
                            compact = true,
                            showDivider = index < section.accounts.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountCard(
    account: Account,
    reconciliation: AccountReconciliationResult?,
    onClick: () -> Unit,
    onToggleArchive: () -> Unit,
    compact: Boolean = false,
    showDivider: Boolean = false,
) {
    val calc = reconciliation?.calculatedBalance ?: Money(account.calculatedBalanceMinor, account.currency)
    val reported = reconciliation?.reportedBalance
    val reportedAt = reconciliation?.reportedAtEpochMs
    val isLiability = AccountBalanceReconciler.isLiabilityAccount(account.accountType)

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 14.dp else CashFlowTheme.spacing.md,
                vertical = if (compact) 10.dp else CashFlowTheme.spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onClick),
                ) {
                    Text(
                        account.name,
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = buildString {
                            append(account.accountType.displayLabel())
                            account.maskedNumber?.let { append(" • ••••$it") }
                                ?: account.institutionName?.let { append(" • $it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onToggleArchive) {
                    Text(if (account.isArchived) "Restore" else "Archive")
                }
            }

            when (account.accountType) {
                AccountType.CREDIT_CARD -> {
                    val outstanding = reconciliation?.outstandingLiability
                        ?: Money(account.creditCardOutstandingMinor ?: kotlin.math.abs(minOf(0L, account.calculatedBalanceMinor)), account.currency)
                    val availLimit = reconciliation?.availableCreditLimit
                        ?: account.availableCreditLimitMinor?.let { Money(it, account.currency) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClick),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Card outstanding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(outstanding.formatDisplay(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Available limit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = availLimit?.formatDisplay() ?: "—",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                AccountType.LOAN,
                AccountType.OTHER_BORROWING,
                -> {
                    val principalLeft = reconciliation?.outstandingLiability
                        ?: Money(kotlin.math.abs(minOf(0L, account.calculatedBalanceMinor)), account.currency)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClick),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Loan principal left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(principalLeft.formatDisplay(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Monthly EMI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = account.loanEmiAmountMinor?.let { Money(it, account.currency).formatDisplay() } ?: "—",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            account.loanInterestRateBps?.let { bps ->
                                Text(
                                    text = "${formatBpsPercent(bps)}% p.a.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                AccountType.MEAL_BENEFIT -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClick),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                "Available benefit",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(calc.formatDisplay(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Last reported", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = reported?.formatDisplay() ?: "Not synced yet",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!compact) {
                                reportedAt?.let {
                                    Text(
                                        text = "Updated ${formatEpochLocalDate(it)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClick),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Balance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(calc.formatDisplay(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Bank balance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = reported?.formatDisplay() ?: "Not synced yet",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!compact) {
                                reportedAt?.let {
                                    Text(
                                        text = "Updated ${formatEpochLocalDate(it)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isLiability) {
                reconciliation?.let { rec ->
                    val pillText = when (rec.status) {
                        ReconciliationStatus.RECONCILED -> "Matches bank"
                        ReconciliationStatus.DISCREPANCY_DETECTED -> "Difference: ${rec.discrepancy?.formatDisplay(showPositiveSign = true)}"
                        ReconciliationStatus.UNREPORTED -> "No bank balance yet"
                    }
                    Surface(
                        color = when (rec.status) {
                            ReconciliationStatus.RECONCILED -> MaterialTheme.colorScheme.primaryContainer
                            ReconciliationStatus.DISCREPANCY_DETECTED -> MaterialTheme.colorScheme.errorContainer
                            ReconciliationStatus.UNREPORTED -> MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.clickable(onClick = onClick),
                    ) {
                        Text(
                            text = pillText,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    if (compact) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
            if (showDivider) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
        }
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountDetailScreen(
    accountId: String,
    onBack: () -> Unit,
    onOpenTransaction: (String) -> Unit,
    onAddTransaction: () -> Unit,
    viewModel: AccountDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val account = state.account

    LaunchedEffect(accountId) {
        viewModel.load(accountId)
    }

    LaunchedEffect(state.mergedAndDeleted) {
        if (state.mergedAndDeleted) {
            onBack()
        }
    }

    var adjustAmount by remember(account?.id) { mutableStateOf("") }
    var editName by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.name.orEmpty()) }
    var editInstitution by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.institutionName.orEmpty()) }
    var editSuffix by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.maskedNumber.orEmpty()) }
    var editOpening by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.openingBalance?.toBigDecimal()?.toPlainString() ?: "0.00")
    }
    var editCreditLimit by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.creditLimitMinor?.let { Money(it, account.currency).toBigDecimal().toPlainString() }.orEmpty())
    }
    var editTrackIndividually by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.trackCardPurchasesIndividually ?: true)
    }
    var editLoanOriginal by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.loanOriginalPrincipalMinor?.let { Money(it, account.currency).toBigDecimal().toPlainString() }.orEmpty())
    }
    var editLoanRate by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.loanInterestRateBps?.let { formatBpsPercent(it) }.orEmpty())
    }
    var editLoanEmi by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.loanEmiAmountMinor?.let { Money(it, account.currency).toBigDecimal().toPlainString() }.orEmpty())
    }
    var editLoanEmiDay by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.loanEmiDay?.toString().orEmpty())
    }
    var showMergeDialog by remember { mutableStateOf(false) }
    var selectedMergeTargetId by remember(state.mergeTargetCandidates) {
        mutableStateOf(state.mergeTargetCandidates.firstOrNull()?.id)
    }

    if (showMergeDialog && account != null && state.mergeTargetCandidates.isNotEmpty()) {
        val targetAccount = state.mergeTargetCandidates.firstOrNull { it.id == selectedMergeTargetId }
        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            title = { Text("Merge duplicate account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Move all transactions, balance snapshots, subscriptions, and goals from '${account.name}' into the account you keep. '${account.name}' will then be removed.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text("Keep this account:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.mergeTargetCandidates.forEach { candidate ->
                            FilterChip(
                                selected = selectedMergeTargetId == candidate.id,
                                onClick = { selectedMergeTargetId = candidate.id },
                                label = { Text(candidate.name) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        targetAccount?.let { viewModel.mergeInto(it.id) }
                        showMergeDialog = false
                    },
                    enabled = targetAccount != null,
                ) {
                    Text("Merge & Remove Duplicate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMergeDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    FeatureShellScreen(
        title = account?.name ?: "Account",
        onBack = onBack,
    ) {
        if (!state.isLoading && account == null) {
            item {
                CashFlowEmptyView(
                    title = "Account not found",
                    subtitle = "Return to accounts to view your active accounts.",
                    actionLabel = "Back",
                    onAction = onBack,
                )
            }
            return@FeatureShellScreen
        }

        if (account != null) {
            state.statusMessage?.let { msg ->
                item {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(msg, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            state.reconciliation?.let { rec ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Column(
                            modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            when (account.accountType) {
                                AccountType.CREDIT_CARD -> {
                                    Text("Credit card overview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    SummaryRow("Outstanding", rec.outstandingLiability?.formatDisplay() ?: Money.zero(account.currency).formatDisplay())
                                    SummaryRow("Available limit", rec.availableCreditLimit?.formatDisplay() ?: "—")
                                    account.creditLimitMinor?.let {
                                        SummaryRow("Credit limit", Money(it, account.currency).formatDisplay())
                                    }
                                }
                                AccountType.LOAN,
                                AccountType.OTHER_BORROWING,
                                -> {
                                    Text("Loan overview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    SummaryRow("Principal remaining", rec.outstandingLiability?.formatDisplay() ?: Money.zero(account.currency).formatDisplay())
                                    account.loanOriginalPrincipalMinor?.let {
                                        SummaryRow("Original principal", Money(it, account.currency).formatDisplay())
                                    }
                                    account.loanInterestRateBps?.let {
                                        SummaryRow("Interest rate", "${formatBpsPercent(it)}% p.a.")
                                    }
                                    account.loanEmiAmountMinor?.let {
                                        val dayLabel = account.loanEmiDay?.let { d -> " (Day $d)" }.orEmpty()
                                        SummaryRow("Monthly EMI", "${Money(it, account.currency).formatDisplay()}$dayLabel")
                                    }
                                    SummaryRow("Principal repaid", rec.totalPrincipalRepaid.formatDisplay())
                                    SummaryRow("Interest paid", rec.totalInterestPaid.formatDisplay())
                                }
                                else -> {
                                    Text("Balance overview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    SummaryRow("Starting balance", rec.openingBalance.formatDisplay())
                                    SummaryRow("Current balance", rec.calculatedBalance.formatDisplay())
                                    SummaryRow("Bank balance", rec.reportedBalance?.formatDisplay() ?: "Not synced yet")
                                    rec.reportedAtEpochMs?.let {
                                        SummaryRow("Last updated", formatEpochLocalDate(it))
                                    }
                                    SummaryRow("Difference", rec.discrepancy?.formatDisplay() ?: "—")
                                }
                            }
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
                        Text("Update balance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = adjustAmount,
                            onValueChange = { adjustAmount = it },
                            label = {
                                Text(
                                    when (account.accountType) {
                                        AccountType.CREDIT_CARD -> "Actual outstanding right now"
                                        AccountType.LOAN -> "Actual principal remaining"
                                        else -> "Actual balance right now"
                                    },
                                )
                            },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.applyManualAdjustment(adjustAmount, ManualAdjustmentMode.RECORD_REPORTED_SNAPSHOT)
                                    adjustAmount = ""
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Save balance")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.applyManualAdjustment(adjustAmount, ManualAdjustmentMode.ALIGN_OPENING_BALANCE)
                                    adjustAmount = ""
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Fix starting bal.")
                            }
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
                        Text("Account details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text("Account name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editInstitution,
                            onValueChange = { editInstitution = it },
                            label = { Text(if (account.accountType == AccountType.LOAN) "Lender / bank name (optional)" else "Bank name (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editSuffix,
                            onValueChange = { editSuffix = it },
                            label = { Text("Last 4 digits (optional)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editOpening,
                            onValueChange = { editOpening = it },
                            label = {
                                Text(
                                    when (account.accountType) {
                                        AccountType.CREDIT_CARD -> "Starting outstanding"
                                        AccountType.LOAN -> "Starting principal"
                                        else -> "Starting balance"
                                    },
                                )
                            },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (account.accountType == AccountType.CREDIT_CARD) {
                            OutlinedTextField(
                                value = editCreditLimit,
                                onValueChange = { editCreditLimit = it },
                                label = { Text("Credit limit (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Track card purchases individually", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = editTrackIndividually, onCheckedChange = { editTrackIndividually = it })
                            }
                        }
                        if (account.accountType == AccountType.LOAN) {
                            OutlinedTextField(
                                value = editLoanOriginal,
                                onValueChange = { editLoanOriginal = it },
                                label = { Text("Original principal (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = editLoanRate,
                                    onValueChange = { editLoanRate = it },
                                    label = { Text("Interest % p.a.") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = editLoanEmiDay,
                                    onValueChange = { editLoanEmiDay = it },
                                    label = { Text("EMI day") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            OutlinedTextField(
                                value = editLoanEmi,
                                onValueChange = { editLoanEmi = it },
                                label = { Text("Monthly EMI (optional)") },
                                prefix = { Text("₹") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.updateAccountDetails(
                                        name = editName,
                                        accountType = account.accountType,
                                        institutionName = editInstitution,
                                        maskedSuffix = editSuffix,
                                        openingBalanceInput = editOpening,
                                        creditLimitInput = editCreditLimit,
                                        trackCardPurchasesIndividually = editTrackIndividually,
                                        loanOriginalPrincipalInput = editLoanOriginal,
                                        loanInterestRateInput = editLoanRate,
                                        loanEmiAmountInput = editLoanEmi,
                                        loanEmiDay = editLoanEmiDay.trim().toIntOrNull(),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Save Settings")
                            }
                            OutlinedButton(onClick = viewModel::toggleArchive, modifier = Modifier.weight(1f)) {
                                Text(if (account.isArchived) "Restore" else "Archive")
                            }
                        }
                        if (state.mergeTargetCandidates.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showMergeDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Merge duplicate account")
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Account Transactions (${state.transactions.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onAddTransaction) {
                        Text("+ Add")
                    }
                }
            }

            items(state.transactions, key = { it.id }, contentType = { "account_transaction_row" }) { txn ->
                val signedMinor = if (txn.direction == TransactionDirection.CREDIT) {
                    kotlin.math.abs(txn.amountMinor)
                } else {
                    -kotlin.math.abs(txn.amountMinor)
                }
                val formattedAmount = Money(signedMinor, txn.currency).formatDisplay(
                    showPositiveSign = txn.direction == TransactionDirection.CREDIT,
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenTransaction(txn.id) },
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val displayTitle = txn.matchedContactName
                                ?: txn.counterpartyName
                                ?: txn.recipientName
                                ?: txn.rawMerchantText
                                ?: txn.transactionType.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercaseChar() }
                            val notePreview = txn.userNote?.takeIf { it.isNotBlank() }
                                ?: txn.upiNarration?.takeIf { it.isNotBlank() }
                            Text(displayTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                buildString {
                                    append(CashFlowDateFormatter.formatDisplay(txn.localDate))
                                    if (notePreview != null) {
                                        append(" • ")
                                        append(notePreview)
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formattedAmount,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

fun AccountType.displayLabel(): String = when (this) {
    AccountType.BANK -> "Bank"
    AccountType.SAVINGS -> "Savings"
    AccountType.SALARY -> "Salary"
    AccountType.CURRENT -> "Current"
    AccountType.FIXED_DEPOSIT -> "Fixed Deposit"
    AccountType.RECURRING_DEPOSIT -> "Recurring Deposit"
    AccountType.CREDIT_CARD -> "Credit Card"
    AccountType.LOAN -> "Loan"
    AccountType.OTHER_BORROWING -> "Other Borrowing"
    AccountType.EPF -> "EPF / PF"
    AccountType.VPF -> "VPF"
    AccountType.PPF -> "PPF"
    AccountType.NPS -> "NPS"
    AccountType.APY -> "APY"
    AccountType.SSY -> "SSY"
    AccountType.OTHER_PENSION -> "Other Pension"
    AccountType.MUTUAL_FUND -> "Mutual Fund"
    AccountType.BROKERAGE -> "Brokerage / Demat"
    AccountType.BOND -> "Bond"
    AccountType.SGB -> "Sovereign Gold Bond"
    AccountType.GOLD -> "Gold"
    AccountType.FNO_DERIVATIVES -> "F&O / Derivatives"
    AccountType.OTHER_INVESTMENT -> "Other Investment"
    AccountType.CASH -> "Cash"
    AccountType.UPI_LINKED -> "UPI-Linked"
    AccountType.WALLET -> "Wallet"
    AccountType.MEAL_BENEFIT -> "Meal / Benefit Card"
    AccountType.CUSTOM -> "Custom"
}

fun AccountType.groupTitle(): String = accountsListGroup.displayTitle()

fun AccountsListGroup.displayTitle(): String = when (this) {
    AccountsListGroup.BANK_AND_CASH -> "Bank & Cash Accounts"
    AccountsListGroup.MEAL_AND_BENEFIT -> "Meal & Benefit Cards"
    AccountsListGroup.CREDIT_AND_LOANS -> "Credit Cards & Loans"
    AccountsListGroup.RETIREMENT_AND_INVESTMENTS -> "Retirement & Investments"
}

internal data class AccountSection(
    val key: String,
    val group: AccountsListGroup,
    val title: String,
    val accounts: List<Account>,
    val aggregateAmount: Money,
    val aggregateLabel: String,
)

internal fun groupActiveAccounts(
    accounts: List<Account>,
    reconciliationsByAccountId: Map<String, AccountReconciliationResult> = emptyMap(),
): List<AccountSection> {
    val ordered = AccountsListGroup.entries
    val buckets = ordered.associateWith { mutableListOf<Account>() }
    accounts.forEach { account ->
        buckets.getValue(account.accountType.accountsListGroup).add(account)
    }
    return ordered.mapNotNull { group ->
        val sectionAccounts = buckets.getValue(group)
        if (sectionAccounts.isEmpty()) {
            null
        } else {
            val (amount, label) = aggregateForGroup(group, sectionAccounts, reconciliationsByAccountId)
            AccountSection(
                key = group.name,
                group = group,
                title = group.displayTitle(),
                accounts = sectionAccounts,
                aggregateAmount = amount,
                aggregateLabel = label,
            )
        }
    }
}

private fun aggregateForGroup(
    group: AccountsListGroup,
    accounts: List<Account>,
    reconciliationsByAccountId: Map<String, AccountReconciliationResult>,
): Pair<Money, String> {
    val currency = accounts.firstOrNull()?.currency ?: CurrencyCode.INR
    var total = 0L
    when (group) {
        AccountsListGroup.CREDIT_AND_LOANS -> {
            accounts.forEach { account ->
                val rec = reconciliationsByAccountId[account.id]
                val outstanding = rec?.outstandingLiability?.amountMinor
                    ?: account.creditCardOutstandingMinor
                    ?: kotlin.math.abs(minOf(0L, account.calculatedBalanceMinor))
                total = Math.addExact(total, outstanding)
            }
            return Money(total, currency) to "outstanding"
        }
        AccountsListGroup.MEAL_AND_BENEFIT -> {
            accounts.forEach { account ->
                val bal = reconciliationsByAccountId[account.id]?.calculatedBalance?.amountMinor
                    ?: account.calculatedBalanceMinor
                total = Math.addExact(total, bal)
            }
            return Money(total, currency) to "available"
        }
        AccountsListGroup.BANK_AND_CASH,
        AccountsListGroup.RETIREMENT_AND_INVESTMENTS,
        -> {
            accounts.forEach { account ->
                val bal = reconciliationsByAccountId[account.id]?.calculatedBalance?.amountMinor
                    ?: account.calculatedBalanceMinor
                total = Math.addExact(total, bal)
            }
            return Money(total, currency) to "total"
        }
    }
}

private fun formatBpsPercent(bps: Int): String =
    BigDecimal(bps).movePointLeft(2).stripTrailingZeros().toPlainString()

private val LOCAL_DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy, hh:mm a")

private fun formatEpochLocalDate(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(LOCAL_DATE_TIME_FORMATTER)
