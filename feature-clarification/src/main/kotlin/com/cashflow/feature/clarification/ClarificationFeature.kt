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
import com.cashflow.core.model.ClarificationStatus
import com.cashflow.core.model.ConfidenceLevel
import com.cashflow.core.ui.components.CashFlowEmptyView
import com.cashflow.core.ui.components.CashFlowLoadingView
import com.cashflow.core.ui.components.FeatureShellScreen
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
        title = "Pending Clarifications",
        subtitle = "Review uncertain or unmatched transactions using actionable notifications or this in-app queue. Zero overlay permissions.",
        badgeLabel = "${state.items.size} Pending",
        onBack = onBack,
    ) {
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
                        text = "Assistant Mode",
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
                    subtitle = "Every transaction is categorized. Uncertain SMS transactions will appear here automatically.",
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
                    onIgnore = { viewModel.ignoreTransaction(item.clarificationId) },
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
                ConfidenceBadge(level = item.confidenceLevel, score = item.confidenceScore, status = item.status)
            }

            Text(
                text = item.merchantOrRawText + (item.upiVpa?.let { " • $it" }.orEmpty()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = "Tap to classify instantly",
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
                    Text("Edit & Learn")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onRemindLater) {
                        Text("Remind Later")
                    }
                    TextButton(onClick = onIgnore) {
                        Text("Ignore", color = MaterialTheme.colorScheme.error)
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

/**
 * Screen 12: Expressive Material 3 Smart Clarification Sheet.
 * Presents formatted amount, bank + `••••1234`, `"What was this payment for?"`,
 * the 8 quick category options, merchant/recipient & description fields, full category picker,
 * opt-in local learning toggle respecting aggregator/P2P guards, Remind Later, and Ignore.
 */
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

    FeatureShellScreen(
        title = "Clarify Transaction",
        subtitle = "100% local learning — zero cloud AI or overlays.",
        badgeLabel = "NEW TRANSACTION",
        onBack = {
            viewModel.dismissKeepingInQueue()
            onBack()
        },
    ) {
        if (state.notFound) {
            item {
                CashFlowEmptyView(
                    title = "Transaction already handled",
                    subtitle = "This pending clarification is no longer open.",
                    actionLabel = "Back to Queue",
                    onAction = onBack,
                )
            }
            return@FeatureShellScreen
        }

        if (state.isLoading) {
            item(key = "clarification_loading") {
                CashFlowLoadingView(message = "Loading transaction details...")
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
                        label = { Text("Description / Notes (optional)") },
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
                            Text("Remind me later")
                        }
                        OutlinedButton(
                            onClick = viewModel::ignoreTransaction,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Ignore transaction", color = MaterialTheme.colorScheme.error)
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
        is LearningEligibility.OptInScopedOnly -> "Remember for ${eligibility.normalizedVpa} (opt-in)"
        is LearningEligibility.BlockedAggregator -> "Auto-learning disabled for ${eligibility.aggregatorName}"
        is LearningEligibility.NotEligible, null -> "Local merchant learning unavailable"
    }
    val subtitle = when (eligibility) {
        is LearningEligibility.Eligible -> "Automatically categorize future payments from this merchant locally on-device."
        is LearningEligibility.OptInScopedOnly -> eligibility.reason
        is LearningEligibility.BlockedAggregator -> eligibility.reason
        is LearningEligibility.NotEligible -> eligibility.reason
        null -> "Category applies to this transaction."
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
