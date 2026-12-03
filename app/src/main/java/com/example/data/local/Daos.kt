package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MarketSymbolDao {
    @Query("SELECT * FROM market_symbols ORDER BY isPinned DESC, sortOrder ASC, symbol ASC")
    fun observeAllSymbols(): Flow<List<MarketSymbolEntity>>

    @Query("SELECT * FROM market_symbols")
    suspend fun getAllSymbolsOnce(): List<MarketSymbolEntity>

    @Query("SELECT * FROM market_symbols WHERE symbol = :symbol LIMIT 1")
    suspend fun getSymbolOnce(symbol: String): MarketSymbolEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSymbols(symbols: List<MarketSymbolEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSymbol(symbol: MarketSymbolEntity)

    @Query("UPDATE market_symbols SET isPinned = :pinned WHERE symbol = :symbol")
    suspend fun setPinned(symbol: String, pinned: Boolean)

    @Query(
        "UPDATE market_symbols SET lastSpot = :spot, previousSpot = COALESCE(:previousSpot, previousSpot, :spot), " +
            "lastSpotEpoch = :epoch, lastFetchedAtMs = :fetchedAtMs, " +
            "pipSize = COALESCE(:pipSize, pipSize) WHERE symbol = :symbol"
    )
    suspend fun updateSpotPrice(
        symbol: String,
        spot: Double,
        previousSpot: Double?,
        epoch: Long?,
        fetchedAtMs: Long,
        pipSize: Int? = null
    )
}

@Dao
interface CandleDao {
    @Query(
        "SELECT * FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity " +
            "ORDER BY epoch ASC"
    )
    fun observeCandles(symbol: String, granularity: Int): Flow<List<CandleEntity>>

    @Query(
        "SELECT * FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity " +
            "ORDER BY epoch ASC"
    )
    suspend fun getCandlesOnce(symbol: String, granularity: Int): List<CandleEntity>

    @Query(
        "SELECT COUNT(*) FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity"
    )
    suspend fun getCandleCount(symbol: String, granularity: Int): Int

    @Query(
        "SELECT MAX(epoch) FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity"
    )
    suspend fun getLatestEpoch(symbol: String, granularity: Int): Long?

    @Query(
        "SELECT MIN(epoch) FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity"
    )
    suspend fun getEarliestEpoch(symbol: String, granularity: Int): Long?

    @Query("SELECT symbol, COUNT(*) as count FROM candles GROUP BY symbol")
    fun observeCandleCountsBySymbol(): Flow<List<SymbolCandleCount>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCandles(candles: List<CandleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCandle(candle: CandleEntity)

    @Query("DELETE FROM candles WHERE symbol = :symbol AND granularitySeconds = :granularity")
    suspend fun clearCandles(symbol: String, granularity: Int)

    @Query("DELETE FROM candles")
    suspend fun clearAllCandles()
}

data class SymbolCandleCount(
    val symbol: String,
    val count: Int
)

@Dao
interface CandleCacheMetaDao {
    @Query(
        "SELECT * FROM candle_cache_meta WHERE symbol = :symbol AND granularitySeconds = :granularity LIMIT 1"
    )
    suspend fun getMeta(symbol: String, granularity: Int): CandleCacheMetaEntity?

    @Query("SELECT * FROM candle_cache_meta")
    fun observeAllMeta(): Flow<List<CandleCacheMetaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: CandleCacheMetaEntity)

    @Query("DELETE FROM candle_cache_meta WHERE symbol = :symbol AND granularitySeconds = :granularity")
    suspend fun deleteMeta(symbol: String, granularity: Int)

    @Query("DELETE FROM candle_cache_meta")
    suspend fun clearAllMeta()
}

@Dao
interface PriceLevelDao {
    @Query("SELECT * FROM price_levels ORDER BY createdAtMs DESC")
    fun observeAllLevels(): Flow<List<PriceLevelEntity>>

    @Query("SELECT * FROM price_levels WHERE symbol = :symbol ORDER BY price DESC")
    fun observeLevelsForSymbol(symbol: String): Flow<List<PriceLevelEntity>>

    @Query("SELECT * FROM price_levels WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PriceLevelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLevel(level: PriceLevelEntity): Long

    @Query("DELETE FROM price_levels WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE price_levels SET isTriggered = :triggered WHERE id = :id")
    suspend fun setTriggered(id: Long, triggered: Boolean)

    @Query("UPDATE price_levels SET price = :price, label = :label, note = :note, type = :type WHERE id = :id")
    suspend fun updateLevel(id: Long, price: Double, label: String, note: String, type: String)
}

@Dao
interface UndoRedoDao {
    @Query("SELECT * FROM undo_redo_actions WHERE isUndone = 0 ORDER BY id DESC")
    fun observeUndoStack(): Flow<List<UndoRedoActionEntity>>

    @Query("SELECT * FROM undo_redo_actions WHERE isUndone = 1 ORDER BY id ASC")
    fun observeRedoStack(): Flow<List<UndoRedoActionEntity>>

    @Query("SELECT * FROM undo_redo_actions WHERE isUndone = 0 ORDER BY id DESC LIMIT 1")
    suspend fun peekUndo(): UndoRedoActionEntity?

    @Query("SELECT * FROM undo_redo_actions WHERE isUndone = 1 ORDER BY id ASC LIMIT 1")
    suspend fun peekRedo(): UndoRedoActionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(action: UndoRedoActionEntity): Long

    @Query("UPDATE undo_redo_actions SET isUndone = :undone WHERE id = :id")
    suspend fun setUndone(id: Long, undone: Boolean)

    @Query("UPDATE undo_redo_actions SET payloadJson = :payloadJson WHERE id = :id")
    suspend fun updatePayload(id: Long, payloadJson: String)

    @Query("DELETE FROM undo_redo_actions WHERE isUndone = 1")
    suspend fun clearRedoStack()

    @Query("DELETE FROM undo_redo_actions")
    suspend fun clearAll()
}

@Dao
interface AgentSettingsDao {
    @Query("SELECT * FROM agent_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AgentSettingsEntity?>

    @Query("SELECT * FROM agent_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettingsOnce(): AgentSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AgentSettingsEntity)
}

@Dao
interface BacktestRunDao {
    @Query("SELECT * FROM backtest_runs ORDER BY createdAtMs DESC LIMIT 20")
    fun observeRecentRuns(): Flow<List<BacktestRunEntity>>

    @Query("SELECT * FROM backtest_runs WHERE configHash = :configHash LIMIT 1")
    suspend fun getByHash(configHash: String): BacktestRunEntity?

    @Query("SELECT * FROM backtest_runs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BacktestRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: BacktestRunEntity): Long

    @Query("DELETE FROM backtest_runs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CapitalConfigDao {
    @Query("SELECT * FROM capital_config WHERE id = 1 LIMIT 1")
    fun observeConfig(): Flow<CapitalConfigEntity?>

    @Query("SELECT * FROM capital_config WHERE id = 1 LIMIT 1")
    suspend fun getConfigOnce(): CapitalConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: CapitalConfigEntity)
}

@Dao
interface LedgerTransactionDao {
    @Query("SELECT * FROM ledger_transactions ORDER BY createdAtMs DESC")
    fun observeAllTransactions(): Flow<List<LedgerTransactionEntity>>

    @Query("SELECT * FROM ledger_transactions ORDER BY createdAtMs DESC")
    suspend fun getAllTransactionsOnce(): List<LedgerTransactionEntity>

    @Query("SELECT * FROM ledger_transactions WHERE externalRef = :ref LIMIT 1")
    suspend fun getByExternalRef(ref: String): LedgerTransactionEntity?

    @Query("SELECT * FROM ledger_transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LedgerTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tx: LedgerTransactionEntity): Long

    @Query("DELETE FROM ledger_transactions WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WithdrawalRequestDao {
    @Query("SELECT * FROM withdrawal_requests ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<WithdrawalRequestEntity>>

    @Query("SELECT * FROM withdrawal_requests ORDER BY createdAtMs DESC")
    suspend fun getAllOnce(): List<WithdrawalRequestEntity>

    @Query("SELECT * FROM withdrawal_requests WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WithdrawalRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(request: WithdrawalRequestEntity): Long

    @Query("DELETE FROM withdrawal_requests WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ModelRecordDao {
    @Query("SELECT * FROM model_records ORDER BY updatedAtMs DESC")
    fun observeAllModels(): Flow<List<ModelRecordEntity>>

    @Query("SELECT * FROM model_records ORDER BY updatedAtMs DESC")
    suspend fun getAllModelsOnce(): List<ModelRecordEntity>

    @Query("SELECT * FROM model_records WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveModelOnce(): ModelRecordEntity?

    @Query("SELECT * FROM model_records WHERE symbol = :symbol ORDER BY isActive DESC, updatedAtMs DESC LIMIT 1")
    suspend fun getLatestForSymbolOnce(symbol: String): ModelRecordEntity?

    @Query("SELECT * FROM model_records WHERE modelId = :modelId LIMIT 1")
    suspend fun getById(modelId: String): ModelRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModel(model: ModelRecordEntity)

    @Query("UPDATE model_records SET isActive = (modelId = :activeId)")
    suspend fun setActiveModel(activeId: String)

    @Query("DELETE FROM model_records WHERE modelId = :modelId")
    suspend fun deleteById(modelId: String)
}

@Dao
interface TrainingSessionDao {
    @Query("SELECT * FROM training_sessions ORDER BY createdAtMs DESC LIMIT 20")
    fun observeRecentSessions(): Flow<List<TrainingSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: TrainingSessionEntity): Long
}

@Dao
interface SystemLogDao {
    @Query("SELECT * FROM system_logs ORDER BY createdAtMs DESC LIMIT 100")
    fun observeRecentLogs(): Flow<List<SystemLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: SystemLogEntity): Long

    @Query("DELETE FROM system_logs")
    suspend fun clearAll()
}

@Dao
interface SymbolAgentConfigDao {
    @Query("SELECT * FROM symbol_agent_configs ORDER BY isLiveEnabled DESC, updatedAtMs DESC")
    fun observeAllConfigs(): Flow<List<SymbolAgentConfigEntity>>

    @Query("SELECT * FROM symbol_agent_configs")
    suspend fun getAllConfigsOnce(): List<SymbolAgentConfigEntity>

    @Query("SELECT * FROM symbol_agent_configs WHERE symbol = :symbol LIMIT 1")
    suspend fun getConfigOnce(symbol: String): SymbolAgentConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: SymbolAgentConfigEntity)

    @Query("DELETE FROM symbol_agent_configs WHERE symbol = :symbol")
    suspend fun deleteBySymbol(symbol: String)
}

@Dao
interface LiveTradeDao {
    @Query("SELECT * FROM live_trades ORDER BY openedAtMs DESC LIMIT 120")
    fun observeAllTrades(): Flow<List<LiveTradeEntity>>

    @Query("SELECT * FROM live_trades WHERE status = 'OPEN' ORDER BY openedAtMs DESC")
    fun observeOpenTrades(): Flow<List<LiveTradeEntity>>

    @Query("SELECT * FROM live_trades WHERE status = 'OPEN'")
    suspend fun getOpenTradesOnce(): List<LiveTradeEntity>

    @Query("SELECT * FROM live_trades WHERE symbol = :symbol AND status = 'OPEN'")
    suspend fun getOpenTradesForSymbol(symbol: String): List<LiveTradeEntity>

    @Query("SELECT * FROM live_trades WHERE symbol = :symbol AND status = 'CLOSED' ORDER BY closedAtMs DESC LIMIT :limit")
    suspend fun getRecentClosedTradesForSymbol(symbol: String, limit: Int = 20): List<LiveTradeEntity>

    @Query("SELECT * FROM live_trades WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LiveTradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrade(trade: LiveTradeEntity): Long

    @Query("DELETE FROM live_trades WHERE id = :id")
    suspend fun deleteById(id: Long)
}
