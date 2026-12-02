package com.cashflow.core.designsystem.theme

import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * Spring helpers for **non-Material** animations (nav host, OTP focus, skeletons).
 *
 * Stock Material components inherit motion from [MaterialTheme.motionScheme]
 * (wired as [MotionScheme.expressive] inside [CashFlowTheme]). Prefer
 * [MaterialTheme.motionScheme] inside Composables when animating Material-owned UI.
 */
@Immutable
object CashFlowMotion {
    fun <T> expressiveSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> expressiveEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh,
    )

    @Composable
    @ReadOnlyComposable
    fun <T> themeSpatialSpec(): FiniteAnimationSpec<T> =
        MaterialTheme.motionScheme.defaultSpatialSpec()

    @Composable
    @ReadOnlyComposable
    fun <T> themeEffectsSpec(): FiniteAnimationSpec<T> =
        MaterialTheme.motionScheme.defaultEffectsSpec()

    @Composable
    @ReadOnlyComposable
    fun <T> themeFastSpatialSpec(): FiniteAnimationSpec<T> =
        MaterialTheme.motionScheme.fastSpatialSpec()

    @Composable
    @ReadOnlyComposable
    fun <T> themeFastEffectsSpec(): FiniteAnimationSpec<T> =
        MaterialTheme.motionScheme.fastEffectsSpec()
}

val LocalCashFlowSemanticColors = staticCompositionLocalOf { LightSemanticColors }
val LocalCashFlowSpacing = staticCompositionLocalOf { CashFlowSpacing() }
val LocalCashFlowElevation = staticCompositionLocalOf { CashFlowElevation() }

object CashFlowTheme {
    val semanticColors: CashFlowSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCashFlowSemanticColors.current

    val spacing: CashFlowSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalCashFlowSpacing.current

    val elevation: CashFlowElevation
        @Composable
        @ReadOnlyComposable
        get() = LocalCashFlowElevation.current
}

/**
 * Root CashFlow theme using library [MaterialExpressiveTheme] + [MotionScheme.expressive].
 *
 * Preserves CashFlow brand [CashFlowLightColorScheme] / [CashFlowDarkColorScheme],
 * [CashFlowTypography] (tabular numerals), [CashFlowShapes], and semantic financial
 * CompositionLocals. Dynamic color defaults to OFF so graphite + emerald stay brand-true;
 * semantic income/expense colors remain immutable even when dynamic color is opted in.
 */
@Composable
fun CashFlowTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> CashFlowDarkColorScheme
        else -> CashFlowLightColorScheme
    }
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(
        LocalCashFlowSemanticColors provides semanticColors,
        LocalCashFlowSpacing provides CashFlowSpacing(),
        LocalCashFlowElevation provides CashFlowElevation(),
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = CashFlowTypography,
            shapes = CashFlowShapes,
            content = content,
        )
    }
}
