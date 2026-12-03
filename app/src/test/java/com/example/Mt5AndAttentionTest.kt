package com.example

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.Mt5Backtester
import com.example.domain.trading.Mt5FormulaEngine
import com.example.domain.trading.MultiHeadAttentionTrader
import com.example.domain.trading.TradeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class Mt5AndAttentionTest {

    @Test
    fun mt5FormulasComputeExactMarginProfitAndLots() {
        val margin = Mt5FormulaEngine.calculateRequiredMargin(
            lots = 0.50,
            contractSize = 1.0,
            entryPrice = 16000.0,
            leverage = 200
        )
        assertEquals(40.0, margin, 0.0001)

        val marginLevel = Mt5FormulaEngine.calculateMarginLevelPct(equity = 1000.0, usedMargin = margin)
        assertEquals(2500.0, marginLevel, 0.0001)

        val buyProfit = Mt5FormulaEngine.calculateGrossProfit(
            direction = TradeDirection.BUY,
            entryPrice = 16000.0,
            exitPrice = 16025.0,
            lots = 0.50,
            contractSize = 1.0
        )
        assertEquals(12.5, buyProfit, 0.0001)

        val sellProfit = Mt5FormulaEngine.calculateGrossProfit(
            direction = TradeDirection.SELL,
            entryPrice = 5500.0,
            exitPrice = 5470.0,
            lots = 1.0,
            contractSize = 1.0
        )
        assertEquals(30.0, sellProfit, 0.0001)

        val lots = Mt5FormulaEngine.calculateRiskBasedLotSize(
            balance = 1000.0,
            riskPercent = 2.0,
            entryPrice = 16000.0,
            stopLoss = 15980.0,
            contractSize = 1.0,
            leverage = 200,
            minLot = 0.20,
            maxLot = 20.0,
            lotStep = 0.01
        )
        // Risk $20 / $20 stop distance = 1.00 lot
        assertEquals(1.00, lots, 0.0001)
    }

    @Test
    fun multiHeadSelfAttentionProducesNormalizedHeadsAndBacktestReport() {
        val candles = (0 until 90).map { i ->
            val wave = sin(i * 0.22) * 18.0
            val spike = if (i % 19 == 0) 24.0 else 0.0
            val open = 15800.0 + i * 0.4 + wave
            val close = open + (if (spike > 0) spike else -1.1)
            val high = maxOf(open, close) + 1.5
            val low = minOf(open, close) - 1.2
            Candle(
                symbol = "BOOM1000",
                granularitySeconds = 60,
                epoch = 1_796_000_000L + i * 60L,
                open = open,
                high = high,
                low = low,
                close = close,
                isSpike = spike > 0,
                spikeDirection = if (spike > 0) 1 else 0
            )
        }

        val trader = MultiHeadAttentionTrader()
        val backtester = Mt5Backtester(trader)
        val mt5Config = Mt5BacktestConfig()
        val headConfig = AgentHeadConfig()

        val indicators = trader.buildIndicators(candles, IndexCategory.BOOM)
        val decision = trader.evaluateAtBar(
            candles = candles,
            barIndex = candles.lastIndex,
            category = IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = mt5Config,
            headConfig = headConfig,
            indicators = indicators
        )

        assertEquals(4, decision.heads.size)
        decision.heads.forEach { head ->
            val sumWeights = head.attentionWeights.sum()
            assertEquals("Attention probabilities must sum to 1.0", 1.0f, sumWeights, 0.01f)
            assertTrue(head.directionalScore in -1.0..1.0)
        }
        assertTrue(decision.suggestedLots >= mt5Config.minLot)
        assertTrue(decision.requiredMargin > 0.0)

        val report = backtester.runBacktest(
            candles = candles,
            category = IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = mt5Config,
            headConfig = headConfig,
            configHash = "test_hash"
        )
        assertNotNull(report)
        assertEquals(candles.size, report.equityCurve.size)
        assertTrue(report.maxDrawdownPct >= 0.0)
        assertTrue(report.totalTrades > 0)
    }
}
