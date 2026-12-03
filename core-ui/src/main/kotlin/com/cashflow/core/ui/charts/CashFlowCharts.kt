package com.cashflow.core.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.finance.CategorySpendBreakdown
import com.cashflow.core.finance.DailySpendPoint
import com.cashflow.core.finance.MonthlyTrendPoint
import com.cashflow.core.finance.SubscriptionBreakdownItem
import com.cashflow.core.time.CashFlowDateFormatter
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.sqrt

private val SHORT_MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/**
 * Formats an ISO `YYYY-MM` label into a crisp 3-letter month abbreviation (e.g., `"2026-05"` -> `"May"`).
 */
fun formatShortMonthLabel(yearMonth: String): String =
    runCatching { YearMonth.parse(yearMonth).format(SHORT_MONTH_FMT) }
        .getOrElse { yearMonth.takeLast(2) }

private fun axisMonthLabel(yearMonth: String, compact: Boolean): String {
    val short = formatShortMonthLabel(yearMonth)
    return if (compact) short.take(1) else short
}

@Composable
private fun themeChartPalette(): List<Color> {
    val semantics = CashFlowTheme.semanticColors
    return listOf(
        MaterialTheme.colorScheme.primary,
        semantics.pending,
        semantics.warning,
        semantics.expense,
        semantics.income,
        MaterialTheme.colorScheme.secondary,
    )
}

@Composable
private fun ChartEmptyMessage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartSelectionCaption(label: String, amount: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            text = amount,
            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun IncomeVsExpenseBarChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
    maxVisiblePoints: Int = 6,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val incomeColor = CashFlowTheme.semanticColors.income
    val expenseColor = CashFlowTheme.semanticColors.expense
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val highlightColor = MaterialTheme.colorScheme.primary
    val hasValues = points.any { it.income.amountMinor > 0L || it.expenses.amountMinor > 0L }
    if (points.isEmpty() || !hasValues) {
        ChartEmptyMessage("No monthly income or expense activity yet.")
        return
    }

    val visiblePoints = points.takeLast(maxVisiblePoints.coerceAtLeast(1))
    val compactLabels = visiblePoints.size > 6
    val maxMinor = visiblePoints.maxOfOrNull { maxOf(it.income.amountMinor, it.expenses.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Income vs Expense bar chart across ${visiblePoints.size} months"
    val resolvedSelected = selectedIndex?.takeIf { it in visiblePoints.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(label = "Income", color = incomeColor)
            ChartLegendDot(label = "Expenses", color = expenseColor)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = desc }
                .then(
                    if (onSelect != null) {
                        Modifier.pointerInput(visiblePoints.size) {
                            detectTapGestures { offset ->
                                val groupWidth = size.width / visiblePoints.size
                                val idx = (offset.x / groupWidth).toInt().coerceIn(0, visiblePoints.lastIndex)
                                onSelect(if (resolvedSelected == idx) null else idx)
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1.dp.toPx(),
            )
            val usableHeight = (size.height - 4.dp.toPx()).coerceAtLeast(1f)
            val groupWidth = size.width / visiblePoints.size
            val barWidth = (groupWidth * 0.3f).coerceAtMost(28.dp.toPx())
            val gap = 4.dp.toPx()

            visiblePoints.forEachIndexed { idx, pt ->
                val centerX = idx * groupWidth + groupWidth / 2f
                val incRatio = pt.income.amountMinor.toFloat() / maxMinor.toFloat()
                val expRatio = pt.expenses.amountMinor.toFloat() / maxMinor.toFloat()
                val incHeight = (usableHeight * incRatio).coerceAtLeast(if (pt.income.amountMinor > 0L) 4f else 0f)
                val expHeight = (usableHeight * expRatio).coerceAtLeast(if (pt.expenses.amountMinor > 0L) 4f else 0f)
                val selected = resolvedSelected == idx
                val alphaMul = if (resolvedSelected == null || selected) 1f else 0.35f

                drawRoundRect(
                    color = incomeColor.copy(alpha = alphaMul),
                    topLeft = Offset(centerX - barWidth - gap / 2f, size.height - incHeight),
                    size = Size(barWidth, incHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
                drawRoundRect(
                    color = expenseColor.copy(alpha = alphaMul),
                    topLeft = Offset(centerX + gap / 2f, size.height - expHeight),
                    size = Size(barWidth, expHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
                if (selected) {
                    drawRoundRect(
                        color = highlightColor.copy(alpha = 0.18f),
                        topLeft = Offset(idx * groupWidth + 2.dp.toPx(), 0f),
                        size = Size(groupWidth - 4.dp.toPx(), size.height),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            visiblePoints.forEachIndexed { idx, pt ->
                Text(
                    text = axisMonthLabel(pt.yearMonth, compactLabels),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (resolvedSelected == idx) FontWeight.Bold else FontWeight.Normal,
                    color = if (resolvedSelected == idx) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    modifier = if (onSelect != null) {
                        Modifier.clickable { onSelect(if (resolvedSelected == idx) null else idx) }
                    } else {
                        Modifier
                    },
                )
            }
        }
        resolvedSelected?.let { idx ->
            val pt = visiblePoints[idx]
            ChartSelectionCaption(
                label = formatShortMonthLabel(pt.yearMonth),
                amount = "In ${pt.income.formatDisplay()} · Out ${pt.expenses.formatDisplay()}",
            )
        }
    }
}

@Composable
fun CategorySpendingDonutChart(
    categories: List<CategorySpendBreakdown>,
    modifier: Modifier = Modifier,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val top = categories.filter { it.spent.amountMinor > 0L }.take(6)
    if (top.isEmpty()) {
        ChartEmptyMessage("No categorized spending recorded in this period.")
        return
    }
    val palette = themeChartPalette()
    val totalMinor = top.sumOf { it.spent.amountMinor }.coerceAtLeast(1L)
    val desc = "Category spending donut chart for ${top.size} categories"
    val resolvedSelected = selectedIndex?.takeIf { it in top.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(
                modifier = Modifier
                    .size(132.dp)
                    .semantics { contentDescription = desc }
                    .then(
                        if (onSelect != null) {
                            Modifier.pointerInput(top.size) {
                                detectTapGestures { offset ->
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val dx = offset.x - cx
                                    val dy = offset.y - cy
                                    val dist = sqrt(dx * dx + dy * dy)
                                    val outer = minOf(size.width, size.height) / 2f
                                    val inner = outer - 22.dp.toPx()
                                    if (dist < inner || dist > outer) return@detectTapGestures
                                    var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                    angle = (angle + 90f + 360f) % 360f
                                    var start = 0f
                                    top.forEachIndexed { idx, cat ->
                                        val sweep = (cat.spent.amountMinor.toFloat() / totalMinor.toFloat()) * 360f
                                        if (angle in start..(start + sweep)) {
                                            onSelect(if (resolvedSelected == idx) null else idx)
                                            return@detectTapGestures
                                        }
                                        start += sweep
                                    }
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                val strokePx = 22.dp.toPx()
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(strokePx / 2f, strokePx / 2f)

                var startAngle = -90f
                top.forEachIndexed { idx, cat ->
                    val sweep = (cat.spent.amountMinor.toFloat() / totalMinor.toFloat()) * 360f
                    val selected = resolvedSelected == idx
                    val alpha = if (resolvedSelected == null || selected) 1f else 0.35f
                    drawArc(
                        color = palette[idx % palette.size].copy(alpha = alpha),
                        startAngle = startAngle,
                        sweepAngle = sweep.coerceAtLeast(2f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = if (selected) strokePx + 4.dp.toPx() else strokePx,
                            cap = StrokeCap.Butt,
                        ),
                    )
                    startAngle += sweep
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                top.forEachIndexed { idx, cat ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (onSelect != null) {
                                    Modifier.clickable {
                                        onSelect(if (resolvedSelected == idx) null else idx)
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        ChartLegendDot(
                            label = cat.categoryName,
                            color = palette[idx % palette.size].copy(
                                alpha = if (resolvedSelected == null || resolvedSelected == idx) 1f else 0.4f,
                            ),
                            bold = resolvedSelected == idx,
                        )
                        Text(
                            text = "${cat.spent.formatDisplay()} · ${cat.sharePercent.stripTrailingZeros().toPlainString()}%",
                            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                            fontWeight = if (resolvedSelected == idx) FontWeight.Bold else FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        resolvedSelected?.let { idx ->
            val cat = top[idx]
            ChartSelectionCaption(
                label = cat.categoryName,
                amount = "${cat.spent.formatDisplay()} · ${cat.transactionCount} txn",
            )
        }
    }
}

@Composable
fun MonthlySpendingTrendChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
    maxVisiblePoints: Int = 6,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val lineColor = CashFlowTheme.semanticColors.expense
    val fillColor = lineColor.copy(alpha = 0.14f)
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val visiblePoints = points.takeLast(maxVisiblePoints.coerceAtLeast(1))
    val compactLabels = visiblePoints.size > 6
    if (visiblePoints.isEmpty() || visiblePoints.all { it.expenses.amountMinor == 0L }) {
        ChartEmptyMessage("No monthly spending trend data yet.")
        return
    }

    val maxMinor = visiblePoints.maxOfOrNull { it.expenses.amountMinor }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly spending trend line chart across ${visiblePoints.size} months"
    val resolvedSelected = selectedIndex?.takeIf { it in visiblePoints.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = desc }
                .then(
                    if (onSelect != null) {
                        Modifier.pointerInput(visiblePoints.size) {
                            detectTapGestures { offset ->
                                if (visiblePoints.size == 1) {
                                    onSelect(if (resolvedSelected == 0) null else 0)
                                    return@detectTapGestures
                                }
                                val stepX = size.width / (visiblePoints.size - 1)
                                val idx = (offset.x / stepX).toInt().coerceIn(0, visiblePoints.lastIndex)
                                val nearest = if (idx < visiblePoints.lastIndex &&
                                    abs(offset.x - idx * stepX) > abs(offset.x - (idx + 1) * stepX)
                                ) {
                                    idx + 1
                                } else {
                                    idx
                                }
                                onSelect(if (resolvedSelected == nearest) null else nearest)
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1.dp.toPx(),
            )
            if (visiblePoints.size == 1) {
                val y = size.height - ((visiblePoints[0].expenses.amountMinor.toFloat() / maxMinor.toFloat()) * (size.height - 20f)) - 10f
                drawCircle(
                    color = lineColor,
                    radius = if (resolvedSelected == 0) 7.dp.toPx() else 5.dp.toPx(),
                    center = Offset(size.width / 2f, y),
                )
                return@Canvas
            }
            val stepX = size.width / (visiblePoints.size - 1)
            val coords = visiblePoints.mapIndexed { idx, pt ->
                val y = size.height - ((pt.expenses.amountMinor.toFloat() / maxMinor.toFloat()) * (size.height - 20f)) - 10f
                Offset(idx * stepX, y)
            }

            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 1 until coords.size) {
                    lineTo(coords[i].x, coords[i].y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, size.height)
                lineTo(coords.first().x, size.height)
                close()
            }
            drawPath(path = fillPath, color = fillColor)
            drawPath(path = linePath, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            coords.forEachIndexed { idx, pt ->
                val selected = resolvedSelected == idx
                drawCircle(
                    color = lineColor.copy(alpha = if (resolvedSelected == null || selected) 1f else 0.35f),
                    radius = if (selected) 7.dp.toPx() else 4.dp.toPx(),
                    center = pt,
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            visiblePoints.forEachIndexed { idx, pt ->
                Text(
                    text = axisMonthLabel(pt.yearMonth, compactLabels),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (resolvedSelected == idx) FontWeight.Bold else FontWeight.Normal,
                    color = if (resolvedSelected == idx) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    modifier = if (onSelect != null) {
                        Modifier.clickable { onSelect(if (resolvedSelected == idx) null else idx) }
                    } else {
                        Modifier
                    },
                )
            }
        }
        resolvedSelected?.let { idx ->
            val pt = visiblePoints[idx]
            ChartSelectionCaption(
                label = formatShortMonthLabel(pt.yearMonth),
                amount = pt.expenses.formatDisplay(),
            )
        }
    }
}

@Composable
fun SavingsTrendChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
    maxVisiblePoints: Int = 6,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val positiveColor = CashFlowTheme.semanticColors.income
    val negativeColor = CashFlowTheme.semanticColors.expense
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val visiblePoints = points.takeLast(maxVisiblePoints.coerceAtLeast(1))
    val compactLabels = visiblePoints.size > 6
    if (visiblePoints.isEmpty() || visiblePoints.all { it.savings.amountMinor == 0L }) {
        ChartEmptyMessage("No net savings trend data yet.")
        return
    }

    val maxAbs = visiblePoints.maxOfOrNull { abs(it.savings.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly net savings trend chart across ${visiblePoints.size} months"
    val resolvedSelected = selectedIndex?.takeIf { it in visiblePoints.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(label = "Surplus", color = positiveColor)
            ChartLegendDot(label = "Deficit", color = negativeColor)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = desc }
                .then(
                    if (onSelect != null) {
                        Modifier.pointerInput(visiblePoints.size) {
                            detectTapGestures { offset ->
                                val slotWidth = size.width / visiblePoints.size
                                val idx = (offset.x / slotWidth).toInt().coerceIn(0, visiblePoints.lastIndex)
                                onSelect(if (resolvedSelected == idx) null else idx)
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            val midY = size.height / 2f
            drawLine(
                color = baselineColor,
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 1.dp.toPx(),
            )
            val slotWidth = size.width / visiblePoints.size
            val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())
            visiblePoints.forEachIndexed { idx, pt ->
                val ratio = abs(pt.savings.amountMinor).toFloat() / maxAbs.toFloat()
                val height = (midY - 8f) * ratio
                val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                val isPos = pt.savings.amountMinor >= 0L
                val selected = resolvedSelected == idx
                val alpha = if (resolvedSelected == null || selected) 1f else 0.35f
                drawRoundRect(
                    color = (if (isPos) positiveColor else negativeColor).copy(alpha = alpha),
                    topLeft = Offset(x, if (isPos) midY - height else midY),
                    size = Size(barWidth, height.coerceAtLeast(if (pt.savings.amountMinor != 0L) 3f else 0f)),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            visiblePoints.forEachIndexed { idx, pt ->
                Text(
                    text = axisMonthLabel(pt.yearMonth, compactLabels),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (resolvedSelected == idx) FontWeight.Bold else FontWeight.Normal,
                    color = if (resolvedSelected == idx) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    modifier = if (onSelect != null) {
                        Modifier.clickable { onSelect(if (resolvedSelected == idx) null else idx) }
                    } else {
                        Modifier
                    },
                )
            }
        }
        resolvedSelected?.let { idx ->
            val pt = visiblePoints[idx]
            ChartSelectionCaption(
                label = formatShortMonthLabel(pt.yearMonth),
                amount = pt.savings.formatDisplay(showPositiveSign = true),
            )
        }
    }
}

@Composable
fun SubscriptionBreakdownChart(
    items: List<SubscriptionBreakdownItem>,
    modifier: Modifier = Modifier,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val top = items.filter { it.monthlyNormalized.amountMinor > 0L }.take(5)
    if (top.isEmpty()) {
        ChartEmptyMessage("No active recurring subscriptions to display.")
        return
    }
    val palette = themeChartPalette()
    val totalMinor = top.sumOf { it.monthlyNormalized.amountMinor }.coerceAtLeast(1L)
    val desc = "Subscription monthly cost breakdown chart across ${top.size} active subscriptions"
    val resolvedSelected = selectedIndex?.takeIf { it in top.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = desc }
                .then(
                    if (onSelect != null) {
                        Modifier.pointerInput(top.size) {
                            detectTapGestures { offset ->
                                var startX = 0f
                                top.forEachIndexed { idx, item ->
                                    val w = (item.monthlyNormalized.amountMinor.toFloat() / totalMinor.toFloat()) * size.width
                                    if (offset.x in startX..(startX + w)) {
                                        onSelect(if (resolvedSelected == idx) null else idx)
                                        return@detectTapGestures
                                    }
                                    startX += w
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            var offsetX = 0f
            top.forEachIndexed { idx, item ->
                val w = (item.monthlyNormalized.amountMinor.toFloat() / totalMinor.toFloat()) * size.width
                val selected = resolvedSelected == idx
                val alpha = if (resolvedSelected == null || selected) 1f else 0.35f
                drawRoundRect(
                    color = palette[idx % palette.size].copy(alpha = alpha),
                    topLeft = Offset(offsetX, 0f),
                    size = Size(w.coerceAtLeast(4f), size.height),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
                offsetX += w
            }
        }
        top.forEachIndexed { idx, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onSelect != null) {
                            Modifier.clickable { onSelect(if (resolvedSelected == idx) null else idx) }
                        } else {
                            Modifier
                        },
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChartLegendDot(
                    label = "${item.name} (${item.sharePercent.toPlainString()}%)",
                    color = palette[idx % palette.size].copy(
                        alpha = if (resolvedSelected == null || resolvedSelected == idx) 1f else 0.4f,
                    ),
                    modifier = Modifier.weight(1f),
                    bold = resolvedSelected == idx,
                )
                Text(
                    text = "${item.monthlyNormalized.formatDisplay()}/mo",
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        resolvedSelected?.let { idx ->
            val item = top[idx]
            ChartSelectionCaption(
                label = item.name,
                amount = "${item.monthlyNormalized.formatDisplay()}/mo",
            )
        }
    }
}

@Composable
fun DailySpendingBarChart(
    days: List<DailySpendPoint>,
    modifier: Modifier = Modifier,
    selectedIndex: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
) {
    val nonZeroOrAll = days.takeLast(31)
    if (nonZeroOrAll.isEmpty() || nonZeroOrAll.all { it.spent.amountMinor <= 0L }) {
        ChartEmptyMessage("No daily spending activity in this period yet.")
        return
    }
    val barColor = CashFlowTheme.semanticColors.expense
    val peakColor = MaterialTheme.colorScheme.primary
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val maxMinor = nonZeroOrAll.maxOfOrNull { it.spent.amountMinor }?.coerceAtLeast(1L) ?: 1L
    val peakIdx = nonZeroOrAll.indices.maxByOrNull { nonZeroOrAll[it].spent.amountMinor }
    val resolvedSelected = selectedIndex?.takeIf { it in nonZeroOrAll.indices }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(label = "Daily spend", color = barColor)
            ChartLegendDot(label = "Peak day", color = peakColor)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .semantics { contentDescription = "Daily spending bar chart across ${nonZeroOrAll.size} days" }
                .then(
                    if (onSelect != null) {
                        Modifier.pointerInput(nonZeroOrAll.size) {
                            detectTapGestures { offset ->
                                val slotWidth = size.width / nonZeroOrAll.size
                                val idx = (offset.x / slotWidth).toInt().coerceIn(0, nonZeroOrAll.lastIndex)
                                onSelect(if (resolvedSelected == idx) null else idx)
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1.dp.toPx(),
            )
            val usableHeight = (size.height - 6.dp.toPx()).coerceAtLeast(1f)
            val slotWidth = size.width / nonZeroOrAll.size
            val barWidth = (slotWidth * 0.62f).coerceIn(3.dp.toPx(), 22.dp.toPx())

            nonZeroOrAll.forEachIndexed { idx, pt ->
                val ratio = pt.spent.amountMinor.toFloat() / maxMinor.toFloat()
                val h = (usableHeight * ratio).coerceAtLeast(if (pt.spent.amountMinor > 0L) 4f else 0f)
                val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                val isSelected = resolvedSelected == idx
                val baseColor = if (idx == peakIdx) peakColor else barColor
                val alpha = if (resolvedSelected == null || isSelected) 1f else 0.35f
                if (h > 0f) {
                    drawRoundRect(
                        color = baseColor.copy(alpha = alpha),
                        topLeft = Offset(x, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = CashFlowDateFormatter.formatDisplay(nonZeroOrAll.first().localDate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Tap any bar to inspect",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = CashFlowDateFormatter.formatDisplay(nonZeroOrAll.last().localDate),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        resolvedSelected?.let { idx ->
            val pt = nonZeroOrAll[idx]
            ChartSelectionCaption(
                label = CashFlowDateFormatter.formatDisplay(pt.localDate),
                amount = pt.spent.formatDisplay(),
            )
        }
    }
}

@Composable
private fun ChartLegendDot(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
