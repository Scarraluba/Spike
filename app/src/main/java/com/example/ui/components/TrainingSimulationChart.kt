package com.example.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Candle
import com.example.data.model.Timeframe
import com.example.domain.trading.CausalFeatureMatrix
import com.example.domain.trading.MarketRegime
import com.example.domain.trading.NeuralPrediction
import com.example.domain.trading.TradeDirection
import com.example.domain.trading.TrainingSimFrame
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive Open Live Training & Analysis Chart.
 * Renders candlesticks up to the active simulation bar with ALL causal analysis overlays drawn directly:
 * - EMA 9 & EMA 21
 * - Causal Swing High / Swing Low levels
 * - Active Bullish & Bearish Fair Value Gaps (FVG zones)
 * - Order Blocks (OB+ / OB-)
 * - BOS, CHoCH, Liquidity Sweeps, 5-Bar Fractals, and Spike markers
 * - Neural Self-Attention focus column heatmap over the lookback sequence
 * - Open & closed simulated episode trades (Entry, SL/Trailing SL, TP, PnL connector)
 * - Live Simulation Speed slider & presets adjustable in real time
 */
@Composable
fun TrainingSimulationChart(
    symbol: String,
    selectedTimeframe: Timeframe,
    candles: List<Candle>,
    featureMatrix: CausalFeatureMatrix?,
    simFrame: TrainingSimFrame?,
    livePrediction: NeuralPrediction?,
    pipSize: Int,
    simulationStepDelayMs: Long,
    isTraining: Boolean,
    onSelectTimeframe: (Timeframe) -> Unit,
    onChangeSimulationSpeed: (Long) -> Unit,
    onStartOrResumeTraining: () -> Unit,
    onPauseTraining: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalPalette.current
    val density = LocalDensity.current
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var showStructure by remember { mutableStateOf(true) }
    var showFvgOb by remember { mutableStateOf(true) }
    var showAttention by remember { mutableStateOf(true) }
    var showTrades by remember { mutableStateOf(true) }
    var expandedChart by remember { mutableStateOf(false) }

    val endIdx = simFrame?.currentBarIdx?.coerceIn(0, candles.lastIndex.coerceAtLeast(0))
        ?: candles.lastIndex.coerceAtLeast(0)
    val startIdx = if (candles.isEmpty()) {
        0
    } else if (simFrame != null) {
        val windowDesired = max(48, simFrame.episodeLength.coerceAtMost(85))
        (endIdx - windowDesired + 1).coerceAtLeast(0)
    } else {
        (candles.size - 65).coerceAtLeast(0)
    }

    val visibleCount = if (candles.isEmpty()) 0 else (endIdx - startIdx + 1).coerceAtLeast(0)
    val activeRegime = featureMatrix?.regimes?.getOrNull(endIdx) ?: MarketRegime.RANGING
    val activePred = simFrame?.currentPrediction ?: livePrediction

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header HUD: Episode / Bar / Regime / Expand / Play-Pause
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isTraining) palette.boomContainer else MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = if (isTraining) "TRAINING LIVE" else "AI CHART",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isTraining) palette.boomBull else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = if (simFrame != null) {
                            "Round ${simFrame.episodeIndex}/${simFrame.totalEpisodes} • Bar ${simFrame.barInEpisode}/${simFrame.episodeLength}"
                        } else {
                            "$symbol (${selectedTimeframe.label}) • ${candles.size} bars"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val eq = simFrame?.episodeEquity ?: 0.0
                val initEq = simFrame?.initialEpisodeEquity ?: 1000.0
                val eqDelta = eq - initEq
                Text(
                    text = if (simFrame != null) {
                        "Sim Equity $${fmt2(eq)} (${if (eqDelta >= 0) "+" else ""}${fmt2(eqDelta)}) • ${simFrame.episodeWins}W / ${simFrame.episodeLosses}L • ${activeRegime.label}"
                    } else {
                        "${activeRegime.label} • Trend, Supply/Demand Zones & AI Signals"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (simFrame != null && eqDelta < 0) palette.crashBear else onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (isTraining) onPauseTraining() else onStartOrResumeTraining() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sim_chart_play_pause")
                ) {
                    Icon(
                        imageVector = if (isTraining) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (isTraining) "Pause live training" else "Start live training",
                        tint = if (isTraining) palette.alertAmber else palette.boomBull
                    )
                }
                IconButton(
                    onClick = { expandedChart = !expandedChart },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (expandedChart) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        contentDescription = "Toggle chart height"
                    )
                }
            }
        }

        // NN Live Head Signal Pill Strip
        if (activePred != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProbBadge("BUY ${(activePred.buyProb * 100).toInt()}%", palette.boomBull, Modifier.weight(1f))
                ProbBadge("SELL ${(activePred.sellProb * 100).toInt()}%", palette.crashBear, Modifier.weight(1f))
                ProbBadge("HOLD ${(activePred.noTradeProb * 100).toInt()}%", palette.alertAmber, Modifier.weight(1f))
                ProbBadge("CONF ${(activePred.confidenceScore * 100).toInt()}%", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            }
        }

        if (simFrame != null && simFrame.episodeLength > 0) {
            LinearProgressIndicator(
                progress = { (simFrame.barInEpisode.toFloat() / simFrame.episodeLength.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        }

        // Multi-Timeframe Selector Chips (1m / 5m / 15m / 1h / 4h / 1d)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Timeframe.entries.forEach { tf ->
                FilterChip(
                    selected = selectedTimeframe == tf,
                    onClick = { onSelectTimeframe(tf) },
                    enabled = !isTraining,
                    label = { Text(tf.label) },
                    modifier = Modifier.testTag("train_tf_chip_${tf.label}")
                )
            }
        }

        // M15 / H1 / H4 / D1 Multi-Timeframe Alignment Strip
        val featAtBar = featureMatrix?.features?.getOrNull(endIdx)
        if (featAtBar != null && featAtBar.size >= 57) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MtfBiasPill("M15", featAtBar[48], palette.boomBull, palette.crashBear, palette.alertAmber, Modifier.weight(1f))
                MtfBiasPill("H1", featAtBar[50], palette.boomBull, palette.crashBear, palette.alertAmber, Modifier.weight(1f))
                MtfBiasPill("H4", featAtBar[52], palette.boomBull, palette.crashBear, palette.alertAmber, Modifier.weight(1f))
                MtfBiasPill("D1", featAtBar[54], palette.boomBull, palette.crashBear, palette.alertAmber, Modifier.weight(1f))
            }
        }

        // Overlay Legend & Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = showStructure,
                onClick = { showStructure = !showStructure },
                label = { Text("Trend & EMAs") }
            )
            FilterChip(
                selected = showFvgOb,
                onClick = { showFvgOb = !showFvgOb },
                label = { Text("Zones & Swings") }
            )
            FilterChip(
                selected = showAttention,
                onClick = { showAttention = !showAttention },
                label = { Text("AI Focus") }
            )
            FilterChip(
                selected = showTrades,
                onClick = { showTrades = !showTrades },
                label = { Text("Trades") }
            )
        }

        // Open Candlestick Canvas with Full Analysis Drawn
        val chartHeight = if (expandedChart) 410.dp else 285.dp
        if (visibleCount < 2) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Sync at least 45 candles on $symbol to open live training & analysis chart.",
                    style = MaterialTheme.typography.bodySmall,
                    color = onSurfaceVariant
                )
            }
        } else {
            val rightAxisPx = with(density) { 68.dp.toPx() }
            val textSizePx = with(density) { 9.5.sp.toPx() }
            val labelPaint = remember(onSurfaceVariant, textSizePx) {
                Paint().apply {
                    isAntiAlias = true
                    color = onSurfaceVariant.toArgb()
                    textSize = textSizePx
                }
            }
            val badgePaint = remember(textSizePx) {
                Paint().apply {
                    isAntiAlias = true
                    textSize = textSizePx
                    isFakeBoldText = true
                }
            }

            val cyanColor = Color(0xFF2EC4FF)
            val amberColor = palette.alertAmber
            val violetColor = Color(0xFFA78BFA)
            val bullColor = palette.boomBull
            val bearColor = palette.crashBear
            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 6.dp)) {
                    val plotW = (size.width - rightAxisPx).coerceAtLeast(10f)
                    val plotH = size.height

                    // Determine price range including active trade SL/TP & FVG zones
                    var minP = Double.MAX_VALUE
                    var maxP = -Double.MAX_VALUE
                    for (i in startIdx..endIdx) {
                        val c = candles[i]
                        minP = min(minP, c.low)
                        maxP = max(maxP, c.high)
                    }
                    if (showTrades && simFrame?.activeTrade != null) {
                        val t = simFrame.activeTrade
                        minP = min(minP, min(t.stopLoss, t.takeProfit))
                        maxP = max(maxP, max(t.stopLoss, t.takeProfit))
                    }
                    val span = (maxP - minP).coerceAtLeast(1e-5)
                    val pLow = minP - span * 0.10
                    val pHigh = maxP + span * 0.10
                    val pSpan = (pHigh - pLow).coerceAtLeast(1e-5)

                    fun yFor(price: Double): Float {
                        return (plotH - ((price - pLow) / pSpan) * plotH).toFloat().coerceIn(0f, plotH)
                    }

                    val stepX = plotW / visibleCount.coerceAtLeast(1)
                    val bodyW = (stepX * 0.62f).coerceIn(2f, 16f)

                    fun xFor(absIdx: Int): Float = ((absIdx - startIdx) + 0.5f) * stepX

                    // 1. Horizontal price grid + axis
                    for (g in 0..4) {
                        val frac = g / 4f
                        val y = plotH * frac
                        val priceVal = pHigh - frac * pSpan
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(plotW, y),
                            strokeWidth = 1f
                        )
                        drawContext.canvas.nativeCanvas.drawText(
                            formatPrice(priceVal, pipSize),
                            plotW + 6f,
                            (y + 4f).coerceIn(12f, plotH - 4f),
                            labelPaint
                        )
                    }

                    // 2. Neural Self-Attention Focus Columns over trailing window
                    if (showAttention && activePred != null && activePred.lastLayerAttention.isNotEmpty()) {
                        val weights = activePred.lastLayerAttention
                        val maxW = (weights.maxOrNull() ?: 0.05f).coerceAtLeast(1e-4f)
                        val seqLen = weights.size
                        for (wIdx in weights.indices) {
                            val barIdx = endIdx - (seqLen - 1 - wIdx)
                            if (barIdx in startIdx..endIdx) {
                                val intensity = (weights[wIdx] / maxW).coerceIn(0f, 1f)
                                val cx = xFor(barIdx)
                                drawRect(
                                    color = cyanColor.copy(alpha = 0.05f + intensity * 0.22f),
                                    topLeft = Offset(cx - stepX * 0.45f, 0f),
                                    size = Size(stepX * 0.90f, plotH)
                                )
                            }
                        }
                    }

                    // 3. FVG Zones & Order Blocks & Causal Swings at endIdx
                    if (showFvgOb && featureMatrix != null && endIdx in candles.indices) {
                        featureMatrix.bullFvgsAtBar.getOrNull(endIdx)?.forEach { (bot, top) ->
                            val yTop = yFor(top)
                            val yBot = yFor(bot)
                            drawRect(
                                color = bullColor.copy(alpha = 0.14f),
                                topLeft = Offset(0f, yTop),
                                size = Size(plotW, (yBot - yTop).coerceAtLeast(2f))
                            )
                        }
                        featureMatrix.bearFvgsAtBar.getOrNull(endIdx)?.forEach { (bot, top) ->
                            val yTop = yFor(top)
                            val yBot = yFor(bot)
                            drawRect(
                                color = bearColor.copy(alpha = 0.14f),
                                topLeft = Offset(0f, yTop),
                                size = Size(plotW, (yBot - yTop).coerceAtLeast(2f))
                            )
                        }

                        val sh = featureMatrix.swingHighSeries.getOrNull(endIdx)
                        if (sh != null && sh in pLow..pHigh) {
                            val ySh = yFor(sh)
                            drawLine(
                                color = bearColor.copy(alpha = 0.65f),
                                start = Offset(0f, ySh),
                                end = Offset(plotW, ySh),
                                strokeWidth = 1.4f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                            )
                            badgePaint.color = bearColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("Swing H", 8f, (ySh - 4f).coerceAtLeast(12f), badgePaint)
                        }
                        val sl = featureMatrix.swingLowSeries.getOrNull(endIdx)
                        if (sl != null && sl in pLow..pHigh) {
                            val ySl = yFor(sl)
                            drawLine(
                                color = bullColor.copy(alpha = 0.65f),
                                start = Offset(0f, ySl),
                                end = Offset(plotW, ySl),
                                strokeWidth = 1.4f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                            )
                            badgePaint.color = bullColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("Swing L", 8f, (ySl + 12f).coerceAtMost(plotH - 4f), badgePaint)
                        }

                        val bullOb = featureMatrix.bullObSeries.getOrNull(endIdx)
                        if (bullOb != null && !bullOb.isNaN() && bullOb in pLow..pHigh) {
                            val yOb = yFor(bullOb)
                            drawLine(
                                color = cyanColor.copy(alpha = 0.75f),
                                start = Offset(0f, yOb),
                                end = Offset(plotW, yOb),
                                strokeWidth = 1.5f
                            )
                            badgePaint.color = cyanColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("OB+", plotW - 36f, (yOb - 4f).coerceAtLeast(12f), badgePaint)
                        }
                        val bearOb = featureMatrix.bearObSeries.getOrNull(endIdx)
                        if (bearOb != null && !bearOb.isNaN() && bearOb in pLow..pHigh) {
                            val yOb = yFor(bearOb)
                            drawLine(
                                color = violetColor.copy(alpha = 0.75f),
                                start = Offset(0f, yOb),
                                end = Offset(plotW, yOb),
                                strokeWidth = 1.5f
                            )
                            badgePaint.color = violetColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("OB-", plotW - 36f, (yOb - 4f).coerceAtLeast(12f), badgePaint)
                        }
                    }

                    // 4. Candlesticks
                    for (i in startIdx..endIdx) {
                        val c = candles[i]
                        val cx = xFor(i)
                        val isBull = c.close >= c.open
                        val col = if (isBull) bullColor else bearColor
                        drawLine(
                            color = col,
                            start = Offset(cx, yFor(c.high)),
                            end = Offset(cx, yFor(c.low)),
                            strokeWidth = 1.6f
                        )
                        val topY = yFor(max(c.open, c.close))
                        val botY = yFor(min(c.open, c.close))
                        drawRect(
                            color = col,
                            topLeft = Offset(cx - bodyW / 2f, topY),
                            size = Size(bodyW, (botY - topY).coerceAtLeast(2f))
                        )
                    }

                    // 5. EMA 9 / EMA 21 + BOS / CHoCH / Liquidity Sweep / Fractal Annotations
                    if (showStructure && featureMatrix != null && featureMatrix.emaFastSeries.size > endIdx) {
                        val ema9Path = Path()
                        val ema21Path = Path()
                        for (i in startIdx..endIdx) {
                            val x = xFor(i)
                            val y9 = yFor(featureMatrix.emaFastSeries[i])
                            val y21 = yFor(featureMatrix.emaSlowSeries[i])
                            if (i == startIdx) {
                                ema9Path.moveTo(x, y9)
                                ema21Path.moveTo(x, y21)
                            } else {
                                ema9Path.lineTo(x, y9)
                                ema21Path.lineTo(x, y21)
                            }
                        }
                        drawPath(ema9Path, cyanColor, style = Stroke(1.8f, cap = StrokeCap.Round))
                        drawPath(ema21Path, amberColor, style = Stroke(1.8f, cap = StrokeCap.Round))

                        // Discrete structural & liquidity markers
                        for (i in startIdx..endIdx) {
                            val cx = xFor(i)
                            val c = candles[i]
                            val bos = featureMatrix.bosDirection[i]
                            val choch = featureMatrix.chochDirection[i]
                            val swp = featureMatrix.liquiditySweepDir[i]
                            val fHigh = featureMatrix.fractalHighFlags.getOrNull(i) ?: false
                            val fLow = featureMatrix.fractalLowFlags.getOrNull(i) ?: false

                            if (fHigh) {
                                drawCircle(amberColor, 3.2f, Offset(cx, (yFor(c.high) - 5f).coerceAtLeast(4f)))
                            }
                            if (fLow) {
                                drawCircle(cyanColor, 3.2f, Offset(cx, (yFor(c.low) + 5f).coerceAtMost(plotH - 4f)))
                            }
                            if (bos != 0) {
                                badgePaint.color = (if (bos > 0) bullColor else bearColor).toArgb()
                                val y = if (bos > 0) (yFor(c.high) - 10f).coerceAtLeast(12f) else (yFor(c.low) + 14f).coerceAtMost(plotH - 4f)
                                drawContext.canvas.nativeCanvas.drawText("BOS", cx - 10f, y, badgePaint)
                            } else if (choch != 0) {
                                badgePaint.color = violetColor.toArgb()
                                val y = if (choch > 0) (yFor(c.high) - 10f).coerceAtLeast(12f) else (yFor(c.low) + 14f).coerceAtMost(plotH - 4f)
                                drawContext.canvas.nativeCanvas.drawText("CHoCH", cx - 14f, y, badgePaint)
                            } else if (swp != 0) {
                                badgePaint.color = amberColor.toArgb()
                                val y = if (swp > 0) (yFor(c.low) + 14f).coerceAtMost(plotH - 4f) else (yFor(c.high) - 10f).coerceAtLeast(12f)
                                drawContext.canvas.nativeCanvas.drawText("SWP", cx - 10f, y, badgePaint)
                            }
                        }
                    }

                    // 6. Active & Closed Simulated Trades Overlay
                    if (showTrades && simFrame != null) {
                        simFrame.recentClosedTrades.forEach { tr ->
                            if (tr.exitBarIdx >= startIdx && tr.entryBarIdx <= endIdx) {
                                val x1 = xFor(tr.entryBarIdx.coerceIn(startIdx, endIdx))
                                val y1 = yFor(tr.entryPrice)
                                val x2 = xFor(tr.exitBarIdx.coerceIn(startIdx, endIdx))
                                val y2 = yFor(tr.exitPrice)
                                val col = if (tr.netProfit >= 0) bullColor else bearColor
                                drawLine(
                                    color = col,
                                    start = Offset(x1, y1),
                                    end = Offset(x2, y2),
                                    strokeWidth = 2.4f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))
                                )
                                drawCircle(col, 4.5f, Offset(x2, y2))
                            }
                        }

                        simFrame.activeTrade?.let { openTr ->
                            val yEntry = yFor(openTr.entryPrice)
                            val ySl = yFor(openTr.stopLoss)
                            val yTp = yFor(openTr.takeProfit)
                            val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 6f))
                            drawLine(cyanColor, Offset(0f, yEntry), Offset(plotW, yEntry), 2f, pathEffect = dash)
                            drawLine(bearColor, Offset(0f, ySl), Offset(plotW, ySl), 2f, pathEffect = dash)
                            drawLine(bullColor, Offset(0f, yTp), Offset(plotW, yTp), 2f, pathEffect = dash)

                            val entryX = xFor(openTr.entryBarIdx.coerceIn(startIdx, endIdx))
                            drawCircle(
                                color = if (openTr.direction == TradeDirection.BUY) bullColor else bearColor,
                                radius = 6f,
                                center = Offset(entryX, yEntry)
                            )
                            badgePaint.color = cyanColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText(
                                "${openTr.direction.name} ${fmt2(openTr.lots)} (${if (openTr.unrealisedPnl >= 0) "+" else ""}${fmt2(openTr.unrealisedPnl)}$)",
                                8f,
                                (yEntry - 5f).coerceAtLeast(12f),
                                badgePaint
                            )
                            badgePaint.color = bearColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("SL/Trail", 8f, (ySl - 4f).coerceAtLeast(12f), badgePaint)
                            badgePaint.color = bullColor.toArgb()
                            drawContext.canvas.nativeCanvas.drawText("TP", 8f, (yTp - 4f).coerceAtLeast(12f), badgePaint)
                        }
                    }

                    // 7. Current Spot Price Tag on right axis
                    val curPrice = candles[endIdx].close
                    val ySpot = yFor(curPrice)
                    drawRect(
                        color = cyanColor,
                        topLeft = Offset(plotW + 2f, (ySpot - 9f).coerceIn(0f, plotH - 18f)),
                        size = Size((rightAxisPx - 4f).coerceAtLeast(24f), 18f)
                    )
                    badgePaint.color = Color(0xFF0B0F14).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(
                        formatPrice(curPrice, pipSize),
                        plotW + 6f,
                        (ySpot + 3.5f).coerceIn(13f, plotH - 4f),
                        badgePaint
                    )
                }
            }
        }

        // Simulation Playback Speed Control (Live Adjustable Anytime!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Playback Speed",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Text(
                    text = if (simulationStepDelayMs == 0L) "Instant" else "${speedMultiplierLabel(simulationStepDelayMs)} Speed",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Slider(
                value = simulationStepDelayMs.toFloat().coerceIn(0f, 800f),
                onValueChange = { onChangeSimulationSpeed(it.toLong()) },
                valueRange = 0f..800f,
                modifier = Modifier.testTag("sim_speed_slider")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0L to "Instant",
                    45L to "Fast",
                    140L to "Normal",
                    350L to "Slow",
                    700L to "Step"
                ).forEach { (ms, label) ->
                    FilterChip(
                        selected = abs(simulationStepDelayMs - ms) <= 15L,
                        onClick = { onChangeSimulationSpeed(ms) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProbBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MtfBiasPill(
    tfLabel: String,
    score: Double,
    bullColor: Color,
    bearColor: Color,
    neutralColor: Color,
    modifier: Modifier = Modifier
) {
    val (dirText, color) = when {
        score > 0.15 -> "$tfLabel ↑" to bullColor
        score < -0.15 -> "$tfLabel ↓" to bearColor
        else -> "$tfLabel =" to neutralColor
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.13f)
    ) {
        Text(
            text = dirText,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

private fun speedMultiplierLabel(delayMs: Long): String = when {
    delayMs <= 20L -> "20x"
    delayMs <= 60L -> "8x"
    delayMs <= 160L -> "3x"
    delayMs <= 350L -> "1.5x"
    else -> "0.7x"
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
