package com.cashflow.core.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.designsystem.theme.withTabularNumerals
import com.cashflow.core.finance.CategorySpendBreakdown
import com.cashflow.core.finance.MonthlyTrendPoint
import com.cashflow.core.finance.SubscriptionBreakdownItem
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val SHORT_MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/**
 * Formats an ISO `YYYY-MM` label into a crisp 3-letter month abbreviation (e.g., `"2026-05"` -> `"May"`).
 */
fun formatShortMonthLabel(yearMonth: String): String =
    runCatching { YearMonth.parse(yearMonth).format(SHORT_MONTH_FMT) }
        .getOrElse { yearMonth.takeLast(2) }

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
fun IncomeVsExpenseBarChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val incomeColor = CashFlowTheme.semanticColors.income
    val expenseColor = CashFlowTheme.semanticColors.expense
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val hasValues = points.any { it.income.amountMinor > 0L || it.expenses.amountMinor > 0L }
    if (points.isEmpty() || !hasValues) {
        ChartEmptyMessage("No monthly income or expense activity yet.")
        return
    }

    val visiblePoints = points.takeLast(6)
    val maxMinor = visiblePoints.maxOfOrNull { maxOf(it.income.amountMinor, it.expenses.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Income vs Expense bar chart across ${visiblePoints.size} months"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(label = "Income", color = incomeColor)
            ChartLegendDot(label = "Expenses", color = expenseColor)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = desc },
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

                drawRoundRect(
                    color = incomeColor,
                    topLeft = Offset(centerX - barWidth - gap / 2f, size.height - incHeight),
                    size = Size(barWidth, incHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
                drawRoundRect(
                    color = expenseColor,
                    topLeft = Offset(centerX + gap / 2f, size.height - expHeight),
                    size = Size(barWidth, expHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            visiblePoints.forEach { pt ->
                Text(
                    text = formatShortMonthLabel(pt.yearMonth),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun CategorySpendingDonutChart(
    categories: List<CategorySpendBreakdown>,
    modifier: Modifier = Modifier,
) {
    val top = categories.filter { it.spent.amountMinor > 0L }.take(6)
    if (top.isEmpty()) {
        ChartEmptyMessage("No categorized spending recorded in this period.")
        return
    }
    val palette = themeChartPalette()
    val totalMinor = top.sumOf { it.spent.amountMinor }.coerceAtLeast(1L)
    val desc = "Category spending donut chart for ${top.size} categories"

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            modifier = Modifier
                .size(132.dp)
                .semantics { contentDescription = desc },
        ) {
            val strokePx = 22.dp.toPx()
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(strokePx / 2f, strokePx / 2f)

            var startAngle = -90f
            top.forEachIndexed { idx, cat ->
                val sweep = (cat.spent.amountMinor.toFloat() / totalMinor.toFloat()) * 360f
                drawArc(
                    color = palette[idx % palette.size],
                    startAngle = startAngle,
                    sweepAngle = sweep.coerceAtLeast(2f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                )
                startAngle += sweep
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            top.forEachIndexed { idx, cat ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChartLegendDot(
                        label = "${cat.categoryName} (${cat.sharePercent.toPlainString()}%)",
                        color = palette[idx % palette.size],
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = cat.spent.formatDisplay(),
                        style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun MonthlySpendingTrendChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val lineColor = CashFlowTheme.semanticColors.expense
    val fillColor = lineColor.copy(alpha = 0.14f)
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val visiblePoints = points.takeLast(6)
    if (visiblePoints.isEmpty() || visiblePoints.all { it.expenses.amountMinor == 0L }) {
        ChartEmptyMessage("No monthly spending trend data yet.")
        return
    }

    val maxMinor = visiblePoints.maxOfOrNull { it.expenses.amountMinor }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly spending trend line chart across ${visiblePoints.size} months"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = desc },
        ) {
            drawLine(
                color = baselineColor,
                start = Offset(0f, size.height - 1f),
                end = Offset(size.width, size.height - 1f),
                strokeWidth = 1.dp.toPx(),
            )
            if (visiblePoints.size == 1) {
                val y = size.height - ((visiblePoints[0].expenses.amountMinor.toFloat() / maxMinor.toFloat()) * (size.height - 20f)) - 10f
                drawCircle(color = lineColor, radius = 5.dp.toPx(), center = Offset(size.width / 2f, y))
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
            coords.forEach { pt ->
                drawCircle(color = lineColor, radius = 4.dp.toPx(), center = pt)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            visiblePoints.forEach { pt ->
                Text(
                    text = formatShortMonthLabel(pt.yearMonth),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun SavingsTrendChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val positiveColor = CashFlowTheme.semanticColors.income
    val negativeColor = CashFlowTheme.semanticColors.expense
    val baselineColor = MaterialTheme.colorScheme.outlineVariant
    val visiblePoints = points.takeLast(6)
    if (visiblePoints.isEmpty() || visiblePoints.all { it.savings.amountMinor == 0L }) {
        ChartEmptyMessage("No net savings trend data yet.")
        return
    }

    val maxAbs = visiblePoints.maxOfOrNull { abs(it.savings.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly net savings trend chart across ${visiblePoints.size} months"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ChartLegendDot(label = "Surplus", color = positiveColor)
            ChartLegendDot(label = "Deficit", color = negativeColor)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = desc },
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
                drawRoundRect(
                    color = if (isPos) positiveColor else negativeColor,
                    topLeft = Offset(x, if (isPos) midY - height else midY),
                    size = Size(barWidth, height.coerceAtLeast(if (pt.savings.amountMinor != 0L) 3f else 0f)),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
            visiblePoints.forEach { pt ->
                Text(
                    text = formatShortMonthLabel(pt.yearMonth),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun SubscriptionBreakdownChart(
    items: List<SubscriptionBreakdownItem>,
    modifier: Modifier = Modifier,
) {
    val top = items.filter { it.monthlyNormalized.amountMinor > 0L }.take(5)
    if (top.isEmpty()) {
        ChartEmptyMessage("No active recurring subscriptions to display.")
        return
    }
    val palette = themeChartPalette()
    val totalMinor = top.sumOf { it.monthlyNormalized.amountMinor }.coerceAtLeast(1L)
    val desc = "Subscription monthly cost breakdown chart across ${top.size} active subscriptions"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = desc },
        ) {
            var offsetX = 0f
            top.forEachIndexed { idx, item ->
                val w = (item.monthlyNormalized.amountMinor.toFloat() / totalMinor.toFloat()) * size.width
                drawRoundRect(
                    color = palette[idx % palette.size],
                    topLeft = Offset(offsetX, 0f),
                    size = Size(w.coerceAtLeast(4f), size.height),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
                offsetX += w
            }
        }
        top.forEachIndexed { idx, item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChartLegendDot(
                    label = "${item.name} (${item.sharePercent.toPlainString()}%)",
                    color = palette[idx % palette.size],
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${item.monthlyNormalized.formatDisplay()}/mo",
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ChartLegendDot(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
