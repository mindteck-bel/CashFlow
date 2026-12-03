package com.cashflow.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.components.CashFlowAmountText
import com.cashflow.core.designsystem.components.CashFlowExpressiveIconBadge
import com.cashflow.core.designsystem.components.CashFlowListSurface
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.components.CashFlowSurfaceVariant
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.money.Money

/**
 * Shared ledger / list row: leading chrome, single-line title, optional multiline
 * description, and a trailing amount or custom action slot.
 */
@Composable
fun CashFlowListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleMaxLines: Int = 2,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    amount: Money? = null,
    amountSentiment: MoneySentiment = MoneySentiment.NEUTRAL,
    amountStyle: TextStyle = MaterialTheme.typography.titleMedium,
    onClick: (() -> Unit)? = null,
    variant: CashFlowSurfaceVariant = CashFlowSurfaceVariant.Borderless,
    contentPadding: PaddingValues? = null,
) {
    CashFlowListSurface(
        modifier = modifier,
        onClick = onClick,
        variant = variant,
        contentPadding = contentPadding,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
        ) {
            if (leading != null) {
                leading()
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CashFlowSingleLineText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    allowEllipsis = true,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                trailing != null -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        content = trailing,
                    )
                }
                amount != null -> {
                    MoneyText(
                        money = amount,
                        style = amountStyle,
                        sentiment = amountSentiment,
                        allowEllipsis = true,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

/**
 * Label + trailing amount / value row for KPIs, summary sheets, and detail lines.
 * Label may wrap once only when [labelMaxLines] > 1; amount stays single-line.
 */
@Composable
fun CashFlowAmountLabelRow(
    label: String,
    modifier: Modifier = Modifier,
    amount: Money? = null,
    formattedValue: String? = null,
    amountSentiment: MoneySentiment = MoneySentiment.NEUTRAL,
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    labelMaxLines: Int = 1,
    valueColor: Color? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = labelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = labelMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = CashFlowTheme.spacing.sm),
        )
        when {
            amount != null -> MoneyText(
                money = amount,
                style = valueStyle,
                sentiment = amountSentiment,
                colorOverride = valueColor,
                allowEllipsis = true,
                textAlign = TextAlign.End,
            )
            !formattedValue.isNullOrBlank() -> CashFlowAmountText(
                text = formattedValue,
                style = valueStyle,
                color = valueColor ?: MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                allowEllipsis = true,
            )
        }
    }
}

/**
 * Settings / preference navigation row with optional description and trailing
 * chevron or custom control (e.g. switch).
 */
@Composable
fun CashFlowSettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    showChevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    variant: CashFlowSurfaceVariant = CashFlowSurfaceVariant.Borderless,
) {
    CashFlowListSurface(
        modifier = modifier,
        onClick = onClick,
        variant = variant,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            if (leadingIcon != null) {
                CashFlowExpressiveIconBadge(
                    icon = leadingIcon,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                CashFlowSingleLineText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    allowEllipsis = true,
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                trailing != null -> trailing()
                showChevron && onClick != null -> {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/**
 * Convenience switch row built on [CashFlowSettingsRow].
 */
@Composable
fun CashFlowSettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    CashFlowSettingsRow(
        title = title,
        description = description,
        modifier = modifier,
        showChevron = false,
        onClick = if (enabled) {
            { onCheckedChange(!checked) }
        } else {
            null
        },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    )
}

/**
 * Two-column metric pair (e.g. Monthly / Yearly) with shared amount formatting.
 */
@Composable
fun CashFlowMetricPair(
    leftLabel: String,
    leftAmount: Money,
    rightLabel: String,
    rightAmount: Money,
    modifier: Modifier = Modifier,
    leftSentiment: MoneySentiment = MoneySentiment.NEUTRAL,
    rightSentiment: MoneySentiment = MoneySentiment.NEUTRAL,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
    ) {
        MetricCell(
            label = leftLabel,
            amount = leftAmount,
            sentiment = leftSentiment,
            modifier = Modifier.weight(1f),
        )
        MetricCell(
            label = rightLabel,
            amount = rightAmount,
            sentiment = rightSentiment,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MetricCell(
    label: String,
    amount: Money,
    sentiment: MoneySentiment,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CashFlowSingleLineText(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            allowEllipsis = true,
        )
        MoneyText(
            money = amount,
            style = MaterialTheme.typography.titleMedium,
            sentiment = sentiment,
            allowEllipsis = true,
        )
    }
}
