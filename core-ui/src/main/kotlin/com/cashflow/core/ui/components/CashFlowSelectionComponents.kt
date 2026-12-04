package com.cashflow.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.theme.CashFlowTheme

/**
 * Compact exclusive choice control for small option sets (typically 2–4 short items).
 * Prefer [CashFlowChipGroup] with [CashFlowChipLayout.Scroll] when labels are long.
 */
@Composable
fun <T> CashFlowSegmentedControl(
    options: List<T>,
    selected: T,
    onSelected: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                selected = selected == option,
                onClick = { onSelected(option) },
                enabled = enabled,
                label = {
                    CashFlowSingleLineText(
                        text = label(option),
                        style = MaterialTheme.typography.labelMedium,
                        allowEllipsis = true,
                    )
                },
            )
        }
    }
}

/**
 * Compact pill filter chip used by chip groups and date presets.
 * Fixed 32.dp height + [CircleShape] keeps the quick-filter row dense and rounded.
 */
@Composable
fun CashFlowFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(32.dp),
        shape = CircleShape,
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0f),
            disabledBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f),
            disabledSelectedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0f),
            borderWidth = 1.dp,
            selectedBorderWidth = 0.dp,
        ),
        label = {
            CashFlowSingleLineText(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                allowEllipsis = true,
            )
        },
        leadingIcon = if (leadingIcon != null) {
            {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 2.dp),
                )
            }
        } else {
            null
        },
    )
}

enum class CashFlowChipLayout {
    /** Single horizontal row — default for filters and long labels. */
    Scroll,
    /** Wrapping flow — only for tiny exclusive sets (e.g. Theme System/Light/Dark). */
    Flow,
}

/**
 * Shared chip group. Prefer [Scroll] so chips never force a second row of wrapping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> CashFlowChipGroup(
    options: List<T>,
    selectedPredicate: (T) -> Boolean,
    onToggle: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    layout: CashFlowChipLayout = CashFlowChipLayout.Scroll,
    enabled: Boolean = true,
    leadingIcon: ((T) -> ImageVector?)? = null,
) {
    val gap = CashFlowTheme.spacing.chipGap
    when (layout) {
        CashFlowChipLayout.Scroll -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEach { option ->
                    CashFlowFilterChip(
                        selected = selectedPredicate(option),
                        onClick = { onToggle(option) },
                        label = label(option),
                        enabled = enabled,
                        leadingIcon = leadingIcon?.invoke(option),
                    )
                }
            }
        }
        CashFlowChipLayout.Flow -> {
            FlowRow(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                options.forEach { option ->
                    CashFlowFilterChip(
                        selected = selectedPredicate(option),
                        onClick = { onToggle(option) },
                        label = label(option),
                        enabled = enabled,
                        leadingIcon = leadingIcon?.invoke(option),
                    )
                }
            }
        }
    }
}

/**
 * Compact field that shows the current selection label and opens a bottom sheet picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> CashFlowCompactSelectField(
    label: String,
    selected: T?,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Select",
    searchable: Boolean = options.size > 6,
    enabled: Boolean = true,
) {
    var sheetOpen by remember { mutableStateOf(false) }
    val display = selected?.let(optionLabel) ?: placeholder

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { sheetOpen = true },
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CashFlowSingleLineText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    allowEllipsis = true,
                )
                CashFlowSingleLineText(
                    text = display,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    allowEllipsis = true,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = "Open $label picker",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (sheetOpen) {
        CashFlowSearchablePickerSheet(
            title = label,
            options = options,
            selected = selected,
            optionLabel = optionLabel,
            onSelected = {
                onSelected(it)
                sheetOpen = false
            },
            onDismiss = { sheetOpen = false },
            searchable = searchable,
        )
    }
}

/**
 * Modal bottom sheet with optional search and a clear selection indicator.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> CashFlowSearchablePickerSheet(
    title: String,
    options: List<T>,
    selected: T?,
    optionLabel: (T) -> String,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
    searchable: Boolean = true,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var query by remember { mutableStateOf("") }
    val filtered = remember(options, query, optionLabel) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            options
        } else {
            options.filter { optionLabel(it).contains(trimmed, ignoreCase = true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CashFlowTheme.spacing.md)
                .padding(bottom = CashFlowTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm),
        ) {
            CashFlowSingleLineText(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                allowEllipsis = true,
            )
            if (searchable) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    placeholder = { Text("Search") },
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(bottom = CashFlowTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered, key = { optionLabel(it) }) { option ->
                    val isSelected = option == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelected(option) }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CashFlowSingleLineText(
                            text = optionLabel(option),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            allowEllipsis = true,
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Single-row horizontally scrollable chip row (does not wrap like FlowRow).
 * Delegates to [CashFlowChipGroup] so chip labels stay single-line.
 */
@Composable
fun <T> CashFlowHorizontalFilterRow(
    options: List<T>,
    selectedPredicate: (T) -> Boolean,
    onToggle: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    CashFlowChipGroup(
        options = options,
        selectedPredicate = selectedPredicate,
        onToggle = onToggle,
        label = label,
        modifier = modifier,
        layout = CashFlowChipLayout.Scroll,
        enabled = enabled,
    )
}
