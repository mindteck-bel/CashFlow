package com.cashflow.feature.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cashflow.core.designsystem.components.CashFlowCard
import com.cashflow.core.designsystem.components.CashFlowSingleLineText
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.ui.components.CashFlowChipLayout
import com.cashflow.core.ui.components.CashFlowChipGroup
import com.cashflow.core.finance.FinancialPeriodKind
import com.cashflow.core.finance.FinancialPeriodPreferences
import com.cashflow.core.finance.FinancialPeriodResolver
import com.cashflow.core.settings.AppPreferencesStore
import com.cashflow.core.ui.components.CashFlowDatePickerField
import com.cashflow.core.ui.components.FeatureShellScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class FinancialPeriodSettingsViewModel @Inject constructor(
    private val appPreferencesStore: AppPreferencesStore,
) : ViewModel() {
    val financialPeriod: StateFlow<FinancialPeriodPreferences> = appPreferencesStore.financialPeriod

    fun setKind(kind: FinancialPeriodKind) {
        appPreferencesStore.updateFinancialPeriod { it.copy(kind = kind) }
    }

    fun setSalaryCycleStartDay(day: Int) {
        appPreferencesStore.updateFinancialPeriod {
            it.copy(salaryCycleStartDay = day.coerceIn(1, 28))
        }
    }

    fun setCustomRange(startIso: String?, endIso: String?) {
        appPreferencesStore.updateFinancialPeriod {
            it.copy(customStartIso = startIso, customEndIso = endIso)
        }
    }

    fun setSnapToLastWorkingDay(enabled: Boolean) {
        appPreferencesStore.updateFinancialPeriod { current ->
            val excluded = if (enabled && current.excludedWeekdays.isEmpty()) {
                setOf(DayOfWeek.SATURDAY.value, DayOfWeek.SUNDAY.value)
            } else {
                current.excludedWeekdays
            }
            current.copy(snapToLastWorkingDay = enabled, excludedWeekdays = excluded)
        }
    }

    fun toggleExcludedWeekday(isoDay: Int) {
        appPreferencesStore.updateFinancialPeriod { current ->
            val next = if (isoDay in current.excludedWeekdays) {
                current.excludedWeekdays - isoDay
            } else {
                current.excludedWeekdays + isoDay
            }
            current.copy(excludedWeekdays = next)
        }
    }

    fun addHoliday(iso: String) {
        val cleaned = iso.trim()
        if (cleaned.isEmpty()) return
        appPreferencesStore.updateFinancialPeriod { current ->
            if (cleaned in current.holidayIsos) {
                current
            } else {
                current.copy(holidayIsos = (current.holidayIsos + cleaned).sorted())
            }
        }
    }

    fun removeHoliday(iso: String) {
        appPreferencesStore.updateFinancialPeriod { current ->
            current.copy(holidayIsos = current.holidayIsos.filterNot { it == iso })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinancialPeriodSettingsScreen(
    onBack: () -> Unit,
    viewModel: FinancialPeriodSettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.financialPeriod.collectAsStateWithLifecycle()
    var holidayDraft by remember { mutableStateOf("") }
    val preview = remember(prefs) {
        FinancialPeriodResolver.resolve(prefs, LocalDate.now(), 0)
    }

    FeatureShellScreen(
        title = "Financial Period",
        subtitle = "Home dashboard reporting window",
        onBack = onBack,
    ) {
        item(key = "preview") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs)) {
                    Text("Current window", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    CashFlowSingleLineText(
                        text = preview.rangeLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        allowEllipsis = false,
                    )
                    Text(
                        text = "Used by Home. Home and Insights share this period. Detailed charts still use the selected window.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "kind") {
            CashFlowCard {
                Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                    Text("Period type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                    ) {
                        FinancialPeriodKind.entries.forEach { kind ->
                            FilterChip(
                                selected = prefs.kind == kind,
                                onClick = { viewModel.setKind(kind) },
                                label = {
                                    CashFlowSingleLineText(
                                        text = FinancialPeriodResolver.kindLabel(kind),
                                        style = MaterialTheme.typography.labelLarge,
                                        allowEllipsis = false,
                                        scrollWhenNeeded = false,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        when (prefs.kind) {
            FinancialPeriodKind.SALARY_CYCLE -> {
                item(key = "salary_day") {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                            Text(
                                "Salary cycle start day",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Day ${prefs.salaryCycleStartDay} of each month (clamped for short months).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                            ) {
                                (1..28).forEach { day ->
                                    FilterChip(
                                        selected = prefs.salaryCycleStartDay == day,
                                        onClick = { viewModel.setSalaryCycleStartDay(day) },
                                        label = { Text(day.toString()) },
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "working_day_rules") {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        "Snap to last working day",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "If the cycle start lands on an excluded weekday or holiday, use the previous working day.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = prefs.snapToLastWorkingDay,
                                    onCheckedChange = viewModel::setSnapToLastWorkingDay,
                                )
                            }

                            Text("Excluded weekdays", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                                verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                            ) {
                                DayOfWeek.entries.forEach { dow ->
                                    FilterChip(
                                        selected = dow.value in prefs.excludedWeekdays,
                                        onClick = { viewModel.toggleExcludedWeekday(dow.value) },
                                        enabled = prefs.snapToLastWorkingDay,
                                        label = {
                                            Text(dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
                                        },
                                    )
                                }
                            }

                            Text("Optional holidays", style = MaterialTheme.typography.labelLarge)
                            CashFlowDatePickerField(
                                label = "Add holiday",
                                isoDate = holidayDraft,
                                onIsoDateSelected = {
                                    viewModel.addHoliday(it)
                                    holidayDraft = ""
                                },
                            )
                            if (prefs.holidayIsos.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.xs),
                                ) {
                                    prefs.holidayIsos.forEach { iso ->
                                        FilterChip(
                                            selected = true,
                                            onClick = { viewModel.removeHoliday(iso) },
                                            label = {
                                                CashFlowSingleLineText(
                                                    text = iso,
                                                    allowEllipsis = false,
                                                    scrollWhenNeeded = false,
                                                )
                                            },
                                        )
                                    }
                                }
                                Text(
                                    "Tap a holiday chip to remove it.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            FinancialPeriodKind.CALENDAR_MONTH -> {
                item(key = "calendar_help") {
                    CashFlowCard {
                        Text(
                            "Uses the 1st through the last day of each calendar month.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            FinancialPeriodKind.CUSTOM_RANGE -> {
                item(key = "custom_range") {
                    CashFlowCard {
                        Column(verticalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.sm)) {
                            Text(
                                "Custom range",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            CashFlowDatePickerField(
                                label = "From",
                                isoDate = prefs.customStartIso.orEmpty(),
                                onIsoDateSelected = {
                                    viewModel.setCustomRange(it.ifBlank { null }, prefs.customEndIso)
                                },
                            )
                            CashFlowDatePickerField(
                                label = "To",
                                isoDate = prefs.customEndIso.orEmpty(),
                                onIsoDateSelected = {
                                    viewModel.setCustomRange(prefs.customStartIso, it.ifBlank { null })
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
