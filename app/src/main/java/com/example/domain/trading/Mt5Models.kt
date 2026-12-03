package com.example.domain.trading

enum class TradeAction(val label: String) {
    STRONG_BUY("Strong Buy"),
    BUY("Buy"),
    HOLD("Hold / Flat"),
    SELL("Sell"),
    STRONG_SELL("Strong Sell")
}

enum class TradeDirection {
    BUY,
    SELL
}

enum class TradeExitReason(val label: String) {
    TAKE_PROFIT("TP Hit"),
    STOP_LOSS("SL Hit"),
    TRAILING_STOP("Trailing SL"),
    SIGNAL_REVERSE("Signal Flip"),
    STOP_OUT("Margin Stop-Out"),
    RISK_VETO("Risk Guard Close"),
    MANUAL_CLOSE("Manual Close"),
    END_OF_DATA("Session End")
}

data class Mt5BacktestConfig(
    val initialDeposit: Double = 1000.0,
    val leverage: Int = 200,
    val contractSize: Double = 1.0,
    val spreadPoints: Double = 0.45,
    val commissionPerLot: Double = 0.0,
    val slippagePoints: Double = 0.05,
    val swapLongPerNight: Double = -0.35,
    val swapShortPerNight: Double = -0.35,
    val trailingStopAtrMultiplier: Double = 1.2,
    val riskPercent: Double = 2.0,
    val minLot: Double = 0.20,
    val maxLot: Double = 20.0,
    val lotStep: Double = 0.01,
    val stopOutLevelPct: Double = 50.0,
    val slAtrMultiplier: Double = 1.6,
    val tpAtrMultiplier: Double = 2.8,
    val signalThreshold: Double = 0.22,
    val lookbackWindow: Int = 24
)

data class AgentHeadConfig(
    val trendWeight: Float = 0.30f,
    val spikeWeight: Float = 0.30f,
    val structureWeight: Float = 0.22f,
    val riskWeight: Float = 0.18f,
    val autoCalibrated: Boolean = false
) {
    fun normalized(): AgentHeadConfig {
        val sum = (trendWeight + spikeWeight + structureWeight + riskWeight).coerceAtLeast(0.001f)
        return copy(
            trendWeight = trendWeight / sum,
            spikeWeight = spikeWeight / sum,
            structureWeight = structureWeight / sum,
            riskWeight = riskWeight / sum
        )
    }
}

data class HeadAgentOutput(
    val headId: String,
    val title: String,
    val roleSummary: String,
    val directionalScore: Double, // -1.0 (strong bearish) to +1.0 (strong bullish)
    val confidence: Double,       // 0.0 to 1.0
    val weightUsed: Float,
    val attentionWeights: List<Float>, // length = lookback window (sums to 1.0)
    val keyInsight: String
)

data class AttentionDecision(
    val symbol: String,
    val timestampEpoch: Long,
    val action: TradeAction,
    val compositeScore: Double,
    val convictionPct: Double,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val suggestedLots: Double,
    val requiredMargin: Double,
    val riskRewardRatio: Double,
    val atrValue: Double,
    val heads: List<HeadAgentOutput>,
    val lookbackEpochs: List<Long>
)

data class SimulatedTrade(
    val id: Long = 0L,
    val tradeNumber: Int,
    val direction: TradeDirection,
    val entryEpoch: Long,
    val exitEpoch: Long,
    val entryPrice: Double,
    val exitPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val lots: Double,
    val grossProfit: Double,
    val commission: Double,
    val slippageCost: Double = 0.0,
    val swapCost: Double = 0.0,
    val netProfit: Double,
    val exitReason: TradeExitReason,
    val marginUsed: Double,
    val balanceAfter: Double,
    val compositeScore: Double
)

data class EquityPoint(
    val epoch: Long,
    val balance: Double,
    val equity: Double,
    val drawdownPct: Double
)

data class Mt5BacktestReport(
    val runId: Long = 0L,
    val configHash: String,
    val symbol: String,
    val granularitySeconds: Int,
    val createdAtMs: Long,
    val fromCache: Boolean,
    val totalCandlesEvaluated: Int,
    val initialDeposit: Double,
    val finalBalance: Double,
    val netProfit: Double,
    val grossProfit: Double,
    val grossLoss: Double,
    val profitFactor: Double,
    val expectedPayoff: Double,
    val expectancy: Double = expectedPayoff,
    val recoveryFactor: Double,
    val sharpeRatio: Double,
    val maxDrawdownMoney: Double,
    val maxDrawdownPct: Double,
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val winRatePct: Double,
    val longWinRatePct: Double,
    val shortWinRatePct: Double,
    val maxConsecutiveWins: Int,
    val maxConsecutiveLosses: Int,
    val averageMarginUsed: Double,
    val totalCosts: Double = 0.0,
    val totalSwapCost: Double = 0.0,
    val totalSlippageCost: Double = 0.0,
    val engineDisclaimer: String = NATIVE_BACKTESTER_DISCLAIMER,
    val trades: List<SimulatedTrade>,
    val equityCurve: List<EquityPoint>,
    val lastDecision: AttentionDecision?
) {
    companion object {
        const val NATIVE_BACKTESTER_DISCLAIMER =
            "Android-Native OHLC Backtester (distinct from official MT5 Strategy Tester tick engine)"
    }
}

data class AiPerformanceSummary(
    val totalClosedTrades: Int = 0,
    val openTradesCount: Int = 0,
    val winningTrades: Int = 0,
    val losingTrades: Int = 0,
    val winRatePct: Double = 0.0,
    val profitFactor: Double = 0.0,
    val realisedNetProfit: Double = 0.0,
    val floatingPnl: Double = 0.0,
    val averageWin: Double = 0.0,
    val averageLoss: Double = 0.0,
    val bestSymbol: String? = null,
    val bestSymbolPnl: Double = 0.0,
    val latestTrainingAccuracyPct: Double? = null,
    val equityCurve: List<EquityPoint> = emptyList()
)

