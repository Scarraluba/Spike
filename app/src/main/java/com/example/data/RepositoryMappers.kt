package com.example.data

import com.example.data.local.AgentSettingsEntity
import com.example.data.local.BacktestRunEntity
import com.example.data.local.CandleEntity
import com.example.data.local.CapitalConfigEntity
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.LiveTradeEntity
import com.example.data.local.MarketSymbolEntity
import com.example.data.local.ModelRecordEntity
import com.example.data.local.PriceLevelEntity
import com.example.data.local.SymbolAgentConfigEntity
import com.example.data.local.TrainingSessionEntity
import com.example.data.local.WithdrawalRequestEntity
import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import com.example.data.model.MarketGroup
import com.example.data.model.MarketIndex
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.AllocationMode
import com.example.domain.trading.AttentionDecision
import com.example.domain.trading.CapitalAllocationConfig
import com.example.domain.trading.CapitalProtectionRules
import com.example.domain.trading.EpochTelemetry
import com.example.domain.trading.EquityPoint
import com.example.domain.trading.LedgerTransaction
import com.example.domain.trading.LedgerTransactionType
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.Mt5BacktestReport
import com.example.domain.trading.SimulatedTrade
import com.example.domain.trading.SpmModelMetadata
import com.example.domain.trading.TradeDirection
import com.example.domain.trading.TradeExitReason
import com.example.domain.trading.WithdrawalConfig
import com.example.domain.trading.WithdrawalRequest
import com.example.domain.trading.WithdrawalStatus
import com.example.domain.trading.WithdrawalStrategy
import org.json.JSONArray
import org.json.JSONObject

data class FullCapitalConfigBundle(
    val allocation: CapitalAllocationConfig = CapitalAllocationConfig(),
    val protection: CapitalProtectionRules = CapitalProtectionRules(),
    val withdrawal: WithdrawalConfig = WithdrawalConfig()
)

data class TrainingSessionSummary(
    val id: Long,
    val modelId: String,
    val symbol: String,
    val granularitySeconds: Int,
    val epochsCompleted: Int,
    val finalTrainLoss: Double,
    val finalValLoss: Double,
    val valAccuracyPct: Double,
    val walkForwardScore: Double,
    val pausedEarly: Boolean,
    val errorMined: Boolean,
    val history: List<EpochTelemetry>,
    val createdAtMs: Long
)

data class SymbolAgentConfig(
    val symbol: String,
    val isLiveEnabled: Boolean = false,
    val granularitySeconds: Int = 60,
    val riskPercentOverride: Double = 2.0,
    val slAtrMult: Double = 1.6,
    val tpAtrMult: Double = 2.8,
    val trailingAtrMult: Double = 1.2,
    val signalThreshold: Double = 0.22,
    val notifyOnSignals: Boolean = true,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class LiveTradeRecord(
    val id: Long = 0L,
    val symbol: String,
    val granularitySeconds: Int,
    val direction: TradeDirection,
    val status: String,
    val lots: Double,
    val entryPrice: Double,
    val currentPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val trailingStopAtrMult: Double,
    val unrealisedPnlUsd: Double,
    val realisedPnlUsd: Double,
    val exitReason: String,
    val agentSummary: String,
    val modelName: String,
    val openedAtMs: Long,
    val closedAtMs: Long
)

data class SymbolLiveAgentSnapshot(
    val symbol: String,
    val isLiveEnabled: Boolean,
    val granularitySeconds: Int,
    val activeModelName: String?,
    val activeModelEpoch: Int,
    val latestDecision: com.example.domain.trading.CoordinatorDecision?,
    val openTrade: LiveTradeRecord?,
    val totalClosedTrades: Int = 0,
    val realisedPnlUsd: Double = 0.0,
    val lastEvaluatedAtMs: Long = 0L
)

internal object RepositoryMappers {

    fun MarketSymbolEntity.toDomain(cachedCandleCount: Int): MarketIndex {
        val group = runCatching { MarketGroup.valueOf(marketGroup) }.getOrDefault(MarketGroup.BOOM_CRASH)
        return MarketIndex(
            symbol = symbol,
            displayName = displayName,
            category = runCatching { IndexCategory.valueOf(category) }.getOrDefault(IndexCategory.BOOM),
            marketGroup = group,
            pipSize = pipSize,
            lastSpot = lastSpot,
            previousSpot = previousSpot,
            lastSpotEpoch = lastSpotEpoch,
            lastFetchedAtMs = lastFetchedAtMs,
            isPinned = isPinned,
            sortOrder = sortOrder,
            cachedCandleCount = cachedCandleCount
        )
    }

    fun MarketIndex.toEntity(): MarketSymbolEntity = MarketSymbolEntity(
        symbol = symbol,
        displayName = displayName,
        category = category.name,
        marketGroup = marketGroup.name,
        pipSize = pipSize,
        lastSpot = lastSpot,
        previousSpot = previousSpot,
        lastSpotEpoch = lastSpotEpoch,
        lastFetchedAtMs = lastFetchedAtMs,
        isPinned = isPinned,
        sortOrder = sortOrder
    )

    fun CandleEntity.toDomain(): Candle = Candle(
        symbol = symbol,
        granularitySeconds = granularitySeconds,
        epoch = epoch,
        open = open,
        high = high,
        low = low,
        close = close
    )

    fun Candle.toEntity(): CandleEntity = CandleEntity(
        symbol = symbol,
        granularitySeconds = granularitySeconds,
        epoch = epoch,
        open = open,
        high = high,
        low = low,
        close = close
    )

    fun PriceLevelEntity.toDomain(): PriceLevel = PriceLevel(
        id = id,
        symbol = symbol,
        price = price,
        label = label,
        type = runCatching { PriceLevelType.valueOf(type) }.getOrDefault(PriceLevelType.SUPPORT),
        isTriggered = isTriggered,
        note = note,
        createdAtMs = createdAtMs
    )

    fun levelEntityFromJson(json: JSONObject): PriceLevelEntity = PriceLevelEntity(
        id = json.optLong("id", 0L),
        symbol = json.getString("symbol"),
        price = json.getDouble("price"),
        label = json.getString("label"),
        type = json.getString("type"),
        isTriggered = json.optBoolean("isTriggered", false),
        note = json.optString("note", ""),
        createdAtMs = json.optLong("createdAtMs", System.currentTimeMillis())
    )

    fun AgentSettingsEntity.toConfigs(): Pair<Mt5BacktestConfig, AgentHeadConfig> {
        val mt5 = Mt5BacktestConfig(
            initialDeposit = initialDeposit,
            leverage = leverage,
            spreadPoints = spreadPoints,
            commissionPerLot = commissionPerLot,
            slippagePoints = slippagePoints,
            swapLongPerNight = swapLongPerNight,
            swapShortPerNight = swapShortPerNight,
            trailingStopAtrMultiplier = trailingStopAtrMultiplier,
            riskPercent = riskPercent,
            slAtrMultiplier = slAtrMultiplier,
            tpAtrMultiplier = tpAtrMultiplier,
            signalThreshold = signalThreshold
        )
        val heads = AgentHeadConfig(
            trendWeight = trendWeight,
            spikeWeight = spikeWeight,
            structureWeight = structureWeight,
            riskWeight = riskWeight,
            autoCalibrated = autoCalibrated
        )
        return mt5 to heads
    }

    fun settingsEntityToJson(e: AgentSettingsEntity): JSONObject = JSONObject()
        .put("id", e.id)
        .put("initialDeposit", e.initialDeposit)
        .put("leverage", e.leverage)
        .put("spreadPoints", e.spreadPoints)
        .put("commissionPerLot", e.commissionPerLot)
        .put("slippagePoints", e.slippagePoints)
        .put("swapLongPerNight", e.swapLongPerNight)
        .put("swapShortPerNight", e.swapShortPerNight)
        .put("trailingStopAtrMultiplier", e.trailingStopAtrMultiplier)
        .put("riskPercent", e.riskPercent)
        .put("slAtrMultiplier", e.slAtrMultiplier)
        .put("tpAtrMultiplier", e.tpAtrMultiplier)
        .put("signalThreshold", e.signalThreshold)
        .put("trendWeight", e.trendWeight.toDouble())
        .put("spikeWeight", e.spikeWeight.toDouble())
        .put("structureWeight", e.structureWeight.toDouble())
        .put("riskWeight", e.riskWeight.toDouble())
        .put("autoCalibrated", e.autoCalibrated)
        .put("updatedAtMs", e.updatedAtMs)

    fun settingsEntityFromJson(j: JSONObject): AgentSettingsEntity = AgentSettingsEntity(
        id = j.optInt("id", 1),
        initialDeposit = j.optDouble("initialDeposit", 1000.0),
        leverage = j.optInt("leverage", 200),
        spreadPoints = j.optDouble("spreadPoints", 0.45),
        commissionPerLot = j.optDouble("commissionPerLot", 0.0),
        slippagePoints = j.optDouble("slippagePoints", 0.05),
        swapLongPerNight = j.optDouble("swapLongPerNight", -0.35),
        swapShortPerNight = j.optDouble("swapShortPerNight", -0.35),
        trailingStopAtrMultiplier = j.optDouble("trailingStopAtrMultiplier", 1.2),
        riskPercent = j.optDouble("riskPercent", 2.0),
        slAtrMultiplier = j.optDouble("slAtrMultiplier", 1.6),
        tpAtrMultiplier = j.optDouble("tpAtrMultiplier", 2.8),
        signalThreshold = j.optDouble("signalThreshold", 0.22),
        trendWeight = j.optDouble("trendWeight", 0.30).toFloat(),
        spikeWeight = j.optDouble("spikeWeight", 0.30).toFloat(),
        structureWeight = j.optDouble("structureWeight", 0.22).toFloat(),
        riskWeight = j.optDouble("riskWeight", 0.18).toFloat(),
        autoCalibrated = j.optBoolean("autoCalibrated", false),
        updatedAtMs = j.optLong("updatedAtMs", System.currentTimeMillis())
    )

    fun CapitalConfigEntity.toBundle(): FullCapitalConfigBundle = FullCapitalConfigBundle(
        allocation = CapitalAllocationConfig(
            mode = runCatching { AllocationMode.valueOf(allocationMode) }.getOrDefault(AllocationMode.PERCENTAGE),
            tradingAllocationPct = tradingAllocationPct,
            protectedReservePct = protectedReservePct,
            withdrawalReservePct = withdrawalReservePct,
            reinvestmentPoolPct = reinvestmentPoolPct,
            emergencyBufferPct = emergencyBufferPct,
            tradingFixedAmount = tradingFixedAmount,
            protectedFixedAmount = protectedFixedAmount,
            withdrawalFixedAmount = withdrawalFixedAmount,
            reinvestmentFixedAmount = reinvestmentFixedAmount,
            emergencyFixedAmount = emergencyFixedAmount
        ),
        protection = CapitalProtectionRules(
            maxDailyLossPct = maxDailyLossPct,
            maxDrawdownPct = maxDrawdownPct,
            maxConsecutiveLosses = maxConsecutiveLosses,
            pauseTradingOnBreach = pauseTradingOnBreach,
            reduceRiskOnDrawdownPct = reduceRiskOnDrawdownPct,
            minimumProtectedFloorUsd = minimumProtectedFloorUsd
        ),
        withdrawal = WithdrawalConfig(
            strategy = runCatching { WithdrawalStrategy.valueOf(withdrawalStrategy) }.getOrDefault(WithdrawalStrategy.PROFIT_MILESTONE),
            profitMilestoneUsd = profitMilestoneUsd,
            profitShareToWithdrawPct = profitShareToWithdrawPct,
            minimumReserveFloorUsd = minimumReserveFloorUsd,
            protectMilestoneProfits = protectMilestoneProfits,
            preferredMethod = preferredMethod
        )
    )

    fun FullCapitalConfigBundle.toEntity(): CapitalConfigEntity = CapitalConfigEntity(
        id = 1,
        allocationMode = allocation.mode.name,
        tradingAllocationPct = allocation.tradingAllocationPct,
        protectedReservePct = allocation.protectedReservePct,
        withdrawalReservePct = allocation.withdrawalReservePct,
        reinvestmentPoolPct = allocation.reinvestmentPoolPct,
        emergencyBufferPct = allocation.emergencyBufferPct,
        tradingFixedAmount = allocation.tradingFixedAmount,
        protectedFixedAmount = allocation.protectedFixedAmount,
        withdrawalFixedAmount = allocation.withdrawalFixedAmount,
        reinvestmentFixedAmount = allocation.reinvestmentFixedAmount,
        emergencyFixedAmount = allocation.emergencyFixedAmount,
        maxDailyLossPct = protection.maxDailyLossPct,
        maxDrawdownPct = protection.maxDrawdownPct,
        maxConsecutiveLosses = protection.maxConsecutiveLosses,
        pauseTradingOnBreach = protection.pauseTradingOnBreach,
        reduceRiskOnDrawdownPct = protection.reduceRiskOnDrawdownPct,
        minimumProtectedFloorUsd = protection.minimumProtectedFloorUsd,
        withdrawalStrategy = withdrawal.strategy.name,
        profitMilestoneUsd = withdrawal.profitMilestoneUsd,
        profitShareToWithdrawPct = withdrawal.profitShareToWithdrawPct,
        minimumReserveFloorUsd = withdrawal.minimumReserveFloorUsd,
        protectMilestoneProfits = withdrawal.protectMilestoneProfits,
        preferredMethod = withdrawal.preferredMethod,
        updatedAtMs = System.currentTimeMillis()
    )

    fun capitalEntityToJson(e: CapitalConfigEntity): JSONObject = JSONObject()
        .put("allocationMode", e.allocationMode)
        .put("tradingAllocationPct", e.tradingAllocationPct)
        .put("protectedReservePct", e.protectedReservePct)
        .put("withdrawalReservePct", e.withdrawalReservePct)
        .put("reinvestmentPoolPct", e.reinvestmentPoolPct)
        .put("emergencyBufferPct", e.emergencyBufferPct)
        .put("tradingFixedAmount", e.tradingFixedAmount)
        .put("protectedFixedAmount", e.protectedFixedAmount)
        .put("withdrawalFixedAmount", e.withdrawalFixedAmount)
        .put("reinvestmentFixedAmount", e.reinvestmentFixedAmount)
        .put("emergencyFixedAmount", e.emergencyFixedAmount)
        .put("maxDailyLossPct", e.maxDailyLossPct)
        .put("maxDrawdownPct", e.maxDrawdownPct)
        .put("maxConsecutiveLosses", e.maxConsecutiveLosses)
        .put("pauseTradingOnBreach", e.pauseTradingOnBreach)
        .put("reduceRiskOnDrawdownPct", e.reduceRiskOnDrawdownPct)
        .put("minimumProtectedFloorUsd", e.minimumProtectedFloorUsd)
        .put("withdrawalStrategy", e.withdrawalStrategy)
        .put("profitMilestoneUsd", e.profitMilestoneUsd)
        .put("profitShareToWithdrawPct", e.profitShareToWithdrawPct)
        .put("minimumReserveFloorUsd", e.minimumReserveFloorUsd)
        .put("protectMilestoneProfits", e.protectMilestoneProfits)
        .put("preferredMethod", e.preferredMethod)

    fun capitalEntityFromJson(j: JSONObject): CapitalConfigEntity = CapitalConfigEntity(
        id = 1,
        allocationMode = j.optString("allocationMode", "PERCENTAGE"),
        tradingAllocationPct = j.optDouble("tradingAllocationPct", 60.0),
        protectedReservePct = j.optDouble("protectedReservePct", 20.0),
        withdrawalReservePct = j.optDouble("withdrawalReservePct", 10.0),
        reinvestmentPoolPct = j.optDouble("reinvestmentPoolPct", 5.0),
        emergencyBufferPct = j.optDouble("emergencyBufferPct", 5.0),
        tradingFixedAmount = j.optDouble("tradingFixedAmount", 600.0),
        protectedFixedAmount = j.optDouble("protectedFixedAmount", 200.0),
        withdrawalFixedAmount = j.optDouble("withdrawalFixedAmount", 100.0),
        reinvestmentFixedAmount = j.optDouble("reinvestmentFixedAmount", 50.0),
        emergencyFixedAmount = j.optDouble("emergencyFixedAmount", 50.0),
        maxDailyLossPct = j.optDouble("maxDailyLossPct", 5.0),
        maxDrawdownPct = j.optDouble("maxDrawdownPct", 15.0),
        maxConsecutiveLosses = j.optInt("maxConsecutiveLosses", 4),
        pauseTradingOnBreach = j.optBoolean("pauseTradingOnBreach", true),
        reduceRiskOnDrawdownPct = j.optDouble("reduceRiskOnDrawdownPct", 6.0),
        minimumProtectedFloorUsd = j.optDouble("minimumProtectedFloorUsd", 100.0),
        withdrawalStrategy = j.optString("withdrawalStrategy", "PROFIT_MILESTONE"),
        profitMilestoneUsd = j.optDouble("profitMilestoneUsd", 100.0),
        profitShareToWithdrawPct = j.optDouble("profitShareToWithdrawPct", 35.0),
        minimumReserveFloorUsd = j.optDouble("minimumReserveFloorUsd", 200.0),
        protectMilestoneProfits = j.optBoolean("protectMilestoneProfits", true),
        preferredMethod = j.optString("preferredMethod", "Deriv Cashier / Crypto / Bank"),
        updatedAtMs = System.currentTimeMillis()
    )

    fun LedgerTransactionEntity.toDomain(): LedgerTransaction = LedgerTransaction(
        id = id,
        externalRef = externalRef,
        type = runCatching { LedgerTransactionType.valueOf(type) }.getOrDefault(LedgerTransactionType.DEPOSIT),
        amountUsd = amountUsd,
        currency = currency,
        note = note,
        createdAtMs = createdAtMs
    )

    fun LedgerTransaction.toEntity(): LedgerTransactionEntity = LedgerTransactionEntity(
        id = id,
        externalRef = externalRef,
        type = type.name,
        amountUsd = amountUsd,
        currency = currency,
        note = note,
        createdAtMs = createdAtMs
    )

    fun WithdrawalRequestEntity.toDomain(): WithdrawalRequest = WithdrawalRequest(
        id = id,
        idempotencyKey = idempotencyKey,
        amountUsd = amountUsd,
        currency = currency,
        destinationLabel = destinationLabel,
        method = method,
        status = runCatching { WithdrawalStatus.valueOf(status) }.getOrDefault(WithdrawalStatus.DRAFT),
        userConfirmed = userConfirmed,
        providerReference = providerReference,
        statusNote = statusNote,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    fun WithdrawalRequest.toEntity(): WithdrawalRequestEntity = WithdrawalRequestEntity(
        id = id,
        idempotencyKey = idempotencyKey,
        amountUsd = amountUsd,
        currency = currency,
        destinationLabel = destinationLabel,
        method = method,
        status = status.name,
        userConfirmed = userConfirmed,
        providerReference = providerReference,
        statusNote = statusNote,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    fun ModelRecordEntity.toDomain(): SpmModelMetadata = SpmModelMetadata(
        modelId = modelId,
        modelName = modelName,
        symbol = symbol,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
        filePath = filePath,
        fileSizeBytes = fileSizeBytes,
        epoch = epoch,
        adamStep = adamStep,
        learningRate = learningRate,
        trainLoss = trainLoss,
        valLoss = valLoss,
        bestValLoss = bestValLoss,
        valAccuracyPct = valAccuracyPct,
        walkForwardScore = walkForwardScore,
        parameterCount = parameterCount,
        sha256Hex = sha256Hex,
        isActive = isActive
    )

    fun SpmModelMetadata.toEntity(): ModelRecordEntity = ModelRecordEntity(
        modelId = modelId,
        modelName = modelName,
        symbol = symbol,
        filePath = filePath,
        fileSizeBytes = fileSizeBytes,
        epoch = epoch,
        adamStep = adamStep,
        learningRate = learningRate,
        trainLoss = trainLoss,
        valLoss = valLoss,
        bestValLoss = bestValLoss,
        valAccuracyPct = valAccuracyPct,
        walkForwardScore = walkForwardScore,
        parameterCount = parameterCount,
        sha256Hex = sha256Hex,
        isActive = isActive,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs
    )

    fun TrainingSessionEntity.toDomain(): TrainingSessionSummary {
        val arr = runCatching { JSONArray(historyJson) }.getOrNull() ?: JSONArray()
        val hist = (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            EpochTelemetry(
                epoch = o.optInt("epoch"),
                trainLoss = o.optDouble("trainLoss"),
                valLoss = o.optDouble("valLoss"),
                valDirectionalAccuracyPct = o.optDouble("valAcc"),
                learningRate = o.optDouble("lr")
            )
        }
        return TrainingSessionSummary(
            id = id,
            modelId = modelId,
            symbol = symbol,
            granularitySeconds = granularitySeconds,
            epochsCompleted = epochsCompleted,
            finalTrainLoss = finalTrainLoss,
            finalValLoss = finalValLoss,
            valAccuracyPct = valAccuracyPct,
            walkForwardScore = walkForwardScore,
            pausedEarly = pausedEarly,
            errorMined = errorMined,
            history = hist,
            createdAtMs = createdAtMs
        )
    }

    fun epochHistoryToJson(history: List<EpochTelemetry>): String {
        val arr = JSONArray()
        history.forEach { e ->
            arr.put(
                JSONObject()
                    .put("epoch", e.epoch)
                    .put("trainLoss", e.trainLoss)
                    .put("valLoss", e.valLoss)
                    .put("valAcc", e.valDirectionalAccuracyPct)
                    .put("lr", e.learningRate)
            )
        }
        return arr.toString()
    }

    fun Mt5BacktestReport.toEntity(): BacktestRunEntity {
        val tradesArr = JSONArray()
        trades.forEach { t ->
            tradesArr.put(
                JSONObject()
                    .put("tradeNumber", t.tradeNumber)
                    .put("direction", t.direction.name)
                    .put("entryEpoch", t.entryEpoch)
                    .put("exitEpoch", t.exitEpoch)
                    .put("entryPrice", t.entryPrice)
                    .put("exitPrice", t.exitPrice)
                    .put("stopLoss", t.stopLoss)
                    .put("takeProfit", t.takeProfit)
                    .put("lots", t.lots)
                    .put("grossProfit", t.grossProfit)
                    .put("commission", t.commission)
                    .put("slippageCost", t.slippageCost)
                    .put("swapCost", t.swapCost)
                    .put("netProfit", t.netProfit)
                    .put("exitReason", t.exitReason.name)
                    .put("marginUsed", t.marginUsed)
                    .put("balanceAfter", t.balanceAfter)
                    .put("compositeScore", t.compositeScore)
            )
        }
        val equityArr = JSONArray()
        equityCurve.forEach { p ->
            equityArr.put(
                JSONObject()
                    .put("epoch", p.epoch)
                    .put("balance", p.balance)
                    .put("equity", p.equity)
                    .put("drawdownPct", p.drawdownPct)
            )
        }
        return BacktestRunEntity(
            id = runId,
            configHash = configHash,
            symbol = symbol,
            granularitySeconds = granularitySeconds,
            createdAtMs = createdAtMs,
            totalCandlesEvaluated = totalCandlesEvaluated,
            initialDeposit = initialDeposit,
            finalBalance = finalBalance,
            netProfit = netProfit,
            grossProfit = grossProfit,
            grossLoss = grossLoss,
            profitFactor = profitFactor,
            expectedPayoff = expectedPayoff,
            recoveryFactor = recoveryFactor,
            sharpeRatio = sharpeRatio,
            maxDrawdownMoney = maxDrawdownMoney,
            maxDrawdownPct = maxDrawdownPct,
            totalTrades = totalTrades,
            winningTrades = winningTrades,
            losingTrades = losingTrades,
            winRatePct = winRatePct,
            longWinRatePct = longWinRatePct,
            shortWinRatePct = shortWinRatePct,
            maxConsecutiveWins = maxConsecutiveWins,
            maxConsecutiveLosses = maxConsecutiveLosses,
            averageMarginUsed = averageMarginUsed,
            tradesJson = tradesArr.toString(),
            equityCurveJson = equityArr.toString()
        )
    }

    fun BacktestRunEntity.toDomain(
        fromCache: Boolean,
        lastDecision: AttentionDecision? = null
    ): Mt5BacktestReport {
        val trades = mutableListOf<SimulatedTrade>()
        val tArr = runCatching { JSONArray(tradesJson) }.getOrNull() ?: JSONArray()
        for (i in 0 until tArr.length()) {
            val o = tArr.optJSONObject(i) ?: continue
            trades.add(
                SimulatedTrade(
                    id = i.toLong() + 1L,
                    tradeNumber = o.optInt("tradeNumber", i + 1),
                    direction = runCatching { TradeDirection.valueOf(o.optString("direction")) }.getOrDefault(TradeDirection.BUY),
                    entryEpoch = o.optLong("entryEpoch"),
                    exitEpoch = o.optLong("exitEpoch"),
                    entryPrice = o.optDouble("entryPrice"),
                    exitPrice = o.optDouble("exitPrice"),
                    stopLoss = o.optDouble("stopLoss"),
                    takeProfit = o.optDouble("takeProfit"),
                    lots = o.optDouble("lots"),
                    grossProfit = o.optDouble("grossProfit"),
                    commission = o.optDouble("commission"),
                    slippageCost = o.optDouble("slippageCost", 0.0),
                    swapCost = o.optDouble("swapCost", 0.0),
                    netProfit = o.optDouble("netProfit"),
                    exitReason = runCatching { TradeExitReason.valueOf(o.optString("exitReason")) }.getOrDefault(TradeExitReason.END_OF_DATA),
                    marginUsed = o.optDouble("marginUsed"),
                    balanceAfter = o.optDouble("balanceAfter"),
                    compositeScore = o.optDouble("compositeScore")
                )
            )
        }
        val curve = mutableListOf<EquityPoint>()
        val eArr = runCatching { JSONArray(equityCurveJson) }.getOrNull() ?: JSONArray()
        for (i in 0 until eArr.length()) {
            val o = eArr.optJSONObject(i) ?: continue
            curve.add(
                EquityPoint(
                    epoch = o.optLong("epoch"),
                    balance = o.optDouble("balance"),
                    equity = o.optDouble("equity"),
                    drawdownPct = o.optDouble("drawdownPct")
                )
            )
        }
        val totalSwap = trades.sumOf { it.swapCost }
        val totalSlip = trades.sumOf { it.slippageCost }
        val totalComm = trades.sumOf { it.commission }
        return Mt5BacktestReport(
            runId = id,
            configHash = configHash,
            symbol = symbol,
            granularitySeconds = granularitySeconds,
            createdAtMs = createdAtMs,
            fromCache = fromCache,
            totalCandlesEvaluated = totalCandlesEvaluated,
            initialDeposit = initialDeposit,
            finalBalance = finalBalance,
            netProfit = netProfit,
            grossProfit = grossProfit,
            grossLoss = grossLoss,
            profitFactor = profitFactor,
            expectedPayoff = expectedPayoff,
            expectancy = expectedPayoff,
            recoveryFactor = recoveryFactor,
            sharpeRatio = sharpeRatio,
            maxDrawdownMoney = maxDrawdownMoney,
            maxDrawdownPct = maxDrawdownPct,
            totalTrades = totalTrades,
            winningTrades = winningTrades,
            losingTrades = losingTrades,
            winRatePct = winRatePct,
            longWinRatePct = longWinRatePct,
            shortWinRatePct = shortWinRatePct,
            maxConsecutiveWins = maxConsecutiveWins,
            maxConsecutiveLosses = maxConsecutiveLosses,
            averageMarginUsed = averageMarginUsed,
            totalCosts = totalComm + totalSlip + totalSwap,
            totalSwapCost = totalSwap,
            totalSlippageCost = totalSlip,
            trades = trades,
            equityCurve = curve,
            lastDecision = lastDecision
        )
    }

    fun backtestEntityToJson(e: BacktestRunEntity): JSONObject = JSONObject()
        .put("id", e.id)
        .put("configHash", e.configHash)
        .put("symbol", e.symbol)
        .put("granularitySeconds", e.granularitySeconds)
        .put("createdAtMs", e.createdAtMs)
        .put("totalCandlesEvaluated", e.totalCandlesEvaluated)
        .put("initialDeposit", e.initialDeposit)
        .put("finalBalance", e.finalBalance)
        .put("netProfit", e.netProfit)
        .put("grossProfit", e.grossProfit)
        .put("grossLoss", e.grossLoss)
        .put("profitFactor", e.profitFactor)
        .put("expectedPayoff", e.expectedPayoff)
        .put("recoveryFactor", e.recoveryFactor)
        .put("sharpeRatio", e.sharpeRatio)
        .put("maxDrawdownMoney", e.maxDrawdownMoney)
        .put("maxDrawdownPct", e.maxDrawdownPct)
        .put("totalTrades", e.totalTrades)
        .put("winningTrades", e.winningTrades)
        .put("losingTrades", e.losingTrades)
        .put("winRatePct", e.winRatePct)
        .put("longWinRatePct", e.longWinRatePct)
        .put("shortWinRatePct", e.shortWinRatePct)
        .put("maxConsecutiveWins", e.maxConsecutiveWins)
        .put("maxConsecutiveLosses", e.maxConsecutiveLosses)
        .put("averageMarginUsed", e.averageMarginUsed)
        .put("tradesJson", e.tradesJson)
        .put("equityCurveJson", e.equityCurveJson)

    fun backtestEntityFromJson(j: JSONObject): BacktestRunEntity = BacktestRunEntity(
        id = j.optLong("id", 0L),
        configHash = j.getString("configHash"),
        symbol = j.getString("symbol"),
        granularitySeconds = j.getInt("granularitySeconds"),
        createdAtMs = j.getLong("createdAtMs"),
        totalCandlesEvaluated = j.getInt("totalCandlesEvaluated"),
        initialDeposit = j.getDouble("initialDeposit"),
        finalBalance = j.getDouble("finalBalance"),
        netProfit = j.getDouble("netProfit"),
        grossProfit = j.getDouble("grossProfit"),
        grossLoss = j.getDouble("grossLoss"),
        profitFactor = j.getDouble("profitFactor"),
        expectedPayoff = j.getDouble("expectedPayoff"),
        recoveryFactor = j.getDouble("recoveryFactor"),
        sharpeRatio = j.getDouble("sharpeRatio"),
        maxDrawdownMoney = j.getDouble("maxDrawdownMoney"),
        maxDrawdownPct = j.getDouble("maxDrawdownPct"),
        totalTrades = j.getInt("totalTrades"),
        winningTrades = j.getInt("winningTrades"),
        losingTrades = j.getInt("losingTrades"),
        winRatePct = j.getDouble("winRatePct"),
        longWinRatePct = j.getDouble("longWinRatePct"),
        shortWinRatePct = j.getDouble("shortWinRatePct"),
        maxConsecutiveWins = j.getInt("maxConsecutiveWins"),
        maxConsecutiveLosses = j.getInt("maxConsecutiveLosses"),
        averageMarginUsed = j.getDouble("averageMarginUsed"),
        tradesJson = j.getString("tradesJson"),
        equityCurveJson = j.getString("equityCurveJson")
    )

    fun SymbolAgentConfigEntity.toDomain(): SymbolAgentConfig = SymbolAgentConfig(
        symbol = symbol,
        isLiveEnabled = isLiveEnabled,
        granularitySeconds = granularitySeconds,
        riskPercentOverride = riskPercentOverride,
        slAtrMult = slAtrMult,
        tpAtrMult = tpAtrMult,
        trailingAtrMult = trailingAtrMult,
        signalThreshold = signalThreshold,
        notifyOnSignals = notifyOnSignals,
        updatedAtMs = updatedAtMs
    )

    fun SymbolAgentConfig.toEntity(): SymbolAgentConfigEntity = SymbolAgentConfigEntity(
        symbol = symbol,
        isLiveEnabled = isLiveEnabled,
        granularitySeconds = granularitySeconds,
        riskPercentOverride = riskPercentOverride,
        slAtrMult = slAtrMult,
        tpAtrMult = tpAtrMult,
        trailingAtrMult = trailingAtrMult,
        signalThreshold = signalThreshold,
        notifyOnSignals = notifyOnSignals,
        updatedAtMs = updatedAtMs
    )

    fun LiveTradeEntity.toDomain(): LiveTradeRecord = LiveTradeRecord(
        id = id,
        symbol = symbol,
        granularitySeconds = granularitySeconds,
        direction = runCatching { TradeDirection.valueOf(direction) }.getOrDefault(TradeDirection.BUY),
        status = status,
        lots = lots,
        entryPrice = entryPrice,
        currentPrice = currentPrice,
        stopLoss = stopLoss,
        takeProfit = takeProfit,
        trailingStopAtrMult = trailingStopAtrMult,
        unrealisedPnlUsd = unrealisedPnlUsd,
        realisedPnlUsd = realisedPnlUsd,
        exitReason = exitReason,
        agentSummary = agentSummary,
        modelName = modelName,
        openedAtMs = openedAtMs,
        closedAtMs = closedAtMs
    )

    fun LiveTradeRecord.toEntity(): LiveTradeEntity = LiveTradeEntity(
        id = id,
        symbol = symbol,
        granularitySeconds = granularitySeconds,
        direction = direction.name,
        status = status,
        lots = lots,
        entryPrice = entryPrice,
        currentPrice = currentPrice,
        stopLoss = stopLoss,
        takeProfit = takeProfit,
        trailingStopAtrMult = trailingStopAtrMult,
        unrealisedPnlUsd = unrealisedPnlUsd,
        realisedPnlUsd = realisedPnlUsd,
        exitReason = exitReason,
        agentSummary = agentSummary,
        modelName = modelName,
        openedAtMs = openedAtMs,
        closedAtMs = closedAtMs
    )
}
