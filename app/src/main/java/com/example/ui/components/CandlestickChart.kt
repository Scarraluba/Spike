package com.example.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Candle
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.ui.theme.LocalTerminalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun InteractiveCandlestickChart(
    symbol: String,
    candles: List<Candle>,
    levels: List<PriceLevel>,
    pipSize: Int,
    showSpikeMarkers: Boolean,
    onAddLevelAtPrice: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalPalette.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current

    var visibleCandleCount by remember { mutableIntStateOf(55) }
    var panOffsetCandles by remember(symbol) { mutableFloatStateOf(0f) }
    var inspectedIndex by remember(symbol) { mutableStateOf<Int?>(null) }

    // Clamp pan offset whenever candles change
    LaunchedEffect(candles.size, visibleCandleCount) {
        val maxPan = (candles.size - visibleCandleCount).coerceAtLeast(0).toFloat()
        panOffsetCandles = panOffsetCandles.coerceIn(0f, maxPan)
        inspectedIndex?.let { idx ->
            if (idx !in candles.indices) inspectedIndex = null
        }
    }

    val total = candles.size
    val countToShow = min(visibleCandleCount, max(1, total))
    val maxPan = (total - countToShow).coerceAtLeast(0).toFloat()
    val clampedPan = panOffsetCandles.coerceIn(0f, maxPan).roundToInt()
    val endIndex = (total - clampedPan).coerceIn(0, total)
    val startIndex = (endIndex - countToShow).coerceAtLeast(0)
    val visibleCandles = if (total > 0) candles.subList(startIndex, endIndex) else emptyList()

    val inspectedCandle = inspectedIndex?.let { idx ->
        candles.getOrNull(idx)
    } ?: visibleCandles.lastOrNull()

    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(surfaceColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(10.dp)
    ) {
        // Crosshair / OHLC Readout & Zoom Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (inspectedCandle != null) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = timeFormatter.format(Date(inspectedCandle.epoch * 1000L)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (inspectedCandle.isSpike) {
                            val spikeColor = if (inspectedCandle.spikeDirection > 0) {
                                palette.boomBull
                            } else {
                                palette.crashBear
                            }
                            Text(
                                text = if (inspectedCandle.spikeDirection > 0) "BOOM SPIKE" else "CRASH SPIKE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = spikeColor
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append("O ")
                            append(formatPrice(inspectedCandle.open, pipSize))
                            append("  H ")
                            append(formatPrice(inspectedCandle.high, pipSize))
                            append("  L ")
                            append(formatPrice(inspectedCandle.low, pipSize))
                            append("  C ")
                            append(formatPrice(inspectedCandle.close, pipSize))
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurfaceColor
                    )
                }
            } else {
                Text(
                    text = "No candles loaded",
                    style = MaterialTheme.typography.bodySmall,
                    color = onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (inspectedIndex != null) {
                    IconButton(
                        onClick = { inspectedIndex = null },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear crosshair",
                            tint = onSurfaceVariant
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = {
                        visibleCandleCount = (visibleCandleCount - 12).coerceAtLeast(22)
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("chart_zoom_in")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Zoom in chart")
                }
                FilledTonalIconButton(
                    onClick = {
                        visibleCandleCount = (visibleCandleCount + 15).coerceAtMost(140)
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("chart_zoom_out")
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "Zoom out chart")
                }
                FilledTonalIconButton(
                    onClick = {
                        val targetPrice = inspectedCandle?.close ?: visibleCandles.lastOrNull()?.close
                        if (targetPrice != null) {
                            onAddLevelAtPrice(targetPrice)
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("chart_pin_level")
                ) {
                    Icon(Icons.Outlined.AddAlert, contentDescription = "Add price level at crosshair")
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (visibleCandles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Connecting to public Deriv $symbol stream…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = onSurfaceVariant
                )
            }
        } else {
            val labelTextSizePx = with(density) { 10.sp.toPx() }
            val rightAxisWidthPx = with(density) { 74.dp.toPx() }
            val bottomAxisHeightPx = with(density) { 20.dp.toPx() }

            val textPaint = remember(onSurfaceVariant, labelTextSizePx) {
                Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceVariant.toArgb()
                    textSize = labelTextSizePx
                }
            }
            val pillTextPaint = remember(labelTextSizePx) {
                Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.WHITE
                    textSize = labelTextSizePx
                    isFakeBoldText = true
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(candles.size, countToShow) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val chartWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                                val candlesPerPixel = countToShow.toFloat() / chartWidth
                                // Dragging right reveals older candles (increases panOffset)
                                val deltaCandles = dragAmount.x * candlesPerPixel
                                panOffsetCandles = (panOffsetCandles + deltaCandles).coerceIn(0f, maxPan)
                            }
                        }
                        .pointerInput(startIndex, visibleCandles.size) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val chartWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                                    if (offset.x <= chartWidth && visibleCandles.isNotEmpty()) {
                                        val step = chartWidth / visibleCandles.size
                                        val localIdx = (offset.x / step).toInt()
                                            .coerceIn(0, visibleCandles.lastIndex)
                                        inspectedIndex = startIndex + localIdx
                                    }
                                },
                                onLongPress = { offset ->
                                    val chartHeight = (size.height - bottomAxisHeightPx).coerceAtLeast(1f)
                                    val minLow = visibleCandles.minOf { it.low }
                                    val maxHigh = visibleCandles.maxOf { it.high }
                                    val pad = ((maxHigh - minLow) * 0.08).coerceAtLeast(0.001)
                                    val yMin = minLow - pad
                                    val yMax = maxHigh + pad
                                    val ratio = (1f - (offset.y / chartHeight)).coerceIn(0f, 1f)
                                    val tappedPrice = yMin + ratio * (yMax - yMin)
                                    onAddLevelAtPrice(tappedPrice)
                                }
                            )
                        }
                        .testTag("candlestick_canvas")
                ) {
                    val chartWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                    val chartHeight = (size.height - bottomAxisHeightPx).coerceAtLeast(1f)

                    val rawMin = visibleCandles.minOf { it.low }
                    val rawMax = visibleCandles.maxOf { it.high }
                    val range = (rawMax - rawMin).coerceAtLeast(0.0001)
                    val padding = range * 0.10
                    val priceMin = rawMin - padding
                    val priceMax = rawMax + padding
                    val totalRange = (priceMax - priceMin).coerceAtLeast(0.0001)

                    fun priceToY(price: Double): Float {
                        val norm = ((price - priceMin) / totalRange).toFloat()
                        return chartHeight * (1f - norm)
                    }

                    // 1. Horizontal Grid + Price Axis Labels
                    val gridRows = 4
                    for (r in 0..gridRows) {
                        val frac = r.toFloat() / gridRows
                        val y = chartHeight * frac
                        drawLine(
                            color = palette.gridLine,
                            start = Offset(0f, y),
                            end = Offset(chartWidth, y),
                            strokeWidth = 1f
                        )
                        val gridPrice = priceMax - frac * totalRange
                        drawContext.canvas.nativeCanvas.drawText(
                            formatPrice(gridPrice, pipSize),
                            chartWidth + 8f,
                            y + (labelTextSizePx * 0.35f),
                            textPaint
                        )
                    }

                    // Vertical separator before price axis
                    drawLine(
                        color = palette.gridLine,
                        start = Offset(chartWidth, 0f),
                        end = Offset(chartWidth, chartHeight),
                        strokeWidth = 1.5f
                    )

                    // 2. Saved Price Levels (Support / Resistance / Alert)
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    levels.forEach { level ->
                        if (level.price in priceMin..priceMax) {
                            val y = priceToY(level.price)
                            val levelColor = when (level.type) {
                                PriceLevelType.SUPPORT -> palette.supportLine
                                PriceLevelType.RESISTANCE -> palette.resistanceLine
                                PriceLevelType.ALERT -> if (level.isTriggered) palette.crashBear else palette.alertAmber
                            }
                            drawLine(
                                color = levelColor,
                                start = Offset(0f, y),
                                end = Offset(chartWidth, y),
                                strokeWidth = 2.2f,
                                pathEffect = dashEffect
                            )
                            drawPriceAxisTag(
                                chartWidth = chartWidth,
                                axisWidth = rightAxisWidthPx,
                                y = y,
                                text = formatPrice(level.price, pipSize),
                                bgColor = levelColor,
                                textPaint = pillTextPaint
                            )
                        }
                    }

                    // 3. Candlesticks & Spike Markers
                    val step = chartWidth / visibleCandles.size
                    val bodyWidth = (step * 0.64f).coerceIn(2.5f, 18f)

                    visibleCandles.forEachIndexed { i, candle ->
                        val centerX = i * step + step / 2f
                        val isBull = candle.close >= candle.open
                        val candleColor = if (isBull) palette.boomBull else palette.crashBear

                        val highY = priceToY(candle.high)
                        val lowY = priceToY(candle.low)
                        val openY = priceToY(candle.open)
                        val closeY = priceToY(candle.close)

                        // Highlight spike candle backdrop
                        if (showSpikeMarkers && candle.isSpike) {
                            drawRect(
                                color = candleColor.copy(alpha = 0.14f),
                                topLeft = Offset(centerX - step * 0.48f, 0f),
                                size = Size(step * 0.96f, chartHeight)
                            )
                        }

                        // Wick
                        drawLine(
                            color = candleColor,
                            start = Offset(centerX, highY),
                            end = Offset(centerX, lowY),
                            strokeWidth = max(1.5f, bodyWidth * 0.18f)
                        )

                        // Body
                        val bodyTop = min(openY, closeY)
                        val bodyHeight = max(2.2f, abs(closeY - openY))
                        drawRect(
                            color = candleColor,
                            topLeft = Offset(centerX - bodyWidth / 2f, bodyTop),
                            size = Size(bodyWidth, bodyHeight)
                        )

                        // Spike arrow marker
                        if (showSpikeMarkers && candle.isSpike) {
                            val markerPath = Path()
                            if (candle.spikeDirection >= 0) {
                                val tipY = (highY - 12f).coerceAtLeast(4f)
                                markerPath.moveTo(centerX, tipY)
                                markerPath.lineTo(centerX - 5f, tipY + 8f)
                                markerPath.lineTo(centerX + 5f, tipY + 8f)
                                markerPath.close()
                            } else {
                                val tipY = (lowY + 12f).coerceAtMost(chartHeight - 4f)
                                markerPath.moveTo(centerX, tipY)
                                markerPath.lineTo(centerX - 5f, tipY - 8f)
                                markerPath.lineTo(centerX + 5f, tipY - 8f)
                                markerPath.close()
                            }
                            drawPath(path = markerPath, color = candleColor)
                        }

                        // Crosshair on selected candle
                        if (inspectedIndex == startIndex + i) {
                            drawLine(
                                color = palette.crosshair.copy(alpha = 0.7f),
                                start = Offset(centerX, 0f),
                                end = Offset(centerX, chartHeight),
                                strokeWidth = 1.5f,
                                pathEffect = dashEffect
                            )
                            drawLine(
                                color = palette.crosshair.copy(alpha = 0.7f),
                                start = Offset(0f, closeY),
                                end = Offset(chartWidth, closeY),
                                strokeWidth = 1.5f,
                                pathEffect = dashEffect
                            )
                        }

                        // Time labels along bottom axis (4 evenly spaced ticks)
                        val labelInterval = max(1, visibleCandles.size / 4)
                        if (i % labelInterval == 0) {
                            val timeLabel = timeFormatter.format(Date(candle.epoch * 1000L))
                            drawContext.canvas.nativeCanvas.drawText(
                                timeLabel,
                                (centerX - 18f).coerceAtLeast(2f),
                                chartHeight + bottomAxisHeightPx - 4f,
                                textPaint
                            )
                        }
                    }

                    // 4. Current live spot price line & pill
                    visibleCandles.lastOrNull()?.let { latest ->
                        val lastY = priceToY(latest.close)
                        val liveColor = if (latest.close >= latest.open) palette.boomBull else palette.crashBear
                        drawLine(
                            color = liveColor.copy(alpha = 0.8f),
                            start = Offset(0f, lastY),
                            end = Offset(chartWidth, lastY),
                            strokeWidth = 1.5f,
                            pathEffect = dashEffect
                        )
                        drawPriceAxisTag(
                            chartWidth = chartWidth,
                            axisWidth = rightAxisWidthPx,
                            y = lastY,
                            text = formatPrice(latest.close, pipSize),
                            bgColor = liveColor,
                            textPaint = pillTextPaint
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Showing ${visibleCandles.size} of $total cached bars",
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant
            )
            Text(
                text = "Drag to pan • Long-press to add level",
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant
            )
        }
    }
}

private fun DrawScope.drawPriceAxisTag(
    chartWidth: Float,
    axisWidth: Float,
    y: Float,
    text: String,
    bgColor: Color,
    textPaint: Paint
) {
    val boxHeight = 32f
    val clampedY = y.coerceIn(boxHeight / 2f, size.height - boxHeight / 2f)
    drawRoundRect(
        color = bgColor,
        topLeft = Offset(chartWidth + 4f, clampedY - boxHeight / 2f),
        size = Size(axisWidth - 6f, boxHeight),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
    )
    drawContext.canvas.nativeCanvas.drawText(
        text,
        chartWidth + 10f,
        clampedY + (textPaint.textSize * 0.35f),
        textPaint
    )
}

fun formatPrice(price: Double, pipSize: Int): String {
    val decimals = pipSize.coerceIn(2, 5)
    return String.format(Locale.US, "%.${decimals}f", price)
}
