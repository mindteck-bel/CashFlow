package com.cashflow.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MotionScheme
import com.cashflow.core.designsystem.theme.CashFlowDarkColorScheme
import com.cashflow.core.designsystem.theme.CashFlowLightColorScheme
import com.cashflow.core.designsystem.theme.CashFlowSemanticColors
import com.cashflow.core.designsystem.theme.CashFlowShapes
import com.cashflow.core.designsystem.theme.CashFlowSpacing
import com.cashflow.core.designsystem.theme.CashFlowTypography
import com.cashflow.core.designsystem.theme.DarkSemanticColors
import com.cashflow.core.designsystem.theme.LightSemanticColors
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.google.common.truth.Truth.assertWithMessage
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.pow

/**
 * WCAG 2.1 AA contrast & design-token verification across both Light and Dark
 * Material 3 color schemes (hosted by MaterialExpressiveTheme), semantic financial
 * tokens, dark hero gradient tokens, and tabular-numeral typography scale.
 */
class DesignSystemAccessibilityAndTokensTest {

    @Test
    fun `light and dark Material 3 color schemes meet WCAG AA 4_5 contrast on every text pair`() {
        verifyColorSchemeContrast("Light", CashFlowLightColorScheme)
        verifyColorSchemeContrast("Dark", CashFlowDarkColorScheme)
    }

    @Test
    fun `light and dark semantic financial and hero tokens meet WCAG AA contrast`() {
        verifySemanticColors("Light", LightSemanticColors, CashFlowLightColorScheme)
        verifySemanticColors("Dark", DarkSemanticColors, CashFlowDarkColorScheme)
    }

    @Test
    fun `typography enforces tabular numerals on numeric styles and spacing scale is strictly monotonic`() {
        val numericStyles = listOf(
            "displayLarge" to CashFlowTypography.displayLarge,
            "displayMedium" to CashFlowTypography.displayMedium,
            "displaySmall" to CashFlowTypography.displaySmall,
            "headlineMedium" to CashFlowTypography.headlineMedium,
            "headlineSmall" to CashFlowTypography.headlineSmall,
            "titleLarge" to CashFlowTypography.titleLarge,
            "titleMedium" to CashFlowTypography.titleMedium,
            "titleSmall" to CashFlowTypography.titleSmall,
            "labelLarge" to CashFlowTypography.labelLarge,
            "labelMedium" to CashFlowTypography.labelMedium,
            "labelSmall" to CashFlowTypography.labelSmall,
        )
        numericStyles.forEach { (name, style) ->
            assertWithMessage("Style $name must use tabular numerals")
                .that(style.fontFeatureSettings)
                .isEqualTo("tnum")
        }
        assertThat(CashFlowTypography.bodyMedium.withTabularNumerals().fontFeatureSettings).isEqualTo("tnum")
        assertThat(com.cashflow.core.designsystem.theme.CashFlowAmountStyles.medium.fontFeatureSettings)
            .isEqualTo("tnum")
        assertThat(com.cashflow.core.designsystem.theme.CashFlowAmountStyles.small.fontFeatureSettings)
            .isEqualTo("tnum")

        val spacing = CashFlowSpacing()
        val ordered = listOf(
            spacing.xxs,
            spacing.xs,
            spacing.sm,
            spacing.md,
            spacing.lg,
            spacing.xl,
            spacing.xxl,
            spacing.section,
        )
        for (i in 0 until ordered.lastIndex) {
            assertThat(ordered[i].value).isLessThan(ordered[i + 1].value)
        }
        assertThat(spacing.listRowVertical.value).isAtMost(spacing.md.value)
        assertThat(spacing.chipGap.value).isAtMost(spacing.sm.value)
        assertThat(spacing.cardDenseHorizontal.value).isAtMost(spacing.lg.value)
        assertThat(spacing.cardDenseVertical.value).isAtMost(spacing.md.value)
    }

    @Test
    fun `expressive shape roles and MotionScheme API are available for MaterialExpressiveTheme`() {
        // Sanity: increased shape tokens are populated (heroes/CTAs), and the
        // library MotionScheme.expressive() factory is callable without OptIn.
        assertThat(CashFlowShapes.largeIncreased).isNotNull()
        assertThat(CashFlowShapes.extraLargeIncreased).isNotNull()
        assertThat(CashFlowShapes.extraExtraLarge).isNotNull()
        assertThat(MotionScheme.expressive()).isNotNull()
        assertThat(MotionScheme.standard()).isNotNull()
    }

    private fun verifyColorSchemeContrast(themeName: String, scheme: ColorScheme) {
        val pairs = listOf(
            "onPrimary on primary" to (scheme.onPrimary to scheme.primary),
            "onPrimaryContainer on primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
            "onSecondary on secondary" to (scheme.onSecondary to scheme.secondary),
            "onSecondaryContainer on secondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
            "onTertiary on tertiary" to (scheme.onTertiary to scheme.tertiary),
            "onTertiaryContainer on tertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
            "onBackground on background" to (scheme.onBackground to scheme.background),
            "onSurface on surface" to (scheme.onSurface to scheme.surface),
            "onSurface on surfaceContainerHigh" to (scheme.onSurface to scheme.surfaceContainerHigh),
            "onSurfaceVariant on surface" to (scheme.onSurfaceVariant to scheme.surface),
            "onSurfaceVariant on surfaceContainerHigh" to (scheme.onSurfaceVariant to scheme.surfaceContainerHigh),
            "onError on error" to (scheme.onError to scheme.error),
            "error on surface" to (scheme.error to scheme.surface),
            "error on background" to (scheme.error to scheme.background),
            "onErrorContainer on errorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
        )
        pairs.forEach { (label, colors) ->
            val ratio = wcagContrastRatio(colors.first, colors.second)
            assertWithMessage("$themeName [$label] contrast=${"%.2f".format(ratio)} must be >= 4.5:1")
                .that(ratio)
                .isAtLeast(4.5)
        }
    }

    private fun verifySemanticColors(
        themeName: String,
        semantics: CashFlowSemanticColors,
        scheme: ColorScheme,
    ) {
        val pairs = listOf(
            "income on incomeContainer" to (semantics.income to semantics.incomeContainer),
            "income on surface" to (semantics.income to scheme.surface),
            "expense on expenseContainer" to (semantics.expense to semantics.expenseContainer),
            "expense on surface" to (semantics.expense to scheme.surface),
            "warning on warningContainer" to (semantics.warning to semantics.warningContainer),
            "warning on surface" to (semantics.warning to scheme.surface),
            "pending on pendingContainer" to (semantics.pending to semantics.pendingContainer),
            "pending on surface" to (semantics.pending to scheme.surface),
            "securityVerified on securityVerifiedContainer" to (semantics.securityVerified to semantics.securityVerifiedContainer),
            "securityVerified on surface" to (semantics.securityVerified to scheme.surface),
            "securityCritical on securityCriticalContainer" to (semantics.securityCritical to semantics.securityCriticalContainer),
            "securityCritical on surface" to (semantics.securityCritical to scheme.surface),
            // Dark hero gradient surface pairs (must be readable in BOTH light & dark mode!)
            "heroContent on heroGradientStart" to (semantics.heroContent to semantics.heroGradientStart),
            "heroContent on heroGradientEnd" to (semantics.heroContent to semantics.heroGradientEnd),
            "heroContentMuted on heroGradientStart" to (semantics.heroContentMuted to semantics.heroGradientStart),
            "heroContentMuted on heroGradientEnd" to (semantics.heroContentMuted to semantics.heroGradientEnd),
            "heroIncome on heroGradientStart" to (semantics.heroIncome to semantics.heroGradientStart),
            "heroIncome on heroGradientEnd" to (semantics.heroIncome to semantics.heroGradientEnd),
            "heroExpense on heroGradientStart" to (semantics.heroExpense to semantics.heroGradientStart),
            "heroExpense on heroGradientEnd" to (semantics.heroExpense to semantics.heroGradientEnd),
        )
        pairs.forEach { (label, colors) ->
            val ratio = wcagContrastRatio(colors.first, colors.second)
            assertWithMessage("$themeName semantic [$label] contrast=${"%.2f".format(ratio)} must be >= 4.5:1")
                .that(ratio)
                .isAtLeast(4.5)
        }
    }

    private fun wcagContrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double =
            if (channel <= 0.03928f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
