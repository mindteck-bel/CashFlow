package com.cashflow.feature.clarification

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.cashflow.core.model.AccountType
import com.cashflow.core.model.ClarificationPromptReason
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.FeatureShellScreen
import com.cashflow.core.ui.components.clarificationDetailSkeleton
import com.cashflow.core.ui.navigation.CashFlowRoute
import com.cashflow.feature.clarification.policy.ClarificationInteractionMode

fun NavGraphBuilder.clarificationNavGraph(
    onBack: () -> Unit,
    onNavigate: (CashFlowRoute) -> Unit,
) {
    composable<CashFlowRoute.PendingClarifications> {
        PendingClarificationsScreen(
            onBack = onBack,
            onOpenSheet = { id -> onNavigate(CashFlowRoute.SmartClarificationSheet(id)) },
        )
    }
    composable<CashFlowRoute.SmartClarificationSheet> { backStack ->
        val args = backStack.toRoute<CashFlowRoute.SmartClarificationSheet>()
        SmartClarificationSheetScreen(
            clarificationId = args.clarificationId,
            onBack = onBack,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PendingClarificationsScreen(
    onBack: () -> Unit,
    onOpenSheet: (String) -> Unit,
    viewModel: PendingClarificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    FeatureShellScreen(
        title = "Needs Review",
        isLoading = state.isLoading,
        loadingMessage = "Checking review queue...",
        onBack = onBack,
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(CashFlowTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Alert mode",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ClarificationInteractionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.interactionMode == mode,
                                onClick = { viewModel.setInteractionMode(mode) },
                                label = { Text(mode.displayName) },
                            )
                        }
                    }
                    Text(
                        text = state.interactionMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        state.feedbackBanner?.let { banner ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = banner,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }

        if (state.items.isEmpty()) {
            item {
                CashFlowEmptyView(
                    title = "All caught up",
                    subtitle = "No transactions waiting for review.",
                )
            }
        } else {
            items(state.items, key = { it.clarificationId }, contentType = { "clarification_card" }) { item ->
                PendingClarificationCard(
                    item = item,
                    onOpenDetails = { onOpenSheet(item.clarificationId) },
                    onQuickCategorize = { catId, label ->
                        viewModel.quickCategorize(item.clarificationId, catId, label)
                    },
                    onRemindLater = { viewModel.remindLater(item.clarificationId) },
                    onIgnore = {
                        if (item.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP) {
                            viewModel.ignoreAccountOwnership(item.clarificationId)
                        } else {
                            viewModel.ignoreTransaction(item.clarificationId)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingClarificationCard(
    item: PendingClarificationItemUi,
    onOpenDetails: () -> Unit,
    onQuickCategorize: (String, String) -> Unit,
    onRemindLater: () -> Unit,
    onIgnore: () -> Unit,
) {
    val isAccountOwnership = item.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                    Text(
                        text = "${item.formattedAmount} ${item.directionLabel}",
                        style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.accountLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isAccountOwnership) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = "Confirm account",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    ConfidenceBadge(level = item.confidenceLevel, score = item.confidenceScore, status = item.status)
                }
            }

            Text(
                text = item.merchantOrRawText + (item.upiVpa?.let { " • $it" }.orEmpty()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.upiNarration?.takeIf { it.isNotBlank() }?.let { narration ->
                Text(
                    text = "UPI remark: $narration",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isAccountOwnership) {
                Text(
                    text = "Is ${item.accountLabel} one of your accounts?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Button(onClick = onOpenDetails) {
                        Text("Confirm account")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onRemindLater) {
                            Text("Later")
                        }
                        TextButton(onClick = onIgnore) {
                            Text("Not mine", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            } else {
                Text(
                    text = "Tap a category",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SmartQuickCategories.ALL_EIGHT.take(4).forEach { cat ->
                        FilterChip(
                            selected = false,
                            onClick = { onQuickCategorize(cat.id, cat.label) },
                            label = { Text(cat.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = onOpenDetails) {
                        Text("Edit")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onRemindLater) {
                            Text("Later")
                        }
                        TextButton(onClick = onIgnore) {
                            Text("Ignore", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfidenceBadge(
    level: ConfidenceLevel,
    score: Int,
    status: ClarificationStatus,
) {
    val container = when {
        status == ClarificationStatus.SNOOZED -> MaterialTheme.colorScheme.tertiaryContainer
        level == ConfidenceLevel.LOW -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when {
        status == ClarificationStatus.SNOOZED -> MaterialTheme.colorScheme.onTertiaryContainer
        level == ConfidenceLevel.LOW -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val label = if (status == ClarificationStatus.SNOOZED) {
        "Snoozed"
    } else {
        "${level.name.lowercase().replaceFirstChar { it.uppercase() }} ($score%)"
    }
    Surface(color = container, shape = MaterialTheme.shapes.small) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartClarificationSheetScreen(
    clarificationId: String,
    onBack: () -> Unit,
    viewModel: SmartClarificationSheetViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(clarificationId) {
        viewModel.load(clarificationId)
    }

    LaunchedEffect(state.completed) {
        if (state.completed) {
            onBack()
        }
    }

    val isOwnershipFlow = state.promptReason == ClarificationPromptReason.CONFIRM_ACCOUNT_OWNERSHIP

    FeatureShellScreen(
        title = if (isOwnershipFlow) "Confirm Account" else "Review Transaction",
        isLoading = !state.notFound && state.isLoading,
        loadingMessage = "Loading details...",
        loadingContent = { clarificationDetailSkeleton() },
        onBack = {
            viewModel.dismissKeepingInQueue()
            onBack()
        },
    ) {
        if (state.notFound) {
            item {
                CashFlowEmptyView(
                    title = "Already handled",
                    subtitle = "This item is no longer waiting for review.",
                    actionLabel = "Back",
                    onAction = onBack,
                )
            }
            return@FeatureShellScreen
        }

        if (isOwnershipFlow) {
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
                        Text(
                            text = "DETECTED ACCOUNT",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = state.accountDisplay,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "${state.formattedAmountHeader} • ${state.merchantOrRecipient.ifBlank { "Transaction" }}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            if (state.confirmedAccounts.isNotEmpty()) {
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
                            Text(
                                text = "Link to an existing account",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.confirmedAccounts.forEach { acc ->
                                    FilterChip(
                                        selected = state.selectedLinkAccountId == acc.id,
                                        onClick = { viewModel.selectLinkAccount(acc.id) },
                                        label = { Text(acc.name) },
                                    )
                                }
                            }
                            Button(
                                onClick = viewModel::confirmOwnershipByLinking,
                                enabled = state.selectedLinkAccountId != null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Link to selected account")
                            }
                        }
                    }
                }
            }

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
                        Text(
                            text = "Add as a new account",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedTextField(
                            value = state.newAccountName,
                            onValueChange = viewModel::updateNewAccountName,
                            label = { Text("Account name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            listOf(
                                AccountType.SAVINGS to "Savings",
                                AccountType.SALARY to "Salary",
                                AccountType.CREDIT_CARD to "Credit Card",
                                AccountType.LOAN to "Loan",
                                AccountType.WALLET to "Wallet",
                                AccountType.MEAL_BENEFIT to "Meal / Benefit Card",
                            ).forEach { (type, label) ->
                                FilterChip(
                                    selected = state.newAccountType == type,
                                    onClick = { viewModel.selectNewAccountType(type) },
                                    label = { Text(label) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.newAccountInstitution,
                            onValueChange = viewModel::updateNewAccountInstitution,
                            label = { Text("Bank / lender name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.newAccountMask,
                            onValueChange = viewModel::updateNewAccountMask,
                            label = { Text("Last 4 digits") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = viewModel::confirmOwnershipByCreatingAccount,
                            enabled = state.newAccountName.trim().length >= 2,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Confirm & add my account")
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = viewModel::remindLater,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Later")
                    }
                    OutlinedButton(
                        onClick = viewModel::confirmOwnershipNotMyAccount,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Not my account", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        } else {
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
                        Text(
                            text = "NEW TRANSACTION",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = state.formattedAmountHeader,
                            style = MaterialTheme.typography.headlineMedium.withTabularNumerals(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = state.accountDisplay,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "What was this payment for?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SmartQuickCategories.ALL_EIGHT.forEach { option ->
                            FilterChip(
                                selected = state.selectedCategoryId == option.id,
                                onClick = { viewModel.selectCategory(option.id) },
                                label = { Text(option.label) },
                            )
                        }
                    }

                    TextButton(onClick = viewModel::toggleAllCategoriesPicker) {
                        Text(
                            if (state.showAllCategoriesPicker) {
                                "Hide other categories"
                            } else {
                                "Choose another category"
                            },
                        )
                    }

                    if (state.showAllCategoriesPicker) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.allCategories.forEach { cat ->
                                FilterChip(
                                    selected = state.selectedCategoryId == cat.id,
                                    onClick = { viewModel.selectCategory(cat.id) },
                                    label = { Text(cat.name) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.merchantOrRecipient,
                        onValueChange = viewModel::updateMerchantOrRecipient,
                        label = { Text("Merchant / Recipient") },
                        supportingText = state.upiVpa?.let { vpa -> { Text("UPI: $vpa") } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.description,
                        onValueChange = viewModel::updateDescription,
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                LocalLearningCard(
                    eligibility = state.learningEligibility,
                    checked = state.rememberLocally,
                    onCheckedChange = viewModel::setRememberLocally,
                )
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = viewModel::saveAndCategorize,
                        enabled = state.selectedCategoryId != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save & Categorize")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::remindLater,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Later")
                        }
                        OutlinedButton(
                            onClick = viewModel::ignoreTransaction,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Ignore", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalLearningCard(
    eligibility: LearningEligibility?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val canToggle = eligibility is LearningEligibility.Eligible || eligibility is LearningEligibility.OptInScopedOnly
    val title = when (eligibility) {
        is LearningEligibility.Eligible -> "Remember for ${eligibility.displayLabel}"
        is LearningEligibility.OptInScopedOnly -> "Remember for ${eligibility.normalizedVpa}"
        is LearningEligibility.BlockedAggregator -> "Rule skipped for ${eligibility.aggregatorName}"
        is LearningEligibility.NotEligible, null -> "Don't save a rule for this payment"
    }
    val subtitle = when (eligibility) {
        is LearningEligibility.Eligible -> "Use this category for future payments to this merchant."
        is LearningEligibility.OptInScopedOnly -> eligibility.reason
        is LearningEligibility.BlockedAggregator -> eligibility.reason
        is LearningEligibility.NotEligible -> eligibility.reason
        null -> "Applies to this transaction only."
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CashFlowTheme.spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked && canToggle,
                onCheckedChange = onCheckedChange,
                enabled = canToggle,
            )
        }
    }
}
