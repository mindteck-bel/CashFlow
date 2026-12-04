package com.cashflow.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.theme.CashFlowTheme

/**
 * Provides an animated shimmer brush using Material 3 container surface tokens
 * so skeleton placeholders adapt cleanly to both light and dark themes.
 */
@Composable
fun rememberSkeletonShimmerBrush(): Brush {
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val transition = rememberInfiniteTransition(label = "cashflow_skeleton_shimmer")
    val translate by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer_translate",
    )
    return Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(translate, 0f),
        end = Offset(translate + 320f, 160f),
    )
}

@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    brush: Brush = rememberSkeletonShimmerBrush(),
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush),
    )
}

@Composable
fun SkeletonCircle(
    size: Dp,
    modifier: Modifier = Modifier,
    brush: Brush = rememberSkeletonShimmerBrush(),
) {
    SkeletonBlock(
        modifier = modifier.size(size),
        shape = CircleShape,
        brush = brush,
    )
}

@Composable
fun SkeletonCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = CashFlowTheme.spacing.lg,
                vertical = 14.dp,
            ),
            content = content,
        )
    }
}

@Composable
fun SkeletonListItemCard(
    modifier: Modifier = Modifier,
    brush: Brush = rememberSkeletonShimmerBrush(),
) {
    SkeletonCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            SkeletonCircle(size = 40.dp, brush = brush)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(14.dp),
                    brush = brush,
                )
                SkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.4f)
                        .height(11.dp),
                    brush = brush,
                )
            }
            SkeletonBlock(
                modifier = Modifier
                    .width(64.dp)
                    .height(16.dp),
                brush = brush,
            )
        }
    }
}

/**
 * Default skeleton placeholder for list-and-summary screens using [FeatureShellScreen].
 */
fun LazyListScope.defaultScreenSkeleton(itemCount: Int = 4) {
    item(key = "skeleton_summary") {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.extraLarge) {
            SkeletonBlock(
                modifier = Modifier
                    .width(120.dp)
                    .height(12.dp),
                brush = brush,
            )
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBlock(
                modifier = Modifier
                    .width(180.dp)
                    .height(28.dp),
                brush = brush,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
            ) {
                SkeletonBlock(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    shape = MaterialTheme.shapes.medium,
                    brush = brush,
                )
                SkeletonBlock(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    shape = MaterialTheme.shapes.medium,
                    brush = brush,
                )
            }
        }
    }
    item(key = "skeleton_section_header") {
        SkeletonBlock(
            modifier = Modifier
                .width(136.dp)
                .height(14.dp),
        )
    }
    items(count = itemCount, key = { "skeleton_row_$it" }) {
        SkeletonListItemCard()
    }
}

/**
 * Skeleton layout matching the Home Dashboard (hero balance card, KPI pair, recent items).
 */
fun LazyListScope.dashboardSkeleton() {
    item(key = "skeleton_dashboard_hero") {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.extraLarge) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBlock(modifier = Modifier.width(140.dp).height(12.dp), brush = brush)
                SkeletonBlock(modifier = Modifier.width(72.dp).height(22.dp), shape = CircleShape, brush = brush)
            }
            Spacer(modifier = Modifier.height(14.dp))
            SkeletonBlock(modifier = Modifier.width(196.dp).height(32.dp), brush = brush)
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
            ) {
                SkeletonBlock(
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = MaterialTheme.shapes.medium,
                    brush = brush,
                )
                SkeletonBlock(
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = MaterialTheme.shapes.medium,
                    brush = brush,
                )
            }
        }
    }
    item(key = "skeleton_dashboard_kpis") {
        val brush = rememberSkeletonShimmerBrush()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CashFlowTheme.spacing.md),
        ) {
            repeat(2) {
                SkeletonCard(modifier = Modifier.weight(1f)) {
                    SkeletonBlock(modifier = Modifier.width(78.dp).height(11.dp), brush = brush)
                    Spacer(modifier = Modifier.height(10.dp))
                    SkeletonBlock(modifier = Modifier.width(96.dp).height(20.dp), brush = brush)
                }
            }
        }
    }
    item(key = "skeleton_dashboard_recent_header") {
        SkeletonBlock(modifier = Modifier.width(150.dp).height(14.dp))
    }
    items(count = 4, key = { "skeleton_dashboard_row_$it" }) {
        SkeletonListItemCard()
    }
}

/**
 * Skeleton layout matching the Insights screen (period controls, filter chips, chart cards).
 */
fun LazyListScope.insightsSkeleton() {
    item(key = "skeleton_insights_controls") {
        val brush = rememberSkeletonShimmerBrush()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                shape = CircleShape,
                brush = brush,
            )
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = CircleShape,
                brush = brush,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkeletonBlock(modifier = Modifier.width(56.dp).height(32.dp), shape = CircleShape, brush = brush)
                SkeletonBlock(modifier = Modifier.width(88.dp).height(32.dp), shape = CircleShape, brush = brush)
                SkeletonBlock(modifier = Modifier.width(78.dp).height(32.dp), shape = CircleShape, brush = brush)
                SkeletonBlock(modifier = Modifier.weight(1f).height(32.dp), shape = CircleShape, brush = brush)
            }
        }
    }
    items(count = 2, key = { "skeleton_insights_chart_$it" }) {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard {
            SkeletonBlock(modifier = Modifier.width(164.dp).height(15.dp), brush = brush)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonBlock(modifier = Modifier.width(76.dp).height(11.dp), brush = brush)
                SkeletonBlock(modifier = Modifier.width(76.dp).height(11.dp), brush = brush)
            }
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                val heights = listOf(48.dp, 86.dp, 64.dp, 112.dp, 74.dp, 96.dp)
                heights.forEach { barHeight ->
                    SkeletonBlock(
                        modifier = Modifier
                            .width(22.dp)
                            .height(barHeight),
                        shape = MaterialTheme.shapes.small,
                        brush = brush,
                    )
                }
            }
        }
    }
}

/**
 * Skeleton layout matching the Transactions screen (compact search + Filters, pill chips, grouped rows).
 */
fun LazyListScope.transactionsSkeleton() {
    item(key = "skeleton_txn_filters") {
        val brush = rememberSkeletonShimmerBrush()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBlock(
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = MaterialTheme.shapes.small,
                    brush = brush,
                )
                SkeletonBlock(
                    modifier = Modifier.width(88.dp).height(48.dp),
                    shape = MaterialTheme.shapes.small,
                    brush = brush,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(36.dp, 72.dp, 64.dp, 76.dp, 44.dp, 88.dp, 100.dp).forEach { chipWidth ->
                    SkeletonBlock(
                        modifier = Modifier.width(chipWidth).height(32.dp),
                        shape = CircleShape,
                        brush = brush,
                    )
                }
            }
        }
    }
    item(key = "skeleton_txn_date_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SkeletonBlock(modifier = Modifier.width(108.dp).height(13.dp))
            SkeletonBlock(modifier = Modifier.width(64.dp).height(11.dp))
        }
    }
    items(count = 5, key = { "skeleton_txn_row_$it" }) {
        SkeletonListItemCard()
    }
}

/**
 * Skeleton matching Accounts overview: net worth hero, 2×2 asset cards, credit + loan rows, Add CTA.
 */
fun LazyListScope.accountsOverviewSkeleton() {
    item(key = "skeleton_accounts_net_worth") {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.extraLarge) {
            SkeletonBlock(modifier = Modifier.width(96.dp).height(12.dp), brush = brush)
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBlock(modifier = Modifier.width(180.dp).height(28.dp), brush = brush)
            Spacer(modifier = Modifier.height(16.dp))
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(10.dp),
                shape = MaterialTheme.shapes.small,
                brush = brush,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SkeletonBlock(modifier = Modifier.width(88.dp).height(11.dp), brush = brush)
                SkeletonBlock(modifier = Modifier.width(96.dp).height(11.dp), brush = brush)
            }
        }
    }
    item(key = "skeleton_accounts_asset_grid") {
        val brush = rememberSkeletonShimmerBrush()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(2) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) {
                        SkeletonCard(modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.large) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                SkeletonCircle(size = 32.dp, brush = brush)
                                SkeletonBlock(modifier = Modifier.width(48.dp).height(11.dp), brush = brush)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            SkeletonBlock(modifier = Modifier.width(88.dp).height(12.dp), brush = brush)
                            Spacer(modifier = Modifier.height(8.dp))
                            SkeletonBlock(modifier = Modifier.width(110.dp).height(18.dp), brush = brush)
                        }
                    }
                }
            }
        }
    }
    items(count = 2, key = { "skeleton_accounts_liability_$it" }) {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.large) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkeletonBlock(modifier = Modifier.width(108.dp).height(14.dp), brush = brush)
                    SkeletonBlock(modifier = Modifier.width(72.dp).height(11.dp), brush = brush)
                    SkeletonBlock(
                        modifier = Modifier.width(140.dp).height(8.dp),
                        shape = MaterialTheme.shapes.small,
                        brush = brush,
                    )
                }
                SkeletonBlock(modifier = Modifier.width(96.dp).height(20.dp), brush = brush)
            }
        }
    }
    item(key = "skeleton_accounts_add_cta") {
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = CircleShape,
        )
    }
}

/**
 * Skeleton matching account category details: account cards + bottom Add CTA (when list has items).
 */
fun LazyListScope.accountCategorySkeleton() {
    items(count = 3, key = { "skeleton_account_category_card_$it" }) {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.large) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SkeletonCircle(size = 40.dp, brush = brush)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkeletonBlock(modifier = Modifier.width(140.dp).height(15.dp), brush = brush)
                        SkeletonBlock(modifier = Modifier.width(96.dp).height(12.dp), brush = brush)
                        SkeletonBlock(modifier = Modifier.width(120.dp).height(11.dp), brush = brush)
                    }
                }
                SkeletonBlock(modifier = Modifier.width(88.dp).height(22.dp), brush = brush)
            }
        }
    }
    item(key = "skeleton_account_category_cta") {
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = CircleShape,
        )
    }
}

/**
 * Skeleton layout matching the Clarification detail screen.
 */
fun LazyListScope.clarificationDetailSkeleton() {
    item(key = "skeleton_clarification_card") {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard(shape = MaterialTheme.shapes.extraLarge) {
            SkeletonBlock(modifier = Modifier.width(112.dp).height(12.dp), brush = brush)
            Spacer(modifier = Modifier.height(10.dp))
            SkeletonBlock(modifier = Modifier.width(160.dp).height(26.dp), brush = brush)
            Spacer(modifier = Modifier.height(8.dp))
            SkeletonBlock(modifier = Modifier.fillMaxWidth(0.72f).height(14.dp), brush = brush)
        }
    }
    item(key = "skeleton_clarification_form") {
        val brush = rememberSkeletonShimmerBrush()
        SkeletonCard {
            SkeletonBlock(modifier = Modifier.width(120.dp).height(13.dp), brush = brush)
            Spacer(modifier = Modifier.height(12.dp))
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = MaterialTheme.shapes.medium,
                brush = brush,
            )
            Spacer(modifier = Modifier.height(14.dp))
            SkeletonBlock(modifier = Modifier.width(96.dp).height(13.dp), brush = brush)
            Spacer(modifier = Modifier.height(10.dp))
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = MaterialTheme.shapes.medium,
                brush = brush,
            )
        }
    }
    item(key = "skeleton_clarification_cta") {
        SkeletonBlock(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = CircleShape,
        )
    }
}
