package com.cashflow.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class CashFlowSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val section: Dp = 32.dp,
    val screenHorizontal: Dp = 16.dp,
    /** Vertical padding inside dense ledger / settings rows. */
    val listRowVertical: Dp = 10.dp,
    /** Gap between filter chips in a scroll or flow group. */
    val chipGap: Dp = 6.dp,
    /** Compact card content padding (horizontal). */
    val cardDenseHorizontal: Dp = 12.dp,
    /** Compact card content padding (vertical). */
    val cardDenseVertical: Dp = 10.dp,
)

@Immutable
data class CashFlowElevation(
    val none: Dp = 0.dp,
    val low: Dp = 1.dp,
    val medium: Dp = 3.dp,
    val high: Dp = 6.dp,
)

/**
 * Brand shape scale. Increased Expressive roles are set for heroes/CTAs only —
 * list rows and dense ledger surfaces should keep using [large] / [medium].
 */
val CashFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    largeIncreased = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(36.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)
