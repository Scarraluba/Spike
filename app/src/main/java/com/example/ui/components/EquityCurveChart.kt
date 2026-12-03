package com.example.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.trading.EquityPoint
import com.example.domain.trading.HeadAgentOutput
import com.example.ui.theme.LocalTerminalPalette
import java.util.Locale
import kotlin.math.max

@Composable
fun Mt5EquityCurveChart(
    equityCurve: List<EquityPoint>,
    initialDeposit: Double,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalPalette.current
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        if (equityCurve.size < 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Complete your first trade or enable an AI Bot to chart equity growth",
                    style = MaterialTheme.typography.bodySmall,
                    color = onSurfaceVariant
                )
            }
        } else {
            val labelSizePx = with(density) { 10.sp.toPx() }
            val axisWidthPx = with(density) { 64.dp.toPx() }
            val textPaint = remember(onSurfaceVariant, labelSizePx) {
                Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceVariant.toArgb()
                    textSize = labelSizePx
                }
            }
            val finalEquity = equityCurve.last().equity
            val lineColor = if (finalEquity >= initialDeposit) palette.boomBull else palette.crashBear

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val plotW = (size.width - axisWidthPx).coerceAtLeast(1f)
                    val plotH = size.height

                    val minEq = minOf(equityCurve.minOf { it.equity }, initialDeposit)
                    val maxEq = maxOf(equityCurve.maxOf { it.equity }, initialDeposit)
                    val span = (maxEq - minEq).coerceAtLeast(1.0)
                    val yMin = minEq - span * 0.08
                    val yMax = maxEq + span * 0.08
                    val totalSpan = (yMax - yMin).coerceAtLeast(1.0)

                    fun eqToY(v: Double): Float {
                        val norm = ((v - yMin) / totalSpan).toFloat()
                        return plotH * (1f - norm)
                    }

                    // Grid & axis labels
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    for (r in 0..3) {
                        val frac = r / 3f
                        val y = plotH * frac
                        drawLine(
                            color = palette.gridLine,
                            start = Offset(0f, y),
                            end = Offset(plotW, y),
                            strokeWidth = 1f
                        )
                        val v = yMax - frac * totalSpan
                        drawContext.canvas.nativeCanvas.drawText(
                            String.format(Locale.US, "$%.0f", v),
                            plotW + 6f,
                            (y + labelSizePx * 0.35f).coerceIn(labelSizePx, plotH - 2f),
                            textPaint
                        )
                    }

                    // Initial Deposit baseline
                    val baseY = eqToY(initialDeposit)
                    drawLine(
                        color = onSurfaceVariant.copy(alpha = 0.65f),
                        start = Offset(0f, baseY),
                        end = Offset(plotW, baseY),
                        strokeWidth = 1.5f,
                        pathEffect = dash
                    )

                    // Equity curve path + gradient fill
                    val linePath = Path()
                    val fillPath = Path()
                    val stepX = plotW / (equityCurve.size - 1).coerceAtLeast(1)

                    equityCurve.forEachIndexed { i, point ->
                        val x = i * stepX
                        val y = eqToY(point.equity)
                        if (i == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, plotH)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                        if (i == equityCurve.lastIndex) {
                            fillPath.lineTo(x, plotH)
                            fillPath.close()
                        }
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.28f),
                                lineColor.copy(alpha = 0.02f)
                            )
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(width = 3f, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

@Composable
fun SelfAttentionHeatmap(
    heads: List<HeadAgentOutput>,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val boom = LocalTerminalPalette.current.boomBull
    val crash = LocalTerminalPalette.current.crashBear
    val amber = LocalTerminalPalette.current.alertAmber
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AI Focus Window (${heads.firstOrNull()?.attentionWeights?.size ?: 24} Bars)",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant
            )
            Text(
                text = "Signal Weights",
                style = MaterialTheme.typography.labelSmall,
                color = primary
            )
        }

        heads.forEachIndexed { idx, head ->
            val headColor = when (idx) {
                0 -> primary
                1 -> boom
                2 -> amber
                else -> crash
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = head.headId.uppercase().take(6),
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                    modifier = Modifier.width(56.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                ) {
                    val weights = head.attentionWeights
                    if (weights.isNotEmpty()) {
                        val maxW = max(weights.maxOrNull() ?: 0.01f, 0.01f)
                        val cellW = size.width / weights.size
                        weights.forEachIndexed { col, w ->
                            val intensity = (w / maxW).coerceIn(0.08f, 1f)
                            drawRect(
                                color = headColor.copy(alpha = intensity),
                                topLeft = Offset(col * cellW, 0f),
                                size = Size(cellW + 0.5f, size.height)
                            )
                        }
                    }
                }
            }
        }
    }
}
