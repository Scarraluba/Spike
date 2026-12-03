package com.example.domain.trading

import com.example.data.model.Candle
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

data class NeuralNetArchitecture(
    val inputDim: Int = FeatureEngineer.FEATURE_COUNT,
    val dModel: Int = 64, // Configurable: 64 or 128
    val ffnDim: Int = 128,
    val numBlocks: Int = 2,
    val numHeads: Int = 4, // 2 to 4 attention heads
    val seqLen: Int = 16,
    val dropoutRate: Double = 0.10
) {
    val dHead: Int get() = (dModel / numHeads.coerceAtLeast(1)).coerceAtLeast(4)
}

data class TrainingConfig(
    val episodeCount: Int = 5,
    val episodeLengthBars: Int = 60,
    val epochsPerEpisode: Int = 2,
    val epochs: Int = 10,
    val batchSize: Int = 8,
    val simulationStepDelayMs: Long = 140L,
    val initialLearningRate: Double = 0.0025,
    val gradClipNorm: Double = 1.0,
    val trainSplitRatio: Double = 0.72,
    val earlyStoppingPatience: Int = 4,
    val walkForwardFolds: Int = 2,
    val forwardHorizonBars: Int = 6,
    val resumeFromCurrentState: Boolean = true
)

data class SimActiveTrade(
    val direction: TradeDirection,
    val entryBarIdx: Int,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val lots: Double,
    val unrealisedPnl: Double
)

data class SimClosedTrade(
    val direction: TradeDirection,
    val entryBarIdx: Int,
    val exitBarIdx: Int,
    val entryPrice: Double,
    val exitPrice: Double,
    val netProfit: Double,
    val exitReason: TradeExitReason
)

data class TrainingSimFrame(
    val episodeIndex: Int,
    val totalEpisodes: Int,
    val barInEpisode: Int,
    val episodeLength: Int,
    val episodeStartBar: Int,
    val currentBarIdx: Int,
    val currentPrediction: NeuralPrediction?,
    val activeTrade: SimActiveTrade?,
    val recentClosedTrades: List<SimClosedTrade>,
    val episodeEquity: Double,
    val initialEpisodeEquity: Double,
    val episodeWins: Int,
    val episodeLosses: Int,
    val trainLoss: Double,
    val valLoss: Double,
    val valAccuracyPct: Double,
    val isLiveRunning: Boolean
)

data class NeuralPrediction(
    val buyProb: Double,
    val sellProb: Double,
    val noTradeProb: Double,
    val expectedReturn: Double,
    val expectedFavorableExcursion: Double,
    val expectedAdverseExcursion: Double,
    val regimeProbs: DoubleArray, // length 4 matching MarketRegime.entries
    val predictedRegime: MarketRegime,
    val confidenceScore: Double,
    val lastLayerAttention: List<Float> // attention weights over sequence for interpretability
)

data class EpochTelemetry(
    val epoch: Int,
    val trainLoss: Double,
    val valLoss: Double,
    val valDirectionalAccuracyPct: Double,
    val learningRate: Double,
    val episodeIndex: Int = 0
)

data class TrainingOutcome(
    val epochsCompleted: Int,
    val pausedEarly: Boolean,
    val stoppedByEarlyStopping: Boolean,
    val finalTrainLoss: Double,
    val finalValLoss: Double,
    val bestValLoss: Double,
    val valAccuracyPct: Double,
    val walkForwardScore: Double,
    val history: List<EpochTelemetry>,
    val promotedCandidate: Boolean
)

data class TrainingSample(
    val seqStartIdx: Int,
    val targetActionClass: Int, // 0=BUY, 1=SELL, 2=NO_TRADE
    val targetReturn: Double,
    val targetMfe: Double,
    val targetMae: Double,
    val targetRegimeClass: Int,
    val targetConfidence: Double,
    val sampleWeight: Double = 1.0
)

/**
 * Trainable pure-Kotlin Multi-Layer Causal Self-Attention Neural Network.
 *
 * Architecture:
 * Input Encoder (Linear 64 -> dModel + GELU + LayerNorm)
 * -> N Attention Blocks (default 2 blocks, 2-4 Causal Self-Attention Heads + Residual + LayerNorm
 *    + FFN [dModel -> ffnDim -> dModel] + Residual + LayerNorm + Dropout)
 * -> 8 Output Heads (Buy/Sell/NoTrade logits, ExpectedReturn, MFE, MAE, 4-class Regime, Confidence)
 *
 * Training Engine:
 * - Analytical backpropagation through output heads, FFN, LayerNorms, Causal Attention Q/K/V/O & Encoder
 * - Full Adam optimizer (first/second moments m, v with bias correction)
 * - Global L2 gradient clipping
 * - Cosine/step LR schedule, Early Stopping, Chronological & Walk-Forward evaluation, Pause/Resume
 */
class SpikePilotNeuralNet(
    val arch: NeuralNetArchitecture = NeuralNetArchitecture(),
    seed: Long = 42L
) {
    class AttentionBlockParams(dModel: Int, ffnDim: Int, rng: Random) {
        val wq = initMatrix(dModel, dModel, rng)
        val wk = initMatrix(dModel, dModel, rng)
        val wv = initMatrix(dModel, dModel, rng)
        val wo = initMatrix(dModel, dModel, rng)

        val ln1Gamma = DoubleArray(dModel) { 1.0 }
        val ln1Beta = DoubleArray(dModel) { 0.0 }

        val wFfn1 = initMatrix(dModel, ffnDim, rng)
        val bFfn1 = DoubleArray(ffnDim)
        val wFfn2 = initMatrix(ffnDim, dModel, rng)
        val bFfn2 = DoubleArray(dModel)

        val ln2Gamma = DoubleArray(dModel) { 1.0 }
        val ln2Beta = DoubleArray(dModel) { 0.0 }

        fun parameterArrays(): List<DoubleArray> = listOf(
            wq, wk, wv, wo, ln1Gamma, ln1Beta, wFfn1, bFfn1, wFfn2, bFfn2, ln2Gamma, ln2Beta
        )
    }

    // Input encoder & positional bias
    val wEnc = initMatrix(arch.inputDim, arch.dModel, Random(seed))
    val bEnc = DoubleArray(arch.dModel)
    val encLnGamma = DoubleArray(arch.dModel) { 1.0 }
    val encLnBeta = DoubleArray(arch.dModel) { 0.0 }
    val posEnc = initMatrix(arch.seqLen, arch.dModel, Random(seed + 7), scale = 0.04)

    // Transformer blocks
    val blocks: List<AttentionBlockParams> = List(arch.numBlocks) { b ->
        AttentionBlockParams(arch.dModel, arch.ffnDim, Random(seed + 100L * (b + 1)))
    }

    // Output heads (from pooled final token [dModel])
    val wAction = initMatrix(arch.dModel, 3, Random(seed + 501)) // buy, sell, no_trade
    val bAction = DoubleArray(3)
    val wScalar = initMatrix(arch.dModel, 4, Random(seed + 502)) // expRet, mfe, mae, confLogit
    val bScalar = DoubleArray(4)
    val wRegime = initMatrix(arch.dModel, 4, Random(seed + 503)) // 4 MarketRegimes
    val bRegime = DoubleArray(4)

    // Feature standardization stats
    var featureMean = DoubleArray(arch.inputDim)
    var featureStd = DoubleArray(arch.inputDim) { 1.0 }

    // Persistent training metadata & Adam moments
    var currentEpoch: Int = 0
    var adamStep: Int = 0
    var currentLr: Double = 0.0025
    var bestValLoss: Double = Double.POSITIVE_INFINITY
    var lastTrainLoss: Double = 0.0
    var lastValLoss: Double = 0.0
    var lastValAccuracyPct: Double = 0.0

    private val paramSlots: List<DoubleArray> by lazy {
        val list = mutableListOf(wEnc, bEnc, encLnGamma, encLnBeta, posEnc)
        blocks.forEach { list.addAll(it.parameterArrays()) }
        list.addAll(listOf(wAction, bAction, wScalar, bScalar, wRegime, bRegime))
        list
    }

    var adamM: Array<DoubleArray> = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }
    var adamV: Array<DoubleArray> = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }

    fun allParamArrays(): List<DoubleArray> = paramSlots

    fun totalParameterCount(): Int = paramSlots.sumOf { it.size }

    fun cloneWeights(): List<DoubleArray> = paramSlots.map { it.copyOf() }

    fun restoreWeights(snapshot: List<DoubleArray>) {
        if (snapshot.size != paramSlots.size) return
        for (i in paramSlots.indices) {
            if (snapshot[i].size == paramSlots[i].size) {
                System.arraycopy(snapshot[i], 0, paramSlots[i], 0, paramSlots[i].size)
            }
        }
    }

    private class BlockCache(
        val xIn: Array<DoubleArray>,
        val q: Array<DoubleArray>,
        val k: Array<DoubleArray>,
        val v: Array<DoubleArray>,
        val attnWeights: Array<Array<DoubleArray>>, // [head][t][j]
        val attnConcat: Array<DoubleArray>,
        val afterAttnPreLn: Array<DoubleArray>,
        val ln1Out: Array<DoubleArray>,
        val ln1Mean: DoubleArray,
        val ln1InvStd: DoubleArray,
        val ffnPreAct: Array<DoubleArray>,
        val ffnAct: Array<DoubleArray>,
        val afterFfnPreLn: Array<DoubleArray>,
        val out: Array<DoubleArray>,
        val ln2Mean: DoubleArray,
        val ln2InvStd: DoubleArray
    )

    private class ForwardCache(
        val inputs: Array<DoubleArray>,
        val encPreAct: Array<DoubleArray>,
        val encAct: Array<DoubleArray>,
        val encLnMean: DoubleArray,
        val encLnInvStd: DoubleArray,
        val encOut: Array<DoubleArray>,
        val blockCaches: List<BlockCache>,
        val finalHidden: DoubleArray,
        val actionProbs: DoubleArray,
        val expectedReturn: Double,
        val mfe: Double,
        val mae: Double,
        val regimeProbs: DoubleArray,
        val confidence: Double
    )

    fun predict(featureWindow: Array<DoubleArray>): NeuralPrediction {
        val fwd = forward(featureWindow, training = false, rng = null)
        val lastT = fwd.blockCaches.lastOrNull()?.let { bc ->
            // Average attention weights across heads for the final query token
            val seq = featureWindow.size
            val avg = FloatArray(seq)
            val heads = arch.numHeads.coerceAtLeast(1)
            for (h in 0 until heads) {
                val wRow = bc.attnWeights[h][seq - 1]
                for (j in 0 until seq) avg[j] += (wRow[j] / heads).toFloat()
            }
            avg.toList()
        } ?: emptyList()

        val regIdx = fwd.regimeProbs.indices.maxByOrNull { fwd.regimeProbs[it] } ?: 2
        return NeuralPrediction(
            buyProb = fwd.actionProbs[0],
            sellProb = fwd.actionProbs[1],
            noTradeProb = fwd.actionProbs[2],
            expectedReturn = fwd.expectedReturn,
            expectedFavorableExcursion = fwd.mfe,
            expectedAdverseExcursion = fwd.mae,
            regimeProbs = fwd.regimeProbs,
            predictedRegime = MarketRegime.entries[regIdx.coerceIn(0, MarketRegime.entries.lastIndex)],
            confidenceScore = fwd.confidence,
            lastLayerAttention = lastT
        )
    }

    private fun forward(
        rawSeq: Array<DoubleArray>,
        training: Boolean,
        rng: Random?
    ): ForwardCache {
        val tLen = rawSeq.size
        val dModel = arch.dModel
        val inDim = arch.inputDim
        val standardized = Array(tLen) { t ->
            val src = rawSeq[t]
            DoubleArray(inDim) { f ->
                val v = if (f < src.size) src[f] else 0.0
                ((v - featureMean[f]) / featureStd[f].coerceAtLeast(1e-4)).coerceIn(-6.0, 6.0)
            }
        }

        // Input encoder: Linear -> GELU -> LayerNorm + Positional Encoding
        val encPreAct = Array(tLen) { t -> linearForward(standardized[t], wEnc, bEnc, inDim, dModel) }
        val encAct = Array(tLen) { t -> DoubleArray(dModel) { d -> gelu(encPreAct[t][d]) } }
        val encLnMean = DoubleArray(tLen)
        val encLnInvStd = DoubleArray(tLen)
        val encOut = Array(tLen) { t ->
            val normed = layerNormForward(encAct[t], encLnGamma, encLnBeta, t, encLnMean, encLnInvStd)
            val posIdx = (arch.seqLen - tLen + t).coerceIn(0, arch.seqLen - 1)
            DoubleArray(dModel) { d -> normed[d] + posEnc[posIdx * dModel + d] }
        }

        var current = encOut
        val blockCaches = ArrayList<BlockCache>(blocks.size)
        val numHeads = arch.numHeads.coerceAtLeast(1)
        val dHead = arch.dHead
        val scale = 1.0 / sqrt(dHead.toDouble())

        for (b in blocks.indices) {
            val blk = blocks[b]
            val q = Array(tLen) { t -> linearNoBiasForward(current[t], blk.wq, dModel, dModel) }
            val k = Array(tLen) { t -> linearNoBiasForward(current[t], blk.wk, dModel, dModel) }
            val v = Array(tLen) { t -> linearNoBiasForward(current[t], blk.wv, dModel, dModel) }

            val attnWeights = Array(numHeads) { Array(tLen) { DoubleArray(tLen) } }
            val attnConcat = Array(tLen) { DoubleArray(dModel) }

            for (h in 0 until numHeads) {
                val hOff = h * dHead
                val hEnd = min(hOff + dHead, dModel)
                for (i in 0 until tLen) {
                    // Causal mask: j <= i ONLY! Future j > i has zero attention weight.
                    val logits = DoubleArray(i + 1)
                    var maxLogit = Double.NEGATIVE_INFINITY
                    for (j in 0..i) {
                        var dot = 0.0
                        for (d in hOff until hEnd) {
                            dot += q[i][d] * k[j][d]
                        }
                        val scaled = dot * scale
                        logits[j] = scaled
                        if (scaled > maxLogit) maxLogit = scaled
                    }
                    var sumExp = 0.0
                    for (j in 0..i) {
                        val e = exp(logits[j] - maxLogit)
                        attnWeights[h][i][j] = e
                        sumExp += e
                    }
                    val invSum = 1.0 / sumExp.coerceAtLeast(1e-9)
                    for (j in 0..i) {
                        val w = attnWeights[h][i][j] * invSum
                        attnWeights[h][i][j] = w
                        for (d in hOff until hEnd) {
                            attnConcat[i][d] += w * v[j][d]
                        }
                    }
                }
            }

            // Output projection + Residual + Dropout + LayerNorm
            val afterAttnPreLn = Array(tLen) { t ->
                val proj = linearNoBiasForward(attnConcat[t], blk.wo, dModel, dModel)
                DoubleArray(dModel) { d ->
                    val dropped = if (training && rng != null && arch.dropoutRate > 0.0 && rng.nextDouble() < arch.dropoutRate) {
                        0.0
                    } else {
                        proj[d]
                    }
                    current[t][d] + dropped
                }
            }
            val ln1Mean = DoubleArray(tLen)
            val ln1InvStd = DoubleArray(tLen)
            val ln1Out = Array(tLen) { t ->
                layerNormForward(afterAttnPreLn[t], blk.ln1Gamma, blk.ln1Beta, t, ln1Mean, ln1InvStd)
            }

            // FFN: dModel -> ffnDim (GELU) -> dModel + Residual + LayerNorm
            val ffnPreAct = Array(tLen) { t -> linearForward(ln1Out[t], blk.wFfn1, blk.bFfn1, dModel, arch.ffnDim) }
            val ffnAct = Array(tLen) { t -> DoubleArray(arch.ffnDim) { d -> gelu(ffnPreAct[t][d]) } }
            val afterFfnPreLn = Array(tLen) { t ->
                val proj = linearForward(ffnAct[t], blk.wFfn2, blk.bFfn2, arch.ffnDim, dModel)
                DoubleArray(dModel) { d -> ln1Out[t][d] + proj[d] }
            }
            val ln2Mean = DoubleArray(tLen)
            val ln2InvStd = DoubleArray(tLen)
            val out = Array(tLen) { t ->
                layerNormForward(afterFfnPreLn[t], blk.ln2Gamma, blk.ln2Beta, t, ln2Mean, ln2InvStd)
            }

            blockCaches.add(
                BlockCache(
                    xIn = current,
                    q = q,
                    k = k,
                    v = v,
                    attnWeights = attnWeights,
                    attnConcat = attnConcat,
                    afterAttnPreLn = afterAttnPreLn,
                    ln1Out = ln1Out,
                    ln1Mean = ln1Mean,
                    ln1InvStd = ln1InvStd,
                    ffnPreAct = ffnPreAct,
                    ffnAct = ffnAct,
                    afterFfnPreLn = afterFfnPreLn,
                    out = out,
                    ln2Mean = ln2Mean,
                    ln2InvStd = ln2InvStd
                )
            )
            current = out
        }

        val finalHidden = current[tLen - 1]
        val actionLogits = linearForward(finalHidden, wAction, bAction, dModel, 3)
        val actionProbs = softmax(actionLogits)

        val scalars = linearForward(finalHidden, wScalar, bScalar, dModel, 4)
        val expectedRet = scalars[0]
        val mfe = softplus(scalars[1])
        val mae = softplus(scalars[2])
        val confidence = sigmoid(scalars[3])

        val regimeLogits = linearForward(finalHidden, wRegime, bRegime, dModel, 4)
        val regimeProbs = softmax(regimeLogits)

        return ForwardCache(
            inputs = standardized,
            encPreAct = encPreAct,
            encAct = encAct,
            encLnMean = encLnMean,
            encLnInvStd = encLnInvStd,
            encOut = encOut,
            blockCaches = blockCaches,
            finalHidden = finalHidden,
            actionProbs = actionProbs,
            expectedReturn = expectedRet,
            mfe = mfe,
            mae = mae,
            regimeProbs = regimeProbs,
            confidence = confidence
        )
    }

    /**
     * Multi-epoch chronological + walk-forward training on historical candles using Adam,
     * analytical backpropagation, gradient clipping, LR scheduling, early stopping,
     * and optional interruptible pause flag.
     */
    fun trainOnHistory(
        featureMatrix: CausalFeatureMatrix,
        candles: List<Candle>,
        config: TrainingConfig,
        pauseFlag: AtomicBoolean = AtomicBoolean(false),
        onEpochProgress: ((EpochTelemetry) -> Unit)? = null,
        extraHardSamples: List<TrainingSample> = emptyList()
    ): TrainingOutcome {
        val allSamples = buildCausalSamples(featureMatrix, candles, config.forwardHorizonBars)
        if (allSamples.size < 16) {
            return TrainingOutcome(
                epochsCompleted = 0,
                pausedEarly = false,
                stoppedByEarlyStopping = false,
                finalTrainLoss = 0.0,
                finalValLoss = 0.0,
                bestValLoss = bestValLoss,
                valAccuracyPct = 0.0,
                walkForwardScore = 0.0,
                history = emptyList(),
                promotedCandidate = false
            )
        }

        val splitIdx = (allSamples.size * config.trainSplitRatio).toInt().coerceIn(8, allSamples.size - 4)
        val trainSamples = (allSamples.subList(0, splitIdx) + extraHardSamples).toMutableList()
        val valSamples = allSamples.subList(splitIdx, allSamples.size)

        if (!config.resumeFromCurrentState || adamStep == 0) {
            fitStandardizer(featureMatrix.features, splitIdx + arch.seqLen)
            currentEpoch = 0
            adamStep = 0
            bestValLoss = Double.POSITIVE_INFINITY
            adamM = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }
            adamV = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }
        }

        val rng = Random(1337L + currentEpoch)
        val history = mutableListOf<EpochTelemetry>()
        var bestSnapshot = cloneWeights()
        var epochsWithoutImprove = 0
        var pausedEarly = false
        var stoppedEarly = false

        val startEpoch = currentEpoch
        val targetEndEpoch = startEpoch + config.epochs
        val grads = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }

        for (ep in (startEpoch + 1)..targetEndEpoch) {
            if (pauseFlag.get()) {
                pausedEarly = true
                break
            }

            // Cosine-like decaying LR
            val progress = (ep - startEpoch).toDouble() / config.epochs.coerceAtLeast(1)
            currentLr = config.initialLearningRate * (0.25 + 0.75 * (1.0 - progress * 0.7))

            // Mini-batch stochastic order strictly WITHIN the chronological training split
            val batchOrder = trainSamples.indices.shuffled(rng)
            val batchSize = config.batchSize.coerceIn(2, 64)
            var epochLossSum = 0.0

            var bStart = 0
            while (bStart < batchOrder.size) {
                if (pauseFlag.get()) {
                    pausedEarly = true
                    break
                }
                val bEnd = min(bStart + batchSize, batchOrder.size)
                val actualBatch = (bEnd - bStart).coerceAtLeast(1)
                grads.forEach { it.fill(0.0) }

                for (k in bStart until bEnd) {
                    val sample = trainSamples[batchOrder[k]]
                    val window = sliceWindow(featureMatrix.features, sample.seqStartIdx)
                    val loss = accumulateSampleGradients(window, sample, grads, rng)
                    epochLossSum += loss
                }

                // Average batch gradients + global L2 norm clip + Adam step
                val invB = 1.0 / actualBatch
                for (slot in grads) {
                    for (i in slot.indices) slot[i] *= invB
                }
                clipGlobalGradNorm(grads, config.gradClipNorm)
                applyAdamUpdate(grads, currentLr)
                bStart = bEnd
            }

            if (pausedEarly) break

            val trainLoss = epochLossSum / trainSamples.size.coerceAtLeast(1)
            val (valLoss, valAcc) = evaluateSplit(featureMatrix.features, valSamples)
            currentEpoch = ep
            lastTrainLoss = trainLoss
            lastValLoss = valLoss
            lastValAccuracyPct = valAcc

            val telemetry = EpochTelemetry(
                epoch = ep,
                trainLoss = trainLoss,
                valLoss = valLoss,
                valDirectionalAccuracyPct = valAcc,
                learningRate = currentLr
            )
            history.add(telemetry)
            onEpochProgress?.invoke(telemetry)

            if (valLoss < bestValLoss - 1e-4) {
                bestValLoss = valLoss
                bestSnapshot = cloneWeights()
                epochsWithoutImprove = 0
            } else {
                epochsWithoutImprove++
                if (epochsWithoutImprove >= config.earlyStoppingPatience) {
                    stoppedEarly = true
                    restoreWeights(bestSnapshot)
                    break
                }
            }
        }

        if (bestSnapshot.isNotEmpty() && lastValLoss > bestValLoss) {
            restoreWeights(bestSnapshot)
        }

        val wfScore = evaluateWalkForward(featureMatrix.features, allSamples, config.walkForwardFolds)
        return TrainingOutcome(
            epochsCompleted = history.size,
            pausedEarly = pausedEarly,
            stoppedByEarlyStopping = stoppedEarly,
            finalTrainLoss = lastTrainLoss,
            finalValLoss = lastValLoss,
            bestValLoss = bestValLoss,
            valAccuracyPct = lastValAccuracyPct,
            walkForwardScore = wfScore,
            history = history,
            promotedCandidate = !pausedEarly && lastValAccuracyPct >= 34.0
        )
    }

    /**
     * Episode-driven simulation & training loop:
     * Replays `config.episodeCount` historical episodes of `config.episodeLengthBars` candles bar-by-bar,
     * simulates live trade entries/SL/TP/Trailing Stops with the Neural Net predictions, emits every
     * live frame to the open candlestick chart at user-controlled speed, and runs `config.epochsPerEpisode`
     * backpropagation + Adam gradient updates after each episode.
     */
    suspend fun trainEpisodesWithSimulation(
        featureMatrix: CausalFeatureMatrix,
        candles: List<Candle>,
        config: TrainingConfig,
        mt5Config: Mt5BacktestConfig = Mt5BacktestConfig(),
        pauseFlag: AtomicBoolean = AtomicBoolean(false),
        stepDelayMsProvider: () -> Long = { config.simulationStepDelayMs },
        onSimFrame: (TrainingSimFrame) -> Unit = {},
        onEpochProgress: ((EpochTelemetry) -> Unit)? = null,
        extraHardSamples: List<TrainingSample> = emptyList()
    ): TrainingOutcome {
        val allSamples = buildCausalSamples(featureMatrix, candles, config.forwardHorizonBars)
        if (allSamples.size < 16) {
            return TrainingOutcome(0, false, false, 0.0, 0.0, bestValLoss, 0.0, 0.0, emptyList(), false)
        }

        val splitIdx = (allSamples.size * config.trainSplitRatio).toInt().coerceIn(8, allSamples.size - 4)
        val trainSamplesAll = allSamples.subList(0, splitIdx)
        val valSamples = allSamples.subList(splitIdx, allSamples.size)

        if (!config.resumeFromCurrentState || adamStep == 0) {
            fitStandardizer(featureMatrix.features, splitIdx + arch.seqLen)
            currentEpoch = 0
            adamStep = 0
            bestValLoss = Double.POSITIVE_INFINITY
            adamM = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }
            adamV = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }
        }

        val trainBarLimit = (allSamples[splitIdx - 1].seqStartIdx + arch.seqLen).coerceIn(arch.seqLen + 5, candles.lastIndex)
        val minStartBar = arch.seqLen
        val maxEpLen = (trainBarLimit - minStartBar).coerceAtLeast(15)
        val epLen = config.episodeLengthBars.coerceIn(15, maxEpLen)
        val totalEpisodes = config.episodeCount.coerceIn(1, 200)
        val epochsPerEp = config.epochsPerEpisode.coerceIn(1, 50)
        val batchSize = config.batchSize.coerceIn(2, 64)

        val rng = Random(1337L + currentEpoch)
        val history = mutableListOf<EpochTelemetry>()
        var bestSnapshot = cloneWeights()
        var pausedEarly = false
        val grads = Array(paramSlots.size) { DoubleArray(paramSlots[it].size) }

        val spanAvail = (trainBarLimit - minStartBar - epLen).coerceAtLeast(0)

        for (epIdx in 1..totalEpisodes) {
            if (pauseFlag.get()) {
                pausedEarly = true
                break
            }

            // Advance episode start across training candles deterministically
            val epStart = if (totalEpisodes <= 1 || spanAvail == 0) {
                minStartBar
            } else {
                minStartBar + ((epIdx - 1) * spanAvail / (totalEpisodes - 1).coerceAtLeast(1))
            }
            val epEnd = (epStart + epLen - 1).coerceAtMost(candles.lastIndex)

            // Replay episode bar-by-bar with live trade simulation & chart frame updates
            var eq = mt5Config.initialDeposit
            var active: SimActiveTrade? = null
            val closedInEp = mutableListOf<SimClosedTrade>()
            var wins = 0
            var losses = 0

            for (bar in epStart..epEnd) {
                if (pauseFlag.get()) {
                    pausedEarly = true
                    break
                }
                val barCandle = candles[bar]
                val atr = featureMatrix.atrSeries[bar].coerceAtLeast(barCandle.close * 0.0005)

                // Evaluate active trade SL / TP / Trailing Stop
                val curOpen = active
                if (curOpen != null) {
                    var updatedSl = curOpen.stopLoss
                    if (mt5Config.trailingStopAtrMultiplier > 0.0) {
                        val trailDist = atr * mt5Config.trailingStopAtrMultiplier
                        if (curOpen.direction == TradeDirection.BUY && barCandle.close > curOpen.entryPrice) {
                            updatedSl = max(updatedSl, barCandle.close - trailDist)
                        } else if (curOpen.direction == TradeDirection.SELL && barCandle.close < curOpen.entryPrice) {
                            updatedSl = min(updatedSl, barCandle.close + trailDist)
                        }
                    }

                    val hitSl = (curOpen.direction == TradeDirection.BUY && barCandle.low <= updatedSl) ||
                        (curOpen.direction == TradeDirection.SELL && barCandle.high >= updatedSl)
                    val hitTp = (curOpen.direction == TradeDirection.BUY && barCandle.high >= curOpen.takeProfit) ||
                        (curOpen.direction == TradeDirection.SELL && barCandle.low <= curOpen.takeProfit)

                    if (hitSl || hitTp) {
                        val exitPx = if (hitSl) updatedSl else curOpen.takeProfit
                        val exitReason = when {
                            hitTp -> TradeExitReason.TAKE_PROFIT
                            updatedSl != curOpen.stopLoss -> TradeExitReason.TRAILING_STOP
                            else -> TradeExitReason.STOP_LOSS
                        }
                        val sign = if (curOpen.direction == TradeDirection.BUY) 1.0 else -1.0
                        val net = sign * (exitPx - curOpen.entryPrice) * curOpen.lots * mt5Config.contractSize -
                            mt5Config.spreadPoints * curOpen.lots
                        eq = (eq + net).coerceAtLeast(0.0)
                        if (net >= 0.0) wins++ else losses++
                        closedInEp.add(
                            SimClosedTrade(
                                direction = curOpen.direction,
                                entryBarIdx = curOpen.entryBarIdx,
                                exitBarIdx = bar,
                                entryPrice = curOpen.entryPrice,
                                exitPrice = exitPx,
                                netProfit = net,
                                exitReason = exitReason
                            )
                        )
                        active = null
                    } else {
                        val sign = if (curOpen.direction == TradeDirection.BUY) 1.0 else -1.0
                        val unrl = sign * (barCandle.close - curOpen.entryPrice) * curOpen.lots * mt5Config.contractSize
                        active = curOpen.copy(stopLoss = updatedSl, unrealisedPnl = unrl)
                    }
                }

                // Causal NN forward prediction at `bar`
                val winStart = (bar - arch.seqLen + 1).coerceAtLeast(0)
                val window = sliceWindow(featureMatrix.features, winStart)
                val pred = predict(window)

                // Open simulated trade if flat and NN edge exceeds threshold
                if (active == null && eq > 25.0) {
                    val edge = pred.buyProb - pred.sellProb
                    val slDist = (atr * mt5Config.slAtrMultiplier).coerceAtLeast(1e-5)
                    val tpDist = (atr * mt5Config.tpAtrMultiplier).coerceAtLeast(1e-5)
                    if (edge > 0.14 && pred.noTradeProb < 0.55) {
                        val lots = Mt5FormulaEngine.calculateRiskBasedLotSize(
                            eq, mt5Config.riskPercent, barCandle.close, barCandle.close - slDist,
                            mt5Config.contractSize, mt5Config.leverage, mt5Config.minLot, mt5Config.maxLot, mt5Config.lotStep
                        )
                        active = SimActiveTrade(
                            direction = TradeDirection.BUY,
                            entryBarIdx = bar,
                            entryPrice = barCandle.close + mt5Config.spreadPoints * 0.5,
                            stopLoss = barCandle.close - slDist,
                            takeProfit = barCandle.close + tpDist,
                            lots = lots,
                            unrealisedPnl = 0.0
                        )
                    } else if (edge < -0.14 && pred.noTradeProb < 0.55) {
                        val lots = Mt5FormulaEngine.calculateRiskBasedLotSize(
                            eq, mt5Config.riskPercent, barCandle.close, barCandle.close + slDist,
                            mt5Config.contractSize, mt5Config.leverage, mt5Config.minLot, mt5Config.maxLot, mt5Config.lotStep
                        )
                        active = SimActiveTrade(
                            direction = TradeDirection.SELL,
                            entryBarIdx = bar,
                            entryPrice = barCandle.close - mt5Config.spreadPoints * 0.5,
                            stopLoss = barCandle.close + slDist,
                            takeProfit = barCandle.close - tpDist,
                            lots = lots,
                            unrealisedPnl = 0.0
                        )
                    }
                }

                val liveEq = eq + (active?.unrealisedPnl ?: 0.0)
                onSimFrame(
                    TrainingSimFrame(
                        episodeIndex = epIdx,
                        totalEpisodes = totalEpisodes,
                        barInEpisode = bar - epStart + 1,
                        episodeLength = (epEnd - epStart + 1),
                        episodeStartBar = epStart,
                        currentBarIdx = bar,
                        currentPrediction = pred,
                        activeTrade = active,
                        recentClosedTrades = closedInEp.takeLast(12),
                        episodeEquity = liveEq,
                        initialEpisodeEquity = mt5Config.initialDeposit,
                        episodeWins = wins,
                        episodeLosses = losses,
                        trainLoss = lastTrainLoss,
                        valLoss = lastValLoss,
                        valAccuracyPct = lastValAccuracyPct,
                        isLiveRunning = true
                    )
                )

                val delayMs = stepDelayMsProvider().coerceIn(0L, 2000L)
                if (delayMs > 0L) {
                    kotlinx.coroutines.delay(delayMs)
                } else if ((bar - epStart) % 4 == 0) {
                    kotlinx.coroutines.yield()
                }
            }

            if (pausedEarly) break

            // Episode Gradient Training: samples falling inside this episode + mined error samples
            val epSamples = trainSamplesAll.filter { s ->
                val endBar = s.seqStartIdx + arch.seqLen - 1
                endBar in epStart..epEnd
            }.ifEmpty { trainSamplesAll } + extraHardSamples

            val totalGradientSteps = (totalEpisodes * epochsPerEp).coerceAtLeast(1)
            for (localEp in 1..epochsPerEp) {
                if (pauseFlag.get()) {
                    pausedEarly = true
                    break
                }
                val stepProgress = ((epIdx - 1) * epochsPerEp + localEp).toDouble() / totalGradientSteps
                currentLr = config.initialLearningRate * (0.25 + 0.75 * (1.0 - stepProgress * 0.7))

                val batchOrder = epSamples.indices.shuffled(rng)
                var epochLossSum = 0.0
                var bStart = 0
                while (bStart < batchOrder.size) {
                    if (pauseFlag.get()) {
                        pausedEarly = true
                        break
                    }
                    val bEnd = min(bStart + batchSize, batchOrder.size)
                    val actualBatch = (bEnd - bStart).coerceAtLeast(1)
                    grads.forEach { it.fill(0.0) }
                    for (k in bStart until bEnd) {
                        val sample = epSamples[batchOrder[k]]
                        val window = sliceWindow(featureMatrix.features, sample.seqStartIdx)
                        epochLossSum += accumulateSampleGradients(window, sample, grads, rng)
                    }
                    val invB = 1.0 / actualBatch
                    for (slot in grads) for (i in slot.indices) slot[i] *= invB
                    clipGlobalGradNorm(grads, config.gradClipNorm)
                    applyAdamUpdate(grads, currentLr)
                    bStart = bEnd
                }
                if (pausedEarly) break

                val trainLoss = epochLossSum / epSamples.size.coerceAtLeast(1)
                val (valLoss, valAcc) = evaluateSplit(featureMatrix.features, valSamples)
                currentEpoch++
                lastTrainLoss = trainLoss
                lastValLoss = valLoss
                lastValAccuracyPct = valAcc

                if (valLoss < bestValLoss - 1e-4) {
                    bestValLoss = valLoss
                    bestSnapshot = cloneWeights()
                }

                val telemetry = EpochTelemetry(
                    epoch = currentEpoch,
                    trainLoss = trainLoss,
                    valLoss = valLoss,
                    valDirectionalAccuracyPct = valAcc,
                    learningRate = currentLr,
                    episodeIndex = epIdx
                )
                history.add(telemetry)
                onEpochProgress?.invoke(telemetry)
            }
        }

        if (bestSnapshot.isNotEmpty() && lastValLoss > bestValLoss && !pausedEarly) {
            restoreWeights(bestSnapshot)
        }

        val wfScore = evaluateWalkForward(featureMatrix.features, allSamples, config.walkForwardFolds)
        return TrainingOutcome(
            epochsCompleted = history.size,
            pausedEarly = pausedEarly,
            stoppedByEarlyStopping = false,
            finalTrainLoss = lastTrainLoss,
            finalValLoss = lastValLoss,
            bestValLoss = bestValLoss,
            valAccuracyPct = lastValAccuracyPct,
            walkForwardScore = wfScore,
            history = history,
            promotedCandidate = !pausedEarly && lastValAccuracyPct >= 34.0
        )
    }

    /**
     * Error Mining: Finds losing or high-adverse-excursion trades from a completed backtest
     * and creates focused corrective training samples without touching out-of-sample future data.
     */
    fun mineHardExamplesFromBacktest(
        candles: List<Candle>,
        featureMatrix: CausalFeatureMatrix,
        report: Mt5BacktestReport,
        maxIdxExclusive: Int
    ): List<TrainingSample> {
        val hard = mutableListOf<TrainingSample>()
        val epochToIdx = candles.indices.associateBy { candles[it].epoch }
        val maxStart = (maxIdxExclusive - arch.seqLen).coerceAtLeast(0)
        for (trade in report.trades) {
            if (trade.netProfit >= 0.0) continue
            val entryIdx = epochToIdx[trade.entryEpoch] ?: continue
            val seqStart = entryIdx - arch.seqLen + 1
            if (seqStart < 0 || seqStart >= maxStart) continue
            val regimeIdx = featureMatrix.regimes[entryIdx].ordinal
            // Losing trade teaches the model higher NO_TRADE probability and larger MAE estimate
            hard.add(
                TrainingSample(
                    seqStartIdx = seqStart,
                    targetActionClass = 2, // NO_TRADE discipline on false signals
                    targetReturn = -0.35,
                    targetMfe = 0.25,
                    targetMae = 1.25,
                    targetRegimeClass = regimeIdx,
                    targetConfidence = 0.20,
                    sampleWeight = 1.65
                )
            )
        }
        return hard.take(24)
    }

    private fun accumulateSampleGradients(
        rawWindow: Array<DoubleArray>,
        sample: TrainingSample,
        grads: Array<DoubleArray>,
        rng: Random
    ): Double {
        val fwd = forward(rawWindow, training = true, rng = rng)
        val tLen = rawWindow.size
        val dModel = arch.dModel
        val w = sample.sampleWeight

        // 1. Multi-task Loss:
        // - CrossEntropy on Action (buy/sell/no_trade)
        val targetAct = sample.targetActionClass.coerceIn(0, 2)
        val actionLoss = -ln(fwd.actionProbs[targetAct].coerceAtLeast(1e-8))
        val dActionLogits = DoubleArray(3) { c ->
            w * (fwd.actionProbs[c] - if (c == targetAct) 1.0 else 0.0)
        }

        // - Huber-style MSE on Expected Return, MFE, MAE, Confidence
        val errRet = (fwd.expectedReturn - sample.targetReturn).coerceIn(-3.0, 3.0)
        val errMfe = (fwd.mfe - sample.targetMfe).coerceIn(-3.0, 3.0)
        val errMae = (fwd.mae - sample.targetMae).coerceIn(-3.0, 3.0)
        val errConf = fwd.confidence - sample.targetConfidence

        val scalarLoss = 0.35 * (errRet * errRet + errMfe * errMfe + errMae * errMae + errConf * errConf)
        val sigPrimeConf = fwd.confidence * (1.0 - fwd.confidence)
        val mfePrime = sigmoid(linearScalarSingle(fwd.finalHidden, 1))
        val maePrime = sigmoid(linearScalarSingle(fwd.finalHidden, 2))
        val dScalars = doubleArrayOf(
            w * 0.45 * errRet,
            w * 0.35 * errMfe * mfePrime,
            w * 0.35 * errMae * maePrime,
            w * 0.35 * errConf * sigPrimeConf
        )

        // - CrossEntropy on Market Regime
        val targetReg = sample.targetRegimeClass.coerceIn(0, 3)
        val regLoss = 0.25 * (-ln(fwd.regimeProbs[targetReg].coerceAtLeast(1e-8)))
        val dRegimeLogits = DoubleArray(4) { c ->
            w * 0.25 * (fwd.regimeProbs[c] - if (c == targetReg) 1.0 else 0.0)
        }

        val totalLoss = w * (actionLoss + scalarLoss + regLoss)

        // Backprop output heads -> dHidden
        val dHidden = DoubleArray(dModel)
        val wActSlot = paramIndexOf(wAction)
        val bActSlot = paramIndexOf(bAction)
        val wScSlot = paramIndexOf(wScalar)
        val bScSlot = paramIndexOf(bScalar)
        val wRegSlot = paramIndexOf(wRegime)
        val bRegSlot = paramIndexOf(bRegime)

        linearBackward(fwd.finalHidden, dActionLogits, wAction, dModel, 3, dHidden, grads[wActSlot], grads[bActSlot])
        linearBackward(fwd.finalHidden, dScalars, wScalar, dModel, 4, dHidden, grads[wScSlot], grads[bScSlot])
        linearBackward(fwd.finalHidden, dRegimeLogits, wRegime, dModel, 4, dHidden, grads[wRegSlot], grads[bRegSlot])

        // Backprop Transformer Blocks in reverse order
        var dSeq = Array(tLen) { DoubleArray(dModel) }
        dSeq[tLen - 1] = dHidden

        val numHeads = arch.numHeads.coerceAtLeast(1)
        val dHead = arch.dHead
        val attnScale = 1.0 / sqrt(dHead.toDouble())

        for (bIdx in blocks.indices.reversed()) {
            val blk = blocks[bIdx]
            val bc = fwd.blockCaches[bIdx]
            val dOut = dSeq

            // 1. LN2 backward
            val dAfterFfn = Array(tLen) { DoubleArray(dModel) }
            val gLn2G = grads[paramIndexOf(blk.ln2Gamma)]
            val gLn2B = grads[paramIndexOf(blk.ln2Beta)]
            for (t in 0 until tLen) {
                layerNormBackward(
                    dOut[t], bc.afterFfnPreLn[t], blk.ln2Gamma, bc.ln2Mean[t], bc.ln2InvStd[t],
                    dAfterFfn[t], gLn2G, gLn2B
                )
            }

            // 2. Residual + FFN2 backward
            val dLn1Out = Array(tLen) { t -> dAfterFfn[t].copyOf() }
            val dFfnAct = Array(tLen) { DoubleArray(arch.ffnDim) }
            val gFfn2W = grads[paramIndexOf(blk.wFfn2)]
            val gFfn2B = grads[paramIndexOf(blk.bFfn2)]
            for (t in 0 until tLen) {
                linearBackward(bc.ffnAct[t], dAfterFfn[t], blk.wFfn2, arch.ffnDim, dModel, dFfnAct[t], gFfn2W, gFfn2B)
            }

            // 3. GELU + FFN1 backward
            val gFfn1W = grads[paramIndexOf(blk.wFfn1)]
            val gFfn1B = grads[paramIndexOf(blk.bFfn1)]
            for (t in 0 until tLen) {
                val dPre = DoubleArray(arch.ffnDim) { d -> dFfnAct[t][d] * geluDeriv(bc.ffnPreAct[t][d]) }
                linearBackward(bc.ln1Out[t], dPre, blk.wFfn1, dModel, arch.ffnDim, dLn1Out[t], gFfn1W, gFfn1B)
            }

            // 4. LN1 backward
            val dAfterAttn = Array(tLen) { DoubleArray(dModel) }
            val gLn1G = grads[paramIndexOf(blk.ln1Gamma)]
            val gLn1B = grads[paramIndexOf(blk.ln1Beta)]
            for (t in 0 until tLen) {
                layerNormBackward(
                    dLn1Out[t], bc.afterAttnPreLn[t], blk.ln1Gamma, bc.ln1Mean[t], bc.ln1InvStd[t],
                    dAfterAttn[t], gLn1G, gLn1B
                )
            }

            // 5. Residual + W_O backward -> dAttnConcat
            val dIn = Array(tLen) { t -> dAfterAttn[t].copyOf() }
            val dAttnConcat = Array(tLen) { DoubleArray(dModel) }
            val gWo = grads[paramIndexOf(blk.wo)]
            for (t in 0 until tLen) {
                linearNoBiasBackward(bc.attnConcat[t], dAfterAttn[t], blk.wo, dModel, dModel, dAttnConcat[t], gWo)
            }

            // 6. Causal Self-Attention Q, K, V backward
            val dQ = Array(tLen) { DoubleArray(dModel) }
            val dK = Array(tLen) { DoubleArray(dModel) }
            val dV = Array(tLen) { DoubleArray(dModel) }

            for (h in 0 until numHeads) {
                val hOff = h * dHead
                val hEnd = min(hOff + dHead, dModel)
                for (i in 0 until tLen) {
                    val dWeights = DoubleArray(i + 1)
                    var dotDwW = 0.0
                    for (j in 0..i) {
                        val wIj = bc.attnWeights[h][i][j]
                        var dw = 0.0
                        for (d in hOff until hEnd) {
                            val dOutC = dAttnConcat[i][d]
                            dw += dOutC * bc.v[j][d]
                            dV[j][d] += wIj * dOutC
                        }
                        dWeights[j] = dw
                        dotDwW += dw * wIj
                    }
                    // Softmax backward for row i
                    for (j in 0..i) {
                        val wIj = bc.attnWeights[h][i][j]
                        val dScore = wIj * (dWeights[j] - dotDwW) * attnScale
                        for (d in hOff until hEnd) {
                            dQ[i][d] += dScore * bc.k[j][d]
                            dK[j][d] += dScore * bc.q[i][d]
                        }
                    }
                }
            }

            val gWq = grads[paramIndexOf(blk.wq)]
            val gWk = grads[paramIndexOf(blk.wk)]
            val gWv = grads[paramIndexOf(blk.wv)]
            for (t in 0 until tLen) {
                linearNoBiasBackward(bc.xIn[t], dQ[t], blk.wq, dModel, dModel, dIn[t], gWq)
                linearNoBiasBackward(bc.xIn[t], dK[t], blk.wk, dModel, dModel, dIn[t], gWk)
                linearNoBiasBackward(bc.xIn[t], dV[t], blk.wv, dModel, dModel, dIn[t], gWv)
            }

            dSeq = dIn
        }

        // Backprop Input Encoder & Positional Embedding
        val gPos = grads[paramIndexOf(posEnc)]
        val gEncLnG = grads[paramIndexOf(encLnGamma)]
        val gEncLnB = grads[paramIndexOf(encLnBeta)]
        val gWEnc = grads[paramIndexOf(wEnc)]
        val gBEnc = grads[paramIndexOf(bEnc)]
        val dUnusedIn = DoubleArray(arch.inputDim)

        for (t in 0 until tLen) {
            val posIdx = (arch.seqLen - tLen + t).coerceIn(0, arch.seqLen - 1)
            for (d in 0 until dModel) {
                gPos[posIdx * dModel + d] += dSeq[t][d]
            }
            val dEncAct = DoubleArray(dModel)
            layerNormBackward(dSeq[t], fwd.encAct[t], encLnGamma, fwd.encLnMean[t], fwd.encLnInvStd[t], dEncAct, gEncLnG, gEncLnB)
            val dEncPre = DoubleArray(dModel) { d -> dEncAct[d] * geluDeriv(fwd.encPreAct[t][d]) }
            linearBackward(fwd.inputs[t], dEncPre, wEnc, arch.inputDim, dModel, dUnusedIn, gWEnc, gBEnc)
        }

        return totalLoss
    }

    private fun linearScalarSingle(hidden: DoubleArray, colIdx: Int): Double {
        var sum = bScalar[colIdx]
        for (r in 0 until arch.dModel) {
            sum += hidden[r] * wScalar[r * 4 + colIdx]
        }
        return sum
    }

    private fun applyAdamUpdate(grads: Array<DoubleArray>, lr: Double) {
        adamStep++
        val beta1 = 0.9
        val beta2 = 0.999
        val eps = 1e-8
        val b1Corr = 1.0 - Math.pow(beta1, adamStep.toDouble())
        val b2Corr = 1.0 - Math.pow(beta2, adamStep.toDouble())
        val stepLr = lr * sqrt(b2Corr) / b1Corr.coerceAtLeast(1e-8)

        for (sIdx in paramSlots.indices) {
            val p = paramSlots[sIdx]
            val g = grads[sIdx]
            val m = adamM[sIdx]
            val v = adamV[sIdx]
            for (i in p.indices) {
                val gi = g[i]
                val mi = beta1 * m[i] + (1.0 - beta1) * gi
                val vi = beta2 * v[i] + (1.0 - beta2) * gi * gi
                m[i] = mi
                v[i] = vi
                p[i] -= stepLr * mi / (sqrt(vi) + eps)
            }
        }
    }

    private fun clipGlobalGradNorm(grads: Array<DoubleArray>, maxNorm: Double) {
        var sqNorm = 0.0
        for (slot in grads) {
            for (v in slot) sqNorm += v * v
        }
        val norm = sqrt(sqNorm)
        if (norm > maxNorm && norm > 1e-8) {
            val scale = maxNorm / norm
            for (slot in grads) {
                for (i in slot.indices) slot[i] *= scale
            }
        }
    }

    private fun evaluateSplit(
        features: Array<DoubleArray>,
        samples: List<TrainingSample>
    ): Pair<Double, Double> {
        if (samples.isEmpty()) return 0.0 to 0.0
        var lossSum = 0.0
        var correct = 0
        for (sample in samples) {
            val win = sliceWindow(features, sample.seqStartIdx)
            val fwd = forward(win, training = false, rng = null)
            val tAct = sample.targetActionClass.coerceIn(0, 2)
            lossSum += -ln(fwd.actionProbs[tAct].coerceAtLeast(1e-8))
            val predCls = fwd.actionProbs.indices.maxByOrNull { fwd.actionProbs[it] } ?: 2
            if (predCls == tAct) correct++
        }
        return (lossSum / samples.size) to (correct * 100.0 / samples.size)
    }

    private fun evaluateWalkForward(
        features: Array<DoubleArray>,
        allSamples: List<TrainingSample>,
        folds: Int
    ): Double {
        if (allSamples.size < 20 || folds <= 0) return lastValAccuracyPct
        val chunkSize = (allSamples.size / (folds + 1)).coerceAtLeast(4)
        var accSum = 0.0
        var count = 0
        for (f in 1..folds) {
            val start = (f * chunkSize).coerceAtMost(allSamples.size - 1)
            val end = min(start + chunkSize, allSamples.size)
            if (end > start) {
                val (_, acc) = evaluateSplit(features, allSamples.subList(start, end))
                accSum += acc
                count++
            }
        }
        return if (count > 0) accSum / count else lastValAccuracyPct
    }

    private fun buildCausalSamples(
        matrix: CausalFeatureMatrix,
        candles: List<Candle>,
        horizon: Int
    ): List<TrainingSample> {
        val samples = mutableListOf<TrainingSample>()
        val seq = arch.seqLen
        val h = horizon.coerceIn(2, 16)
        val maxBar = candles.size - h - 1
        if (maxBar < seq + 2) return samples

        for (t in (seq - 1)..maxBar) {
            val entry = candles[t].close.coerceAtLeast(1e-6)
            val atr = matrix.atrSeries[t].coerceAtLeast(entry * 0.0005)
            var maxUp = 0.0
            var maxDn = 0.0
            for (k in 1..h) {
                val futureBar = candles[t + k]
                maxUp = max(maxUp, futureBar.high - entry)
                maxDn = max(maxDn, entry - futureBar.low)
            }
            val netMoveAtr = (candles[t + h].close - entry) / atr
            val mfeBuy = maxUp / atr
            val maeBuy = maxDn / atr
            val cls = when {
                netMoveAtr > 0.35 -> 0 // BUY
                netMoveAtr < -0.35 -> 1 // SELL
                else -> 2 // NO_TRADE
            }
            val mfeTarget = if (cls == 1) maeBuy else mfeBuy
            val maeTarget = if (cls == 1) mfeBuy else maeBuy
            val confTarget = (abs(netMoveAtr) / 2.2).coerceIn(0.15, 0.95)

            samples.add(
                TrainingSample(
                    seqStartIdx = t - seq + 1,
                    targetActionClass = cls,
                    targetReturn = netMoveAtr.coerceIn(-3.0, 3.0),
                    targetMfe = mfeTarget.coerceIn(0.0, 5.0),
                    targetMae = maeTarget.coerceIn(0.0, 5.0),
                    targetRegimeClass = matrix.regimes[t].ordinal,
                    targetConfidence = confTarget
                )
            )
        }
        return samples
    }

    private fun sliceWindow(features: Array<DoubleArray>, startIdx: Int): Array<DoubleArray> {
        val len = arch.seqLen
        return Array(len) { offset ->
            val idx = (startIdx + offset).coerceIn(0, features.lastIndex)
            features[idx]
        }
    }

    private fun fitStandardizer(features: Array<DoubleArray>, count: Int) {
        val limit = count.coerceIn(1, features.size)
        val dim = arch.inputDim
        val mean = DoubleArray(dim)
        val std = DoubleArray(dim)
        for (i in 0 until limit) {
            for (f in 0 until dim) mean[f] += features[i][f]
        }
        for (f in 0 until dim) mean[f] /= limit
        for (i in 0 until limit) {
            for (f in 0 until dim) {
                val d = features[i][f] - mean[f]
                std[f] += d * d
            }
        }
        for (f in 0 until dim) {
            std[f] = sqrt(std[f] / limit).coerceAtLeast(0.05)
        }
        featureMean = mean
        featureStd = std
    }

    private fun paramIndexOf(target: DoubleArray): Int {
        for (i in paramSlots.indices) {
            if (paramSlots[i] === target) return i
        }
        return 0
    }

    companion object {
        private fun initMatrix(rows: Int, cols: Int, rng: Random, scale: Double? = null): DoubleArray {
            val s = scale ?: sqrt(2.0 / (rows + cols).coerceAtLeast(1))
            return DoubleArray(rows * cols) { (rng.nextDouble() * 2.0 - 1.0) * s }
        }

        private fun linearForward(x: DoubleArray, w: DoubleArray, b: DoubleArray, inDim: Int, outDim: Int): DoubleArray {
            val out = DoubleArray(outDim)
            for (c in 0 until outDim) {
                var sum = b[c]
                for (r in 0 until inDim) {
                    sum += x[r] * w[r * outDim + c]
                }
                out[c] = sum
            }
            return out
        }

        private fun linearNoBiasForward(x: DoubleArray, w: DoubleArray, inDim: Int, outDim: Int): DoubleArray {
            val out = DoubleArray(outDim)
            for (c in 0 until outDim) {
                var sum = 0.0
                for (r in 0 until inDim) {
                    sum += x[r] * w[r * outDim + c]
                }
                out[c] = sum
            }
            return out
        }

        private fun linearBackward(
            x: DoubleArray,
            dOut: DoubleArray,
            w: DoubleArray,
            inDim: Int,
            outDim: Int,
            dInAccum: DoubleArray,
            gWAccum: DoubleArray,
            gBAccum: DoubleArray
        ) {
            for (c in 0 until outDim) {
                val dy = dOut[c]
                gBAccum[c] += dy
                for (r in 0 until inDim) {
                    val idx = r * outDim + c
                    gWAccum[idx] += x[r] * dy
                    dInAccum[r] += w[idx] * dy
                }
            }
        }

        private fun linearNoBiasBackward(
            x: DoubleArray,
            dOut: DoubleArray,
            w: DoubleArray,
            inDim: Int,
            outDim: Int,
            dInAccum: DoubleArray,
            gWAccum: DoubleArray
        ) {
            for (c in 0 until outDim) {
                val dy = dOut[c]
                for (r in 0 until inDim) {
                    val idx = r * outDim + c
                    gWAccum[idx] += x[r] * dy
                    dInAccum[r] += w[idx] * dy
                }
            }
        }

        private fun layerNormForward(
            x: DoubleArray,
            gamma: DoubleArray,
            beta: DoubleArray,
            tIdx: Int,
            meanOut: DoubleArray,
            invStdOut: DoubleArray
        ): DoubleArray {
            val d = x.size
            var mean = 0.0
            for (v in x) mean += v
            mean /= d
            var varSum = 0.0
            for (v in x) {
                val diff = v - mean
                varSum += diff * diff
            }
            val invStd = 1.0 / sqrt((varSum / d) + 1e-5)
            meanOut[tIdx] = mean
            invStdOut[tIdx] = invStd
            return DoubleArray(d) { i -> ((x[i] - mean) * invStd) * gamma[i] + beta[i] }
        }

        private fun layerNormBackward(
            dOut: DoubleArray,
            x: DoubleArray,
            gamma: DoubleArray,
            mean: Double,
            invStd: Double,
            dInAccum: DoubleArray,
            gGammaAccum: DoubleArray,
            gBetaAccum: DoubleArray
        ) {
            val d = x.size
            var sumDxHat = 0.0
            var sumDxHatXHat = 0.0
            val dxHat = DoubleArray(d)
            val xHat = DoubleArray(d)
            for (i in 0 until d) {
                val xh = (x[i] - mean) * invStd
                xHat[i] = xh
                gBetaAccum[i] += dOut[i]
                gGammaAccum[i] += dOut[i] * xh
                val dxh = dOut[i] * gamma[i]
                dxHat[i] = dxh
                sumDxHat += dxh
                sumDxHatXHat += dxh * xh
            }
            val factor = invStd / d
            for (i in 0 until d) {
                dInAccum[i] += factor * (d * dxHat[i] - sumDxHat - xHat[i] * sumDxHatXHat)
            }
        }

        private fun gelu(x: Double): Double {
            val c = 0.7978845608028654 * (x + 0.044715 * x * x * x)
            return 0.5 * x * (1.0 + tanh(c))
        }

        private fun geluDeriv(x: Double): Double {
            val inner = 0.7978845608028654 * (x + 0.044715 * x * x * x)
            val th = tanh(inner)
            val sech2 = 1.0 - th * th
            val dInner = 0.7978845608028654 * (1.0 + 3.0 * 0.044715 * x * x)
            return 0.5 * (1.0 + th) + 0.5 * x * sech2 * dInner
        }

        private fun sigmoid(x: Double): Double {
            val clamped = x.coerceIn(-30.0, 30.0)
            return 1.0 / (1.0 + exp(-clamped))
        }

        private fun softplus(x: Double): Double {
            val clamped = x.coerceIn(-20.0, 20.0)
            return ln(1.0 + exp(clamped))
        }

        private fun softmax(logits: DoubleArray): DoubleArray {
            val m = logits.maxOrNull() ?: 0.0
            val e = DoubleArray(logits.size) { exp((logits[it] - m).coerceIn(-40.0, 40.0)) }
            val s = e.sum().coerceAtLeast(1e-9)
            return DoubleArray(logits.size) { e[it] / s }
        }
    }
}
