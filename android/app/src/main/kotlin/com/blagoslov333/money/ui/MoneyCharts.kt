package com.blagoslov333.money.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blagoslov333.money.data.ChartSliceRecord
import com.blagoslov333.money.data.MonthlyTrendPoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Dynamic, zero-hex Material-harmonized chart palette:
 * Computes crisp HSL-spaced tones tailored for Android light/dark mode without any custom hex literals (ADR-0005).
 */
object ChartPalette {
    private val hueSequence = floatArrayOf(
        8f, 34f, 52f, 102f, 152f, 184f, 212f, 248f, 286f, 326f, 18f, 128f,
    )

    fun sliceColor(index: Int, darkTheme: Boolean): Color {
        val hue = hueSequence[index % hueSequence.size]
        val sat = if (darkTheme) 0.68f else 0.72f
        val light = if (darkTheme) 0.62f else 0.52f
        return Color.hsl(hue, sat, light)
    }
}

private val shortBgMonths = listOf(
    "Яну", "Фев", "Мар", "Апр", "Май", "Юни",
    "Юли", "Авг", "Сеп", "Окт", "Ное", "Дек",
)

fun shortMonthLabel(monthValue: Int): String =
    shortBgMonths[(monthValue - 1).coerceIn(0, 11)]

@Composable
fun CategoryPieChart(
    slices: List<ChartSliceRecord>,
    totalAmountCents: Long,
    centerLabel: String,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val dividerColor = MaterialTheme.colorScheme.surface
    val emptyTrackColor = MaterialTheme.colorScheme.surfaceVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(228.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(204.dp)) {
            val strokePx = 44.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (slices.isEmpty() || totalAmountCents <= 0L) {
                drawArc(
                    color = emptyTrackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
            } else {
                var startAngle = -90f
                val total = slices.sumOf { it.amountCents }.coerceAtLeast(1L).toFloat()
                slices.forEachIndexed { idx, slice ->
                    val sweep = (slice.amountCents.toFloat() / total) * 360f
                    if (sweep > 0.3f) {
                        val color = ChartPalette.sliceColor(idx, isDark)
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx),
                        )
                        // Thin radial divider between slices
                        val rad = Math.toRadians(startAngle.toDouble())
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val innerR = (size.width / 2f) - strokePx
                        val outerR = size.width / 2f
                        drawLine(
                            color = dividerColor,
                            start = Offset(
                                center.x + (innerR * cos(rad)).toFloat(),
                                center.y + (innerR * sin(rad)).toFloat(),
                            ),
                            end = Offset(
                                center.x + (outerR * cos(rad)).toFloat(),
                                center.y + (outerR * sin(rad)).toFloat(),
                            ),
                            strokeWidth = 2.dp.toPx(),
                        )
                        startAngle += sweep
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = EurFormatter.formatEur(totalAmountCents),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun PercentBadgePill(
    sharePct: Double,
    colorIndex: Int,
) {
    val isDark = isSystemInDarkTheme()
    val bg = ChartPalette.sliceColor(colorIndex, isDark)
    val textColor = if (isDark) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface
    val pctInt = kotlin.math.round(sharePct).toInt().coerceIn(0, 100)
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = "$pctInt%",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun DonutPercentRing(
    title: String,
    percent: Int,
    matchedCents: Long,
    totalCents: Long,
    ringColor: Color,
    modifier: Modifier = Modifier,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(modifier = Modifier.size(86.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(82.dp)) {
                val strokeW = 9.dp.toPx()
                val inset = strokeW / 2f
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
                val sweep = (percent.coerceIn(0, 100) / 100f) * 360f
                if (sweep > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
        Text(
            text = EurFormatter.formatEur(matchedCents),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "от ${EurFormatter.formatEur(totalCents)}",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SixMonthAssetLineChart(
    points: List<MonthlyTrendPoint>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val nodeFill = MaterialTheme.colorScheme.surface
    val activeNode = MaterialTheme.colorScheme.primary
    val inactiveNode = MaterialTheme.colorScheme.onSurfaceVariant

    val minVal = points.minOf { it.endBalanceCents }
    val maxVal = points.maxOf { it.endBalanceCents }
    val span = max(100L, maxVal - minVal)
    val padMin = minVal - (span / 6L)
    val padMax = maxVal + (span / 6L)
    val totalRange = max(100L, padMax - padMin).toFloat()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Макс: ${EurFormatter.formatEur(maxVal)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Мин: ${EurFormatter.formatEur(minVal)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .padding(horizontal = 8.dp),
        ) {
            val h = size.height
            val w = size.width
            // 3 horizontal gridlines
            for (g in 0..3) {
                val y = (h * g) / 3f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            val stepX = if (points.size > 1) w / (points.size - 1).toFloat() else w / 2f
            val coords = points.mapIndexed { idx, p ->
                val x = if (points.size > 1) idx * stepX else w / 2f
                val normY = ((p.endBalanceCents - padMin).toFloat() / totalRange).coerceIn(0f, 1f)
                val y = h - (normY * (h - 24.dp.toPx())) - 12.dp.toPx()
                Offset(x, y)
            }
            if (coords.size >= 2) {
                val path = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            coords.forEachIndexed { idx, pt ->
                val isSel = idx == selectedIndex
                if (isSel) {
                    drawCircle(color = activeNode, radius = 7.dp.toPx(), center = pt)
                    drawCircle(color = nodeFill, radius = 4.dp.toPx(), center = pt)
                } else {
                    drawCircle(color = inactiveNode, radius = 4.5.dp.toPx(), center = pt)
                }
            }
        }

        // Interactive 6-month label & balance strip directly under chart (Screenshot 5)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            points.forEachIndexed { idx, pt ->
                val isSel = idx == selectedIndex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectIndex(idx) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = shortMonthLabel(pt.yearMonth.monthValue),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = compactEurShort(pt.endBalanceCents),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
fun SixMonthCashFlowBarChart(
    points: List<MonthlyTrendPoint>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return
    val incomeColor = MaterialTheme.colorScheme.primary
    val incomeMuted = MaterialTheme.colorScheme.primaryContainer
    val expenseColor = MaterialTheme.colorScheme.error
    val expenseMuted = MaterialTheme.colorScheme.errorContainer
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    val maxBar = max(100L, points.maxOf { max(it.incomeCents, it.expenseCents) }).toFloat()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Приходи vs Разходи (6 месеца)",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Макс: ${EurFormatter.formatEur(maxBar.toLong())}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
        ) {
            val h = size.height
            val w = size.width
            for (g in 0..3) {
                val y = (h * g) / 3f
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
            }
            val groupW = w / points.size.toFloat()
            val barW = (groupW * 0.28f).coerceIn(6.dp.toPx(), 18.dp.toPx())
            val gap = 4.dp.toPx()

            points.forEachIndexed { idx, pt ->
                val centerX = groupW * idx + groupW / 2f
                val isSel = idx == selectedIndex
                val incH = ((pt.incomeCents.toFloat() / maxBar) * (h - 10.dp.toPx())).coerceAtLeast(
                    if (pt.incomeCents > 0L) 4.dp.toPx() else 0f,
                )
                val expH = ((pt.expenseCents.toFloat() / maxBar) * (h - 10.dp.toPx())).coerceAtLeast(
                    if (pt.expenseCents > 0L) 4.dp.toPx() else 0f,
                )
                if (incH > 0f) {
                    drawRoundRect(
                        color = if (isSel) incomeColor else incomeMuted,
                        topLeft = Offset(centerX - barW - gap / 2f, h - incH),
                        size = Size(barW, incH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }
                if (expH > 0f) {
                    drawRoundRect(
                        color = if (isSel) expenseColor else expenseMuted,
                        topLeft = Offset(centerX + gap / 2f, h - expH),
                        size = Size(barW, expH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }
            }
        }

        val focused = points.getOrNull(selectedIndex) ?: points.last()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            points.forEachIndexed { idx, pt ->
                val isSel = idx == selectedIndex
                Text(
                    text = shortMonthLabel(pt.yearMonth.monthValue),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectIndex(idx) }
                        .padding(vertical = 4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                    ),
                    color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${EurFormatter.formatMonthBg(focused.yearMonth)}:",
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                text = "+${EurFormatter.formatEur(focused.incomeCents)}  •  -${EurFormatter.formatEur(focused.expenseCents)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun compactEurShort(cents: Long): String {
    val eur = cents / 100.0
    val absEur = abs(eur)
    val sign = if (cents < 0L) "-" else ""
    return when {
        absEur >= 10_000.0 -> "${sign}${"%.1f".format(java.util.Locale.US, absEur / 1000.0)}k"
        absEur >= 1_000.0 -> "${sign}${"%.1f".format(java.util.Locale.US, absEur / 1000.0)}k"
        else -> "${sign}${absEur.toInt()}€"
    }
}
