package com.example.domain.trading

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.PriceLevel
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

enum class MarketRegime(val label: String) {
    TRENDING_BULL("Trending Bull"),
    TRENDING_BEAR("Trending Bear"),
    RANGING("Ranging"),
    HIGH_VOL_SPIKE("High-Vol Spike")
}

data class CausalFeatureMatrix(
    val features: Array<DoubleArray>, // [N x 64]
    val featureNames: List<String>,
    val regimes: Array<MarketRegime>,
    val atrSeries: DoubleArray,
    val bosDirection: IntArray, // +1 bull BOS, -1 bear BOS, 0 none
    val chochDirection: IntArray, // +1 bull CHoCH, -1 bear CHoCH, 0 none
    val activeBullFvgCount: IntArray,
    val activeBearFvgCount: IntArray,
    val liquiditySweepDir: IntArray, // +1 bull sweep (low swept & reclaimed), -1 bear sweep, 0 none
    val emaFastSeries: DoubleArray = DoubleArray(0),
    val emaSlowSeries: DoubleArray = DoubleArray(0),
    val swingHighSeries: DoubleArray = DoubleArray(0),
    val swingLowSeries: DoubleArray = DoubleArray(0),
    val bullObSeries: DoubleArray = DoubleArray(0),
    val bearObSeries: DoubleArray = DoubleArray(0),
    val fractalHighFlags: BooleanArray = BooleanArray(0),
    val fractalLowFlags: BooleanArray = BooleanArray(0),
    val bullFvgsAtBar: List<List<Pair<Double, Double>>> = emptyList(),
    val bearFvgsAtBar: List<List<Pair<Double, Double>>> = emptyList()
)

/**
 * Strictly causal 64-feature engineering pipeline covering OHLCV ratios, momentum,
 * causal fractals (5-bar confirmed at t-2 using only bars <= t), BOS & CHoCH,
 * Fair Value Gaps (FVG), Order Blocks (OB), liquidity sweeps, volatility/spike pressure,
 * market regimes, and multi-timeframe alignment (D1, H4, H1, M15).
 *
 * ZERO LOOK-AHEAD BIAS: Row `t` inspects ONLY `candles[0..t]` and HTF bars whose close <= `candles[t].epoch`.
 */
object FeatureEngineer {

    const val FEATURE_COUNT = 64

    val FEATURE_NAMES: List<String> = listOf(
        "ret_1", "ret_3", "ret_5", "ret_10",
        "body_atr", "upper_wick_ratio", "lower_wick_ratio", "range_atr",
        "close_pos_in_bar", "rsi_14", "macd_hist_atr", "stoch_k",
        "stoch_d", "ema9_21_spread", "ema21_50_spread", "ema50_200_spread",
        "atr_pct", "atr_ratio_5_20", "bb_pct_b", "bb_width_atr",
        "zscore_20", "adx_proxy", "bars_since_spike", "spike_density_20",
        "causal_fractal_high", "causal_fractal_low", "dist_swing_high_atr", "dist_swing_low_atr",
        "bos_bull", "bos_bear", "choch_bull", "choch_bear",
        "hh_streak", "ll_streak", "bull_fvg_active", "bear_fvg_active",
        "dist_bull_fvg_atr", "dist_bear_fvg_atr", "bull_ob_prox", "bear_ob_prox",
        "liq_sweep_bull", "liq_sweep_bear", "regime_bull", "regime_bear",
        "regime_range", "regime_highvol", "level_support_prox", "level_resist_prox",
        "mtf_m15_trend", "mtf_m15_rsi", "mtf_h1_trend", "mtf_h1_rsi",
        "mtf_h4_trend", "mtf_h4_rsi", "mtf_d1_trend", "mtf_d1_rsi",
        "mtf_alignment_score", "boom_exhaustion", "crash_exhaustion", "wick_imbalance",
        "price_slope_10", "vol_acceleration", "mean_reversion_20", "session_sin"
    )

    fun extractCausalFeatures(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel> = emptyList(),
        m15Candles: List<Candle> = emptyList(),
        h1Candles: List<Candle> = emptyList(),
        h4Candles: List<Candle> = emptyList(),
        d1Candles: List<Candle> = emptyList()
    ): CausalFeatureMatrix {
        val n = candles.size
        val matrix = Array(n) { DoubleArray(FEATURE_COUNT) }
        val regimes = Array(n) { MarketRegime.RANGING }
        val bosDir = IntArray(n)
        val chochDir = IntArray(n)
        val bullFvgArr = IntArray(n)
        val bearFvgArr = IntArray(n)
        val sweepArr = IntArray(n)
        val swingHighArr = DoubleArray(n)
        val swingLowArr = DoubleArray(n)
        val bullObArr = DoubleArray(n) { Double.NaN }
        val bearObArr = DoubleArray(n) { Double.NaN }
        val fractalHighFlags = BooleanArray(n)
        val fractalLowFlags = BooleanArray(n)
        val bullFvgsAtBar = ArrayList<List<Pair<Double, Double>>>(n)
        val bearFvgsAtBar = ArrayList<List<Pair<Double, Double>>>(n)

        if (n == 0) {
            return CausalFeatureMatrix(
                features = matrix,
                featureNames = FEATURE_NAMES,
                regimes = regimes,
                atrSeries = DoubleArray(0),
                bosDirection = bosDir,
                chochDirection = chochDir,
                activeBullFvgCount = bullFvgArr,
                activeBearFvgCount = bearFvgArr,
                liquiditySweepDir = sweepArr
            )
        }

        val atr14 = Mt5FormulaEngine.computeAtrSeries(candles, 14)
        val atr5 = Mt5FormulaEngine.computeAtrSeries(candles, 5)
        val atr20 = Mt5FormulaEngine.computeAtrSeries(candles, 20)
        val ema9 = Mt5FormulaEngine.computeEmaSeries(candles, 9)
        val ema12 = Mt5FormulaEngine.computeEmaSeries(candles, 12)
        val ema21 = Mt5FormulaEngine.computeEmaSeries(candles, 21)
        val ema26 = Mt5FormulaEngine.computeEmaSeries(candles, 26)
        val ema50 = Mt5FormulaEngine.computeEmaSeries(candles, 50)
        val ema200 = Mt5FormulaEngine.computeEmaSeries(candles, 200)
        val rsi14 = Mt5FormulaEngine.computeRsiSeries(candles, 14)

        val macdLine = DoubleArray(n) { ema12[it] - ema26[it] }
        val macdSignal = DoubleArray(n)
        val sigAlpha = 2.0 / 10.0
        macdSignal[0] = macdLine[0]
        for (i in 1 until n) {
            macdSignal[i] = macdLine[i] * sigAlpha + macdSignal[i - 1] * (1.0 - sigAlpha)
        }

        // Precompute HTF closed trends & RSIs causally matched by timestamp
        val m15Summary = precomputeHtfState(m15Candles, 900)
        val h1Summary = precomputeHtfState(h1Candles, 3600)
        val h4Summary = precomputeHtfState(h4Candles, 14400)
        val d1Summary = precomputeHtfState(d1Candles, 86400)

        var lastSwingHigh = candles[0].high
        var prevSwingHigh = candles[0].high
        var lastSwingLow = candles[0].low
        var prevSwingLow = candles[0].low
        var marketBias = 0 // +1 bull, -1 bear
        var hhStreak = 0
        var llStreak = 0
        var lastSpikeIdx = -10
        var bullObMid: Double? = null
        var bearObMid: Double? = null

        val activeBullFvgs = mutableListOf<Pair<Double, Double>>() // (low=c[t-2].high, high=c[t].low)
        val activeBearFvgs = mutableListOf<Pair<Double, Double>>() // (low=c[t].high, high=c[t-2].low)

        val stochKHistory = DoubleArray(n) { 50.0 }
        var m15Ptr = 0
        var h1Ptr = 0
        var h4Ptr = 0
        var d1Ptr = 0

        for (t in 0 until n) {
            val c = candles[t]
            val localAtr = atr14[t].coerceAtLeast(c.close * 0.0004).coerceAtLeast(1e-6)
            val barRange = (c.high - c.low).coerceAtLeast(1e-6)
            val body = c.close - c.open
            val upperWick = (c.high - max(c.open, c.close)).coerceAtLeast(0.0)
            val lowerWick = (min(c.open, c.close) - c.low).coerceAtLeast(0.0)

            // Causal returns
            fun retAt(lag: Int): Double {
                val p = (t - lag).coerceAtLeast(0)
                val base = candles[p].close.coerceAtLeast(1e-6)
                return ((c.close - base) / base * 100.0).coerceIn(-10.0, 10.0)
            }

            // Causal Stochastic %K (14) & %D (3)
            val kStart = (t - 13).coerceAtLeast(0)
            var hi14 = c.high
            var lo14 = c.low
            for (j in kStart..t) {
                if (candles[j].high > hi14) hi14 = candles[j].high
                if (candles[j].low < lo14) lo14 = candles[j].low
            }
            val stochK = if (hi14 > lo14) ((c.close - lo14) / (hi14 - lo14)) * 100.0 else 50.0
            stochKHistory[t] = stochK
            val dStart = (t - 2).coerceAtLeast(0)
            var dSum = 0.0
            for (j in dStart..t) dSum += stochKHistory[j]
            val stochD = dSum / (t - dStart + 1)

            // Rolling 20-bar mean/std (causal)
            val bbStart = (t - 19).coerceAtLeast(0)
            val bbCount = t - bbStart + 1
            var sumClose = 0.0
            for (j in bbStart..t) sumClose += candles[j].close
            val mean20 = sumClose / bbCount
            var sqDiff = 0.0
            for (j in bbStart..t) {
                val d = candles[j].close - mean20
                sqDiff += d * d
            }
            val std20 = sqrt(sqDiff / bbCount).coerceAtLeast(localAtr * 0.25)
            val zscore20 = ((c.close - mean20) / std20).coerceIn(-4.0, 4.0)
            val bbUpper = mean20 + 2.0 * std20
            val bbLower = mean20 - 2.0 * std20
            val bbPctB = ((c.close - bbLower) / (bbUpper - bbLower).coerceAtLeast(1e-6)).coerceIn(-0.5, 1.5)
            val bbWidthAtr = ((4.0 * std20) / localAtr).coerceIn(0.0, 10.0)

            // Causal Spike tracking
            val isSpikeBar = c.isSpike || (abs(body) > localAtr * 1.9)
            if (isSpikeBar) lastSpikeIdx = t
            val barsSinceSpike = (t - lastSpikeIdx).coerceAtLeast(0)
            var spikesIn20 = 0
            for (j in bbStart..t) {
                val b = candles[j]
                if (b.isSpike || abs(b.close - b.open) > atr14[j].coerceAtLeast(1e-6) * 1.9) {
                    spikesIn20++
                }
            }

            // Causal 5-bar Williams Fractal confirmed ONLY at t using [t-4..t] for pivot t-2
            var fractalHighFlag = 0.0
            var fractalLowFlag = 0.0
            if (t >= 4) {
                val p = t - 2
                val hP = candles[p].high
                if (hP > candles[p - 2].high && hP > candles[p - 1].high && hP > candles[p + 1].high && hP > candles[p + 2].high) {
                    prevSwingHigh = lastSwingHigh
                    lastSwingHigh = hP
                    fractalHighFlag = 1.0
                    hhStreak = if (lastSwingHigh > prevSwingHigh) hhStreak + 1 else 0
                    // Bearish OB: last bullish candle before drop from fractal high
                    if (candles[p].close > candles[p].open) bearObMid = (candles[p].open + candles[p].close) * 0.5
                }
                val lP = candles[p].low
                if (lP < candles[p - 2].low && lP < candles[p - 1].low && lP < candles[p + 1].low && lP < candles[p + 2].low) {
                    prevSwingLow = lastSwingLow
                    lastSwingLow = lP
                    fractalLowFlag = 1.0
                    llStreak = if (lastSwingLow < prevSwingLow) llStreak + 1 else 0
                    if (candles[p].close < candles[p].open) bullObMid = (candles[p].open + candles[p].close) * 0.5
                }
            }

            // Causal BOS / CHoCH
            var bosBull = 0.0
            var bosBear = 0.0
            var chochBull = 0.0
            var chochBear = 0.0
            if (t > 4) {
                val prevClose = candles[t - 1].close
                if (c.close > lastSwingHigh && prevClose <= lastSwingHigh) {
                    if (marketBias == -1) {
                        chochBull = 1.0
                        chochDir[t] = 1
                    } else {
                        bosBull = 1.0
                        bosDir[t] = 1
                    }
                    marketBias = 1
                } else if (c.close < lastSwingLow && prevClose >= lastSwingLow) {
                    if (marketBias == 1) {
                        chochBear = 1.0
                        chochDir[t] = -1
                    } else {
                        bosBear = 1.0
                        bosDir[t] = -1
                    }
                    marketBias = -1
                }
            }

            // Causal Liquidity Sweeps
            val liqSweepBull = if (t >= 5 && c.low < lastSwingLow && c.close > lastSwingLow) 1.0 else 0.0
            val liqSweepBear = if (t >= 5 && c.high > lastSwingHigh && c.close < lastSwingHigh) 1.0 else 0.0
            sweepArr[t] = when {
                liqSweepBull > 0.5 -> 1
                liqSweepBear > 0.5 -> -1
                else -> 0
            }

            // Causal Fair Value Gaps (FVG) from [t-2, t-1, t]
            if (t >= 2) {
                val c0 = candles[t - 2]
                if (c.low > c0.high) {
                    activeBullFvgs.add(c0.high to c.low)
                }
                if (c.high < c0.low) {
                    activeBearFvgs.add(c.high to c0.low)
                }
                // Mitigate filled FVGs strictly causally
                activeBullFvgs.removeAll { (_, top) -> c.low <= top && c.close <= top }
                activeBearFvgs.removeAll { (bot, _) -> c.high >= bot && c.close >= bot }
                if (activeBullFvgs.size > 6) activeBullFvgs.removeAt(0)
                if (activeBearFvgs.size > 6) activeBearFvgs.removeAt(0)
            }
            bullFvgArr[t] = activeBullFvgs.size
            bearFvgArr[t] = activeBearFvgs.size
            swingHighArr[t] = lastSwingHigh
            swingLowArr[t] = lastSwingLow
            bullObArr[t] = bullObMid ?: Double.NaN
            bearObArr[t] = bearObMid ?: Double.NaN
            fractalHighFlags[t] = fractalHighFlag > 0.5
            fractalLowFlags[t] = fractalLowFlag > 0.5
            bullFvgsAtBar.add(activeBullFvgs.toList())
            bearFvgsAtBar.add(activeBearFvgs.toList())

            val distBullFvg = activeBullFvgs.minOfOrNull { (bot, top) ->
                abs(c.close - (bot + top) * 0.5) / localAtr
            }?.coerceIn(0.0, 10.0) ?: 10.0
            val distBearFvg = activeBearFvgs.minOfOrNull { (bot, top) ->
                abs(c.close - (bot + top) * 0.5) / localAtr
            }?.coerceIn(0.0, 10.0) ?: 10.0

            val bullObProx = bullObMid?.let { exp(-abs(c.close - it) / (localAtr * 2.5)) } ?: 0.0
            val bearObProx = bearObMid?.let { exp(-abs(c.close - it) / (localAtr * 2.5)) } ?: 0.0

            // Causal Market Regime Classification
            val emaFastSpread = (ema9[t] - ema21[t]) / localAtr
            val emaMedSpread = (ema21[t] - ema50[t]) / localAtr
            val atrExpansion = (atr5[t] / atr20[t].coerceAtLeast(1e-6)).coerceIn(0.2, 4.0)
            val adxProxy = (abs(emaFastSpread) + abs(emaMedSpread)).coerceIn(0.0, 5.0)

            val regime = when {
                atrExpansion > 1.45 || spikesIn20 >= 3 -> MarketRegime.HIGH_VOL_SPIKE
                emaFastSpread > 0.35 && emaMedSpread > 0.25 -> MarketRegime.TRENDING_BULL
                emaFastSpread < -0.35 && emaMedSpread < -0.25 -> MarketRegime.TRENDING_BEAR
                else -> MarketRegime.RANGING
            }
            regimes[t] = regime

            // Multi-timeframe causal lookup (only completed HTF bars <= c.epoch)
            while (m15Ptr + 1 < m15Summary.size && m15Summary[m15Ptr + 1].closeEpoch <= c.epoch) m15Ptr++
            while (h1Ptr + 1 < h1Summary.size && h1Summary[h1Ptr + 1].closeEpoch <= c.epoch) h1Ptr++
            while (h4Ptr + 1 < h4Summary.size && h4Summary[h4Ptr + 1].closeEpoch <= c.epoch) h4Ptr++
            while (d1Ptr + 1 < d1Summary.size && d1Summary[d1Ptr + 1].closeEpoch <= c.epoch) d1Ptr++

            val m15State = m15Summary.getOrNull(m15Ptr)?.takeIf { it.closeEpoch <= c.epoch }
                ?: causalAggregateHtfProxy(candles, t, 15)
            val h1State = h1Summary.getOrNull(h1Ptr)?.takeIf { it.closeEpoch <= c.epoch }
                ?: causalAggregateHtfProxy(candles, t, 60)
            val h4State = h4Summary.getOrNull(h4Ptr)?.takeIf { it.closeEpoch <= c.epoch }
                ?: causalAggregateHtfProxy(candles, t, 120)
            val d1State = d1Summary.getOrNull(d1Ptr)?.takeIf { it.closeEpoch <= c.epoch }
                ?: causalAggregateHtfProxy(candles, t, 200)

            val mtfAlignment = ((m15State.first + h1State.first + h4State.first + d1State.first) / 4.0)
                .coerceIn(-1.0, 1.0)

            val (supProx, resProx) = computeLevelProximities(c.close, levels, localAtr)

            val boomExhaustion = if (category == IndexCategory.BOOM) {
                (1.0 - exp(-barsSinceSpike / 10.0)).coerceIn(0.0, 1.0)
            } else 0.0
            val crashExhaustion = if (category == IndexCategory.CRASH) {
                (1.0 - exp(-barsSinceSpike / 10.0)).coerceIn(0.0, 1.0)
            } else 0.0

            val slope10 = if (t >= 10) ((c.close - candles[t - 10].close) / (localAtr * 10.0)).coerceIn(-2.0, 2.0) else 0.0
            val volAccel = ((atr5[t] - atr14[t]) / localAtr).coerceIn(-2.0, 2.0)
            val timeHourFrac = ((c.epoch % 86400L).toDouble() / 86400.0)
            val sessionSin = kotlin.math.sin(2.0 * Math.PI * timeHourFrac)

            val row = matrix[t]
            row[0] = retAt(1) / 2.0
            row[1] = retAt(3) / 3.0
            row[2] = retAt(5) / 4.0
            row[3] = retAt(10) / 5.0
            row[4] = (body / localAtr).coerceIn(-4.0, 4.0)
            row[5] = (upperWick / barRange).coerceIn(0.0, 1.0)
            row[6] = (lowerWick / barRange).coerceIn(0.0, 1.0)
            row[7] = (barRange / localAtr).coerceIn(0.0, 6.0) / 3.0
            row[8] = ((c.close - c.low) / barRange - 0.5) * 2.0
            row[9] = ((rsi14[t] - 50.0) / 50.0).coerceIn(-1.0, 1.0)
            row[10] = ((macdLine[t] - macdSignal[t]) / localAtr).coerceIn(-3.0, 3.0)
            row[11] = ((stochK - 50.0) / 50.0).coerceIn(-1.0, 1.0)
            row[12] = ((stochD - 50.0) / 50.0).coerceIn(-1.0, 1.0)
            row[13] = emaFastSpread.coerceIn(-3.0, 3.0) / 3.0
            row[14] = emaMedSpread.coerceIn(-3.0, 3.0) / 3.0
            row[15] = ((ema50[t] - ema200[t]) / localAtr).coerceIn(-4.0, 4.0) / 4.0
            row[16] = (localAtr / c.close.coerceAtLeast(1e-6) * 100.0).coerceIn(0.0, 5.0)
            row[17] = (atrExpansion - 1.0).coerceIn(-1.0, 3.0)
            row[18] = (bbPctB - 0.5) * 2.0
            row[19] = (bbWidthAtr / 5.0).coerceIn(0.0, 2.0)
            row[20] = (zscore20 / 3.0).coerceIn(-1.5, 1.5)
            row[21] = (adxProxy / 3.0).coerceIn(0.0, 1.5)
            row[22] = exp(-barsSinceSpike / 10.0)
            row[23] = (spikesIn20 / 6.0).coerceIn(0.0, 2.0)
            row[24] = fractalHighFlag
            row[25] = fractalLowFlag
            row[26] = ((lastSwingHigh - c.close) / (localAtr * 6.0)).coerceIn(-2.0, 2.0)
            row[27] = ((c.close - lastSwingLow) / (localAtr * 6.0)).coerceIn(-2.0, 2.0)
            row[28] = bosBull
            row[29] = bosBear
            row[30] = chochBull
            row[31] = chochBear
            row[32] = (hhStreak / 4.0).coerceIn(0.0, 1.5)
            row[33] = (llStreak / 4.0).coerceIn(0.0, 1.5)
            row[34] = min(activeBullFvgs.size / 3.0, 1.0)
            row[35] = min(activeBearFvgs.size / 3.0, 1.0)
            row[36] = exp(-distBullFvg)
            row[37] = exp(-distBearFvg)
            row[38] = bullObProx
            row[39] = bearObProx
            row[40] = liqSweepBull
            row[41] = liqSweepBear
            row[42] = if (regime == MarketRegime.TRENDING_BULL) 1.0 else 0.0
            row[43] = if (regime == MarketRegime.TRENDING_BEAR) 1.0 else 0.0
            row[44] = if (regime == MarketRegime.RANGING) 1.0 else 0.0
            row[45] = if (regime == MarketRegime.HIGH_VOL_SPIKE) 1.0 else 0.0
            row[46] = supProx
            row[47] = resProx
            row[48] = m15State.first
            row[49] = m15State.second
            row[50] = h1State.first
            row[51] = h1State.second
            row[52] = h4State.first
            row[53] = h4State.second
            row[54] = d1State.first
            row[55] = d1State.second
            row[56] = mtfAlignment
            row[57] = boomExhaustion
            row[58] = crashExhaustion
            row[59] = ((lowerWick - upperWick) / barRange).coerceIn(-1.0, 1.0)
            row[60] = slope10
            row[61] = volAccel
            row[62] = tanh(-zscore20)
            row[63] = sessionSin
        }

        return CausalFeatureMatrix(
            features = matrix,
            featureNames = FEATURE_NAMES,
            regimes = regimes,
            atrSeries = atr14,
            bosDirection = bosDir,
            chochDirection = chochDir,
            activeBullFvgCount = bullFvgArr,
            activeBearFvgCount = bearFvgArr,
            liquiditySweepDir = sweepArr,
            emaFastSeries = ema9,
            emaSlowSeries = ema21,
            swingHighSeries = swingHighArr,
            swingLowSeries = swingLowArr,
            bullObSeries = bullObArr,
            bearObSeries = bearObArr,
            fractalHighFlags = fractalHighFlags,
            fractalLowFlags = fractalLowFlags,
            bullFvgsAtBar = bullFvgsAtBar,
            bearFvgsAtBar = bearFvgsAtBar
        )
    }

    private data class HtfBarState(
        val closeEpoch: Long,
        val trendScore: Double,
        val rsiNorm: Double
    )

    private fun HtfBarState.letPair(): Pair<Double, Double> = trendScore to rsiNorm

    private fun HtfBarState?.takeIf(pred: (HtfBarState) -> Boolean): Pair<Double, Double>? {
        return if (this != null && pred(this)) trendScore to rsiNorm else null
    }

    private fun precomputeHtfState(candles: List<Candle>, granularitySec: Int): List<HtfBarState> {
        if (candles.size < 5) return emptyList()
        val emaFast = Mt5FormulaEngine.computeEmaSeries(candles, 9)
        val emaSlow = Mt5FormulaEngine.computeEmaSeries(candles, 21)
        val atr = Mt5FormulaEngine.computeAtrSeries(candles, 14)
        val rsi = Mt5FormulaEngine.computeRsiSeries(candles, 14)
        return candles.mapIndexed { idx, c ->
            val a = atr[idx].coerceAtLeast(c.close * 0.0005).coerceAtLeast(1e-6)
            val trend = tanh((emaFast[idx] - emaSlow[idx]) / (a * 1.5))
            val rsiN = ((rsi[idx] - 50.0) / 50.0).coerceIn(-1.0, 1.0)
            // Closed timestamp is epoch + granularitySec so current partial bar is never leaked!
            HtfBarState(
                closeEpoch = c.epoch + granularitySec,
                trendScore = trend,
                rsiNorm = rsiN
            )
        }
    }

    private fun causalAggregateHtfProxy(
        candles: List<Candle>,
        t: Int,
        lookback: Int
    ): Pair<Double, Double> {
        val start = (t - lookback).coerceAtLeast(0)
        if (t <= start) return 0.0 to 0.0
        var gains = 0.0
        var losses = 0.0
        for (i in (start + 1)..t) {
            val diff = candles[i].close - candles[i - 1].close
            if (diff > 0) gains += diff else losses -= diff
        }
        val rsiProxy = if (gains + losses > 1e-9) (gains - losses) / (gains + losses) else 0.0
        val startClose = candles[start].close.coerceAtLeast(1e-6)
        val drift = tanh(((candles[t].close - startClose) / startClose) * 80.0)
        return drift to rsiProxy.coerceIn(-1.0, 1.0)
    }

    private fun computeLevelProximities(
        price: Double,
        levels: List<PriceLevel>,
        atr: Double
    ): Pair<Double, Double> {
        if (levels.isEmpty()) return 0.0 to 0.0
        var nearestBelow = Double.MAX_VALUE
        var nearestAbove = Double.MAX_VALUE
        for (lvl in levels) {
            val d = abs(price - lvl.price)
            if (lvl.price <= price && d < nearestBelow) nearestBelow = d
            if (lvl.price >= price && d < nearestAbove) nearestAbove = d
        }
        val supProx = if (nearestBelow < Double.MAX_VALUE) exp(-nearestBelow / (atr * 3.0)) else 0.0
        val resProx = if (nearestAbove < Double.MAX_VALUE) exp(-nearestAbove / (atr * 3.0)) else 0.0
        return supProx to resProx
    }
}
