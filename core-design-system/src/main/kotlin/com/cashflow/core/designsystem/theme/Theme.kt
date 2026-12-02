package com.cashflow.core.designsystem.theme

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

@Immutable
object CashFlowMotion {
    fun <T> expressiveSpatialSpec() = spring<T>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> fastSpatialSpec() = spring<T>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> expressiveEffectsSpec() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> fastEffectsSpec() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh,
    )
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
 * Root CashFlow Material 3 theme.
 *
 * Hosts standard [MaterialTheme] with CashFlow brand color/type/shape tokens and
 * [CashFlowMotion] spring helpers. This is **not** library Material 3 Expressive
 * (`MaterialExpressiveTheme` / `MotionScheme`) until those APIs are wired on a
 * material3 line that exposes them (1.5.0+).
 *
 * Dynamic color defaults to OFF to preserve the graphite + emerald financial palette,
 * and semantic financial colors remain immutable even when dynamic color is opted in.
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
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CashFlowTypography,
            shapes = CashFlowShapes,
            content = content,
        )
    }
}
