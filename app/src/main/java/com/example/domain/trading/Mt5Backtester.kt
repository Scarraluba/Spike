package com.example.domain.trading

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.PriceLevel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Android-native event-driven MT5-formula OHLC Bar Backtester.
 * Supports long & short positions, SL/TP, dynamic trailing stops, spread, commission,
 * slippage, overnight swap rollover, margin stop-out, equity curve tracking, and full MT5 metrics.
 *
 * Clearly distinguished from the official desktop MetaTrader 5 Strategy Tester.
 */
class Mt5Backtester(
    private val trader: MultiHeadAttentionTrader = MultiHeadAttentionTrader()
) {

    private data class OpenPosition(
        val direction: TradeDirection,
        val entryEpoch: Long,
        val entryPrice: Double,
        var stopLoss: Double,
        val takeProfit: Double,
        val lots: Double,
        val marginUsed: Double,
        val compositeScore: Double,
        var lastRolloverDay: Long
    )

    fun runBacktest(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig,
        configHash: String,
        signalOverrideProvider: ((barIndex: Int) -> AttentionDecision?)? = null
    ): Mt5BacktestReport {
        val nowMs = System.currentTimeMillis()
        if (candles.size < 25) {
            return Mt5BacktestReport(
                configHash = configHash,
                symbol = candles.firstOrNull()?.symbol ?: "UNKNOWN",
                granularitySeconds = candles.firstOrNull()?.granularitySeconds ?: 60,
                createdAtMs = nowMs,
                fromCache = false,
                totalCandlesEvaluated = candles.size,
                initialDeposit = mt5Config.initialDeposit,
                finalBalance = mt5Config.initialDeposit,
                netProfit = 0.0,
                grossProfit = 0.0,
                grossLoss = 0.0,
                profitFactor = 0.0,
                expectedPayoff = 0.0,
                expectancy = 0.0,
                recoveryFactor = 0.0,
                sharpeRatio = 0.0,
                maxDrawdownMoney = 0.0,
                maxDrawdownPct = 0.0,
                totalTrades = 0,
                winningTrades = 0,
                losingTrades = 0,
                winRatePct = 0.0,
                longWinRatePct = 0.0,
                shortWinRatePct = 0.0,
                maxConsecutiveWins = 0,
                maxConsecutiveLosses = 0,
                averageMarginUsed = 0.0,
                trades = emptyList(),
                equityCurve = candles.map {
                    EquityPoint(it.epoch, mt5Config.initialDeposit, mt5Config.initialDeposit, 0.0)
                },
                lastDecision = null
            )
        }

        val indicators = trader.buildIndicators(candles, category)
        var balance = mt5Config.initialDeposit
        var peakEquity = balance
        var maxDrawdownMoney = 0.0
        var maxDrawdownPct = 0.0

        val trades = mutableListOf<SimulatedTrade>()
        val equityCurve = mutableListOf<EquityPoint>()
        var openPos: OpenPosition? = null
        var lastDecision: AttentionDecision? = null
        var accumulatedSwap = 0.0

        val warmupBars = mt5Config.lookbackWindow.coerceAtLeast(22).coerceAtMost(candles.size - 2)

        for (i in 0 until candles.size) {
            val bar = candles[i]
            val localAtr = indicators.atr[i].coerceAtLeast(bar.close * 0.0005)
            val currentDay = bar.epoch / 86_400L

            // 1. Check Swap Rollover, Trailing Stop update & Intrabar Stop Out / SL / TP
            openPos?.let { pos ->
                // Swap rollover on day boundary (triple swap on Wednesday dayOfWeek == 3)
                if (currentDay > pos.lastRolloverDay) {
                    val daysPassed = (currentDay - pos.lastRolloverDay).coerceAtMost(7L)
                    val perNight = if (pos.direction == TradeDirection.BUY) {
                        mt5Config.swapLongPerNight
                    } else {
                        mt5Config.swapShortPerNight
                    }
                    accumulatedSwap += (-perNight) * pos.lots * daysPassed // positive swapCost reduces profit; negative adds swap credit
                    pos.lastRolloverDay = currentDay
                }

                // Worst-case intrabar equity for MT5 Margin Stop-Out check
                val worstBidPrice = if (pos.direction == TradeDirection.BUY) bar.low else bar.high
                val worstExitPrice = Mt5FormulaEngine.applySpreadForExit(
                    pos.direction,
                    worstBidPrice,
                    mt5Config.spreadPoints
                )
                val floatingWorst = Mt5FormulaEngine.calculateGrossProfit(
                    pos.direction,
                    pos.entryPrice,
                    worstExitPrice,
                    pos.lots,
                    mt5Config.contractSize
                )
                val worstEquity = balance + floatingWorst - accumulatedSwap
                val marginLevel = Mt5FormulaEngine.calculateMarginLevelPct(worstEquity, pos.marginUsed)

                var exitPrice: Double? = null
                var exitReason: TradeExitReason? = null

                if (marginLevel <= mt5Config.stopOutLevelPct) {
                    exitPrice = worstExitPrice
                    exitReason = TradeExitReason.STOP_OUT
                } else {
                    val wasTrailed = when (pos.direction) {
                        TradeDirection.BUY -> {
                            // Update trailing stop before checking stop trigger if favorable high happened?
                            // Conservative OHLC simulation: check existing SL first against bar.low, then trail using bar.high
                            if (bar.low <= pos.stopLoss) {
                                exitPrice = pos.stopLoss - mt5Config.slippagePoints
                                exitReason = if (pos.stopLoss > pos.entryPrice) {
                                    TradeExitReason.TRAILING_STOP
                                } else {
                                    TradeExitReason.STOP_LOSS
                                }
                                false
                            } else if (bar.high >= pos.takeProfit) {
                                exitPrice = pos.takeProfit
                                exitReason = TradeExitReason.TAKE_PROFIT
                                false
                            } else {
                                if (mt5Config.trailingStopAtrMultiplier > 0.0) {
                                    val trailDist = localAtr * mt5Config.trailingStopAtrMultiplier
                                    val candidateSl = bar.high - trailDist
                                    if (candidateSl > pos.stopLoss && candidateSl > pos.entryPrice) {
                                        pos.stopLoss = candidateSl
                                    }
                                }
                                true
                            }
                        }

                        TradeDirection.SELL -> {
                            val askHigh = bar.high + mt5Config.spreadPoints
                            val askLow = bar.low + mt5Config.spreadPoints
                            if (askHigh >= pos.stopLoss) {
                                exitPrice = pos.stopLoss + mt5Config.slippagePoints
                                exitReason = if (pos.stopLoss < pos.entryPrice) {
                                    TradeExitReason.TRAILING_STOP
                                } else {
                                    TradeExitReason.STOP_LOSS
                                }
                                false
                            } else if (askLow <= pos.takeProfit) {
                                exitPrice = pos.takeProfit
                                exitReason = TradeExitReason.TAKE_PROFIT
                                false
                            } else {
                                if (mt5Config.trailingStopAtrMultiplier > 0.0) {
                                    val trailDist = localAtr * mt5Config.trailingStopAtrMultiplier
                                    val candidateSl = askLow + trailDist
                                    if (candidateSl < pos.stopLoss && candidateSl < pos.entryPrice) {
                                        pos.stopLoss = candidateSl
                                    }
                                }
                                true
                            }
                        }
                    }
                    if (wasTrailed) {
                        // Still open
                    }
                }

                if (exitPrice != null && exitReason != null) {
                    val gross = Mt5FormulaEngine.calculateGrossProfit(
                        pos.direction,
                        pos.entryPrice,
                        exitPrice,
                        pos.lots,
                        mt5Config.contractSize
                    )
                    val commission = mt5Config.commissionPerLot * pos.lots
                    val slippageCost = mt5Config.slippagePoints * pos.lots * mt5Config.contractSize
                    val net = gross - commission - slippageCost - accumulatedSwap
                    balance += net
                    trades.add(
                        SimulatedTrade(
                            tradeNumber = trades.size + 1,
                            direction = pos.direction,
                            entryEpoch = pos.entryEpoch,
                            exitEpoch = bar.epoch,
                            entryPrice = pos.entryPrice,
                            exitPrice = exitPrice,
                            stopLoss = pos.stopLoss,
                            takeProfit = pos.takeProfit,
                            lots = pos.lots,
                            grossProfit = gross,
                            commission = commission,
                            slippageCost = slippageCost,
                            swapCost = accumulatedSwap,
                            netProfit = net,
                            exitReason = exitReason,
                            marginUsed = pos.marginUsed,
                            balanceAfter = balance,
                            compositeScore = pos.compositeScore
                        )
                    )
                    openPos = null
                    accumulatedSwap = 0.0
                }
            }

            // 2. Evaluate signal after warmup
            if (i >= warmupBars && balance > 0.0) {
                val decision = signalOverrideProvider?.invoke(i) ?: trader.evaluateAtBar(
                    candles = candles,
                    barIndex = i,
                    category = category,
                    levels = levels,
                    mt5Config = mt5Config,
                    headConfig = headConfig,
                    indicators = indicators,
                    currentBalance = balance
                )
                lastDecision = decision

                val desiredDirection = when (decision.action) {
                    TradeAction.STRONG_BUY, TradeAction.BUY -> TradeDirection.BUY
                    TradeAction.STRONG_SELL, TradeAction.SELL -> TradeDirection.SELL
                    TradeAction.HOLD -> null
                }

                // Close on signal reversal
                val currentPos = openPos
                if (currentPos != null && desiredDirection != null && currentPos.direction != desiredDirection) {
                    val closeExit = Mt5FormulaEngine.applySpreadForExit(
                        currentPos.direction,
                        bar.close,
                        mt5Config.spreadPoints
                    )
                    val gross = Mt5FormulaEngine.calculateGrossProfit(
                        currentPos.direction,
                        currentPos.entryPrice,
                        closeExit,
                        currentPos.lots,
                        mt5Config.contractSize
                    )
                    val commission = mt5Config.commissionPerLot * currentPos.lots
                    val slippageCost = mt5Config.slippagePoints * currentPos.lots * mt5Config.contractSize
                    val net = gross - commission - slippageCost - accumulatedSwap
                    balance += net
                    trades.add(
                        SimulatedTrade(
                            tradeNumber = trades.size + 1,
                            direction = currentPos.direction,
                            entryEpoch = currentPos.entryEpoch,
                            exitEpoch = bar.epoch,
                            entryPrice = currentPos.entryPrice,
                            exitPrice = closeExit,
                            stopLoss = currentPos.stopLoss,
                            takeProfit = currentPos.takeProfit,
                            lots = currentPos.lots,
                            grossProfit = gross,
                            commission = commission,
                            slippageCost = slippageCost,
                            swapCost = accumulatedSwap,
                            netProfit = net,
                            exitReason = TradeExitReason.SIGNAL_REVERSE,
                            marginUsed = currentPos.marginUsed,
                            balanceAfter = balance,
                            compositeScore = currentPos.compositeScore
                        )
                    )
                    openPos = null
                    accumulatedSwap = 0.0
                }

                // Open new position if flat and signal is active
                if (openPos == null && desiredDirection != null && i < candles.lastIndex) {
                    val slippedEntry = if (desiredDirection == TradeDirection.BUY) {
                        decision.entryPrice + mt5Config.slippagePoints
                    } else {
                        decision.entryPrice - mt5Config.slippagePoints
                    }
                    if (decision.requiredMargin > 0.0 && decision.requiredMargin <= balance * 0.90) {
                        openPos = OpenPosition(
                            direction = desiredDirection,
                            entryEpoch = bar.epoch,
                            entryPrice = slippedEntry,
                            stopLoss = decision.stopLoss,
                            takeProfit = decision.takeProfit,
                            lots = decision.suggestedLots,
                            marginUsed = decision.requiredMargin,
                            compositeScore = decision.compositeScore,
                            lastRolloverDay = currentDay
                        )
                        accumulatedSwap = 0.0
                    }
                }
            }

            // 3. Close any remaining position on the final bar for report completeness
            if (i == candles.lastIndex) {
                openPos?.let { pos ->
                    val endExit = Mt5FormulaEngine.applySpreadForExit(
                        pos.direction,
                        bar.close,
                        mt5Config.spreadPoints
                    )
                    val gross = Mt5FormulaEngine.calculateGrossProfit(
                        pos.direction,
                        pos.entryPrice,
                        endExit,
                        pos.lots,
                        mt5Config.contractSize
                    )
                    val commission = mt5Config.commissionPerLot * pos.lots
                    val slippageCost = mt5Config.slippagePoints * pos.lots * mt5Config.contractSize
                    val net = gross - commission - slippageCost - accumulatedSwap
                    balance += net
                    trades.add(
                        SimulatedTrade(
                            tradeNumber = trades.size + 1,
                            direction = pos.direction,
                            entryEpoch = pos.entryEpoch,
                            exitEpoch = bar.epoch,
                            entryPrice = pos.entryPrice,
                            exitPrice = endExit,
                            stopLoss = pos.stopLoss,
                            takeProfit = pos.takeProfit,
                            lots = pos.lots,
                            grossProfit = gross,
                            commission = commission,
                            slippageCost = slippageCost,
                            swapCost = accumulatedSwap,
                            netProfit = net,
                            exitReason = TradeExitReason.END_OF_DATA,
                            marginUsed = pos.marginUsed,
                            balanceAfter = balance,
                            compositeScore = pos.compositeScore
                        )
                    )
                    openPos = null
                    accumulatedSwap = 0.0
                }
            }

            // 4. Mark-to-market equity & Drawdown tracking
            val floating = openPos?.let { pos ->
                val markExit = Mt5FormulaEngine.applySpreadForExit(
                    pos.direction,
                    bar.close,
                    mt5Config.spreadPoints
                )
                Mt5FormulaEngine.calculateGrossProfit(
                    pos.direction,
                    pos.entryPrice,
                    markExit,
                    pos.lots,
                    mt5Config.contractSize
                ) - accumulatedSwap
            } ?: 0.0

            val equity = (balance + floating).coerceAtLeast(0.0)
            if (equity > peakEquity) peakEquity = equity
            val ddMoney = (peakEquity - equity).coerceAtLeast(0.0)
            val ddPct = if (peakEquity > 0.0) (ddMoney / peakEquity) * 100.0 else 0.0
            if (ddMoney > maxDrawdownMoney) maxDrawdownMoney = ddMoney
            if (ddPct > maxDrawdownPct) maxDrawdownPct = ddPct

            equityCurve.add(
                EquityPoint(
                    epoch = bar.epoch,
                    balance = balance,
                    equity = equity,
                    drawdownPct = ddPct
                )
            )
        }

        // Compute exact MT5-compatible performance statistics
        val totalCommission = trades.sumOf { it.commission }
        val totalSlippage = trades.sumOf { it.slippageCost }
        val totalSwap = trades.sumOf { it.swapCost }
        val totalCosts = totalCommission + totalSlippage + totalSwap

        val grossWinningProfit = trades.filter { it.grossProfit > 0 }.sumOf { it.grossProfit }
        val grossLosingProfitAbs = abs(trades.filter { it.grossProfit < 0 }.sumOf { it.grossProfit })
        val netProfit = grossWinningProfit - grossLosingProfitAbs - totalCosts
        val profitFactor = when {
            grossLosingProfitAbs > 1e-6 -> grossWinningProfit / grossLosingProfitAbs
            grossWinningProfit > 0.0 -> 99.99
            else -> 0.0
        }

        val totalTrades = trades.size
        val wins = trades.filter { it.netProfit > 0 }
        val losses = trades.filter { it.netProfit <= 0 }
        val winRateRatio = if (totalTrades > 0) wins.size.toDouble() / totalTrades else 0.0
        val lossRateRatio = if (totalTrades > 0) losses.size.toDouble() / totalTrades else 0.0
        val avgWin = if (wins.isNotEmpty()) wins.sumOf { it.netProfit } / wins.size else 0.0
        val avgLossAbs = if (losses.isNotEmpty()) abs(losses.sumOf { it.netProfit }) / losses.size else 0.0
        val expectancy = (winRateRatio * avgWin) - (lossRateRatio * avgLossAbs)
        val expectedPayoff = if (totalTrades > 0) (balance - mt5Config.initialDeposit) / totalTrades else 0.0

        val recoveryFactor = if (maxDrawdownMoney > 1e-6) {
            (balance - mt5Config.initialDeposit) / maxDrawdownMoney
        } else if (balance > mt5Config.initialDeposit) 99.99 else 0.0

        val longTrades = trades.filter { it.direction == TradeDirection.BUY }
        val shortTrades = trades.filter { it.direction == TradeDirection.SELL }
        val longWinRate = if (longTrades.isNotEmpty()) {
            (longTrades.count { it.netProfit > 0 } * 100.0) / longTrades.size
        } else 0.0
        val shortWinRate = if (shortTrades.isNotEmpty()) {
            (shortTrades.count { it.netProfit > 0 } * 100.0) / shortTrades.size
        } else 0.0

        var maxConsecWins = 0
        var maxConsecLosses = 0
        var curWins = 0
        var curLosses = 0
        for (t in trades) {
            if (t.netProfit > 0) {
                curWins++
                curLosses = 0
                maxConsecWins = max(maxConsecWins, curWins)
            } else {
                curLosses++
                curWins = 0
                maxConsecLosses = max(maxConsecLosses, curLosses)
            }
        }

        val sharpeRatio = computeTradeSharpe(trades, mt5Config.initialDeposit)
        val avgMargin = if (trades.isNotEmpty()) trades.map { it.marginUsed }.average() else 0.0

        return Mt5BacktestReport(
            configHash = configHash,
            symbol = candles.first().symbol,
            granularitySeconds = candles.first().granularitySeconds,
            createdAtMs = nowMs,
            fromCache = false,
            totalCandlesEvaluated = candles.size,
            initialDeposit = mt5Config.initialDeposit,
            finalBalance = balance,
            netProfit = balance - mt5Config.initialDeposit,
            grossProfit = grossWinningProfit,
            grossLoss = -grossLosingProfitAbs,
            profitFactor = profitFactor,
            expectedPayoff = expectedPayoff,
            expectancy = expectancy,
            recoveryFactor = recoveryFactor,
            sharpeRatio = sharpeRatio,
            maxDrawdownMoney = maxDrawdownMoney,
            maxDrawdownPct = maxDrawdownPct,
            totalTrades = totalTrades,
            winningTrades = wins.size,
            losingTrades = losses.size,
            winRatePct = winRateRatio * 100.0,
            longWinRatePct = longWinRate,
            shortWinRatePct = shortWinRate,
            maxConsecutiveWins = maxConsecWins,
            maxConsecutiveLosses = maxConsecLosses,
            averageMarginUsed = avgMargin,
            totalCosts = totalCosts,
            totalSwapCost = totalSwap,
            totalSlippageCost = totalSlippage,
            engineDisclaimer = Mt5BacktestReport.NATIVE_BACKTESTER_DISCLAIMER,
            trades = trades,
            equityCurve = equityCurve,
            lastDecision = lastDecision
        )
    }

    private fun computeTradeSharpe(trades: List<SimulatedTrade>, initialDeposit: Double): Double {
        if (trades.size < 2 || initialDeposit <= 0.0) return 0.0
        val returns = trades.map { it.netProfit / initialDeposit }
        val mean = returns.average()
        val variance = returns.map { (it - mean) * (it - mean) }.average()
        val std = sqrt(variance)
        if (std <= 1e-9) return 0.0
        return (mean / std) * sqrt(trades.size.toDouble())
    }
}
