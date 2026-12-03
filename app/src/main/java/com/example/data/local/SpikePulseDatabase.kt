package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MarketSymbolEntity::class,
        CandleEntity::class,
        PriceLevelEntity::class,
        CandleCacheMetaEntity::class,
        UndoRedoActionEntity::class,
        AgentSettingsEntity::class,
        BacktestRunEntity::class,
        CapitalConfigEntity::class,
        LedgerTransactionEntity::class,
        WithdrawalRequestEntity::class,
        ModelRecordEntity::class,
        TrainingSessionEntity::class,
        SystemLogEntity::class,
        SymbolAgentConfigEntity::class,
        LiveTradeEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class SpikePulseDatabase : RoomDatabase() {
    abstract fun marketSymbolDao(): MarketSymbolDao
    abstract fun candleDao(): CandleDao
    abstract fun candleCacheMetaDao(): CandleCacheMetaDao
    abstract fun priceLevelDao(): PriceLevelDao
    abstract fun undoRedoDao(): UndoRedoDao
    abstract fun agentSettingsDao(): AgentSettingsDao
    abstract fun backtestRunDao(): BacktestRunDao
    abstract fun capitalConfigDao(): CapitalConfigDao
    abstract fun ledgerTransactionDao(): LedgerTransactionDao
    abstract fun withdrawalRequestDao(): WithdrawalRequestDao
    abstract fun modelRecordDao(): ModelRecordDao
    abstract fun trainingSessionDao(): TrainingSessionDao
    abstract fun systemLogDao(): SystemLogDao
    abstract fun symbolAgentConfigDao(): SymbolAgentConfigDao
    abstract fun liveTradeDao(): LiveTradeDao

    companion object {
        @Volatile
        private var instance: SpikePulseDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_settings` (
                        `id` INTEGER NOT NULL,
                        `initialDeposit` REAL NOT NULL,
                        `leverage` INTEGER NOT NULL,
                        `spreadPoints` REAL NOT NULL,
                        `commissionPerLot` REAL NOT NULL,
                        `riskPercent` REAL NOT NULL,
                        `slAtrMultiplier` REAL NOT NULL,
                        `tpAtrMultiplier` REAL NOT NULL,
                        `signalThreshold` REAL NOT NULL,
                        `trendWeight` REAL NOT NULL,
                        `spikeWeight` REAL NOT NULL,
                        `structureWeight` REAL NOT NULL,
                        `riskWeight` REAL NOT NULL,
                        `autoCalibrated` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backtest_runs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `configHash` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `granularitySeconds` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `totalCandlesEvaluated` INTEGER NOT NULL,
                        `initialDeposit` REAL NOT NULL,
                        `finalBalance` REAL NOT NULL,
                        `netProfit` REAL NOT NULL,
                        `grossProfit` REAL NOT NULL,
                        `grossLoss` REAL NOT NULL,
                        `profitFactor` REAL NOT NULL,
                        `expectedPayoff` REAL NOT NULL,
                        `recoveryFactor` REAL NOT NULL,
                        `sharpeRatio` REAL NOT NULL,
                        `maxDrawdownMoney` REAL NOT NULL,
                        `maxDrawdownPct` REAL NOT NULL,
                        `totalTrades` INTEGER NOT NULL,
                        `winningTrades` INTEGER NOT NULL,
                        `losingTrades` INTEGER NOT NULL,
                        `winRatePct` REAL NOT NULL,
                        `longWinRatePct` REAL NOT NULL,
                        `shortWinRatePct` REAL NOT NULL,
                        `maxConsecutiveWins` INTEGER NOT NULL,
                        `maxConsecutiveLosses` INTEGER NOT NULL,
                        `averageMarginUsed` REAL NOT NULL,
                        `tradesJson` TEXT NOT NULL,
                        `equityCurveJson` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_backtest_runs_configHash` ON `backtest_runs` (`configHash`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_backtest_runs_symbol` ON `backtest_runs` (`symbol`)"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `market_symbols` ADD COLUMN `marketGroup` TEXT NOT NULL DEFAULT 'BOOM_CRASH'")
                db.execSQL("ALTER TABLE `agent_settings` ADD COLUMN `slippagePoints` REAL NOT NULL DEFAULT 0.05")
                db.execSQL("ALTER TABLE `agent_settings` ADD COLUMN `swapLongPerNight` REAL NOT NULL DEFAULT -0.35")
                db.execSQL("ALTER TABLE `agent_settings` ADD COLUMN `swapShortPerNight` REAL NOT NULL DEFAULT -0.35")
                db.execSQL("ALTER TABLE `agent_settings` ADD COLUMN `trailingStopAtrMultiplier` REAL NOT NULL DEFAULT 1.2")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `capital_config` (
                        `id` INTEGER NOT NULL,
                        `allocationMode` TEXT NOT NULL,
                        `tradingAllocationPct` REAL NOT NULL,
                        `protectedReservePct` REAL NOT NULL,
                        `withdrawalReservePct` REAL NOT NULL,
                        `reinvestmentPoolPct` REAL NOT NULL,
                        `emergencyBufferPct` REAL NOT NULL,
                        `tradingFixedAmount` REAL NOT NULL,
                        `protectedFixedAmount` REAL NOT NULL,
                        `withdrawalFixedAmount` REAL NOT NULL,
                        `reinvestmentFixedAmount` REAL NOT NULL,
                        `emergencyFixedAmount` REAL NOT NULL,
                        `maxDailyLossPct` REAL NOT NULL,
                        `maxDrawdownPct` REAL NOT NULL,
                        `maxConsecutiveLosses` INTEGER NOT NULL,
                        `pauseTradingOnBreach` INTEGER NOT NULL,
                        `reduceRiskOnDrawdownPct` REAL NOT NULL,
                        `minimumProtectedFloorUsd` REAL NOT NULL,
                        `withdrawalStrategy` TEXT NOT NULL,
                        `profitMilestoneUsd` REAL NOT NULL,
                        `profitShareToWithdrawPct` REAL NOT NULL,
                        `minimumReserveFloorUsd` REAL NOT NULL,
                        `protectMilestoneProfits` INTEGER NOT NULL,
                        `preferredMethod` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ledger_transactions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `externalRef` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `amountUsd` REAL NOT NULL,
                        `currency` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ledger_transactions_externalRef` ON `ledger_transactions` (`externalRef`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ledger_transactions_createdAtMs` ON `ledger_transactions` (`createdAtMs`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `withdrawal_requests` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `amountUsd` REAL NOT NULL,
                        `currency` TEXT NOT NULL,
                        `destinationLabel` TEXT NOT NULL,
                        `method` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `userConfirmed` INTEGER NOT NULL,
                        `providerReference` TEXT,
                        `statusNote` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_withdrawal_requests_idempotencyKey` ON `withdrawal_requests` (`idempotencyKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `model_records` (
                        `modelId` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `epoch` INTEGER NOT NULL,
                        `adamStep` INTEGER NOT NULL,
                        `learningRate` REAL NOT NULL,
                        `trainLoss` REAL NOT NULL,
                        `valLoss` REAL NOT NULL,
                        `bestValLoss` REAL NOT NULL,
                        `valAccuracyPct` REAL NOT NULL,
                        `walkForwardScore` REAL NOT NULL,
                        `parameterCount` INTEGER NOT NULL,
                        `sha256Hex` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`modelId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `training_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `granularitySeconds` INTEGER NOT NULL,
                        `epochsCompleted` INTEGER NOT NULL,
                        `finalTrainLoss` REAL NOT NULL,
                        `finalValLoss` REAL NOT NULL,
                        `valAccuracyPct` REAL NOT NULL,
                        `walkForwardScore` REAL NOT NULL,
                        `pausedEarly` INTEGER NOT NULL,
                        `errorMined` INTEGER NOT NULL,
                        `historyJson` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `system_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `category` TEXT NOT NULL,
                        `level` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_system_logs_createdAtMs` ON `system_logs` (`createdAtMs`)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `symbol_agent_configs` (
                        `symbol` TEXT NOT NULL,
                        `isLiveEnabled` INTEGER NOT NULL,
                        `granularitySeconds` INTEGER NOT NULL,
                        `riskPercentOverride` REAL NOT NULL,
                        `slAtrMult` REAL NOT NULL,
                        `tpAtrMult` REAL NOT NULL,
                        `trailingAtrMult` REAL NOT NULL,
                        `signalThreshold` REAL NOT NULL,
                        `notifyOnSignals` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`symbol`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `live_trades` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `symbol` TEXT NOT NULL,
                        `granularitySeconds` INTEGER NOT NULL,
                        `direction` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `lots` REAL NOT NULL,
                        `entryPrice` REAL NOT NULL,
                        `currentPrice` REAL NOT NULL,
                        `stopLoss` REAL NOT NULL,
                        `takeProfit` REAL NOT NULL,
                        `trailingStopAtrMult` REAL NOT NULL,
                        `unrealisedPnlUsd` REAL NOT NULL,
                        `realisedPnlUsd` REAL NOT NULL,
                        `exitReason` TEXT NOT NULL,
                        `agentSummary` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `openedAtMs` INTEGER NOT NULL,
                        `closedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_trades_symbol` ON `live_trades` (`symbol`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_trades_status` ON `live_trades` (`status`)")
            }
        }

        fun getInstance(context: Context): SpikePulseDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SpikePulseDatabase::class.java,
                    "spikepulse_cache.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
