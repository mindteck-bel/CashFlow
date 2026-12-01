package com.cashflow.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Deep Graphite / Charcoal + Soft Emerald / Teal Core Palette
val GraphiteCanvasDark = Color(0xFF0D1117)
val GraphiteSurfaceDark = Color(0xFF151B23)
val GraphiteSurfaceContainerDark = Color(0xFF1C232D)
val GraphiteSurfaceContainerHighDark = Color(0xFF252E3B)
val GraphiteBorderDark = Color(0xFF2D3642)
val GraphiteInkDark = Color(0xFFE6EDF3)
val GraphiteMutedInkDark = Color(0xFF94A3B8)

val EmeraldPrimaryDark = Color(0xFF2EC4A6)
val EmeraldOnPrimaryDark = Color(0xFF052E2B)
val EmeraldContainerDark = Color(0xFF0F3530)
val EmeraldOnContainerDark = Color(0xFFA7F3D0)

val LightCanvas = Color(0xFFF6F8FA)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceContainer = Color(0xFFEDF2F5)
val LightSurfaceContainerHigh = Color(0xFFE3E9EF)
val LightBorder = Color(0xFFD8E0E8)
val LightInk = Color(0xFF111827)
val LightMutedInk = Color(0xFF52606D)

val TealPrimaryLight = Color(0xFF0F766E)
val TealOnPrimaryLight = Color(0xFFFFFFFF)
val TealContainerLight = Color(0xFFCCFBF1)
val TealOnContainerLight = Color(0xFF0F3530)

val CashFlowDarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = EmeraldOnPrimaryDark,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = EmeraldOnContainerDark,
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF818CF8),
    onTertiary = Color(0xFF1E1B4B),
    tertiaryContainer = Color(0xFF1E2046),
    onTertiaryContainer = Color(0xFFE0E7FF),
    background = GraphiteCanvasDark,
    onBackground = GraphiteInkDark,
    surface = GraphiteSurfaceDark,
    onSurface = GraphiteInkDark,
    surfaceVariant = GraphiteSurfaceContainerDark,
    onSurfaceVariant = GraphiteMutedInkDark,
    surfaceContainerLowest = GraphiteCanvasDark,
    surfaceContainerLow = GraphiteSurfaceDark,
    surfaceContainer = GraphiteSurfaceContainerDark,
    surfaceContainerHigh = GraphiteSurfaceContainerHighDark,
    surfaceContainerHighest = Color(0xFF2E3847),
    outline = Color(0xFF475569),
    outlineVariant = GraphiteBorderDark,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF3B181B),
    onErrorContainer = Color(0xFFFECACA),
)

val CashFlowLightColorScheme = lightColorScheme(
    primary = TealPrimaryLight,
    onPrimary = TealOnPrimaryLight,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = TealOnContainerLight,
    secondary = Color(0xFF334155),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF0F172A),
    tertiary = Color(0xFF4338CA),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0E7FF),
    onTertiaryContainer = Color(0xFF1E1B4B),
    background = LightCanvas,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceContainer,
    onSurfaceVariant = LightMutedInk,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFD7E0E8),
    outline = Color(0xFF94A3B8),
    outlineVariant = LightBorder,
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

/**
 * Immutable semantic financial & security color tokens.
 * Never overridden by Android dynamic color so income/expense/security semantics stay unambiguous.
 */
@Immutable
data class CashFlowSemanticColors(
    val income: Color,
    val incomeContainer: Color,
    val expense: Color,
    val expenseContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val pending: Color,
    val pendingContainer: Color,
    val securityVerified: Color,
    val securityVerifiedContainer: Color,
    val securityCritical: Color,
    val securityCriticalContainer: Color,
    val heroGradientStart: Color,
    val heroGradientEnd: Color,
    val heroContent: Color,
    val heroContentMuted: Color,
    val heroIncome: Color,
    val heroExpense: Color,
)

val LightSemanticColors = CashFlowSemanticColors(
    income = Color(0xFF15803D),
    incomeContainer = Color(0xFFDCFCE7),
    expense = Color(0xFFB91C1C),
    expenseContainer = Color(0xFFFEE2E2),
    warning = Color(0xFFB45309),
    warningContainer = Color(0xFFFEF3C7),
    pending = Color(0xFF4338CA),
    pendingContainer = Color(0xFFE0E7FF),
    securityVerified = Color(0xFF0F766E),
    securityVerifiedContainer = Color(0xFFCCFBF1),
    securityCritical = Color(0xFFB91C1C),
    securityCriticalContainer = Color(0xFFFEE2E2),
    heroGradientStart = Color(0xFF111827),
    heroGradientEnd = Color(0xFF134E4A),
    heroContent = Color(0xFFF8FAFC),
    heroContentMuted = Color(0xFFCBD5E1),
    heroIncome = Color(0xFF6EE7B7),
    heroExpense = Color(0xFFFCA5A5),
)

val DarkSemanticColors = CashFlowSemanticColors(
    income = Color(0xFF34D399),
    incomeContainer = Color(0xFF0D3326),
    expense = Color(0xFFF87171),
    expenseContainer = Color(0xFF3B181B),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF3A2B0E),
    pending = Color(0xFF818CF8),
    pendingContainer = Color(0xFF1E2046),
    securityVerified = Color(0xFF2EC4A6),
    securityVerifiedContainer = Color(0xFF0F3530),
    securityCritical = Color(0xFFF87171),
    securityCriticalContainer = Color(0xFF3B181B),
    heroGradientStart = Color(0xFF161F2C),
    heroGradientEnd = Color(0xFF103431),
    heroContent = Color(0xFFF8FAFC),
    heroContentMuted = Color(0xFFCBD5E1),
    heroIncome = Color(0xFF6EE7B7),
    heroExpense = Color(0xFFFCA5A5),
)
