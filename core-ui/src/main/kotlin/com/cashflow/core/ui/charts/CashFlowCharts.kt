package com.cashflow.core.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import com.cashflow.core.designsystem.theme.CashFlowTheme
import com.cashflow.core.finance.CategorySpendBreakdown
import com.cashflow.core.finance.MonthlyTrendPoint
import com.cashflow.core.finance.SubscriptionBreakdownItem
import kotlin.math.abs

private val CHART_PALETTE = listOf(
    Color(0xFF0D9488),
    Color(0xFF4338CA),
    Color(0xFFB45309),
    Color(0xFFDC2626),
    Color(0xFF15803D),
    Color(0xFF64748B),
)

@Composable
fun IncomeVsExpenseBarChart(
    points: List<MonthlyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val incomeColor = CashFlowTheme.semanticColors.income
    val expenseColor = CashFlowTheme.semanticColors.expense
    val maxMinor = points.maxOfOrNull { maxOf(it.income.amountMinor, it.expenses.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Income vs Expense bar chart across ${points.size} months"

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
            if (points.isEmpty()) return@Canvas
            val groupWidth = size.width / points.size
            val barWidth = (groupWidth * 0.3f).coerceAtMost(28.dp.toPx())
            val gap = 4.dp.toPx()

            points.forEachIndexed { idx, pt ->
                val centerX = idx * groupWidth + groupWidth / 2f
                val incRatio = pt.income.amountMinor.toFloat() / maxMinor.toFloat()
                val expRatio = pt.expenses.amountMinor.toFloat() / maxMinor.toFloat()
                val incHeight = (size.height * incRatio).coerceAtLeast(if (pt.income.amountMinor > 0L) 4f else 0f)
                val expHeight = (size.height * expRatio).coerceAtLeast(if (pt.expenses.amountMinor > 0L) 4f else 0f)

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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            points.takeLast(6).forEach { pt ->
                Text(
                    text = pt.yearMonth.takeLast(2),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val top = categories.take(6)
    val totalMinor = top.sumOf { it.spent.amountMinor }.coerceAtLeast(1L)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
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

            if (top.isEmpty()) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
                return@Canvas
            }

            var startAngle = -90f
            top.forEachIndexed { idx, cat ->
                val sweep = (cat.spent.amountMinor.toFloat() / totalMinor.toFloat()) * 360f
                drawArc(
                    color = CHART_PALETTE[idx % CHART_PALETTE.size],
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChartLegendDot(
                        label = "${cat.categoryName} (${cat.sharePercent.toPlainString()}%)",
                        color = CHART_PALETTE[idx % CHART_PALETTE.size],
                    )
                    Text(
                        text = cat.spent.formatDisplay(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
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
    val maxMinor = points.maxOfOrNull { it.expenses.amountMinor }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly spending trend line chart across ${points.size} months"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = desc },
        ) {
            if (points.size < 2) return@Canvas
            val stepX = size.width / (points.size - 1)
            val coords = points.mapIndexed { idx, pt ->
                val y = size.height - ((pt.expenses.amountMinor.toFloat() / maxMinor.toFloat()) * (size.height - 16f)) - 8f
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
            points.forEach { pt ->
                Text(
                    text = pt.yearMonth.takeLast(2),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val maxAbs = points.maxOfOrNull { abs(it.savings.amountMinor) }?.coerceAtLeast(1L) ?: 1L
    val desc = "Monthly net savings trend chart across ${points.size} months"

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .semantics { contentDescription = desc },
    ) {
        if (points.isEmpty()) return@Canvas
        val midY = size.height / 2f
        drawLine(
            color = baselineColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.dp.toPx(),
        )
        val slotWidth = size.width / points.size
        val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())
        points.forEachIndexed { idx, pt ->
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
}

@Composable
fun SubscriptionBreakdownChart(
    items: List<SubscriptionBreakdownItem>,
    modifier: Modifier = Modifier,
) {
    val top = items.take(5)
    val totalMinor = top.sumOf { it.monthlyNormalized.amountMinor }.coerceAtLeast(1L)
    val desc = "Subscription monthly cost breakdown chart across ${top.size} active subscriptions"

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics { contentDescription = desc },
        ) {
            if (top.isEmpty()) return@Canvas
            var offsetX = 0f
            top.forEachIndexed { idx, item ->
                val w = (item.monthlyNormalized.amountMinor.toFloat() / totalMinor.toFloat()) * size.width
                drawRoundRect(
                    color = CHART_PALETTE[idx % CHART_PALETTE.size],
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChartLegendDot(
                    label = "${item.name} (${item.sharePercent.toPlainString()}%)",
                    color = CHART_PALETTE[idx % CHART_PALETTE.size],
                )
                Text(
                    text = "${item.monthlyNormalized.formatDisplay()}/mo",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ChartLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape),
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}
