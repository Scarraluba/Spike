package com.example.domain.trading

import com.example.data.model.Candle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

/**
 * Implements definite MetaTrader 5 (MT5) contract, margin, risk-based lot sizing,
 * and P&L formulas for Deriv Synthetic Indices (Boom & Crash).
 */
object Mt5FormulaEngine {

    /**
     * MT5 Required Margin Formula:
     * Margin = (Lots * ContractSize * EntryPrice) / Leverage
     */
    fun calculateRequiredMargin(
        lots: Double,
        contractSize: Double,
        entryPrice: Double,
        leverage: Int
    ): Double {
        if (lots <= 0.0 || contractSize <= 0.0 || entryPrice <= 0.0 || leverage <= 0) return 0.0
        return (lots * contractSize * entryPrice) / leverage.toDouble()
    }

    /**
     * MT5 Margin Level (%):
     * MarginLevel = (Equity / UsedMargin) * 100
     */
    fun calculateMarginLevelPct(equity: Double, usedMargin: Double): Double {
        if (usedMargin <= 0.0) return Double.POSITIVE_INFINITY
        return (equity / usedMargin) * 100.0
    }

    /**
     * MT5 Floating / Realized Gross Profit Formula (Quote currency = USD):
     * BUY:  (ExitBid - EntryAsk) * Lots * ContractSize
     * SELL: (EntryBid - ExitAsk) * Lots * ContractSize
     */
    fun calculateGrossProfit(
        direction: TradeDirection,
        entryPrice: Double,
        exitPrice: Double,
        lots: Double,
        contractSize: Double
    ): Double {
        val priceDelta = when (direction) {
            TradeDirection.BUY -> exitPrice - entryPrice
            TradeDirection.SELL -> entryPrice - exitPrice
        }
        return priceDelta * lots * contractSize
    }

    fun calculateNetProfit(
        direction: TradeDirection,
        entryPrice: Double,
        exitPrice: Double,
        lots: Double,
        contractSize: Double,
        commissionPerLot: Double
    ): Double {
        val gross = calculateGrossProfit(direction, entryPrice, exitPrice, lots, contractSize)
        val commission = commissionPerLot * lots
        return gross - commission
    }

    /**
     * MT5 Risk-Based Lot Sizing Formula:
     * RiskAmount = Balance * (RiskPercent / 100)
     * RawLots = RiskAmount / (|EntryPrice - StopLoss| * ContractSize)
     * Normalized to [minLot, maxLot] in increments of lotStep, and capped by FreeMargin.
     */
    fun calculateRiskBasedLotSize(
        balance: Double,
        riskPercent: Double,
        entryPrice: Double,
        stopLoss: Double,
        contractSize: Double,
        leverage: Int,
        minLot: Double,
        maxLot: Double,
        lotStep: Double
    ): Double {
        if (balance <= 0.0 || entryPrice <= 0.0) return minLot
        val riskAmount = balance * (riskPercent.coerceIn(0.1, 25.0) / 100.0)
        val stopDistance = abs(entryPrice - stopLoss).coerceAtLeast(0.01)
        val rawLots = riskAmount / (stopDistance * contractSize.coerceAtLeast(0.01))

        // Cap by 80% of available margin so trade doesn't immediately stop out
        val marginPerLot = calculateRequiredMargin(1.0, contractSize, entryPrice, leverage)
        val affordableMaxLots = if (marginPerLot > 0.0) (balance * 0.80) / marginPerLot else maxLot

        val bounded = rawLots.coerceIn(minLot, minOf(maxLot, affordableMaxLots.coerceAtLeast(minLot)))
        val steps = floor(bounded / lotStep)
        val rounded = round(steps * lotStep * 100.0) / 100.0
        return rounded.coerceIn(minLot, maxLot)
    }

    fun applySpreadForEntry(direction: TradeDirection, midBidPrice: Double, spreadPoints: Double): Double {
        return when (direction) {
            TradeDirection.BUY -> midBidPrice + spreadPoints // Buy enters at Ask
            TradeDirection.SELL -> midBidPrice               // Sell enters at Bid
        }
    }

    fun applySpreadForExit(direction: TradeDirection, midBidPrice: Double, spreadPoints: Double): Double {
        return when (direction) {
            TradeDirection.BUY -> midBidPrice                // Buy exits at Bid
            TradeDirection.SELL -> midBidPrice + spreadPoints // Sell exits at Ask
        }
    }

    fun computeAtrSeries(candles: List<Candle>, period: Int = 14): DoubleArray {
        val n = candles.size
        val atr = DoubleArray(n)
        if (n == 0) return atr

        val tr = DoubleArray(n)
        for (i in 0 until n) {
            val c = candles[i]
            val hl = c.high - c.low
            if (i == 0) {
                tr[i] = hl
            } else {
                val prevClose = candles[i - 1].close
                tr[i] = max(hl, max(abs(c.high - prevClose), abs(c.low - prevClose)))
            }
        }

        // Wilder's RMA smoothing (standard MT5 iATR formula)
        var sum = 0.0
        for (i in 0 until n) {
            if (i < period) {
                sum += tr[i]
                atr[i] = sum / (i + 1)
            } else {
                atr[i] = ((atr[i - 1] * (period - 1)) + tr[i]) / period
            }
        }
        return atr
    }

    fun computeEmaSeries(candles: List<Candle>, period: Int): DoubleArray {
        val n = candles.size
        val ema = DoubleArray(n)
        if (n == 0) return ema
        val alpha = 2.0 / (period + 1.0)
        ema[0] = candles[0].close
        for (i in 1 until n) {
            ema[i] = (candles[i].close * alpha) + (ema[i - 1] * (1.0 - alpha))
        }
        return ema
    }

    fun computeRsiSeries(candles: List<Candle>, period: Int = 14): DoubleArray {
        val n = candles.size
        val rsi = DoubleArray(n) { 50.0 }
        if (n <= 1) return rsi

        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1 until n) {
            val change = candles[i].close - candles[i - 1].close
            val gain = if (change > 0) change else 0.0
            val loss = if (change < 0) -change else 0.0

            if (i <= period) {
                avgGain += gain
                avgLoss += loss
                if (i == period) {
                    avgGain /= period
                    avgLoss /= period
                }
            } else {
                avgGain = ((avgGain * (period - 1)) + gain) / period
                avgLoss = ((avgLoss * (period - 1)) + loss) / period
            }

            if (i >= period) {
                rsi[i] = if (avgLoss <= 1e-9) 100.0 else 100.0 - (100.0 / (1.0 + (avgGain / avgLoss)))
            }
        }
        return rsi
    }
}
