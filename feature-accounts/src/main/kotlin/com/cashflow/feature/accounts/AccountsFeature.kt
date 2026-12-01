package com.cashflow.feature.accounts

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
import com.cashflow.core.finance.AccountReconciliationResult
import com.cashflow.core.finance.ReconciliationStatus
import com.cashflow.core.model.Account
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.TransactionDirection
import com.cashflow.core.money.Money
import com.cashflow.core.time.CashFlowDateFormatter
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.feature.accounts.domain.AccountInput
import com.cashflow.feature.accounts.domain.ManualAdjustmentMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

    FeatureShellScreen(
        title = "Accounts",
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
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Total balance",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Calculated", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = state.portfolioSummary.netCalculatedBalance.formatDisplay(),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Bank reported", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = state.portfolioSummary.totalReportedBalance?.formatDisplay() ?: "—",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    if (state.portfolioSummary.excludedTransferVolume.amountMinor > 0L ||
                        state.portfolioSummary.excludedCardSettlementVolume.amountMinor > 0L
                    ) {
                        Text(
                            text = "Excluded transfers: ${state.portfolioSummary.excludedTransferVolume.formatDisplay()} • Card bills: ${state.portfolioSummary.excludedCardSettlementVolume.formatDisplay()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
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
                            label = { Text("Account Name (e.g. HDFC Savings)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                AccountType.SAVINGS,
                                AccountType.SALARY,
                                AccountType.CREDIT_CARD,
                                AccountType.CASH,
                                AccountType.UPI_LINKED,
                                AccountType.CUSTOM,
                            ).forEach { t ->
                                FilterChip(
                                    selected = typeInput == t,
                                    onClick = { typeInput = t },
                                    label = { Text(t.displayLabel()) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = institutionInput,
                            onValueChange = { institutionInput = it },
                            label = { Text("Bank name (optional)") },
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
                            label = { Text("Starting balance") },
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
                                    ),
                                )
                                nameInput = ""
                                institutionInput = ""
                                suffixInput = ""
                                openingInput = "0.00"
                                creditLimitInput = ""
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
                    subtitle = "Add your bank, credit card, cash, UPI-linked, or custom accounts.",
                    actionLabel = "Add Account",
                    onAction = { showAddForm = true },
                )
            }
        } else {
            items(
                items = state.activeAccounts,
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

@Composable
private fun AccountCard(
    account: Account,
    reconciliation: AccountReconciliationResult?,
    onClick: () -> Unit,
    onToggleArchive: () -> Unit,
) {
    val calc = reconciliation?.calculatedBalance ?: Money(account.calculatedBalanceMinor, account.currency)
    val reported = reconciliation?.reportedBalance
    val reportedAt = reconciliation?.reportedAtEpochMs

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(CashFlowTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(account.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = buildString {
                            append(account.accountType.displayLabel())
                            account.institutionName?.let { append(" • $it") }
                            account.maskedNumber?.let { append(" • ••••$it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onToggleArchive) {
                    Text(if (account.isArchived) "Restore" else "Archive")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Balance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(calc.formatDisplay(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Bank balance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = reported?.formatDisplay() ?: "Not synced yet",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    reportedAt?.let {
                        Text(
                            text = "Updated ${formatEpochLocalDate(it)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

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

    var adjustAmount by remember(account?.id) { mutableStateOf("") }
    var editName by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.name.orEmpty()) }
    var editInstitution by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.institutionName.orEmpty()) }
    var editSuffix by remember(account?.id, account?.updatedAtEpochMs) { mutableStateOf(account?.maskedNumber.orEmpty()) }
    var editOpening by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.openingBalance?.toBigDecimal()?.toPlainString() ?: "0.00")
    }
    var editTrackIndividually by remember(account?.id, account?.updatedAtEpochMs) {
        mutableStateOf(account?.trackCardPurchasesIndividually ?: true)
    }

    FeatureShellScreen(
        title = account?.name ?: "Account",
        onBack = onBack,
    ) {
        if (!state.isLoading && account == null) {
            item {
                CashFlowEmptyView(
                    title = "Account not found",
                    subtitle = "Return to account management to view active accounts.",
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
                            Text("Balance overview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            SummaryRow("Starting balance", rec.openingBalance.formatDisplay())
                            SummaryRow("Current balance", rec.calculatedBalance.formatDisplay())
                            SummaryRow(
                                "Bank balance",
                                rec.reportedBalance?.formatDisplay() ?: "Not synced yet",
                            )
                            rec.reportedAtEpochMs?.let {
                                SummaryRow("Last updated", formatEpochLocalDate(it))
                            }
                            SummaryRow(
                                "Difference",
                                rec.discrepancy?.formatDisplay() ?: "—",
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
                        Text("Update balance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = adjustAmount,
                            onValueChange = { adjustAmount = it },
                            label = { Text("Actual balance right now") },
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
                            label = { Text("Bank name (optional)") },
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
                            label = { Text("Starting balance") },
                            prefix = { Text("₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (account.accountType == AccountType.CREDIT_CARD) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Track card purchases individually", style = MaterialTheme.typography.bodySmall)
                                Switch(checked = editTrackIndividually, onCheckedChange = { editTrackIndividually = it })
                            }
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
                                        trackCardPurchasesIndividually = editTrackIndividually,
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
                            Text(txn.recipientName ?: txn.rawMerchantText ?: txn.transactionType.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                CashFlowDateFormatter.formatDisplay(txn.localDate),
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
    AccountType.CREDIT_CARD -> "Credit Card"
    AccountType.LOAN -> "Loan"
    AccountType.CASH -> "Cash"
    AccountType.UPI_LINKED -> "UPI-Linked"
    AccountType.WALLET -> "Wallet"
    AccountType.CUSTOM -> "Custom"
}

private val LOCAL_DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy, hh:mm a")

private fun formatEpochLocalDate(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(LOCAL_DATE_TIME_FORMATTER)
