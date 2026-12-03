package com.example

import com.example.data.export.DatasetExportService
import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.AgentRole
import com.example.domain.trading.CapitalAllocationConfig
import com.example.domain.trading.CapitalAndWithdrawalEngine
import com.example.domain.trading.CapitalProtectionRules
import com.example.domain.trading.FeatureEngineer
import com.example.domain.trading.LedgerTransaction
import com.example.domain.trading.LedgerTransactionType
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.Mt5BacktestReport
import com.example.domain.trading.Mt5Backtester
import com.example.domain.trading.MultiHeadAttentionTrader
import com.example.domain.trading.NeuralNetArchitecture
import com.example.domain.trading.SpikePilotNeuralNet
import com.example.domain.trading.SpmModelStorage
import com.example.domain.trading.TradeAction
import com.example.domain.trading.TradingAgentCoordinator
import com.example.domain.trading.TrainingConfig
import com.example.domain.trading.TrainingSimFrame
import com.example.domain.trading.WithdrawalConfig
import com.example.domain.trading.WithdrawalStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sin

class SpikePilotComprehensiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildSyntheticSeries(count: Int, symbol: String = "BOOM1000"): List<Candle> {
        val list = ArrayList<Candle>(count)
        var price = 10000.0
        val baseEpoch = 1_700_000_000L
        for (i in 0 until count) {
            val isSpike = (i > 5 && i % 19 == 0)
            val delta = if (isSpike) 26.0 else (-1.8 + 0.9 * sin(i * 0.35))
            val open = price
            val close = price + delta
            val high = maxOf(open, close) + if (isSpike) 4.0 else 1.2
            val low = minOf(open, close) - 1.1
            list.add(
                Candle(
                    symbol = symbol,
                    granularitySeconds = 60,
                    epoch = baseEpoch + i * 60L,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    isSpike = isSpike,
                    spikeDirection = if (isSpike) 1 else 0
                )
            )
            price = close
        }
        return list
    }

    @Test
    fun featureEngineer_strictlyCausal_zeroLookAheadBias() {
        val seriesA = buildSyntheticSeries(140)
        // Mutate future candles strictly after index 90 dramatically
        val seriesB = seriesA.mapIndexed { idx, c ->
            if (idx > 90) {
                c.copy(
                    open = c.open + 5000.0,
                    high = c.high + 5200.0,
                    low = c.low + 4900.0,
                    close = c.close + 5100.0,
                    isSpike = true,
                    spikeDirection = -1
                )
            } else {
                c
            }
        }

        val matA = FeatureEngineer.extractCausalFeatures(seriesA, IndexCategory.BOOM, emptyList())
        val matB = FeatureEngineer.extractCausalFeatures(seriesB, IndexCategory.BOOM, emptyList())

        assertEquals(140, matA.features.size)
        assertEquals(FeatureEngineer.FEATURE_COUNT, matA.features[0].size)

        // Every feature row 0..90 MUST be bitwise identical regardless of future candles 91..139
        for (t in 0..90) {
            for (f in 0 until FeatureEngineer.FEATURE_COUNT) {
                val va = matA.features[t][f]
                val vb = matB.features[t][f]
                assertTrue("Non-finite feature at t=$t f=$f", va.isFinite())
                assertEquals("Look-ahead leak at t=$t f=$f (${FeatureEngineer.FEATURE_NAMES[f]})", va, vb, 0.0)
            }
            assertEquals(matA.regimes[t], matB.regimes[t])
            assertEquals(matA.bosDirection[t], matB.bosDirection[t])
            assertEquals(matA.chochDirection[t], matB.chochDirection[t])
            assertEquals(matA.emaFastSeries[t], matB.emaFastSeries[t], 0.0)
            assertEquals(matA.emaSlowSeries[t], matB.emaSlowSeries[t], 0.0)
            assertEquals(matA.swingHighSeries[t], matB.swingHighSeries[t], 0.0)
            assertEquals(matA.swingLowSeries[t], matB.swingLowSeries[t], 0.0)
            assertEquals(matA.bullObSeries[t], matB.bullObSeries[t], 0.0)
            assertEquals(matA.bearObSeries[t], matB.bearObSeries[t], 0.0)
            assertEquals(matA.fractalHighFlags[t], matB.fractalHighFlags[t])
            assertEquals(matA.fractalLowFlags[t], matB.fractalLowFlags[t])
            assertEquals(matA.bullFvgsAtBar[t], matB.bullFvgsAtBar[t])
            assertEquals(matA.bearFvgsAtBar[t], matB.bearFvgsAtBar[t])
        }
    }

    @Test
    fun mt5Backtester_calculatesCostsTrailingAndDisclaimer() {
        val candles = buildSyntheticSeries(220, "EURUSD")
        val backtester = Mt5Backtester()
        val cfg = Mt5BacktestConfig(
            initialDeposit = 2000.0,
            leverage = 200,
            spreadPoints = 0.35,
            slippagePoints = 0.08,
            commissionPerLot = 3.0,
            swapLongPerNight = -0.50,
            swapShortPerNight = -0.40,
            trailingStopAtrMultiplier = 1.0,
            signalThreshold = 0.12
        )
        val report = backtester.runBacktest(
            candles = candles,
            category = IndexCategory.NEUTRAL,
            levels = emptyList(),
            mt5Config = cfg,
            headConfig = AgentHeadConfig(),
            configHash = "test_hash_1"
        )

        assertTrue(report.engineDisclaimer.contains("distinct from official MT5 Strategy Tester", ignoreCase = true))
        assertEquals(candles.size, report.totalCandlesEvaluated)
        assertTrue(report.trades.isNotEmpty())
        assertTrue(report.totalCosts > 0.0)
        val expectedNet = report.grossProfit + report.grossLoss - report.totalCosts
        assertEquals(expectedNet, report.netProfit, 1e-2)
        if (abs(report.grossLoss) > 1e-6) {
            assertEquals(report.grossProfit / abs(report.grossLoss), report.profitFactor, 1e-2)
        }
        assertEquals(report.expectedPayoff, report.expectancy, 1e-6)
        assertEquals(Mt5BacktestReport.NATIVE_BACKTESTER_DISCLAIMER, report.engineDisclaimer)
    }

    @Test
    fun neuralNet_trainsAndRoundTripsSpmWithCorruptionRecovery() {
        val candles = buildSyntheticSeries(120)
        val matrix = FeatureEngineer.extractCausalFeatures(candles, IndexCategory.BOOM, emptyList())
        val arch = NeuralNetArchitecture(dModel = 32, ffnDim = 64, numBlocks = 2, numHeads = 2, seqLen = 10)
        val net = SpikePilotNeuralNet(arch = arch, seed = 77L)
        val beforeWeights = net.cloneWeights().map { it.copyOf() }

        val outcome = net.trainOnHistory(
            featureMatrix = matrix,
            candles = candles,
            config = TrainingConfig(
                epochs = 4,
                initialLearningRate = 0.004,
                gradClipNorm = 1.0,
                earlyStoppingPatience = 4,
                walkForwardFolds = 2,
                resumeFromCurrentState = false
            ),
            pauseFlag = AtomicBoolean(false)
        )

        assertEquals(4, outcome.epochsCompleted)
        assertTrue(net.adamStep > 0)
        assertTrue(outcome.history.size == 4)
        // Verify weights genuinely changed via backpropagation + Adam
        val afterWeights = net.allParamArrays()
        val weightChanged = beforeWeights.indices.any { i ->
            beforeWeights[i].indices.any { j -> abs(beforeWeights[i][j] - afterWeights[i][j]) > 1e-9 }
        }
        assertTrue("Expected backpropagation & Adam to update weights", weightChanged)

        val window = Array(arch.seqLen) { off -> matrix.features[candles.size - arch.seqLen + off] }
        val predBeforeSave = net.predict(window)
        assertEquals(1.0, predBeforeSave.buyProb + predBeforeSave.sellProb + predBeforeSave.noTradeProb, 1e-5)

        val modelsDir = tempFolder.newFolder("models")
        // Write v1 then v2 so .spm.bak exists for corruption recovery test
        SpmModelStorage.saveAtomic(
            modelsDir = modelsDir,
            net = net,
            modelId = "m_alpha",
            modelName = "AlphaNet",
            symbol = "BOOM1000",
            createdAtMs = 1000L,
            walkForwardScore = outcome.walkForwardScore,
            isActive = true
        )
        // Run 1 more epoch then save v2 (creating valid v1 backup)
        net.trainOnHistory(
            featureMatrix = matrix,
            candles = candles,
            config = TrainingConfig(epochs = 2, resumeFromCurrentState = true),
            pauseFlag = AtomicBoolean(false)
        )
        val predV2 = net.predict(window)
        val metaV2 = SpmModelStorage.saveAtomic(
            modelsDir = modelsDir,
            net = net,
            modelId = "m_alpha",
            modelName = "AlphaNet",
            symbol = "BOOM1000",
            createdAtMs = 1000L,
            walkForwardScore = outcome.walkForwardScore,
            isActive = true
        )

        val spmFile = File(metaV2.filePath)
        val loadedClean = SpmModelStorage.loadWithRecovery(spmFile, isActive = true)
        assertFalse(loadedClean.recoveredFromBackup)
        assertEquals(metaV2.sha256Hex, loadedClean.metadata.sha256Hex)
        val predLoaded = loadedClean.network.predict(window)
        assertEquals(predV2.buyProb, predLoaded.buyProb, 1e-9)
        assertEquals(predV2.expectedReturn, predLoaded.expectedReturn, 1e-9)

        // Corrupt primary .spm bytes and verify SHA-256 mismatch automatically recovers from .spm.bak
        val bytes = spmFile.readBytes()
        bytes[20] = (bytes[20].toInt() xor 0xFF).toByte()
        spmFile.writeBytes(bytes)

        val recovered = SpmModelStorage.loadWithRecovery(spmFile, isActive = true)
        assertTrue("Expected automatic recovery from .spm.bak", recovered.recoveredFromBackup)
        assertTrue(recovered.network.currentEpoch > 0)
    }

    @Test
    fun tenAgentCoordinator_riskAgentHardVetoForcesHold() {
        val candles = buildSyntheticSeries(80)
        val decision = TradingAgentCoordinator.evaluate(
            candles = candles,
            category = IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = Mt5BacktestConfig(),
            headConfig = AgentHeadConfig(),
            attentionTrader = MultiHeadAttentionTrader(),
            neuralNet = null,
            capitalState = CapitalAndWithdrawalEngine.reconcileAccountState(
                transactions = listOf(LedgerTransaction(type = LedgerTransactionType.DEPOSIT, amountUsd = 1000.0)),
                withdrawalRequests = emptyList(),
                allocationConfig = CapitalAllocationConfig(),
                protectionRules = CapitalProtectionRules(maxDailyLossPct = 3.0, pauseTradingOnBreach = true)
            ),
            protectionRules = CapitalProtectionRules(maxDailyLossPct = 3.0, pauseTradingOnBreach = true),
            withdrawalConfig = WithdrawalConfig(),
            dailyLossPct = 4.5 // Breaches 3.0% daily loss cap
        )!!

        assertEquals(10, decision.agentReports.size)
        assertTrue(decision.agentReports.any { it.role == AgentRole.RISK_MANAGEMENT && it.vetoTriggered })
        assertTrue(decision.isVetoedByRisk)
        assertEquals(TradeAction.HOLD, decision.baseDecision.action)
    }

    @Test
    fun capitalAndWithdrawalEngine_cashFlowReconciliationAndSafetyStateMachine() {
        val txs = listOf(
            LedgerTransaction(id = 1L, type = LedgerTransactionType.DEPOSIT, amountUsd = 1000.0),
            LedgerTransaction(id = 2L, type = LedgerTransactionType.REALISED_TRADE, amountUsd = 250.0),
            LedgerTransaction(id = 3L, type = LedgerTransactionType.REALISED_TRADE, amountUsd = -50.0),
            LedgerTransaction(id = 4L, type = LedgerTransactionType.SWAP_FEE, amountUsd = -10.0),
            LedgerTransaction(id = 5L, type = LedgerTransactionType.WITHDRAWAL, amountUsd = -300.0)
        )
        val state = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = txs,
            withdrawalRequests = emptyList(),
            allocationConfig = CapitalAllocationConfig(),
            protectionRules = CapitalProtectionRules(minimumProtectedFloorUsd = 150.0)
        )

        // Deposits ($1000) & Withdrawals (-$300) MUST NEVER distort realisedTradingProfit (+190)
        assertEquals(1000.0, state.totalDeposits, 1e-6)
        assertEquals(300.0, state.totalCompletedWithdrawals, 1e-6)
        assertEquals(190.0, state.realisedTradingProfit, 1e-6)
        assertEquals(890.0, state.accountBalance, 1e-6)
        assertTrue(state.deployableTradingCapital < state.accountBalance)

        // Draft creation & validations
        val draftRes = CapitalAndWithdrawalEngine.createAndValidateDraft(
            amountUsd = 100.0,
            currency = "USD",
            destinationLabel = "Main Wallet",
            method = "Deriv Cashier",
            idempotencyKey = "idem_key_001",
            financialState = state,
            existingRequests = emptyList()
        )
        assertTrue(draftRes.isSuccess)
        val draft = draftRes.getOrThrow()
        assertEquals(WithdrawalStatus.AWAITING_CONFIRMATION, draft.status)

        // Duplicate idempotency key rejected
        val dupRes = CapitalAndWithdrawalEngine.createAndValidateDraft(
            amountUsd = 50.0,
            currency = "USD",
            destinationLabel = "Main Wallet",
            method = "Deriv Cashier",
            idempotencyKey = "idem_key_001",
            financialState = state,
            existingRequests = listOf(draft)
        )
        assertTrue(dupRes.isFailure)

        // Currency mismatch & excessive amount rejected
        assertTrue(
            CapitalAndWithdrawalEngine.createAndValidateDraft(
                amountUsd = 50.0,
                currency = "EUR",
                destinationLabel = "Main Wallet",
                method = "Bank",
                idempotencyKey = "idem_key_002",
                financialState = state,
                existingRequests = emptyList()
            ).isFailure
        )
        assertTrue(
            CapitalAndWithdrawalEngine.createAndValidateDraft(
                amountUsd = 99999.0,
                currency = "USD",
                destinationLabel = "Main Wallet",
                method = "Bank",
                idempotencyKey = "idem_key_003",
                financialState = state,
                existingRequests = emptyList()
            ).isFailure
        )

        // AI without explicit user confirmation CANNOT transition to SUBMITTED
        val aiBlocked = CapitalAndWithdrawalEngine.transitionWithdrawal(
            request = draft,
            targetStatus = WithdrawalStatus.SUBMITTED,
            userConfirmedExplicitly = false
        )
        assertTrue(aiBlocked.isFailure)

        // Explicit user confirmation succeeds -> SUBMITTED -> COMPLETED, and terminal state rejects further transitions
        val submitted = CapitalAndWithdrawalEngine.transitionWithdrawal(
            request = draft,
            targetStatus = WithdrawalStatus.SUBMITTED,
            userConfirmedExplicitly = true,
            providerReference = "PROV-991"
        ).getOrThrow()
        assertEquals(WithdrawalStatus.SUBMITTED, submitted.status)
        assertTrue(submitted.userConfirmed)

        val completed = CapitalAndWithdrawalEngine.transitionWithdrawal(
            request = submitted,
            targetStatus = WithdrawalStatus.COMPLETED
        ).getOrThrow()
        assertEquals(WithdrawalStatus.COMPLETED, completed.status)

        assertTrue(
            CapitalAndWithdrawalEngine.transitionWithdrawal(
                request = completed,
                targetStatus = WithdrawalStatus.CANCELLED
            ).isFailure
        )
    }

    @Test
    fun datasetExportService_buildsValidCsvAndMql5Ea() {
        val candles = buildSyntheticSeries(30, "R_100")
        val csv = DatasetExportService.buildCandlesCsv("R_100", 60, candles)
        val lines = csv.trim().lines()
        assertEquals(31, lines.size)
        assertTrue(lines.first().startsWith("epoch,utc_iso,symbol"))
        assertTrue(lines[1].contains("R_100,60"))

        val mq5 = DatasetExportService.buildMql5ValidationEa("R_100", 86400, Mt5BacktestConfig())
        assertTrue(mq5.contains("PERIOD_D1"))
        assertTrue(mq5.contains("R_100"))
        assertTrue(mq5.contains("OnTick"))
    }

    @Test
    fun neuralNet_trainEpisodesWithSimulation_respectsCustomEpisodeConfigAndStreamsFrames() {
        val candles = buildSyntheticSeries(180, "BOOM1000")
        val matrix = FeatureEngineer.extractCausalFeatures(candles, IndexCategory.BOOM, emptyList())
        val arch = NeuralNetArchitecture(dModel = 32, ffnDim = 64, numBlocks = 1, numHeads = 2, seqLen = 10)
        val net = SpikePilotNeuralNet(arch = arch, seed = 42L)
        val beforeWeights = net.cloneWeights().map { it.copyOf() }

        val customCfg = TrainingConfig(
            episodeCount = 3,
            episodeLengthBars = 25,
            epochsPerEpisode = 2,
            batchSize = 4,
            simulationStepDelayMs = 0L,
            initialLearningRate = 0.003,
            trainSplitRatio = 0.75,
            forwardHorizonBars = 5,
            resumeFromCurrentState = false
        )

        val frames = mutableListOf<TrainingSimFrame>()
        val outcome = runBlocking {
            net.trainEpisodesWithSimulation(
                featureMatrix = matrix,
                candles = candles,
                config = customCfg,
                mt5Config = Mt5BacktestConfig(initialDeposit = 1500.0),
                pauseFlag = AtomicBoolean(false),
                stepDelayMsProvider = { 0L },
                onSimFrame = { frames.add(it) }
            )
        }

        // 3 episodes * 25 bars = 75 live simulation frames emitted bar-by-bar
        assertEquals(75, frames.size)
        assertEquals(1, frames.first().episodeIndex)
        assertEquals(3, frames.last().episodeIndex)
        assertEquals(3, frames.last().totalEpisodes)
        assertEquals(25, frames.last().episodeLength)
        assertFalse(outcome.pausedEarly)
        // 3 episodes * 2 epochs/episode = 6 total epochs recorded
        assertEquals(6, outcome.epochsCompleted)
        assertEquals(3, outcome.history.last().episodeIndex)
        assertTrue(net.adamStep > 0)

        val afterWeights = net.allParamArrays()
        val changed = beforeWeights.indices.any { i ->
            beforeWeights[i].indices.any { j -> abs(beforeWeights[i][j] - afterWeights[i][j]) > 1e-9 }
        }
        assertTrue("Expected episode training to update neural net weights", changed)

        // Verify pauseFlag interrupts simulation cleanly
        val pauseFlag = AtomicBoolean(false)
        val pausedFrames = mutableListOf<TrainingSimFrame>()
        val pausedOutcome = runBlocking {
            net.trainEpisodesWithSimulation(
                featureMatrix = matrix,
                candles = candles,
                config = customCfg.copy(resumeFromCurrentState = true),
                mt5Config = Mt5BacktestConfig(),
                pauseFlag = pauseFlag,
                stepDelayMsProvider = { 0L },
                onSimFrame = { frame ->
                    pausedFrames.add(frame)
                    if (pausedFrames.size >= 5) pauseFlag.set(true)
                }
            )
        }
        assertTrue(pausedOutcome.pausedEarly)
        assertEquals(5, pausedFrames.size)
    }

    @Test
    fun multiTimeframeCoordinator_andInitialDepositReconciliation() {
        val base = buildSyntheticSeries(90, "BOOM500")
        val m15 = buildSyntheticSeries(40, "BOOM500").map { it.copy(granularitySeconds = 900) }
        val h1 = buildSyntheticSeries(30, "BOOM500").map { it.copy(granularitySeconds = 3600) }
        val h4 = buildSyntheticSeries(25, "BOOM500").map { it.copy(granularitySeconds = 14400) }
        val d1 = buildSyntheticSeries(20, "BOOM500").map { it.copy(granularitySeconds = 86400) }

        val initDepositTx = LedgerTransaction(
            id = 1L,
            externalRef = "initial_deposit",
            type = LedgerTransactionType.DEPOSIT,
            amountUsd = 2500.0,
            note = "Initial Account Deposit"
        )
        val profitTx = LedgerTransaction(
            id = 2L,
            externalRef = "live_trade_1",
            type = LedgerTransactionType.REALISED_TRADE,
            amountUsd = 140.0,
            note = "AI BOOM500 BUY"
        )
        val finState = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = listOf(initDepositTx, profitTx),
            withdrawalRequests = emptyList(),
            allocationConfig = CapitalAllocationConfig(),
            protectionRules = CapitalProtectionRules()
        )
        assertEquals(2500.0, finState.totalDeposits, 1e-6)
        assertEquals(140.0, finState.realisedTradingProfit, 1e-6)
        assertEquals(2640.0, finState.accountBalance, 1e-6)

        val (milestoneReady, _) = CapitalAndWithdrawalEngine.evaluateWithdrawalTrigger(
            financialState = finState,
            withdrawalConfig = WithdrawalConfig(profitMilestoneUsd = 100.0)
        )
        assertTrue("Expected withdrawal milestone notification readiness at +140 profit vs 100 target", milestoneReady)

        val coord = TradingAgentCoordinator.evaluate(
            candles = base,
            category = IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = Mt5BacktestConfig(initialDeposit = 2500.0),
            headConfig = AgentHeadConfig(),
            attentionTrader = MultiHeadAttentionTrader(),
            capitalState = finState,
            m15Candles = m15,
            h1Candles = h1,
            h4Candles = h4,
            d1Candles = d1
        )!!
        assertEquals(10, coord.agentReports.size)
        val mtfReport = coord.agentReports.first { it.role == AgentRole.MULTI_TIMEFRAME }
        assertTrue(mtfReport.summary.contains("M15:") && mtfReport.summary.contains("D1:"))
    }
}
