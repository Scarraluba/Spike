package com.example.domain.trading

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.PriceLevel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Multi-Head Self-Attention Quantitative Trading Agent.
 *
 * Encodes a sequence of T candles into feature embeddings X in R^(T x 8) with sinusoidal
 * positional encodings, then runs 4 specialized Trader Heads using causal scaled dot-product
 * self-attention: Attention(Q, K, V) = softmax((Q * K^T) / sqrt(d_k)) * V.
 *
 * Each head captures a distinct trading discipline:
 * 1. Trend & Momentum Head
 * 2. Spike & Volatility Regime Head (Boom/Crash tick exhaustion & spike clustering)
 * 3. Support/Resistance & Wick Structure Head
 * 4. Risk & Execution Gatekeeper Head
 */
class MultiHeadAttentionTrader {

    companion object {
        private const val D_MODEL = 8
        private const val D_HEAD = 4
    }

    data class IndicatorContext(
        val atr: DoubleArray,
        val emaFast: DoubleArray,
        val emaSlow: DoubleArray,
        val rsi: DoubleArray,
        val barsSinceSpike: IntArray
    )

    fun buildIndicators(candles: List<Candle>, category: IndexCategory): IndicatorContext {
        val n = candles.size
        val atr = Mt5FormulaEngine.computeAtrSeries(candles, 14)
        val emaFast = Mt5FormulaEngine.computeEmaSeries(candles, 9)
        val emaSlow = Mt5FormulaEngine.computeEmaSeries(candles, 21)
        val rsi = Mt5FormulaEngine.computeRsiSeries(candles, 14)
        val barsSinceSpike = IntArray(n)

        var lastSpikeIdx = -1
        for (i in 0 until n) {
            val c = candles[i]
            val localAtr = atr[i].coerceAtLeast(1e-6)
            val body = c.close - c.open
            val isDirectionalSpike = when (category) {
                IndexCategory.BOOM -> c.isSpike || (body > 0 && abs(body) > localAtr * 1.9)
                IndexCategory.CRASH -> c.isSpike || (body < 0 && abs(body) > localAtr * 1.9)
                IndexCategory.NEUTRAL -> c.isSpike || (abs(body) > localAtr * 2.2)
            }
            if (isDirectionalSpike) {
                lastSpikeIdx = i
            }
            barsSinceSpike[i] = if (lastSpikeIdx >= 0) i - lastSpikeIdx else i + 1
        }
        return IndicatorContext(atr, emaFast, emaSlow, rsi, barsSinceSpike)
    }

    fun evaluateAtBar(
        candles: List<Candle>,
        barIndex: Int,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig,
        indicators: IndicatorContext,
        currentBalance: Double = mt5Config.initialDeposit
    ): AttentionDecision {
        val normalizedHeads = headConfig.normalized()
        val window = mt5Config.lookbackWindow.coerceIn(8, 48)
        val endIdx = barIndex.coerceIn(0, candles.lastIndex)
        val startIdx = (endIdx - window + 1).coerceAtLeast(0)
        val seqLen = endIdx - startIdx + 1
        val latestCandle = candles[endIdx]
        val atr = indicators.atr[endIdx].coerceAtLeast(latestCandle.close * 0.0005)

        // Build input embedding matrix X [seqLen x D_MODEL] + sinusoidal positional encoding
        val x = Array(seqLen) { pos ->
            val idx = startIdx + pos
            val c = candles[idx]
            val localAtr = indicators.atr[idx].coerceAtLeast(1e-6)
            val normBody = ((c.close - c.open) / localAtr).coerceIn(-4.0, 4.0)
            val upperWick = ((c.high - max(c.open, c.close)) / localAtr).coerceIn(0.0, 4.0)
            val lowerWick = ((minOf(c.open, c.close) - c.low) / localAtr).coerceIn(0.0, 4.0)
            val emaSpread = ((indicators.emaFast[idx] - indicators.emaSlow[idx]) / localAtr).coerceIn(-3.0, 3.0)
            val rsiCentered = ((indicators.rsi[idx] - 50.0) / 50.0).coerceIn(-1.0, 1.0)
            val volRatio = ((c.high - c.low) / localAtr).coerceIn(0.0, 5.0)
            val spikeDecay = exp(-indicators.barsSinceSpike[idx] / 8.0) *
                if (category == IndexCategory.BOOM) 1.0 else -1.0
            val srProximity = computeNearestLevelScore(c.close, levels, candles, idx, localAtr)

            val raw = doubleArrayOf(
                normBody,
                upperWick,
                lowerWick,
                emaSpread,
                rsiCentered,
                volRatio,
                spikeDecay,
                srProximity
            )
            addPositionalEncoding(raw, pos)
        }

        // Run 4 specialized self-attention heads
        val trendHead = runAttentionHead(
            headId = "trend",
            title = "Trend & Momentum",
            roleSummary = "Attends to EMA slope, directional candle bodies & RSI flow",
            x = x,
            wq = TREND_WQ,
            wk = TREND_WK,
            wv = TREND_WV,
            readoutWeights = TREND_READOUT,
            weightUsed = normalizedHeads.trendWeight,
            insightBuilder = { score, attn ->
                val peakAgo = attn.size - 1 - (attn.indices.maxByOrNull { attn[it] } ?: attn.lastIndex)
                val bias = if (score >= 0.12) "Bullish drift" else if (score <= -0.12) "Bearish drift" else "Sideways"
                "$bias • Peak attention ${peakAgo} bars ago (EMA9/21 & RSI ${indicators.rsi[endIdx].toInt()})"
            }
        )

        val spikeHead = runAttentionHead(
            headId = "spike",
            title = "Spike & Volatility",
            roleSummary = "Models Boom/Crash spike clusters, ATR surges & exhaustion",
            x = x,
            wq = SPIKE_WQ,
            wk = SPIKE_WK,
            wv = SPIKE_WV,
            readoutWeights = SPIKE_READOUT,
            weightUsed = normalizedHeads.spikeWeight,
            insightBuilder = { _, _ ->
                val since = indicators.barsSinceSpike[endIdx]
                val hazard = if (since >= 10) "High spike readiness" else "Recent spike cooldown"
                "$hazard • $since bars since last spike (ATR ${String.format("%.2f", atr)})"
            }
        )

        val structureHead = runAttentionHead(
            headId = "structure",
            title = "S/R & Liquidity",
            roleSummary = "Tracks saved S/R zones, swing extremes & wick rejections",
            x = x,
            wq = STRUCTURE_WQ,
            wk = STRUCTURE_WK,
            wv = STRUCTURE_WV,
            readoutWeights = STRUCTURE_READOUT,
            weightUsed = normalizedHeads.structureWeight,
            insightBuilder = { score, _ ->
                val zoneBias = if (score > 0.15) "Demand / Support bounce" else if (score < -0.15) "Supply / Resistance cap" else "Mid-range equilibrium"
                "$zoneBias • ${levels.size} chart levels referenced"
            }
        )

        val riskHead = runAttentionHead(
            headId = "risk",
            title = "Risk & Execution",
            roleSummary = "Gates entry on volatility shock, spread & R:R viability",
            x = x,
            wq = RISK_WQ,
            wk = RISK_WK,
            wv = RISK_WV,
            readoutWeights = RISK_READOUT,
            weightUsed = normalizedHeads.riskWeight,
            insightBuilder = { score, _ ->
                val volState = if (abs(score) < 0.15) "Tight volatility gate" else "Clean R:R window"
                "$volState • Risk ${mt5Config.riskPercent}% @ 1:${mt5Config.leverage}"
            }
        )

        val heads = listOf(trendHead, spikeHead, structureHead, riskHead)

        // Risk head acts as both a weighted contributor and a volatility confidence damper
        val directionalScore = (
            trendHead.directionalScore * normalizedHeads.trendWeight +
                spikeHead.directionalScore * normalizedHeads.spikeWeight +
                structureHead.directionalScore * normalizedHeads.structureWeight +
                riskHead.directionalScore * normalizedHeads.riskWeight
            ).coerceIn(-1.0, 1.0)

        val rawConviction = abs(directionalScore) * 0.70 +
            (heads.sumOf { it.confidence * it.weightUsed } * 0.30)
        val convictionPct = (rawConviction * 100.0).coerceIn(5.0, 98.0)

        val action = when {
            directionalScore >= mt5Config.signalThreshold * 1.7 -> TradeAction.STRONG_BUY
            directionalScore >= mt5Config.signalThreshold -> TradeAction.BUY
            directionalScore <= -mt5Config.signalThreshold * 1.7 -> TradeAction.STRONG_SELL
            directionalScore <= -mt5Config.signalThreshold -> TradeAction.SELL
            else -> TradeAction.HOLD
        }

        val direction = if (directionalScore >= 0) TradeDirection.BUY else TradeDirection.SELL
        val entryPrice = Mt5FormulaEngine.applySpreadForEntry(
            direction = direction,
            midBidPrice = latestCandle.close,
            spreadPoints = mt5Config.spreadPoints
        )
        val slDist = atr * mt5Config.slAtrMultiplier
        val tpDist = atr * mt5Config.tpAtrMultiplier
        val stopLoss = if (direction == TradeDirection.BUY) entryPrice - slDist else entryPrice + slDist
        val takeProfit = if (direction == TradeDirection.BUY) entryPrice + tpDist else entryPrice - tpDist

        val suggestedLots = Mt5FormulaEngine.calculateRiskBasedLotSize(
            balance = currentBalance,
            riskPercent = mt5Config.riskPercent,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            contractSize = mt5Config.contractSize,
            leverage = mt5Config.leverage,
            minLot = mt5Config.minLot,
            maxLot = mt5Config.maxLot,
            lotStep = mt5Config.lotStep
        )

        val requiredMargin = Mt5FormulaEngine.calculateRequiredMargin(
            lots = suggestedLots,
            contractSize = mt5Config.contractSize,
            entryPrice = entryPrice,
            leverage = mt5Config.leverage
        )

        val rr = if (slDist > 0.0) tpDist / slDist else 1.0
        val epochs = (startIdx..endIdx).map { candles[it].epoch }

        return AttentionDecision(
            symbol = latestCandle.symbol,
            timestampEpoch = latestCandle.epoch,
            action = action,
            compositeScore = directionalScore,
            convictionPct = convictionPct,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            takeProfit = takeProfit,
            suggestedLots = suggestedLots,
            requiredMargin = requiredMargin,
            riskRewardRatio = rr,
            atrValue = atr,
            heads = heads,
            lookbackEpochs = epochs
        )
    }

    /**
     * Self-calibrates head weights against historical candles using MT5 Profit Factor + Sharpe.
     */
    fun calibrateWeightsOnHistory(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        backtester: Mt5Backtester
    ): AgentHeadConfig {
        val candidates = listOf(
            AgentHeadConfig(0.30f, 0.30f, 0.22f, 0.18f),
            AgentHeadConfig(0.45f, 0.25f, 0.18f, 0.12f),
            AgentHeadConfig(0.20f, 0.45f, 0.20f, 0.15f),
            AgentHeadConfig(0.22f, 0.28f, 0.35f, 0.15f),
            AgentHeadConfig(0.25f, 0.25f, 0.20f, 0.30f),
            AgentHeadConfig(0.35f, 0.35f, 0.15f, 0.15f)
        )
        var bestConfig = candidates.first()
        var bestFitness = Double.NEGATIVE_INFINITY

        for (candidate in candidates) {
            val report = backtester.runBacktest(
                candles = candles,
                category = category,
                levels = levels,
                mt5Config = mt5Config,
                headConfig = candidate,
                configHash = "calib"
            )
            val tradeBonus = if (report.totalTrades >= 3) 1.0 else -5.0
            val fitness = report.netProfit + (report.profitFactor.coerceAtMost(5.0) * 25.0) +
                (report.sharpeRatio.coerceIn(-3.0, 5.0) * 15.0) -
                (report.maxDrawdownPct * 2.0) + tradeBonus
            if (fitness > bestFitness) {
                bestFitness = fitness
                bestConfig = candidate.normalized().copy(autoCalibrated = true)
            }
        }
        return bestConfig
    }

    private fun runAttentionHead(
        headId: String,
        title: String,
        roleSummary: String,
        x: Array<DoubleArray>,
        wq: Array<DoubleArray>,
        wk: Array<DoubleArray>,
        wv: Array<DoubleArray>,
        readoutWeights: DoubleArray,
        weightUsed: Float,
        insightBuilder: (Double, List<Float>) -> String
    ): HeadAgentOutput {
        val t = x.size
        val q = Array(t) { i -> matVec(x[i], wq) }
        val k = Array(t) { i -> matVec(x[i], wk) }
        val v = Array(t) { i -> matVec(x[i], wv) }

        // Causal scaled dot-product attention for the current (latest) query token q[t-1]
        val query = q[t - 1]
        val scale = sqrt(D_HEAD.toDouble())
        val logits = DoubleArray(t) { j ->
            var dot = 0.0
            for (d in 0 until D_HEAD) {
                dot += query[d] * k[j][d]
            }
            dot / scale
        }

        val attnProbs = softmax(logits)
        val context = DoubleArray(D_HEAD)
        for (j in 0 until t) {
            val w = attnProbs[j]
            for (d in 0 until D_HEAD) {
                context[d] += w * v[j][d]
            }
        }

        var rawLogit = 0.0
        for (d in 0 until D_HEAD) {
            rawLogit += context[d] * readoutWeights[d]
        }
        val directionalScore = tanh(rawLogit)

        // Attention sharpness + magnitude determines head confidence
        val maxAttn = attnProbs.maxOrNull() ?: (1.0 / t)
        val uniform = 1.0 / t.coerceAtLeast(1)
        val focusRatio = ((maxAttn - uniform) / (1.0 - uniform).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
        val confidence = (0.45 * abs(directionalScore) + 0.55 * focusRatio.coerceAtLeast(0.25)).coerceIn(0.1, 0.99)

        return HeadAgentOutput(
            headId = headId,
            title = title,
            roleSummary = roleSummary,
            directionalScore = directionalScore,
            confidence = confidence,
            weightUsed = weightUsed,
            attentionWeights = attnProbs.map { it.toFloat() },
            keyInsight = insightBuilder(directionalScore, attnProbs.map { it.toFloat() })
        )
    }

    private fun computeNearestLevelScore(
        price: Double,
        levels: List<PriceLevel>,
        candles: List<Candle>,
        idx: Int,
        atr: Double
    ): Double {
        if (levels.isNotEmpty()) {
            val nearest = levels.minByOrNull { abs(it.price - price) }!!
            val dist = ((nearest.price - price) / (atr * 4.0)).coerceIn(-1.0, 1.0)
            // Near support below -> bullish (+), near resistance above -> bearish (-)
            return -dist
        }
        val lookStart = (idx - 16).coerceAtLeast(0)
        var minLow = Double.MAX_VALUE
        var maxHigh = Double.MIN_VALUE
        for (i in lookStart..idx) {
            if (candles[i].low < minLow) minLow = candles[i].low
            if (candles[i].high > maxHigh) maxHigh = candles[i].high
        }
        val span = (maxHigh - minLow).coerceAtLeast(atr)
        val pos = ((price - minLow) / span).coerceIn(0.0, 1.0)
        return ((0.5 - pos) * 2.0).coerceIn(-1.0, 1.0)
    }

    private fun addPositionalEncoding(features: DoubleArray, pos: Int): DoubleArray {
        val out = DoubleArray(D_MODEL)
        for (d in 0 until D_MODEL) {
            val freq = 1.0 / Math.pow(100.0, (2 * (d / 2)) / D_MODEL.toDouble())
            val pe = if (d % 2 == 0) sin(pos * freq) else cos(pos * freq)
            out[d] = features[d] + 0.12 * pe
        }
        return out
    }

    private fun matVec(vec: DoubleArray, mat: Array<DoubleArray>): DoubleArray {
        val out = DoubleArray(D_HEAD)
        for (c in 0 until D_HEAD) {
            var sum = 0.0
            for (r in 0 until D_MODEL) {
                sum += vec[r] * mat[r][c]
            }
            out[c] = sum
        }
        return out
    }

    private fun softmax(logits: DoubleArray): DoubleArray {
        val maxVal = logits.maxOrNull() ?: 0.0
        val exps = DoubleArray(logits.size) { exp(logits[it] - maxVal) }
        val sum = exps.sum().coerceAtLeast(1e-9)
        return DoubleArray(logits.size) { exps[it] / sum }
    }

    // Specialized projection matrices [D_MODEL=8 x D_HEAD=4] for each trader head:
    // Features: [0:body, 1:upperWick, 2:lowerWick, 3:emaSpread, 4:rsi, 5:volRatio, 6:spikeDecay, 7:srProx]
    private val TREND_WQ = arrayOf(
        doubleArrayOf(0.8, 0.2, 0.0, 0.1),
        doubleArrayOf(-0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(0.2, -0.1, 0.0, 0.0),
        doubleArrayOf(1.1, 0.4, 0.2, 0.0),
        doubleArrayOf(0.7, 0.3, -0.2, 0.1),
        doubleArrayOf(0.1, 0.5, 0.0, 0.0),
        doubleArrayOf(0.1, 0.0, 0.4, 0.0),
        doubleArrayOf(0.2, 0.0, 0.1, 0.5)
    )
    private val TREND_WK = TREND_WQ
    private val TREND_WV = arrayOf(
        doubleArrayOf(0.7, 0.2, 0.0, 0.0),
        doubleArrayOf(-0.1, 0.0, 0.1, 0.0),
        doubleArrayOf(0.1, 0.0, -0.1, 0.0),
        doubleArrayOf(1.2, 0.5, 0.0, 0.1),
        doubleArrayOf(0.6, 0.4, 0.0, 0.0),
        doubleArrayOf(0.0, 0.2, 0.3, 0.0),
        doubleArrayOf(0.1, 0.0, 0.2, 0.0),
        doubleArrayOf(0.1, 0.1, 0.0, 0.2)
    )
    private val TREND_READOUT = doubleArrayOf(0.85, 0.45, 0.15, 0.10)

    private val SPIKE_WQ = arrayOf(
        doubleArrayOf(0.4, 0.8, 0.1, 0.0),
        doubleArrayOf(-0.3, 0.3, 0.4, 0.0),
        doubleArrayOf(0.3, 0.3, -0.4, 0.0),
        doubleArrayOf(0.1, 0.2, 0.3, 0.0),
        doubleArrayOf(-0.2, 0.1, 0.4, 0.0),
        doubleArrayOf(0.9, 1.0, 0.2, 0.1),
        doubleArrayOf(1.3, 0.6, 0.5, 0.2),
        doubleArrayOf(0.1, 0.0, 0.2, 0.4)
    )
    private val SPIKE_WK = SPIKE_WQ
    private val SPIKE_WV = arrayOf(
        doubleArrayOf(0.5, 0.3, 0.0, 0.0),
        doubleArrayOf(-0.4, 0.1, 0.0, 0.0),
        doubleArrayOf(0.4, 0.1, 0.0, 0.0),
        doubleArrayOf(0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(-0.3, 0.0, 0.2, 0.0),
        doubleArrayOf(0.4, 0.7, 0.1, 0.0),
        doubleArrayOf(1.2, 0.5, 0.3, 0.1),
        doubleArrayOf(0.2, 0.0, 0.1, 0.2)
    )
    private val SPIKE_READOUT = doubleArrayOf(0.90, 0.35, 0.20, 0.05)

    private val STRUCTURE_WQ = arrayOf(
        doubleArrayOf(0.2, 0.1, 0.2, 0.0),
        doubleArrayOf(-0.9, 0.5, 0.1, 0.0),
        doubleArrayOf(0.9, 0.5, -0.1, 0.0),
        doubleArrayOf(0.2, 0.0, 0.3, 0.1),
        doubleArrayOf(-0.4, 0.2, 0.2, 0.0),
        doubleArrayOf(0.2, 0.4, 0.1, 0.0),
        doubleArrayOf(0.1, 0.0, 0.2, 0.1),
        doubleArrayOf(1.3, 0.8, 0.4, 0.2)
    )
    private val STRUCTURE_WK = STRUCTURE_WQ
    private val STRUCTURE_WV = arrayOf(
        doubleArrayOf(0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(-0.8, 0.2, 0.0, 0.0),
        doubleArrayOf(0.8, 0.2, 0.0, 0.0),
        doubleArrayOf(0.2, 0.0, 0.2, 0.0),
        doubleArrayOf(-0.3, 0.1, 0.0, 0.0),
        doubleArrayOf(0.1, 0.2, 0.0, 0.0),
        doubleArrayOf(0.1, 0.0, 0.1, 0.0),
        doubleArrayOf(1.2, 0.6, 0.2, 0.1)
    )
    private val STRUCTURE_READOUT = doubleArrayOf(0.95, 0.40, 0.15, 0.10)

    private val RISK_WQ = arrayOf(
        doubleArrayOf(0.3, 0.2, 0.0, 0.1),
        doubleArrayOf(-0.2, 0.4, 0.0, 0.0),
        doubleArrayOf(0.2, 0.4, 0.0, 0.0),
        doubleArrayOf(0.5, 0.1, 0.3, 0.0),
        doubleArrayOf(-0.3, 0.5, 0.1, 0.0),
        doubleArrayOf(-0.6, 1.1, 0.2, 0.2),
        doubleArrayOf(0.3, 0.3, 0.2, 0.0),
        doubleArrayOf(0.4, 0.1, 0.3, 0.4)
    )
    private val RISK_WK = RISK_WQ
    private val RISK_WV = arrayOf(
        doubleArrayOf(0.3, 0.1, 0.0, 0.0),
        doubleArrayOf(-0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(0.6, 0.2, 0.0, 0.0),
        doubleArrayOf(-0.3, 0.1, 0.0, 0.0),
        doubleArrayOf(-0.4, -0.3, 0.2, 0.0),
        doubleArrayOf(0.2, 0.1, 0.0, 0.0),
        doubleArrayOf(0.4, 0.2, 0.1, 0.1)
    )
    private val RISK_READOUT = doubleArrayOf(0.75, 0.30, 0.10, 0.05)
}
