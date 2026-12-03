package com.cashflow.core.ui

import com.cashflow.core.designsystem.components.CashFlowSurfaceVariant
import com.cashflow.core.error.AppError
import com.cashflow.core.ui.charts.formatShortMonthLabel
import com.cashflow.core.ui.components.CashFlowChipLayout
import com.cashflow.core.ui.navigation.TopLevelTab
import com.cashflow.core.ui.state.AsyncUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChartAndUiFormattingTest {

    @Test
    fun `shared chip layout and surface variants stay stable for Phase 1 design system`() {
        assertThat(CashFlowChipLayout.entries.map { it.name })
            .containsExactly("Scroll", "Flow")
            .inOrder()
        assertThat(CashFlowSurfaceVariant.entries.map { it.name })
            .containsExactly("Standard", "Dense", "Borderless", "Nested")
            .inOrder()
    }

    @Test
    fun `short month label formats valid ISO months cleanly and falls back safely on malformed input`() {
        val expected = mapOf(
            "2026-01" to "Jan",
            "2026-02" to "Feb",
            "2026-03" to "Mar",
            "2026-04" to "Apr",
            "2026-05" to "May",
            "2026-06" to "Jun",
            "2026-07" to "Jul",
            "2026-08" to "Aug",
            "2026-09" to "Sep",
            "2026-10" to "Oct",
            "2026-11" to "Nov",
            "2026-12" to "Dec",
        )
        expected.forEach { (iso, label) ->
            assertThat(formatShortMonthLabel(iso)).isEqualTo(label)
        }
        assertThat(formatShortMonthLabel("bad-99")).isEqualTo("99")
    }

    @Test
    fun `top level navigation tabs and AsyncUiState wrappers remain unique and well-formed`() {
        assertThat(TopLevelTab.entries).hasSize(5)
        assertThat(TopLevelTab.entries.map { it.label }.toSet()).hasSize(5)
        assertThat(TopLevelTab.entries.map { it.route::class }.toSet()).hasSize(5)
        TopLevelTab.entries.forEach { tab ->
            assertThat(tab.label.trim()).isNotEmpty()
        }

        val loading: AsyncUiState<Int> = AsyncUiState.Loading
        val content: AsyncUiState<Int> = AsyncUiState.Content(42)
        val empty: AsyncUiState<Int> = AsyncUiState.Empty("Nothing yet", "Add your first transaction")
        val error: AsyncUiState<Int> = AsyncUiState.Error(AppError.Validation("Failed"))
        assertThat(loading).isInstanceOf(AsyncUiState.Loading::class.java)
        assertThat((content as AsyncUiState.Content).data).isEqualTo(42)
        assertThat((empty as AsyncUiState.Empty).title).isEqualTo("Nothing yet")
        assertThat(empty.subtitle).isEqualTo("Add your first transaction")
        assertThat((error as AsyncUiState.Error).error.userMessage).isEqualTo("Failed")
    }
}
