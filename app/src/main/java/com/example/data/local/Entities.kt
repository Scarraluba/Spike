package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "market_symbols",
    primaryKeys = ["symbol"]
)
data class MarketSymbolEntity(
    val symbol: String,
    val displayName: String,
    val category: String,
    val marketGroup: String = "BOOM_CRASH",
    val pipSize: Int,
    val lastSpot: Double?,
    val previousSpot: Double?,
    val lastSpotEpoch: Long?,
    val lastFetchedAtMs: Long,
    val isPinned: Boolean,
    val sortOrder: Int
)

@Entity(
    tableName = "candles",
    primaryKeys = ["symbol", "granularitySeconds", "epoch"],
    indices = [
        Index(value = ["symbol", "granularitySeconds", "epoch"])
    ]
)
data class CandleEntity(
    val symbol: String,
    val granularitySeconds: Int,
    val epoch: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

@Entity(
    tableName = "price_levels",
    indices = [Index(value = ["symbol"])]
)
data class PriceLevelEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val symbol: String,
    val price: Double,
    val label: String,
    val type: String,
    val isTriggered: Boolean,
    val note: String,
    val createdAtMs: Long
)

@Entity(tableName = "candle_cache_meta", primaryKeys = ["symbol", "granularitySeconds"])
data class CandleCacheMetaEntity(
    val symbol: String,
    val granularitySeconds: Int,
    val earliestEpoch: Long,
    val latestEpoch: Long,
    val lastSyncedAtMs: Long,
    val candleCount: Int
)

@Entity(tableName = "undo_redo_actions")
data class UndoRedoActionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val actionType: String,
    val description: String,
    val payloadJson: String,
    val isUndone: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_settings")
data class AgentSettingsEntity(
    @PrimaryKey
    val id: Int = 1,
    val initialDeposit: Double = 1000.0,
    val leverage: Int = 200,
    val spreadPoints: Double = 0.45,
    val commissionPerLot: Double = 0.0,
    val slippagePoints: Double = 0.05,
    val swapLongPerNight: Double = -0.35,
    val swapShortPerNight: Double = -0.35,
    val trailingStopAtrMultiplier: Double = 1.2,
    val riskPercent: Double = 2.0,
    val slAtrMultiplier: Double = 1.6,
    val tpAtrMultiplier: Double = 2.8,
    val signalThreshold: Double = 0.22,
    val trendWeight: Float = 0.30f,
    val spikeWeight: Float = 0.30f,
    val structureWeight: Float = 0.22f,
    val riskWeight: Float = 0.18f,
    val autoCalibrated: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "backtest_runs",
    indices = [Index(value = ["configHash"], unique = true), Index(value = ["symbol"])]
)
data class BacktestRunEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val configHash: String,
    val symbol: String,
    val granularitySeconds: Int,
    val createdAtMs: Long,
    val totalCandlesEvaluated: Int,
    val initialDeposit: Double,
    val finalBalance: Double,
    val netProfit: Double,
    val grossProfit: Double,
    val grossLoss: Double,
    val profitFactor: Double,
    val expectedPayoff: Double,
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
    val tradesJson: String,
    val equityCurveJson: String
)

@Entity(tableName = "capital_config")
data class CapitalConfigEntity(
    @PrimaryKey
    val id: Int = 1,
    val allocationMode: String = "PERCENTAGE",
    val tradingAllocationPct: Double = 60.0,
    val protectedReservePct: Double = 20.0,
    val withdrawalReservePct: Double = 10.0,
    val reinvestmentPoolPct: Double = 5.0,
    val emergencyBufferPct: Double = 5.0,
    val tradingFixedAmount: Double = 600.0,
    val protectedFixedAmount: Double = 200.0,
    val withdrawalFixedAmount: Double = 100.0,
    val reinvestmentFixedAmount: Double = 50.0,
    val emergencyFixedAmount: Double = 50.0,
    val maxDailyLossPct: Double = 5.0,
    val maxDrawdownPct: Double = 15.0,
    val maxConsecutiveLosses: Int = 4,
    val pauseTradingOnBreach: Boolean = true,
    val reduceRiskOnDrawdownPct: Double = 6.0,
    val minimumProtectedFloorUsd: Double = 100.0,
    val withdrawalStrategy: String = "PROFIT_MILESTONE",
    val profitMilestoneUsd: Double = 100.0,
    val profitShareToWithdrawPct: Double = 35.0,
    val minimumReserveFloorUsd: Double = 200.0,
    val protectMilestoneProfits: Boolean = true,
    val preferredMethod: String = "Deriv Cashier / Crypto / Bank",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ledger_transactions",
    indices = [Index(value = ["externalRef"]), Index(value = ["createdAtMs"])]
)
data class LedgerTransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val externalRef: String = "",
    val type: String,
    val amountUsd: Double,
    val currency: String = "USD",
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "withdrawal_requests",
    indices = [Index(value = ["idempotencyKey"], unique = true)]
)
data class WithdrawalRequestEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val idempotencyKey: String,
    val amountUsd: Double,
    val currency: String = "USD",
    val destinationLabel: String,
    val method: String,
    val status: String,
    val userConfirmed: Boolean = false,
    val providerReference: String? = null,
    val statusNote: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "model_records")
data class ModelRecordEntity(
    @PrimaryKey
    val modelId: String,
    val modelName: String,
    val symbol: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val epoch: Int,
    val adamStep: Int,
    val learningRate: Double,
    val trainLoss: Double,
    val valLoss: Double,
    val bestValLoss: Double,
    val valAccuracyPct: Double,
    val walkForwardScore: Double,
    val parameterCount: Int,
    val sha256Hex: String,
    val isActive: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "training_sessions")
data class TrainingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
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
    val historyJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "system_logs",
    indices = [Index(value = ["createdAtMs"])]
)
data class SystemLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val category: String, // MARKET, TRAINING, RISK, CAPITAL, WITHDRAWAL, ACCOUNT
    val level: String,    // INFO, WARN, ALERT
    val title: String,
    val detail: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "symbol_agent_configs")
data class SymbolAgentConfigEntity(
    @PrimaryKey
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

@Entity(
    tableName = "live_trades",
    indices = [Index(value = ["symbol"]), Index(value = ["status"])]
)
data class LiveTradeEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val symbol: String,
    val granularitySeconds: Int,
    val direction: String, // BUY or SELL
    val status: String,    // OPEN or CLOSED
    val lots: Double,
    val entryPrice: Double,
    val currentPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val trailingStopAtrMult: Double = 1.2,
    val unrealisedPnlUsd: Double = 0.0,
    val realisedPnlUsd: Double = 0.0,
    val exitReason: String = "",
    val agentSummary: String = "",
    val modelName: String = "",
    val openedAtMs: Long = System.currentTimeMillis(),
    val closedAtMs: Long = 0L
)
