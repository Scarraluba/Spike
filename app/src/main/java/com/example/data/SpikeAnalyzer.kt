package com.example.data

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.SpikeTelemetry
import kotlin.math.abs

object SpikeAnalyzer {
    /**
     * Classifies spike candles on Boom and Crash indices relative to the rolling median body/range.
     * - On BOOM indices, spikes are sharp upward candles (close > open, range >= 3.2x median).
     * - On CRASH indices, spikes are sharp downward candles (close < open, range >= 3.2x median).
     */
    fun annotateSpikes(candles: List<Candle>, category: IndexCategory): Pair<List<Candle>, SpikeTelemetry> {
        if (candles.isEmpty()) {
            return emptyList<Candle>() to SpikeTelemetry(
                totalCandles = 0,
                spikeCount = 0,
                candlesSinceLastSpike = 0,
                averageSpikeRange = 0.0,
                largestSpikeRange = 0.0,
                lastSpikeEpoch = null
            )
        }

        val bodies = candles.map { abs(it.close - it.open) }.sorted()
        val medianBody = bodies[bodies.size / 2].coerceAtLeast(1e-6)
        val ranges = candles.map { (it.high - it.low).coerceAtLeast(0.0) }.sorted()
        val medianRange = ranges[ranges.size / 2].coerceAtLeast(1e-6)
        val thresholdBody = medianBody * 3.0
        val thresholdRange = medianRange * 2.8

        var spikeCount = 0
        var lastSpikeIdx = -1
        var lastSpikeEpoch: Long? = null
        var spikeRangeSum = 0.0
        var largestSpikeRange = 0.0

        val annotated = candles.mapIndexed { index, candle ->
            val body = candle.close - candle.open
            val range = (candle.high - candle.low).coerceAtLeast(0.0)
            val isDirectionalMatch = when (category) {
                IndexCategory.BOOM -> body > 0 && abs(body) >= thresholdBody && range >= thresholdRange
                IndexCategory.CRASH -> body < 0 && abs(body) >= thresholdBody && range >= thresholdRange
                IndexCategory.NEUTRAL -> abs(body) >= thresholdBody * 1.15 && range >= thresholdRange * 1.15
            }
            if (isDirectionalMatch) {
                spikeCount++
                lastSpikeIdx = index
                lastSpikeEpoch = candle.epoch
                spikeRangeSum += range
                if (range > largestSpikeRange) {
                    largestSpikeRange = range
                }
                candle.copy(
                    isSpike = true,
                    spikeDirection = if (body >= 0) 1 else -1
                )
            } else {
                candle.copy(isSpike = false, spikeDirection = 0)
            }
        }

        val candlesSinceLast = if (lastSpikeIdx >= 0) {
            (candles.lastIndex - lastSpikeIdx).coerceAtLeast(0)
        } else {
            candles.size
        }

        val avgRange = if (spikeCount > 0) spikeRangeSum / spikeCount else 0.0

        return annotated to SpikeTelemetry(
            totalCandles = annotated.size,
            spikeCount = spikeCount,
            candlesSinceLastSpike = candlesSinceLast,
            averageSpikeRange = avgRange,
            largestSpikeRange = largestSpikeRange,
            lastSpikeEpoch = lastSpikeEpoch
        )
    }
}
