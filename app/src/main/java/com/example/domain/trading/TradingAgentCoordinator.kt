package com.example.domain.trading

import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.PriceLevel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tanh

enum class AgentRole(val title: String, val domainSummary: String) {
    MARKET_STRUCTURE("Market Structure", "BOS, CHoCH, fractals, OB & S/R zones"),
    MOMENTUM("Momentum", "ROC, MACD, RSI, Stochastic & neural drift"),
    LIQUIDITY("Liquidity", "FVG imbalances & liquidity sweeps"),
    MULTI_TIMEFRAME("Multi-Timeframe", "D1 / H4 / H1 / M15 directional alignment"),
    VOLATILITY("Volatility", "ATR regimes, BB expansion & Boom/Crash spikes"),
    RISK_MANAGEMENT("Risk Management", "Hard VETO on drawdown, daily loss & margin"),
    EXECUTION("Execution", "Spread/slippage-aware entry, SL, TP & trail"),
    LEARNING("Learning", "NN confidence calibration & error-mining drift"),
    CAPITAL_MANAGEMENT("Capital Management", "Reserve locks & deployable capital scaling"),
    WITHDRAWAL_MANAGEMENT("Withdrawal Management", "Profit-lock protection & payout readiness")
}

data class AgentMessage(
    val from: AgentRole,
    val to: String,
    val signalScore: Double, // -1.0 .. +1.0
    val confidence: Double,  // 0.0 .. 1.0
    val veto: Boolean,
    val summary: String
)

data class SpecializedAgentReport(
    val role: AgentRole,
    val directionalScore: Double,
    val confidence: Double,
    val vetoTriggered: Boolean,
    val summary: String
)

data class CoordinatorDecision(
    val baseDecision: AttentionDecision,
    val neuralPrediction: NeuralPrediction?,
    val regime: MarketRegime,
    val agentReports: List<SpecializedAgentReport>,
    val agentMessages: List<AgentMessage>,
    val isVetoedByRisk: Boolean,
    val vetoReasons: List<String>,
    val withdrawalReadinessNote: String,
    val deployableCapitalUsed: Double
)

/**
 * Coordinates all 10 specialized agents using causal 64-feature engineering,
 * the trainable self-attention Neural Network (when loaded/trained), and the
 * capital & withdrawal state. Enforces RiskManagementAgent hard VETO authority.
 */
object TradingAgentCoordinator {

    fun evaluate(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig,
        attentionTrader: MultiHeadAttentionTrader,
        neuralNet: SpikePilotNeuralNet? = null,
        capitalState: AccountFinancialState = AccountFinancialState(),
        protectionRules: CapitalProtectionRules = CapitalProtectionRules(),
        withdrawalConfig: WithdrawalConfig = WithdrawalConfig(),
        recentConsecutiveLosses: Int = 0,
        dailyLossPct: Double = 0.0,
        currentDrawdownPct: Double = 0.0,
        m15Candles: List<Candle> = emptyList(),
        h1Candles: List<Candle> = emptyList(),
        h4Candles: List<Candle> = emptyList(),
        d1Candles: List<Candle> = emptyList()
    ): CoordinatorDecision? {
        if (candles.size < 16) return null

        val featMatrix = FeatureEngineer.extractCausalFeatures(
            candles = candles,
            category = category,
            levels = levels,
            m15Candles = m15Candles,
            h1Candles = h1Candles,
            h4Candles = h4Candles,
            d1Candles = d1Candles
        )
        val lastIdx = candles.lastIndex
        val f = featMatrix.features[lastIdx]
        val regime = featMatrix.regimes[lastIdx]

        // Optional local Neural Network forward pass over causal sequence window
        val neuralPred = neuralNet?.let { nn ->
            val seqLen = nn.arch.seqLen.coerceAtMost(candles.size)
            val start = (candles.size - seqLen).coerceAtLeast(0)
            val window = Array(seqLen) { off -> featMatrix.features[start + off] }
            nn.predict(window)
        }

        val effectiveCapital = if (capitalState.deployableTradingCapital > 0.0) {
            capitalState.deployableTradingCapital
        } else {
            mt5Config.initialDeposit
        }

        val indicators = attentionTrader.buildIndicators(candles, category)
        val rawAttentionDecision = attentionTrader.evaluateAtBar(
            candles = candles,
            barIndex = lastIdx,
            category = category,
            levels = levels,
            mt5Config = mt5Config,
            headConfig = headConfig,
            indicators = indicators,
            currentBalance = effectiveCapital
        )

        val messages = mutableListOf<AgentMessage>()

        // 1. Market Structure Agent (BOS/CHoCH, OB, S/R)
        val bosScore = (f[28] - f[29]) * 0.45 + (f[30] - f[31]) * 0.55
        val obScore = (f[38] - f[39]) * 0.40 + (f[46] - f[47]) * 0.45
        val structScore = tanh(bosScore + obScore)
        val structReport = SpecializedAgentReport(
            role = AgentRole.MARKET_STRUCTURE,
            directionalScore = structScore,
            confidence = (0.45 + abs(structScore) * 0.50).coerceIn(0.1, 0.96),
            vetoTriggered = false,
            summary = buildString {
                if (featMatrix.bosDirection[lastIdx] > 0) append("Bull BOS • ")
                else if (featMatrix.bosDirection[lastIdx] < 0) append("Bear BOS • ")
                if (featMatrix.chochDirection[lastIdx] > 0) append("Bull CHoCH • ")
                else if (featMatrix.chochDirection[lastIdx] < 0) append("Bear CHoCH • ")
                append("OB/SR bias ${String.format(java.util.Locale.US, "%+.2f", structScore)}")
            }
        )
        messages.add(AgentMessage(AgentRole.MARKET_STRUCTURE, "Coordinator", structScore, structReport.confidence, false, structReport.summary))

        // 2. Momentum Agent
        val nnDir = neuralPred?.let { it.buyProb - it.sellProb } ?: 0.0
        val momRaw = f[9] * 0.35 + f[10] * 0.35 + f[13] * 0.30 + nnDir * 0.55
        val momScore = tanh(momRaw)
        val momReport = SpecializedAgentReport(
            role = AgentRole.MOMENTUM,
            directionalScore = momScore,
            confidence = (0.40 + abs(momScore) * 0.55).coerceIn(0.1, 0.96),
            vetoTriggered = false,
            summary = "RSI norm ${String.format(java.util.Locale.US, "%+.2f", f[9])} • NN drift ${String.format(java.util.Locale.US, "%+.2f", nnDir)}"
        )
        messages.add(AgentMessage(AgentRole.MOMENTUM, "Coordinator", momScore, momReport.confidence, false, momReport.summary))

        // 3. Liquidity Agent (FVGs & sweeps)
        val liqScore = tanh((f[40] - f[41]) * 0.7 + (f[36] - f[37]) * 0.45 + (f[34] - f[35]) * 0.25)
        val liqReport = SpecializedAgentReport(
            role = AgentRole.LIQUIDITY,
            directionalScore = liqScore,
            confidence = (0.35 + abs(liqScore) * 0.55).coerceIn(0.1, 0.94),
            vetoTriggered = false,
            summary = "Bull/Bear FVG (${featMatrix.activeBullFvgCount[lastIdx]}/${featMatrix.activeBearFvgCount[lastIdx]}) • Sweep ${featMatrix.liquiditySweepDir[lastIdx]}"
        )
        messages.add(AgentMessage(AgentRole.LIQUIDITY, "Coordinator", liqScore, liqReport.confidence, false, liqReport.summary))

        // 4. Multi-Timeframe Agent (M15, H1, H4, D1)
        val mtfScore = f[56].coerceIn(-1.0, 1.0)
        val mtfReport = SpecializedAgentReport(
            role = AgentRole.MULTI_TIMEFRAME,
            directionalScore = mtfScore,
            confidence = (0.40 + abs(mtfScore) * 0.55).coerceIn(0.1, 0.96),
            vetoTriggered = false,
            summary = "M15:${fmtSign(f[48])} H1:${fmtSign(f[50])} H4:${fmtSign(f[52])} D1:${fmtSign(f[54])}"
        )
        messages.add(AgentMessage(AgentRole.MULTI_TIMEFRAME, "Coordinator", mtfScore, mtfReport.confidence, false, mtfReport.summary))

        // 5. Volatility Agent
        val spikeEdge = when (category) {
            IndexCategory.BOOM -> f[57] * 0.65
            IndexCategory.CRASH -> -f[58] * 0.65
            IndexCategory.NEUTRAL -> f[62] * 0.35
        }
        val volScore = tanh(spikeEdge)
        val volReport = SpecializedAgentReport(
            role = AgentRole.VOLATILITY,
            directionalScore = volScore,
            confidence = (0.45 + abs(f[17]) * 0.25).coerceIn(0.2, 0.95),
            vetoTriggered = false,
            summary = "${regime.label} • ATR exp ${String.format(java.util.Locale.US, "%.2f", 1.0 + f[17])}"
        )
        messages.add(AgentMessage(AgentRole.VOLATILITY, "Coordinator", volScore, volReport.confidence, false, volReport.summary))

        // 6. Capital Management Agent
        val capitalScaleFactor = CapitalAndWithdrawalEngine.computeDrawdownRiskMultiplier(
            currentDrawdownPct = currentDrawdownPct,
            rules = protectionRules
        )
        val capitalReport = SpecializedAgentReport(
            role = AgentRole.CAPITAL_MANAGEMENT,
            directionalScore = 0.0,
            confidence = capitalScaleFactor,
            vetoTriggered = effectiveCapital < 10.0,
            summary = "Deployable $${String.format(java.util.Locale.US, "%.2f", effectiveCapital)} • Scale ${(capitalScaleFactor * 100).toInt()}%"
        )
        messages.add(AgentMessage(AgentRole.CAPITAL_MANAGEMENT, "Risk/Exec", 0.0, capitalScaleFactor, capitalReport.vetoTriggered, capitalReport.summary))

        // 7. Withdrawal Management Agent
        val (readyToWithdraw, milestoneNote) = CapitalAndWithdrawalEngine.evaluateWithdrawalTrigger(
            financialState = capitalState,
            withdrawalConfig = withdrawalConfig
        )
        val withdrawalReport = SpecializedAgentReport(
            role = AgentRole.WITHDRAWAL_MANAGEMENT,
            directionalScore = 0.0,
            confidence = if (readyToWithdraw) 0.90 else 0.70,
            vetoTriggered = false,
            summary = milestoneNote
        )
        messages.add(AgentMessage(AgentRole.WITHDRAWAL_MANAGEMENT, "Capital/User", 0.0, withdrawalReport.confidence, false, milestoneNote))

        // 8. Learning Agent
        val nnConf = neuralPred?.confidenceScore ?: 0.50
        val nnTrainedNote = if (neuralNet != null && neuralNet.currentEpoch > 0) {
            "NN Epoch ${neuralNet.currentEpoch} • ValAcc ${String.format(java.util.Locale.US, "%.1f%%", neuralNet.lastValAccuracyPct)}"
        } else {
            "Heuristic+Attention active (train .spm net to fuse learned weights)"
        }
        val learningReport = SpecializedAgentReport(
            role = AgentRole.LEARNING,
            directionalScore = nnDir,
            confidence = nnConf,
            vetoTriggered = false,
            summary = nnTrainedNote
        )
        messages.add(AgentMessage(AgentRole.LEARNING, "Coordinator", nnDir, nnConf, false, nnTrainedNote))

        // 9. RISK MANAGEMENT AGENT — HARD VETO AUTHORITY
        val vetoReasons = mutableListOf<String>()
        if (protectionRules.pauseTradingOnBreach && dailyLossPct >= protectionRules.maxDailyLossPct) {
            vetoReasons.add("Daily loss ${String.format(java.util.Locale.US, "%.1f%%", dailyLossPct)} >= ${protectionRules.maxDailyLossPct}% cap")
        }
        if (protectionRules.pauseTradingOnBreach && currentDrawdownPct >= protectionRules.maxDrawdownPct) {
            vetoReasons.add("Drawdown ${String.format(java.util.Locale.US, "%.1f%%", currentDrawdownPct)} >= ${protectionRules.maxDrawdownPct}% cap")
        }
        if (recentConsecutiveLosses >= protectionRules.maxConsecutiveLosses) {
            vetoReasons.add("Consecutive losses ($recentConsecutiveLosses) reached limit (${protectionRules.maxConsecutiveLosses})")
        }
        if (effectiveCapital < rawAttentionDecision.requiredMargin * 1.25) {
            vetoReasons.add("Deployable capital ($${String.format(java.util.Locale.US, "%.0f", effectiveCapital)}) below 1.25x margin requirement")
        }
        if (mt5Config.spreadPoints > rawAttentionDecision.atrValue * 0.85) {
            vetoReasons.add("Spread (${mt5Config.spreadPoints}) too wide relative to ATR (${String.format(java.util.Locale.US, "%.2f", rawAttentionDecision.atrValue)})")
        }

        val isRiskVetoed = vetoReasons.isNotEmpty()
        val riskReport = SpecializedAgentReport(
            role = AgentRole.RISK_MANAGEMENT,
            directionalScore = if (isRiskVetoed) 0.0 else rawAttentionDecision.compositeScore * 0.5,
            confidence = if (isRiskVetoed) 1.0 else 0.82,
            vetoTriggered = isRiskVetoed,
            summary = if (isRiskVetoed) "VETO: ${vetoReasons.first()}" else "Clear • Free margin & drawdown within bounds"
        )
        messages.add(AgentMessage(AgentRole.RISK_MANAGEMENT, "Execution", 0.0, riskReport.confidence, isRiskVetoed, riskReport.summary))

        // Fuse multi-agent + neural score
        val fusedScore = if (isRiskVetoed) {
            0.0
        } else {
            val netBlend = if (neuralNet != null && neuralNet.currentEpoch > 0) 0.32 else 0.0
            val heuristicWeight = 1.0 - netBlend
            val agentComposite = (
                structScore * 0.25 +
                    momScore * 0.25 +
                    liqScore * 0.15 +
                    mtfScore * 0.20 +
                    volScore * 0.15
                )
            ((rawAttentionDecision.compositeScore * 0.55 + agentComposite * 0.45) * heuristicWeight + nnDir * netBlend)
                .coerceIn(-1.0, 1.0)
        }

        // Withdrawal-aware lot sizing
        val withdrawAwareScale = if (readyToWithdraw && withdrawalConfig.protectMilestoneProfits) 0.65 else 1.0
        val adjustedLots = Mt5FormulaEngine.calculateRiskBasedLotSize(
            balance = effectiveCapital * capitalScaleFactor * withdrawAwareScale,
            riskPercent = mt5Config.riskPercent,
            entryPrice = rawAttentionDecision.entryPrice,
            stopLoss = rawAttentionDecision.stopLoss,
            contractSize = mt5Config.contractSize,
            leverage = mt5Config.leverage,
            minLot = mt5Config.minLot,
            maxLot = mt5Config.maxLot,
            lotStep = mt5Config.lotStep
        )
        val adjustedMargin = Mt5FormulaEngine.calculateRequiredMargin(
            lots = adjustedLots,
            contractSize = mt5Config.contractSize,
            entryPrice = rawAttentionDecision.entryPrice,
            leverage = mt5Config.leverage
        )

        val finalAction = if (isRiskVetoed) {
            TradeAction.HOLD
        } else {
            when {
                fusedScore >= mt5Config.signalThreshold * 1.65 -> TradeAction.STRONG_BUY
                fusedScore >= mt5Config.signalThreshold -> TradeAction.BUY
                fusedScore <= -mt5Config.signalThreshold * 1.65 -> TradeAction.STRONG_SELL
                fusedScore <= -mt5Config.signalThreshold -> TradeAction.SELL
                else -> TradeAction.HOLD
            }
        }

        // 10. Execution Agent
        val execReport = SpecializedAgentReport(
            role = AgentRole.EXECUTION,
            directionalScore = if (isRiskVetoed) 0.0 else fusedScore,
            confidence = rawAttentionDecision.convictionPct / 100.0,
            vetoTriggered = isRiskVetoed,
            summary = if (isRiskVetoed) {
                "Blocked by Risk VETO • Holding flat"
            } else {
                "${finalAction.label} ${String.format(java.util.Locale.US, "%.2f", adjustedLots)} lots • Margin $${String.format(java.util.Locale.US, "%.2f", adjustedMargin)}"
            }
        )
        messages.add(AgentMessage(AgentRole.EXECUTION, "OrderRouter", fusedScore, execReport.confidence, isRiskVetoed, execReport.summary))

        val finalBaseDecision = rawAttentionDecision.copy(
            action = finalAction,
            compositeScore = fusedScore,
            suggestedLots = adjustedLots,
            requiredMargin = adjustedMargin,
            convictionPct = if (isRiskVetoed) 0.0 else max(rawAttentionDecision.convictionPct, abs(fusedScore) * 100.0).coerceIn(5.0, 99.0)
        )

        return CoordinatorDecision(
            baseDecision = finalBaseDecision,
            neuralPrediction = neuralPred,
            regime = regime,
            agentReports = listOf(
                structReport, momReport, liqReport, mtfReport, volReport,
                riskReport, execReport, learningReport, capitalReport, withdrawalReport
            ),
            agentMessages = messages,
            isVetoedByRisk = isRiskVetoed,
            vetoReasons = vetoReasons,
            withdrawalReadinessNote = milestoneNote,
            deployableCapitalUsed = effectiveCapital
        )
    }

    private fun fmtSign(v: Double): String = if (v > 0.15) "+" else if (v < -0.15) "-" else "="
}
