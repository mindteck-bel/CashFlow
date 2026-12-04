package com.cashflow.feature.accounts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import com.cashflow.core.finance.AccountBalanceReconciler
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.finance.ReconciliationStatus
import com.cashflow.core.finance.ValueProvenance
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountClassification
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.AccountsListGroup
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.money.Money
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.ui.branding.InstitutionBrandIcon
import com.cashflow.core.ui.components.CashFlowCompactSelectField
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.accountCategorySkeleton
import com.cashflow.core.ui.components.accountsOverviewSkeleton
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.AccountPortfolioSummary
import com.cashflow.feature.accounts.domain.ManualAdjustmentMode
import com.cashflow.feature.accounts.domain.PendingDetectedAccountGroup
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max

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
            onOpenGroup = { group ->
                onNavigate(CashFlowRoute.AccountCategoryDetail(group = group.name))
            },
        )
    }
    composable<CashFlowRoute.AccountCategoryDetail> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.AccountCategoryDetail>()
        val group = runCatching { AccountsListGroup.valueOf(args.group) }.getOrNull()
            ?: AccountsListGroup.BANK_AND_CASH
        AccountCategoryDetailScreen(
            group = group,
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
    onOpenGroup: (AccountsListGroup) -> Unit,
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
        subtitle = "Manage your financial accounts",
        isLoading = state.isLoading,
        loadingMessage = "Loading accounts & balances...",
        loadingContent = { accountsOverviewSkeleton() },
        onBack = onBack,
    ) {
        item(key = "net_worth_card") {
            NetWorthOverviewCard(summary = state.portfolioSummary)
        }
        item(key = "asset_cards_grid") {
            AssetCategoryGrid(
                summary = state.portfolioSummary,
                onOpenGroup = onOpenGroup,
            )
        }
        item(key = "credit_cards_card") {
            CreditCardsOverviewCard(
                summary = state.portfolioSummary,
                onClick = { onOpenGroup(AccountsListGroup.CREDIT_CARDS) },
            )
        }
        item(key = "loans_card") {
            LoansOverviewCard(
                summary = state.portfolioSummary,
                onClick = { onOpenGroup(AccountsListGroup.LOANS) },
            )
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

        item(key = "add_account_cta") {
            Button(
                onClick = { showAddForm = !showAddForm },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Add account" },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (showAddForm) "Close" else "Add account")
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
                AddAccountFormCard(
                    nameInput = nameInput,
                    onNameChange = { nameInput = it },
                    typeInput = typeInput,
                    onTypeChange = { typeInput = it },
                    typeOptions = CREATABLE_ACCOUNT_TYPES,
                    lockTypeSelection = false,
                    institutionInput = institutionInput,
                    onInstitutionChange = { institutionInput = it },
                    suffixInput = suffixInput,
                    onSuffixChange = { suffixInput = it },
                    openingInput = openingInput,
                    onOpeningChange = { openingInput = it },
                    creditLimitInput = creditLimitInput,
                    onCreditLimitChange = { creditLimitInput = it },
                    trackIndividually = trackIndividually,
                    onTrackIndividuallyChange = { trackIndividually = it },
                    loanOriginalPrincipalInput = loanOriginalPrincipalInput,
                    onLoanOriginalPrincipalChange = { loanOriginalPrincipalInput = it },
                    loanInterestRateInput = loanInterestRateInput,
                    onLoanInterestRateChange = { loanInterestRateInput = it },
                    loanEmiAmountInput = loanEmiAmountInput,
                    onLoanEmiAmountChange = { loanEmiAmountInput = it },
                    loanEmiDayInput = loanEmiDayInput,
                    onLoanEmiDayChange = { loanEmiDayInput = it },
                    onSave = {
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
                )
            }
        }

        if (state.activeAccounts.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "No active accounts yet",
                    subtitle = "Add your bank, credit card, loan, wallet, or cash accounts.",
                    actionLabel = "Add account",
                    onAction = { showAddForm = true },
                )
            }
        }

        if (state.archivedAccounts.isNotEmpty()) {
            item(key = "archived_accounts_header", contentType = "section_header") {
                Text(
                    "Archived Accounts (${state.archivedAccounts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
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

@Composable
fun AccountCategoryDetailScreen(
    group: AccountsListGroup,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    viewModel: AccountManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val defaultType = remember(group) { group.defaultCreatableAccountType() }
    val typeOptions = remember(group) {
        CREATABLE_ACCOUNT_TYPES.filter { it.accountsListGroup == group }.ifEmpty { listOf(defaultType) }
    }
    var showAddForm by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var typeInput by remember(group) { mutableStateOf(defaultType) }
    var institutionInput by remember { mutableStateOf("") }
    var suffixInput by remember { mutableStateOf("") }
    var openingInput by remember { mutableStateOf("0.00") }
    var creditLimitInput by remember { mutableStateOf("") }
    var trackIndividually by remember { mutableStateOf(true) }
    var loanOriginalPrincipalInput by remember { mutableStateOf("") }
    var loanInterestRateInput by remember { mutableStateOf("") }
    var loanEmiAmountInput by remember { mutableStateOf("") }
    var loanEmiDayInput by remember { mutableStateOf("") }

    val detailAccounts = remember(state.activeAccounts, state.customTypesById, group) {
        state.activeAccounts.filter {
            AccountClassification.accountsListGroup(it, state.customTypesById) == group
        }
    }

    FeatureShellScreen(
        title = group.displayTitle(),
        isLoading = state.isLoading,
        loadingMessage = "Loading accounts...",
        loadingContent = { accountCategorySkeleton() },
        onBack = onBack,
    ) {
        state.statusMessage?.let { msg ->
            item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Text(msg, modifier = Modifier.padding(12.dp))
                }
            }
        }

        if (detailAccounts.isEmpty() && !showAddForm) {
            item(key = "empty_group_${group.name}") {
                CashFlowEmptyView(
                    title = "No ${group.displayTitle().lowercase()} yet",
                    subtitle = "Add an account to track balances here.",
                    actionLabel = "Add account",
                    onAction = {
                        typeInput = defaultType
                        showAddForm = true
                    },
                )
            }
        } else {
            items(
                items = detailAccounts,
                key = { it.id },
                contentType = { "account_card" },
            ) { account ->
                AccountCard(
                    account = account,
                    reconciliation = state.reconciliationsByAccountId[account.id],
                    onClick = { onOpenDetail(account.id) },
                    onToggleArchive = { viewModel.setArchived(account.id, archived = true) },
                )
            }
        }

        if (showAddForm) {
            item(key = "category_add_form") {
                AddAccountFormCard(
                    nameInput = nameInput,
                    onNameChange = { nameInput = it },
                    typeInput = typeInput,
                    onTypeChange = { typeInput = it },
                    typeOptions = typeOptions,
                    lockTypeSelection = typeOptions.size <= 1,
                    institutionInput = institutionInput,
                    onInstitutionChange = { institutionInput = it },
                    suffixInput = suffixInput,
                    onSuffixChange = { suffixInput = it },
                    openingInput = openingInput,
                    onOpeningChange = { openingInput = it },
                    creditLimitInput = creditLimitInput,
                    onCreditLimitChange = { creditLimitInput = it },
                    trackIndividually = trackIndividually,
                    onTrackIndividuallyChange = { trackIndividually = it },
                    loanOriginalPrincipalInput = loanOriginalPrincipalInput,
                    onLoanOriginalPrincipalChange = { loanOriginalPrincipalInput = it },
                    loanInterestRateInput = loanInterestRateInput,
                    onLoanInterestRateChange = { loanInterestRateInput = it },
                    loanEmiAmountInput = loanEmiAmountInput,
                    onLoanEmiAmountChange = { loanEmiAmountInput = it },
                    loanEmiDayInput = loanEmiDayInput,
                    onLoanEmiDayChange = { loanEmiDayInput = it },
                    onSave = {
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
                        typeInput = defaultType
                        showAddForm = false
                    },
                )
            }
        }

        item(key = "category_add_cta") {
            Button(
                onClick = {
                    if (!showAddForm) {
                        typeInput = defaultType
                    }
                    showAddForm = !showAddForm
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Add ${group.displayTitle()} account" },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (showAddForm) "Close" else "Add ${group.displayTitle()} account")
            }
        }
    }
}

@Composable
private fun AddAccountFormCard(
    nameInput: String,
    onNameChange: (String) -> Unit,
    typeInput: AccountType,
    onTypeChange: (AccountType) -> Unit,
    typeOptions: List<AccountType>,
    lockTypeSelection: Boolean,
    institutionInput: String,
    onInstitutionChange: (String) -> Unit,
    suffixInput: String,
    onSuffixChange: (String) -> Unit,
    openingInput: String,
    onOpeningChange: (String) -> Unit,
    creditLimitInput: String,
    onCreditLimitChange: (String) -> Unit,
    trackIndividually: Boolean,
    onTrackIndividuallyChange: (Boolean) -> Unit,
    loanOriginalPrincipalInput: String,
    onLoanOriginalPrincipalChange: (String) -> Unit,
    loanInterestRateInput: String,
    onLoanInterestRateChange: (String) -> Unit,
    loanEmiAmountInput: String,
    onLoanEmiAmountChange: (String) -> Unit,
    loanEmiDayInput: String,
    onLoanEmiDayChange: (String) -> Unit,
    onSave: () -> Unit,
) {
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
                onValueChange = onNameChange,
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
            if (lockTypeSelection) {
                OutlinedTextField(
                    value = typeInput.displayLabel(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Account type") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                CashFlowCompactSelectField(
                    label = "Account type",
                    selected = typeInput,
                    options = typeOptions,
                    optionLabel = { it.displayLabel() },
                    onSelected = onTypeChange,
                    searchable = true,
                )
            }
            OutlinedTextField(
                value = institutionInput,
                onValueChange = onInstitutionChange,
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
                onValueChange = onSuffixChange,
                label = { Text("Last 4 digits (optional)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = openingInput,
                onValueChange = onOpeningChange,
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
                    onValueChange = onCreditLimitChange,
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
                    Text(
                        "Track card purchases individually (exclude bill payments)",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = trackIndividually, onCheckedChange = onTrackIndividuallyChange)
                }
            }
            if (typeInput == AccountType.LOAN) {
                OutlinedTextField(
                    value = loanOriginalPrincipalInput,
                    onValueChange = onLoanOriginalPrincipalChange,
                    label = { Text("Original loan amount (optional)") },
                    prefix = { Text("₹") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = loanInterestRateInput,
                        onValueChange = onLoanInterestRateChange,
                        label = { Text("Interest % p.a.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = loanEmiDayInput,
                        onValueChange = onLoanEmiDayChange,
                        label = { Text("EMI day (1–31)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = loanEmiAmountInput,
                    onValueChange = onLoanEmiAmountChange,
                    label = { Text("Monthly EMI (optional)") },
                    prefix = { Text("₹") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
                Text("Save Account")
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
private fun NetWorthOverviewCard(summary: AccountPortfolioSummary) {
    val semantics = CashFlowTheme.semanticColors
    val assets = summary.totalAssets.amountMinor.toDouble()
    val liabilities = summary.totalLiabilities.amountMinor.toDouble()
    val total = max(assets + liabilities, 1.0)
    val assetShare = (assets / total).toFloat().coerceIn(0f, 1f)
    val liabilityShare = 1f - assetShare
    val assetPct = BigDecimal(assets * 100.0 / total).setScale(1, RoundingMode.HALF_UP)
    val liabilityPct = BigDecimal(liabilities * 100.0 / total).setScale(1, RoundingMode.HALF_UP)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Net worth ${summary.netWorth.formatDisplay()}" },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        listOf(semantics.heroGradientStart, semantics.heroGradientEnd),
                    ),
                )
                .padding(CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AccountBalanceWallet,
                    contentDescription = null,
                    tint = semantics.heroContentMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Net worth",
                    style = MaterialTheme.typography.labelLarge,
                    color = semantics.heroContentMuted,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Net worth equals eligible assets minus liabilities",
                    tint = semantics.heroContentMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = summary.netWorth.formatDisplay(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = semantics.heroContent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Assets", style = MaterialTheme.typography.labelSmall, color = semantics.heroContentMuted)
                    Text(
                        text = summary.totalAssets.formatDisplay(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = semantics.heroIncome,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .width(1.dp)
                        .height(36.dp)
                        .background(semantics.heroContentMuted.copy(alpha = 0.35f)),
                )
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Liabilities", style = MaterialTheme.typography.labelSmall, color = semantics.heroContentMuted)
                    Text(
                        text = summary.totalLiabilities.formatDisplay(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = semantics.heroExpense,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.25f)),
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .weight(max(assetShare, 0.001f))
                                .height(10.dp)
                                .background(semantics.heroIncome),
                        )
                        Box(
                            modifier = Modifier
                                .weight(max(liabilityShare, 0.001f))
                                .height(10.dp)
                                .background(semantics.heroExpense),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "$assetPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantics.heroIncome,
                    )
                    Text(
                        text = "$liabilityPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = semantics.heroExpense,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssetCategoryGrid(
    summary: AccountPortfolioSummary,
    onOpenGroup: (AccountsListGroup) -> Unit,
) {
    val investmentMissing = summary.investmentProvenance == ValueProvenance.NONE
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CompactAssetCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.AccountBalance,
                title = "Bank & Cash",
                amountText = summary.bankAndCashBalances.formatDisplay(),
                countText = accountCountLabel(summary.bankAndCashAccountCount),
                onClick = { onOpenGroup(AccountsListGroup.BANK_AND_CASH) },
            )
            CompactAssetCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Restaurant,
                title = "Meal & Benefit Cards",
                amountText = summary.mealBenefitBalances.formatDisplay(),
                countText = accountCountLabel(summary.mealBenefitAccountCount),
                onClick = { onOpenGroup(AccountsListGroup.MEAL_AND_BENEFIT) },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CompactAssetCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.ShowChart,
                title = "Investments",
                amountText = if (investmentMissing) "—" else summary.investmentValue.formatDisplay(),
                countText = if (investmentMissing) {
                    "No valuation yet"
                } else {
                    accountCountLabel(summary.investmentAccountCount)
                },
                onClick = { onOpenGroup(AccountsListGroup.INVESTMENTS) },
            )
            CompactAssetCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Savings,
                title = "Retirement",
                amountText = summary.retirementSavings.formatDisplay(),
                countText = accountCountLabel(summary.retirementAccountCount),
                onClick = { onOpenGroup(AccountsListGroup.RETIREMENT) },
            )
        }
    }
}

@Composable
private fun CompactAssetCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    amountText: String,
    countText: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier
            .semantics { role = Role.Button; contentDescription = "$title $amountText $countText" }
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CreditCardsOverviewCard(
    summary: AccountPortfolioSummary,
    onClick: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    val limit = summary.totalCreditLimit.amountMinor
    val outstanding = summary.creditCardOutstanding.amountMinor
    val utilisation = if (limit > 0L) {
        outstanding.toDouble() / limit.toDouble()
    } else {
        0.0
    }
    val utilisationPct = BigDecimal(utilisation * 100.0).setScale(1, RoundingMode.HALF_UP)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Button
                contentDescription = "Credit cards outstanding ${summary.creditCardOutstanding.formatDisplay()}"
            }
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CreditCard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Credit Cards", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Outstanding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = summary.creditCardOutstanding.formatDisplay(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = semantics.expense,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Available credit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = summary.totalAvailableCreditLimit.formatDisplay(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (limit > 0L) {
                LinearProgressIndicator(
                    progress = { utilisation.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Utilisation: $utilisationPct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Limit: ${summary.totalCreditLimit.formatDisplay()} · ${accountCountLabel(summary.creditCardAccountCount)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = accountCountLabel(summary.creditCardAccountCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoansOverviewCard(
    summary: AccountPortfolioSummary,
    onClick: () -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Button
                contentDescription = "Loans principal ${summary.loanPrincipalOutstanding.formatDisplay()}"
            }
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Payments,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Loans", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Principal outstanding",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = summary.loanPrincipalOutstanding.formatDisplay(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = semantics.expense,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = accountCountLabel(summary.loanAccountCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun accountCountLabel(count: Int): String =
    if (count == 1) "1 account" else "$count accounts"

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
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onClick),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    InstitutionBrandIcon(
                        institutionName = account.institutionName ?: account.name,
                        size = if (compact) 32.dp else 36.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            account.name,
                            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(account.accountType.displayLabel())
                                account.maskedNumber?.let { append(" • ••••$it") }
                                    ?: account.institutionName?.let { append(" • $it") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
    AccountsListGroup.BANK_AND_CASH -> "Bank & Cash"
    AccountsListGroup.MEAL_AND_BENEFIT -> "Meal & Benefit Cards"
    AccountsListGroup.INVESTMENTS -> "Investments"
    AccountsListGroup.RETIREMENT -> "Retirement"
    AccountsListGroup.CREDIT_CARDS -> "Credit Cards"
    AccountsListGroup.LOANS -> "Loans"
}

fun AccountsListGroup.defaultCreatableAccountType(): AccountType = when (this) {
    AccountsListGroup.BANK_AND_CASH -> AccountType.SAVINGS
    AccountsListGroup.MEAL_AND_BENEFIT -> AccountType.MEAL_BENEFIT
    AccountsListGroup.INVESTMENTS -> AccountType.MUTUAL_FUND
    AccountsListGroup.RETIREMENT -> AccountType.EPF
    AccountsListGroup.CREDIT_CARDS -> AccountType.CREDIT_CARD
    AccountsListGroup.LOANS -> AccountType.LOAN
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
    customTypesById: Map<String, CustomAccountType> = emptyMap(),
): List<AccountSection> {
    val ordered = AccountsListGroup.entries
    val buckets = ordered.associateWith { mutableListOf<Account>() }
    accounts.forEach { account ->
        buckets.getValue(AccountClassification.accountsListGroup(account, customTypesById)).add(account)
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
        AccountsListGroup.CREDIT_CARDS,
        AccountsListGroup.LOANS,
        -> {
            accounts.forEach { account ->
                val rec = reconciliationsByAccountId[account.id]
                val outstanding = rec?.outstandingLiability?.amountMinor
                    ?: account.creditCardOutstandingMinor
                    ?: kotlin.math.abs(
                        rec?.calculatedBalance?.amountMinor ?: account.calculatedBalanceMinor,
                    )
                total = Math.addExact(total, outstanding)
            }
            return Money(total, currency) to if (group == AccountsListGroup.LOANS) "principal" else "outstanding"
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
        AccountsListGroup.INVESTMENTS,
        AccountsListGroup.RETIREMENT,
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
