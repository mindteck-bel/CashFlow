package com.cashflow.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodResolver

/**
 * Single-row financial period control:
 * `[Kind ▼] [‹] [30 Nov – 30 Dec] [›]`
 *
 * Kind changes go through [onKindSelected]. Detailed salary/custom/holiday
 * configuration stays on [onOpenSettings].
 */
@Composable
fun CashFlowPeriodSelector(
    kind: FinancialPeriodKind,
    rangeLabel: String,
    canGoForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onKindSelected: (FinancialPeriodKind) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val kindLabel = FinancialPeriodResolver.shortKindLabel(kind)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
    ) {
        Box {
            Surface(
                onClick = { menuOpen = true },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.heightIn(min = 40.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    CashFlowSingleLineText(
                        text = kindLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        allowEllipsis = true,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = "Change period type",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                FinancialPeriodKind.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = FinancialPeriodResolver.kindLabel(option),
                                fontWeight = if (option == kind) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onKindSelected(option)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Period settings…") },
                    onClick = {
                        menuOpen = false
                        onOpenSettings()
                    },
                )
            }
        }

        IconButton(
            onClick = onPrevious,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = "Previous period",
            )
        }

        CashFlowSingleLineText(
            text = rangeLabel,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            allowEllipsis = true,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )

        IconButton(
            onClick = onNext,
            enabled = canGoForward,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Next period",
            )
        }
    }
}
