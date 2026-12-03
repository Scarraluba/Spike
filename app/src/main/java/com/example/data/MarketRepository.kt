package com.example.data

import com.example.data.RepositoryMappers.backtestEntityFromJson
import com.example.data.RepositoryMappers.backtestEntityToJson
import com.example.data.RepositoryMappers.capitalEntityFromJson
import com.example.data.RepositoryMappers.capitalEntityToJson
import com.example.data.RepositoryMappers.epochHistoryToJson
import com.example.data.RepositoryMappers.levelEntityFromJson
import com.example.data.RepositoryMappers.settingsEntityFromJson
import com.example.data.RepositoryMappers.settingsEntityToJson
import com.example.data.RepositoryMappers.toBundle
import com.example.data.RepositoryMappers.toConfigs
import com.example.data.RepositoryMappers.toDomain
import com.example.data.RepositoryMappers.toEntity
import com.example.data.local.AgentSettingsDao
import com.example.data.local.AgentSettingsEntity
import com.example.data.local.BacktestRunDao
import com.example.data.local.CandleCacheMetaDao
import com.example.data.local.CandleCacheMetaEntity
import com.example.data.local.CandleDao
import com.example.data.local.CapitalConfigDao
import com.example.data.local.CapitalConfigEntity
import com.example.data.local.LedgerTransactionDao
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.LiveTradeDao
import com.example.data.local.LiveTradeEntity
import com.example.data.local.MarketSymbolDao
import com.example.data.local.ModelRecordDao
import com.example.data.local.PreferencesManager
import com.example.data.local.PriceLevelDao
import com.example.data.local.PriceLevelEntity
import com.example.data.local.SymbolAgentConfigDao
import com.example.data.local.SymbolAgentConfigEntity
import com.example.data.local.SystemLogDao
import com.example.data.local.SystemLogEntity
import com.example.data.local.ThemePreference
import com.example.data.local.TrainingSessionDao
import com.example.data.local.TrainingSessionEntity
import com.example.data.local.UndoRedoActionEntity
import com.example.data.local.UndoRedoDao
import com.example.data.local.UserPreferences
import com.example.data.local.WithdrawalRequestDao
import com.example.data.model.CacheFetchReport
import com.example.data.model.CacheSyncMode
import com.example.data.model.Candle
import com.example.data.model.ConnectionStatus
import com.example.data.model.IndexCategory
import com.example.data.model.MarketGroup
import com.example.data.model.MarketIndex
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.data.model.Timeframe
import com.example.data.remote.DerivAccountService
import com.example.data.remote.DerivAccountSnapshot
import com.example.data.remote.DerivOpenPosition
import com.example.data.remote.DerivStatementEntry
import com.example.data.remote.DerivWebSocketClient
import com.example.data.remote.defaultBoomCrashCatalog
import com.example.data.security.SecureTokenStore
import com.example.domain.trading.AccountFinancialState
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.AttentionDecision
import com.example.domain.trading.CapitalAndWithdrawalEngine
import com.example.domain.trading.CoordinatorDecision
import com.example.domain.trading.EpochTelemetry
import com.example.domain.trading.FeatureEngineer
import com.example.domain.trading.LedgerTransaction
import com.example.domain.trading.LedgerTransactionType
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.Mt5BacktestReport
import com.example.domain.trading.Mt5Backtester
import com.example.domain.trading.MultiHeadAttentionTrader
import com.example.domain.trading.NeuralNetArchitecture
import com.example.domain.trading.SpikePilotNeuralNet
import com.example.domain.trading.SpmModelMetadata
import com.example.domain.trading.SpmModelStorage
import com.example.domain.trading.TradeAction
import com.example.domain.trading.TradeDirection
import com.example.domain.trading.TradeExitReason
import com.example.domain.trading.TradingAgentCoordinator
import com.example.domain.trading.TrainingConfig
import com.example.domain.trading.TrainingOutcome
import com.example.domain.trading.TrainingSimFrame
import com.example.domain.trading.WithdrawalRequest
import com.example.domain.trading.WithdrawalStatus
import com.example.notifications.TradingNotificationCategory
import com.example.notifications.TradingNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AlertTriggeredEvent(
    val symbol: String,
    val label: String,
    val targetPrice: Double,
    val spotPrice: Double
)

data class MtfCandlesBundle(
    val m15: List<Candle> = emptyList(),
    val h1: List<Candle> = emptyList(),
    val h4: List<Candle> = emptyList(),
    val d1: List<Candle> = emptyList(),
    val syncedAtMs: Long = 0L
)

class MarketRepository(
    private val symbolDao: MarketSymbolDao,
    private val candleDao: CandleDao,
    private val cacheMetaDao: CandleCacheMetaDao,
    private val priceLevelDao: PriceLevelDao,
    private val undoRedoDao: UndoRedoDao,
    private val preferencesManager: PreferencesManager,
    private val wsClient: DerivWebSocketClient,
    private val agentSettingsDao: AgentSettingsDao? = null,
    private val backtestRunDao: BacktestRunDao? = null,
    private val capitalConfigDao: CapitalConfigDao? = null,
    private val ledgerTransactionDao: LedgerTransactionDao? = null,
    private val withdrawalRequestDao: WithdrawalRequestDao? = null,
    private val modelRecordDao: ModelRecordDao? = null,
    private val trainingSessionDao: TrainingSessionDao? = null,
    private val systemLogDao: SystemLogDao? = null,
    private val accountService: DerivAccountService? = null,
    private val tokenStore: SecureTokenStore? = null,
    private val appFilesDir: File? = null,
    private val symbolAgentConfigDao: SymbolAgentConfigDao? = null,
    private val liveTradeDao: LiveTradeDao? = null,
    private val notificationManager: TradingNotificationManager? = null
) {
    companion object {
        private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L // 6 hours
        private const val WATCHLIST_QUOTE_TTL_MS = 20_000L // 20 seconds
        private const val CANDLE_FRESH_SYNC_TTL_MS = 15_000L // 15 seconds
        private const val MTF_SYNC_TTL_MS = 45_000L // 45 seconds cache for M15/H1/H4/D1
        private const val INITIAL_CANDLE_COUNT = 220
        private const val BACKFILL_CANDLE_COUNT = 120
        private const val MAX_INITIAL_QUOTE_SYNC = 18

        private const val ACTION_PIN_TOGGLE = "PIN_TOGGLE"
        private const val ACTION_ADD_LEVEL = "ADD_LEVEL"
        private const val ACTION_DELETE_LEVEL = "DELETE_LEVEL"
        private const val ACTION_UPDATE_LEVEL = "UPDATE_LEVEL"
        private const val ACTION_REARM_ALERT = "REARM_ALERT"
        private const val ACTION_UPDATE_AGENT_SETTINGS = "UPDATE_AGENT_SETTINGS"
        private const val ACTION_DELETE_BACKTEST_RUN = "DELETE_BACKTEST_RUN"
        private const val ACTION_UPDATE_CAPITAL_CONFIG = "UPDATE_CAPITAL_CONFIG"
        private const val ACTION_ADD_LEDGER_TX = "ADD_LEDGER_TX"
        private const val ACTION_CREATE_WITHDRAWAL = "CREATE_WITHDRAWAL"
        private const val ACTION_CANCEL_WITHDRAWAL = "CANCEL_WITHDRAWAL"
        private const val ACTION_ACTIVATE_MODEL = "ACTIVATE_MODEL"
        private const val ACTION_UPDATE_TRAINING_SETTINGS = "UPDATE_TRAINING_SETTINGS"
        private const val ACTION_UPDATE_SYMBOL_AGENT = "UPDATE_SYMBOL_AGENT"
        private const val ACTION_SET_INITIAL_DEPOSIT = "SET_INITIAL_DEPOSIT"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _lastCacheReport = MutableStateFlow<CacheFetchReport?>(null)
    val lastCacheReport: StateFlow<CacheFetchReport?> = _lastCacheReport.asStateFlow()

    private val _alertTriggeredEvents = MutableSharedFlow<AlertTriggeredEvent>(extraBufferCapacity = 16)
    val alertTriggeredEvents: SharedFlow<AlertTriggeredEvent> = _alertTriggeredEvents.asSharedFlow()

    private val _notificationEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val notificationEvents: SharedFlow<String> = _notificationEvents.asSharedFlow()

    private val _activeNeuralNetState = MutableStateFlow<SpikePilotNeuralNet?>(null)
    val activeNeuralNetState: StateFlow<SpikePilotNeuralNet?> = _activeNeuralNetState.asStateFlow()

    private val _trainingSimFrame = MutableStateFlow<TrainingSimFrame?>(null)
    val trainingSimFrame: StateFlow<TrainingSimFrame?> = _trainingSimFrame.asStateFlow()

    private val _perSymbolAgentDecisions = MutableStateFlow<Map<String, CoordinatorDecision>>(emptyMap())
    val perSymbolAgentDecisions: StateFlow<Map<String, CoordinatorDecision>> = _perSymbolAgentDecisions.asStateFlow()

    private val _mtfBundles = MutableStateFlow<Map<String, MtfCandlesBundle>>(emptyMap())
    val mtfBundles: StateFlow<Map<String, MtfCandlesBundle>> = _mtfBundles.asStateFlow()

    private val perSymbolNeuralNets = ConcurrentHashMap<String, SpikePilotNeuralNet>()
    private val lastAgentEvalMs = ConcurrentHashMap<String, Long>()
    private var lastWithdrawalMilestoneNotifiedMs = 0L

    private val trainingPauseFlag = AtomicBoolean(false)
    private val lastOhlcPersistTimeMs = ConcurrentHashMap<String, Long>()
    private var activeSubscribedKey: Pair<String, Int>? = null

    val connectionStatus: StateFlow<ConnectionStatus> = wsClient.connectionStatus
    val lastError: StateFlow<String?> = wsClient.lastError
    val preferences: Flow<UserPreferences> = preferencesManager.preferences

    val accountSnapshot: StateFlow<DerivAccountSnapshot> =
        accountService?.accountSnapshot ?: MutableStateFlow(DerivAccountSnapshot())
    val statementEntries: StateFlow<List<DerivStatementEntry>> =
        accountService?.statementEntries ?: MutableStateFlow(emptyList())
    val openPositions: StateFlow<List<DerivOpenPosition>> =
        accountService?.openPositions ?: MutableStateFlow(emptyList())

    val marketIndices: Flow<List<MarketIndex>> = combine(
        symbolDao.observeAllSymbols(),
        candleDao.observeCandleCountsBySymbol()
    ) { entities, counts ->
        val countMap = counts.associate { it.symbol to it.count }
        entities.map { entity ->
            entity.toDomain(cachedCandleCount = countMap[entity.symbol] ?: 0)
        }
    }

    val allPriceLevels: Flow<List<PriceLevel>> = priceLevelDao.observeAllLevels().map { list ->
        list.map { it.toDomain() }
    }

    private val attentionTrader = MultiHeadAttentionTrader()
    private val backtester = Mt5Backtester(attentionTrader)

    val undoStack: Flow<List<UndoRedoActionEntity>> = undoRedoDao.observeUndoStack()
    val redoStack: Flow<List<UndoRedoActionEntity>> = undoRedoDao.observeRedoStack()

    val canUndo: Flow<Boolean> = undoStack.map { it.isNotEmpty() }
    val canRedo: Flow<Boolean> = redoStack.map { it.isNotEmpty() }
    val nextUndoDescription: Flow<String?> = undoStack.map { it.firstOrNull()?.description }
    val nextRedoDescription: Flow<String?> = redoStack.map { it.firstOrNull()?.description }

    val agentSettingsFlow: Flow<Pair<Mt5BacktestConfig, AgentHeadConfig>> =
        (agentSettingsDao?.observeSettings() ?: flowOf(null)).map { entity ->
            (entity ?: AgentSettingsEntity()).toConfigs()
        }

    val recentBacktestRuns: Flow<List<Mt5BacktestReport>> =
        (backtestRunDao?.observeRecentRuns() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain(fromCache = true) }
        }

    val capitalConfigFlow: Flow<FullCapitalConfigBundle> =
        (capitalConfigDao?.observeConfig() ?: flowOf(null)).map { entity ->
            (entity ?: CapitalConfigEntity()).toBundle()
        }

    val ledgerTransactionsFlow: Flow<List<LedgerTransaction>> =
        (ledgerTransactionDao?.observeAllTransactions() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    val withdrawalRequestsFlow: Flow<List<WithdrawalRequest>> =
        (withdrawalRequestDao?.observeAll() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    val savedModelsFlow: Flow<List<SpmModelMetadata>> =
        (modelRecordDao?.observeAllModels() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    val trainingSessionsFlow: Flow<List<TrainingSessionSummary>> =
        (trainingSessionDao?.observeRecentSessions() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    val systemLogsFlow: Flow<List<SystemLogEntity>> =
        systemLogDao?.observeRecentLogs() ?: flowOf(emptyList())

    val symbolAgentConfigsFlow: Flow<List<SymbolAgentConfig>> =
        (symbolAgentConfigDao?.observeAllConfigs() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    val liveTradesFlow: Flow<List<LiveTradeRecord>> =
        (liveTradeDao?.observeAllTrades() ?: flowOf(emptyList())).map { list ->
            list.map { it.toDomain() }
        }

    init {
        scope.launch {
            seedDefaultCatalogIfEmpty()
            loadActiveNeuralModelFromDisk()
            reconnectSavedDerivTokenIfAny()
        }
        observeLiveStreams()
    }

    fun startConnection() {
        wsClient.connect()
    }

    fun reconnectNow() {
        activeSubscribedKey = null
        wsClient.reconnectNow()
    }

    fun observeCandles(symbol: String, granularitySeconds: Int): Flow<List<Candle>> =
        candleDao.observeCandles(symbol, granularitySeconds).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeLevelsForSymbol(symbol: String): Flow<List<PriceLevel>> =
        priceLevelDao.observeLevelsForSymbol(symbol).map { entities ->
            entities.map { it.toDomain() }
        }

    private suspend fun seedDefaultCatalogIfEmpty() {
        val existing = symbolDao.getAllSymbolsOnce()
        if (existing.isEmpty()) {
            symbolDao.upsertSymbols(defaultBoomCrashCatalog().map { it.toEntity() })
        }
        if (capitalConfigDao != null && capitalConfigDao.getConfigOnce() == null) {
            capitalConfigDao.upsertConfig(CapitalConfigEntity())
        }
        // Ensure Initial Account Deposit exists so equity & live AI agents start with working capital
        val lDao = ledgerTransactionDao
        if (lDao != null) {
            val allTx = lDao.getAllTransactionsOnce()
            if (allTx.none { it.type == LedgerTransactionType.DEPOSIT.name }) {
                val initAmt = agentSettingsDao?.getSettingsOnce()?.initialDeposit?.takeIf { it > 0.0 } ?: 1000.0
                lDao.insert(
                    LedgerTransactionEntity(
                        externalRef = "initial_deposit",
                        type = LedgerTransactionType.DEPOSIT.name,
                        amountUsd = initAmt,
                        currency = "USD",
                        note = "Initial Account Deposit"
                    )
                )
            }
        }
    }

    private suspend fun loadActiveNeuralModelFromDisk() {
        val allModels = modelRecordDao?.getAllModelsOnce().orEmpty()
        perSymbolNeuralNets.clear()
        for (rec in allModels) {
            if (perSymbolNeuralNets.containsKey(rec.symbol)) continue
            val file = File(rec.filePath)
            if (!file.exists()) continue
            runCatching {
                val loaded = SpmModelStorage.loadWithRecovery(file, isActive = rec.isActive)
                perSymbolNeuralNets[rec.symbol] = loaded.network
                if (rec.isActive || _activeNeuralNetState.value == null) {
                    _activeNeuralNetState.value = loaded.network
                }
                if (loaded.recoveredFromBackup) {
                    logSystemEvent(
                        category = "TRAINING",
                        level = "WARN",
                        title = "Recovered .spm model from backup",
                        detail = "${rec.modelName} restored cleanly using .spm.bak SHA-256 verification"
                    )
                }
            }
        }
    }

    private suspend fun reconnectSavedDerivTokenIfAny() {
        val store = tokenStore ?: return
        val svc = accountService ?: return
        val savedTok = store.getToken() ?: return
        val appId = store.getAppId()
        svc.connectAndAuthorize(savedTok, appId).onSuccess { snap ->
            syncStatementToLedger(snap.currency)
            logSystemEvent("ACCOUNT", "INFO", "Deriv account authorised", "Connected ${snap.loginId} (${snap.currency})")
        }
    }

    private fun observeLiveStreams() {
        scope.launch {
            wsClient.liveTicks.collect { tick ->
                val existing = symbolDao.getSymbolOnce(tick.symbol)
                val prev = existing?.lastSpot
                symbolDao.updateSpotPrice(
                    symbol = tick.symbol,
                    spot = tick.quote,
                    previousSpot = if (prev != null && prev != tick.quote) prev else null,
                    epoch = tick.epoch,
                    fetchedAtMs = System.currentTimeMillis(),
                    pipSize = tick.pipSize
                )
                checkAlertsForPrice(tick.symbol, tick.quote)
                processLiveTickForAgents(tick.symbol, tick.quote)
            }
        }

        scope.launch {
            wsClient.liveOhlc.collect { event ->
                val candle = event.candle
                candleDao.upsertCandle(candle.toEntity())

                val key = "${candle.symbol}_${candle.granularitySeconds}"
                val nowMs = System.currentTimeMillis()
                val lastPersist = lastOhlcPersistTimeMs[key] ?: 0L
                if (nowMs - lastPersist >= 3_000L) {
                    lastOhlcPersistTimeMs[key] = nowMs
                    val meta = cacheMetaDao.getMeta(candle.symbol, candle.granularitySeconds)
                    val count = candleDao.getCandleCount(candle.symbol, candle.granularitySeconds)
                    cacheMetaDao.upsertMeta(
                        CandleCacheMetaEntity(
                            symbol = candle.symbol,
                            granularitySeconds = candle.granularitySeconds,
                            earliestEpoch = minOf(meta?.earliestEpoch ?: candle.epoch, candle.epoch),
                            latestEpoch = maxOf(meta?.latestEpoch ?: candle.epoch, candle.epoch),
                            lastSyncedAtMs = nowMs,
                            candleCount = count
                        )
                    )
                }

                val existing = symbolDao.getSymbolOnce(candle.symbol)
                val prev = existing?.lastSpot
                symbolDao.updateSpotPrice(
                    symbol = candle.symbol,
                    spot = candle.close,
                    previousSpot = if (prev != null && prev != candle.close) prev else null,
                    epoch = candle.epoch,
                    fetchedAtMs = nowMs,
                    pipSize = event.pipSize
                )
                checkAlertsForPrice(candle.symbol, candle.close)
                processLiveTickForAgents(candle.symbol, candle.close)
            }
        }

        scope.launch {
            wsClient.connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED) {
                    val prefs = preferencesManager.preferences.first()
                    launch {
                        ensureCandlesLoaded(
                            symbol = prefs.selectedSymbol,
                            granularitySeconds = prefs.selectedGranularity,
                            forceRefresh = false
                        )
                    }
                    launch {
                        ensureMultiTimeframeCandlesLoaded(prefs.selectedSymbol)
                    }
                    launch {
                        subscribePinnedLiveTicks()
                    }
                    launch {
                        refreshStaleWatchlistQuotes(force = false)
                    }
                    launch {
                        syncCatalogIfStale()
                    }
                }
            }
        }
    }

    /**
     * Discovers Boom/Crash, Volatility, Forex & Commodities from Deriv only when catalog is stale.
     */
    suspend fun syncCatalogIfStale(force: Boolean = false) {
        seedDefaultCatalogIfEmpty()
        val prefs = preferencesManager.preferences.first()
        val nowMs = System.currentTimeMillis()
        val existingSymbols = symbolDao.getAllSymbolsOnce()
        val hasMultiMarket = existingSymbols.any { it.marketGroup != MarketGroup.BOOM_CRASH.name }
        if (!force && hasMultiMarket && (nowMs - prefs.lastCatalogSyncMs) < CATALOG_TTL_MS) {
            preferencesManager.incrementFullFetchesSaved()
            return
        }

        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return

        wsClient.fetchAllMarketSymbols().onSuccess { remoteList ->
            if (remoteList.isNotEmpty()) {
                val existingBySymbol = existingSymbols.associateBy { it.symbol }
                val merged = remoteList.map { remote ->
                    val old = existingBySymbol[remote.symbol]
                    if (old != null) {
                        remote.copy(
                            lastSpot = old.lastSpot,
                            previousSpot = old.previousSpot,
                            lastSpotEpoch = old.lastSpotEpoch,
                            lastFetchedAtMs = old.lastFetchedAtMs,
                            isPinned = old.isPinned
                        ).toEntity()
                    } else {
                        remote.toEntity()
                    }
                }
                symbolDao.upsertSymbols(merged)
                preferencesManager.setLastCatalogSyncMs(nowMs)
                logSystemEvent(
                    category = "MARKET",
                    level = "INFO",
                    title = "Discovered ${merged.size} Deriv instruments",
                    detail = "Synced Boom/Crash, Volatility, Forex & Commodities catalog"
                )
            }
        }
    }

    /**
     * Refreshes spot prices for priority symbols whose cached price is older than 20s (or missing).
     */
    suspend fun refreshStaleWatchlistQuotes(force: Boolean = false) {
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return
        val nowMs = System.currentTimeMillis()
        val symbols = symbolDao.getAllSymbolsOnce()
            .sortedWith(compareByDescending<com.example.data.local.MarketSymbolEntity> { it.isPinned }.thenBy { it.sortOrder })
            .take(MAX_INITIAL_QUOTE_SYNC)

        var skippedFromCache = 0
        kotlinx.coroutines.coroutineScope {
            symbols.forEach { sym ->
                val isFresh = !force && sym.lastSpot != null && (nowMs - sym.lastFetchedAtMs) < WATCHLIST_QUOTE_TTL_MS
                if (isFresh) {
                    skippedFromCache++
                } else {
                    launch {
                        wsClient.fetchLatestSpotQuote(sym.symbol).onSuccess { pair ->
                            if (pair != null) {
                                val (latest, prev) = pair
                                symbolDao.updateSpotPrice(
                                    symbol = sym.symbol,
                                    spot = latest,
                                    previousSpot = prev ?: sym.lastSpot,
                                    epoch = System.currentTimeMillis() / 1000L,
                                    fetchedAtMs = System.currentTimeMillis()
                                )
                            }
                        }
                    }
                }
            }
        }

        if (skippedFromCache > 0) {
            preferencesManager.incrementFullFetchesSaved()
        }
    }

    suspend fun subscribePinnedLiveTicks() {
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return
        val pinned = symbolDao.getAllSymbolsOnce()
            .filter { it.isPinned }
            .map { it.symbol }
        val liveEnabled = symbolAgentConfigDao?.getAllConfigsOnce()
            ?.filter { it.isLiveEnabled }
            ?.map { it.symbol }
            .orEmpty()
        val openTradeSymbols = liveTradeDao?.getOpenTradesOnce()
            ?.map { it.symbol }
            .orEmpty()
        val combined = (pinned + liveEnabled + openTradeSymbols)
            .distinct()
            .ifEmpty { listOf("BOOM1000", "CRASH1000") }
        wsClient.subscribeTicksForSymbols(combined)
    }

    /**
     * Fetches & caches M15, H1, H4 & D1 candles for multi-timeframe AI analysis and charts,
     * skipping already-fresh timeframes to minimize API calls.
     */
    suspend fun ensureMultiTimeframeCandlesLoaded(symbol: String, force: Boolean = false): MtfCandlesBundle {
        val nowMs = System.currentTimeMillis()
        val existingBundle = _mtfBundles.value[symbol]
        if (!force && existingBundle != null && (nowMs - existingBundle.syncedAtMs) < MTF_SYNC_TTL_MS) {
            return existingBundle
        }

        suspend fun loadTf(tf: Timeframe): List<Candle> {
            val g = tf.granularitySeconds
            val cached = candleDao.getCandlesOnce(symbol, g).map { it.toDomain() }
            val meta = cacheMetaDao.getMeta(symbol, g)
            val isFresh = cached.size >= 30 && meta != null && (nowMs - meta.lastSyncedAtMs) < MTF_SYNC_TTL_MS
            if (!force && isFresh) return cached
            if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) return cached

            val latestEpoch = candleDao.getLatestEpoch(symbol, g)
            val res = if (cached.size >= 30 && latestEpoch != null) {
                wsClient.fetchCandles(symbol, g, startEpoch = latestEpoch, endEpoch = null, count = null, subscribe = false)
            } else {
                wsClient.fetchCandles(symbol, g, startEpoch = null, endEpoch = null, count = 90, subscribe = false)
            }
            res.onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    candleDao.upsertCandles(fetched.map { it.toEntity() })
                }
                val newTotal = candleDao.getCandleCount(symbol, g)
                val newEarliest = candleDao.getEarliestEpoch(symbol, g) ?: 0L
                val newLatest = candleDao.getLatestEpoch(symbol, g) ?: 0L
                cacheMetaDao.upsertMeta(
                    CandleCacheMetaEntity(symbol, g, newEarliest, newLatest, nowMs, newTotal)
                )
            }
            return candleDao.getCandlesOnce(symbol, g).map { it.toDomain() }
        }

        val bundle = kotlinx.coroutines.coroutineScope {
            val m15 = async { loadTf(Timeframe.M15) }
            val h1 = async { loadTf(Timeframe.H1) }
            val h4 = async { loadTf(Timeframe.H4) }
            val d1 = async { loadTf(Timeframe.D1) }
            MtfCandlesBundle(
                m15 = m15.await(),
                h1 = h1.await(),
                h4 = h4.await(),
                d1 = d1.await(),
                syncedAtMs = System.currentTimeMillis()
            )
        }
        _mtfBundles.value = _mtfBundles.value + (symbol to bundle)
        return bundle
    }

    /**
     * Smart candle caching with incremental delta sync & local Room cache reuse.
     */
    suspend fun ensureCandlesLoaded(
        symbol: String,
        granularitySeconds: Int,
        forceRefresh: Boolean = false
    ) {
        val cachedCount = candleDao.getCandleCount(symbol, granularitySeconds)
        val latestEpoch = candleDao.getLatestEpoch(symbol, granularitySeconds)
        val earliestEpoch = candleDao.getEarliestEpoch(symbol, granularitySeconds)
        val meta = cacheMetaDao.getMeta(symbol, granularitySeconds)
        val nowMs = System.currentTimeMillis()
        val nowEpoch = nowMs / 1000L

        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
            _lastCacheReport.value = CacheFetchReport(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                cachedBeforeCount = cachedCount,
                newlyFetchedCount = 0,
                totalCachedCount = cachedCount,
                mode = CacheSyncMode.OFFLINE_CACHE_ONLY,
                lastSyncAtMs = meta?.lastSyncedAtMs ?: nowMs
            )
            return
        }

        val isAlreadySubscribed = activeSubscribedKey == (symbol to granularitySeconds)
        val isFresh = cachedCount >= 30 &&
            latestEpoch != null &&
            meta != null &&
            (nowEpoch - latestEpoch) < granularitySeconds &&
            (nowMs - meta.lastSyncedAtMs) < CANDLE_FRESH_SYNC_TTL_MS

        if (!forceRefresh && isFresh && isAlreadySubscribed) {
            preferencesManager.incrementFullFetchesSaved()
            _lastCacheReport.value = CacheFetchReport(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                cachedBeforeCount = cachedCount,
                newlyFetchedCount = 0,
                totalCachedCount = cachedCount,
                mode = CacheSyncMode.CACHE_HIT_FRESH,
                lastSyncAtMs = meta!!.lastSyncedAtMs
            )
            return
        }

        val result = if (cachedCount >= 30 && latestEpoch != null) {
            val deltaStart = maxOf(latestEpoch, nowEpoch - 240L * granularitySeconds)
            wsClient.fetchCandles(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                startEpoch = deltaStart,
                endEpoch = null,
                count = null,
                subscribe = true
            )
        } else {
            wsClient.fetchCandles(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                startEpoch = null,
                endEpoch = null,
                count = INITIAL_CANDLE_COUNT,
                subscribe = true
            )
        }

        result.onSuccess { fetched ->
            activeSubscribedKey = symbol to granularitySeconds
            if (fetched.isNotEmpty()) {
                candleDao.upsertCandles(fetched.map { it.toEntity() })
            }
            val newTotal = candleDao.getCandleCount(symbol, granularitySeconds)
            val newEarliest = candleDao.getEarliestEpoch(symbol, granularitySeconds) ?: (earliestEpoch ?: 0L)
            val newLatest = candleDao.getLatestEpoch(symbol, granularitySeconds) ?: (latestEpoch ?: 0L)

            cacheMetaDao.upsertMeta(
                CandleCacheMetaEntity(
                    symbol = symbol,
                    granularitySeconds = granularitySeconds,
                    earliestEpoch = newEarliest,
                    latestEpoch = newLatest,
                    lastSyncedAtMs = nowMs,
                    candleCount = newTotal
                )
            )

            val mode = if (cachedCount >= 30 && latestEpoch != null) {
                preferencesManager.incrementFullFetchesSaved()
                if (fetched.size <= 1 && isFresh) CacheSyncMode.CACHE_HIT_FRESH else CacheSyncMode.DELTA_SYNC
            } else {
                CacheSyncMode.INITIAL_FILL
            }

            fetched.lastOrNull()?.let { latestBar ->
                val sym = symbolDao.getSymbolOnce(symbol)
                symbolDao.updateSpotPrice(
                    symbol = symbol,
                    spot = latestBar.close,
                    previousSpot = sym?.lastSpot ?: latestBar.open,
                    epoch = latestBar.epoch,
                    fetchedAtMs = nowMs
                )
            }

            _lastCacheReport.value = CacheFetchReport(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                cachedBeforeCount = cachedCount,
                newlyFetchedCount = fetched.size,
                totalCachedCount = newTotal,
                mode = mode,
                lastSyncAtMs = nowMs
            )
        }.onFailure {
            _lastCacheReport.value = CacheFetchReport(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                cachedBeforeCount = cachedCount,
                newlyFetchedCount = 0,
                totalCachedCount = cachedCount,
                mode = CacheSyncMode.OFFLINE_CACHE_ONLY,
                lastSyncAtMs = meta?.lastSyncedAtMs ?: nowMs
            )
        }
    }

    suspend fun loadOlderCandles(symbol: String, granularitySeconds: Int): Result<Int> {
        val earliestEpoch = candleDao.getEarliestEpoch(symbol, granularitySeconds)
            ?: return Result.success(0)
        val cachedBefore = candleDao.getCandleCount(symbol, granularitySeconds)
        if (wsClient.connectionStatus.value != ConnectionStatus.CONNECTED) {
            return Result.failure(IllegalStateException("Offline: cannot load older candles"))
        }

        val res = wsClient.fetchCandles(
            symbol = symbol,
            granularitySeconds = granularitySeconds,
            startEpoch = null,
            endEpoch = earliestEpoch - 1,
            count = BACKFILL_CANDLE_COUNT,
            subscribe = false
        )

        return res.map { older ->
            if (older.isNotEmpty()) {
                candleDao.upsertCandles(older.map { it.toEntity() })
            }
            val nowMs = System.currentTimeMillis()
            val total = candleDao.getCandleCount(symbol, granularitySeconds)
            val newEarliest = candleDao.getEarliestEpoch(symbol, granularitySeconds) ?: earliestEpoch
            val newLatest = candleDao.getLatestEpoch(symbol, granularitySeconds) ?: earliestEpoch
            cacheMetaDao.upsertMeta(
                CandleCacheMetaEntity(
                    symbol = symbol,
                    granularitySeconds = granularitySeconds,
                    earliestEpoch = newEarliest,
                    latestEpoch = newLatest,
                    lastSyncedAtMs = nowMs,
                    candleCount = total
                )
            )
            preferencesManager.incrementFullFetchesSaved()
            _lastCacheReport.value = CacheFetchReport(
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                cachedBeforeCount = cachedBefore,
                newlyFetchedCount = older.size,
                totalCachedCount = total,
                mode = CacheSyncMode.BACKFILL_OLDER,
                lastSyncAtMs = nowMs
            )
            older.size
        }
    }

    suspend fun clearCachedCandlesForSymbol(symbol: String, granularitySeconds: Int) {
        candleDao.clearCandles(symbol, granularitySeconds)
        cacheMetaDao.deleteMeta(symbol, granularitySeconds)
        activeSubscribedKey = null
        ensureCandlesLoaded(symbol, granularitySeconds, forceRefresh = true)
    }

    // --- Preferences ---

    suspend fun selectSymbol(symbol: String) = preferencesManager.setSelectedSymbol(symbol)
    suspend fun selectGranularity(granularitySeconds: Int) = preferencesManager.setSelectedGranularity(granularitySeconds)
    suspend fun setCategoryFilter(filter: String) = preferencesManager.setCategoryFilter(filter)
    suspend fun setShowSpikeMarkers(show: Boolean) = preferencesManager.setShowSpikeMarkers(show)
    suspend fun setThemePreference(theme: ThemePreference) = preferencesManager.setThemePreference(theme)

    // --- Multi-Agent & Local Neural Training + .spm Storage ---

    fun evaluateLatestDecision(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig
    ): AttentionDecision? {
        if (candles.size < 10) return null
        val indicators = attentionTrader.buildIndicators(candles, category)
        return attentionTrader.evaluateAtBar(
            candles = candles,
            barIndex = candles.lastIndex,
            category = category,
            levels = levels,
            mt5Config = mt5Config,
            headConfig = headConfig,
            indicators = indicators,
            currentBalance = mt5Config.initialDeposit
        )
    }

    fun neuralNetForSymbol(symbol: String): SpikePilotNeuralNet? =
        perSymbolNeuralNets[symbol] ?: _activeNeuralNetState.value

    fun evaluateCoordinatorDecision(
        symbol: String,
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig,
        capitalState: AccountFinancialState,
        capitalBundle: FullCapitalConfigBundle,
        latestReport: Mt5BacktestReport?
    ): CoordinatorDecision? {
        if (candles.size < 16) return null
        var consecLoss = 0
        latestReport?.trades?.asReversed()?.forEach { t ->
            if (t.netProfit < 0) consecLoss++ else return@forEach
        }
        val mtf = _mtfBundles.value[symbol]
        val matrix = FeatureEngineer.extractCausalFeatures(
            candles = candles,
            category = category,
            levels = levels,
            m15Candles = mtf?.m15.orEmpty(),
            h1Candles = mtf?.h1.orEmpty(),
            h4Candles = mtf?.h4.orEmpty(),
            d1Candles = mtf?.d1.orEmpty()
        )
        val decision = TradingAgentCoordinator.evaluate(
            candles = candles,
            category = category,
            levels = levels,
            mt5Config = mt5Config,
            headConfig = headConfig,
            attentionTrader = attentionTrader,
            neuralNet = neuralNetForSymbol(symbol),
            capitalState = capitalState,
            protectionRules = capitalBundle.protection,
            withdrawalConfig = capitalBundle.withdrawal,
            recentConsecutiveLosses = consecLoss,
            dailyLossPct = 0.0,
            currentDrawdownPct = latestReport?.maxDrawdownPct ?: 0.0,
            m15Candles = mtf?.m15.orEmpty(),
            h1Candles = mtf?.h1.orEmpty(),
            h4Candles = mtf?.h4.orEmpty(),
            d1Candles = mtf?.d1.orEmpty()
        )
        if (decision != null && matrix.features.isNotEmpty()) {
            val currentMap = _perSymbolAgentDecisions.value
            if (currentMap[symbol] != decision) {
                _perSymbolAgentDecisions.value = currentMap + (symbol to decision)
            }
        }
        return decision
    }

    suspend fun updateSymbolAgentConfigWithUndo(
        newConfig: SymbolAgentConfig,
        description: String
    ) {
        val dao = symbolAgentConfigDao ?: return
        val oldEntity = dao.getConfigOnce(newConfig.symbol)
        val newEntity = newConfig.copy(updatedAtMs = System.currentTimeMillis()).toEntity()
        dao.upsertConfig(newEntity)

        val payload = JSONObject()
            .put("symbol", newConfig.symbol)
            .put("hadOld", oldEntity != null)
            .put("old", symbolAgentToJson(oldEntity ?: SymbolAgentConfigEntity(symbol = newConfig.symbol)))
            .put("new", symbolAgentToJson(newEntity))
        recordUndoableAction(ACTION_UPDATE_SYMBOL_AGENT, description, payload)
        logSystemEvent(
            "AGENT",
            "INFO",
            description,
            "${newConfig.symbol} (${Timeframe.fromSeconds(newConfig.granularitySeconds).label}) • Live=${newConfig.isLiveEnabled}"
        )

        if (newConfig.isLiveEnabled) {
            subscribePinnedLiveTicks()
            scope.launch {
                ensureCandlesLoaded(newConfig.symbol, newConfig.granularitySeconds, forceRefresh = false)
                ensureMultiTimeframeCandlesLoaded(newConfig.symbol)
                evaluateSymbolLiveAgent(newConfig.symbol, allowExecute = true)
            }
        } else {
            scope.launch {
                evaluateSymbolLiveAgent(newConfig.symbol, allowExecute = false)
            }
        }
    }

    suspend fun evaluateSymbolLiveAgent(
        symbol: String,
        allowExecute: Boolean = true
    ): CoordinatorDecision? {
        val symEntity = symbolDao.getSymbolOnce(symbol) ?: return null
        val category = runCatching { IndexCategory.valueOf(symEntity.category) }.getOrDefault(IndexCategory.NEUTRAL)
        val group = runCatching { MarketGroup.valueOf(symEntity.marketGroup) }.getOrDefault(MarketGroup.BOOM_CRASH)
        val agentCfg = symbolAgentConfigDao?.getConfigOnce(symbol)?.toDomain()
            ?: SymbolAgentConfig(symbol = symbol)
        val granularity = agentCfg.granularitySeconds
        var candles = candleDao.getCandlesOnce(symbol, granularity).map { it.toDomain() }
        if (candles.size < 20 && wsClient.connectionStatus.value == ConnectionStatus.CONNECTED) {
            ensureCandlesLoaded(symbol, granularity, forceRefresh = false)
            candles = candleDao.getCandlesOnce(symbol, granularity).map { it.toDomain() }
        }
        if (candles.size < 16) return null

        val levels = priceLevelDao.observeLevelsForSymbol(symbol).first().map { it.toDomain() }
        val (baseMt5, headCfg) = (agentSettingsDao?.getSettingsOnce() ?: AgentSettingsEntity()).toConfigs()
        val contractSize = MarketIndex.defaultContractSize(group, symbol)
        val mt5Cfg = baseMt5.copy(
            contractSize = contractSize,
            riskPercent = agentCfg.riskPercentOverride,
            slAtrMultiplier = agentCfg.slAtrMult,
            tpAtrMultiplier = agentCfg.tpAtrMult,
            trailingStopAtrMultiplier = agentCfg.trailingAtrMult,
            signalThreshold = agentCfg.signalThreshold
        )
        val capBundle = (capitalConfigDao?.getConfigOnce() ?: CapitalConfigEntity()).toBundle()
        val transactions = ledgerTransactionDao?.getAllTransactionsOnce()?.map { it.toDomain() }.orEmpty()
        val withdrawals = withdrawalRequestDao?.getAllOnce()?.map { it.toDomain() }.orEmpty()
        val acctSnap = accountSnapshot.value
        val finState = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = transactions,
            withdrawalRequests = withdrawals,
            allocationConfig = capBundle.allocation,
            protectionRules = capBundle.protection,
            liveAuthorisedBalance = acctSnap.balance,
            liveOpenExposure = acctSnap.openExposureUsd,
            liveUnrealisedPnl = acctSnap.unrealisedPnlUsd,
            liveUsedMargin = acctSnap.openExposureUsd * 0.25,
            providerConfirmedWithdrawable = if (acctSnap.withdrawalSupported) acctSnap.balance else null,
            currency = acctSnap.currency
        )

        val closedForSym = liveTradeDao?.getRecentClosedTradesForSymbol(symbol, 15).orEmpty()
        var consecLosses = 0
        for (tr in closedForSym) {
            if (tr.realisedPnlUsd < 0.0) consecLosses++ else break
        }
        val dailyLossPct = if (finState.equity > 0.0 && finState.realisedTradingProfit < 0.0) {
            (abs(finState.realisedTradingProfit) / finState.equity) * 100.0
        } else 0.0

        val mtf = _mtfBundles.value[symbol]
        val decision = TradingAgentCoordinator.evaluate(
            candles = candles,
            category = category,
            levels = levels,
            mt5Config = mt5Cfg,
            headConfig = headCfg,
            attentionTrader = attentionTrader,
            neuralNet = neuralNetForSymbol(symbol),
            capitalState = finState,
            protectionRules = capBundle.protection,
            withdrawalConfig = capBundle.withdrawal,
            recentConsecutiveLosses = consecLosses,
            dailyLossPct = dailyLossPct,
            currentDrawdownPct = 0.0,
            m15Candles = mtf?.m15.orEmpty(),
            h1Candles = mtf?.h1.orEmpty(),
            h4Candles = mtf?.h4.orEmpty(),
            d1Candles = mtf?.d1.orEmpty()
        ) ?: return null

        _perSymbolAgentDecisions.value = _perSymbolAgentDecisions.value + (symbol to decision)
        lastAgentEvalMs[symbol] = System.currentTimeMillis()

        if (allowExecute && agentCfg.isLiveEnabled) {
            executeLiveAgentOrderRules(
                symbol = symbol,
                granularity = granularity,
                contractSize = contractSize,
                agentCfg = agentCfg,
                decision = decision,
                finState = finState,
                capBundle = capBundle,
                spotPrice = symEntity.lastSpot ?: candles.last().close
            )
        }
        return decision
    }

    private suspend fun processLiveTickForAgents(symbol: String, spotPrice: Double) {
        val tDao = liveTradeDao
        if (tDao != null) {
            val openTrades = tDao.getOpenTradesForSymbol(symbol)
            if (openTrades.isNotEmpty()) {
                val symEntity = symbolDao.getSymbolOnce(symbol)
                val group = symEntity?.let {
                    runCatching { MarketGroup.valueOf(it.marketGroup) }.getOrDefault(MarketGroup.BOOM_CRASH)
                } ?: MarketGroup.BOOM_CRASH
                val contractSize = MarketIndex.defaultContractSize(group, symbol)

                for (trade in openTrades) {
                    val isBuy = trade.direction == TradeDirection.BUY.name
                    val sign = if (isBuy) 1.0 else -1.0
                    val unrealised = sign * (spotPrice - trade.entryPrice) * trade.lots * contractSize

                    // Update trailing SL smoothly
                    var updatedSl = trade.stopLoss
                    if (trade.trailingStopAtrMult > 0.0) {
                        val origSlDist = abs(trade.entryPrice - trade.stopLoss).coerceAtLeast(spotPrice * 0.0005)
                        if (isBuy && spotPrice > trade.entryPrice) {
                            updatedSl = max(updatedSl, spotPrice - origSlDist * 0.85)
                        } else if (!isBuy && spotPrice < trade.entryPrice) {
                            updatedSl = min(updatedSl, spotPrice + origSlDist * 0.85)
                        }
                    }

                    val hitSl = if (isBuy) spotPrice <= updatedSl else spotPrice >= updatedSl
                    val hitTp = if (isBuy) spotPrice >= trade.takeProfit else spotPrice <= trade.takeProfit

                    if (hitSl || hitTp) {
                        val exitReason = when {
                            hitTp -> TradeExitReason.TAKE_PROFIT
                            updatedSl != trade.stopLoss -> TradeExitReason.TRAILING_STOP
                            else -> TradeExitReason.STOP_LOSS
                        }
                        closeLiveTradeInternal(trade, spotPrice, contractSize, exitReason)
                    } else {
                        tDao.upsertTrade(
                            trade.copy(
                                currentPrice = spotPrice,
                                stopLoss = updatedSl,
                                unrealisedPnlUsd = unrealised
                            )
                        )
                    }
                }
            }
        }

        val cfg = symbolAgentConfigDao?.getConfigOnce(symbol)
        if (cfg != null && cfg.isLiveEnabled) {
            val nowMs = System.currentTimeMillis()
            val lastMs = lastAgentEvalMs[symbol] ?: 0L
            if (nowMs - lastMs >= 4_000L) {
                evaluateSymbolLiveAgent(symbol, allowExecute = true)
            }
        }
    }

    private suspend fun executeLiveAgentOrderRules(
        symbol: String,
        granularity: Int,
        contractSize: Double,
        agentCfg: SymbolAgentConfig,
        decision: CoordinatorDecision,
        finState: AccountFinancialState,
        capBundle: FullCapitalConfigBundle,
        spotPrice: Double
    ) {
        val tDao = liveTradeDao ?: return
        val openTrades = tDao.getOpenTradesForSymbol(symbol)
        val openTrade = openTrades.firstOrNull()
        val action = decision.baseDecision.action

        if (openTrade != null) {
            if (decision.isVetoedByRisk) {
                closeLiveTradeInternal(openTrade, spotPrice, contractSize, TradeExitReason.RISK_VETO)
                return
            }
            val openIsBuy = openTrade.direction == TradeDirection.BUY.name
            val flipClose = (openIsBuy && action == TradeAction.STRONG_SELL) ||
                (!openIsBuy && action == TradeAction.STRONG_BUY)
            if (flipClose) {
                closeLiveTradeInternal(openTrade, spotPrice, contractSize, TradeExitReason.SIGNAL_REVERSE)
            } else {
                return
            }
        }

        if (decision.isVetoedByRisk) {
            if (agentCfg.notifyOnSignals && decision.vetoReasons.isNotEmpty()) {
                val lastVetoKey = "veto_$symbol"
                val now = System.currentTimeMillis()
                if (now - (lastAgentEvalMs[lastVetoKey] ?: 0L) > 60_000L) {
                    lastAgentEvalMs[lastVetoKey] = now
                    emitSystemNotification(
                        TradingNotificationCategory.LIVE_TRADE,
                        "Risk VETO on $symbol",
                        decision.vetoReasons.first()
                    )
                }
            }
            return
        }

        if (action == TradeAction.HOLD) return
        if (finState.deployableTradingCapital <= decision.baseDecision.requiredMargin) return

        val dir = if (action == TradeAction.BUY || action == TradeAction.STRONG_BUY) {
            TradeDirection.BUY
        } else {
            TradeDirection.SELL
        }
        val activeModel = modelRecordDao?.getLatestForSymbolOnce(symbol)
        val atr = decision.baseDecision.atrValue.coerceAtLeast(spotPrice * 0.0005)
        val slDist = atr * agentCfg.slAtrMult
        val tpDist = atr * agentCfg.tpAtrMult
        val sl = if (dir == TradeDirection.BUY) spotPrice - slDist else spotPrice + slDist
        val tp = if (dir == TradeDirection.BUY) spotPrice + tpDist else spotPrice - tpDist
        val lots = decision.baseDecision.suggestedLots.coerceAtLeast(0.01)

        val trade = LiveTradeEntity(
            symbol = symbol,
            granularitySeconds = granularity,
            direction = dir.name,
            status = "OPEN",
            lots = lots,
            entryPrice = spotPrice,
            currentPrice = spotPrice,
            stopLoss = sl,
            takeProfit = tp,
            trailingStopAtrMult = agentCfg.trailingAtrMult,
            unrealisedPnlUsd = 0.0,
            realisedPnlUsd = 0.0,
            exitReason = "",
            agentSummary = "${action.label} (${decision.baseDecision.convictionPct.toInt()}% conf • ${decision.regime.label})",
            modelName = activeModel?.modelName ?: "10-Agent Attention",
            openedAtMs = System.currentTimeMillis(),
            closedAtMs = 0L
        )
        tDao.upsertTrade(trade)
        val tfLabel = Timeframe.fromSeconds(granularity).label
        val detail = "${dir.name} ${String.format(Locale.US, "%.2f", lots)} lots @ ${String.format(Locale.US, "%.4f", spotPrice)} • SL ${String.format(Locale.US, "%.4f", sl)} • TP ${String.format(Locale.US, "%.4f", tp)}"
        logSystemEvent("MARKET", "INFO", "Live AI Trade Opened: $symbol ($tfLabel)", detail)
        if (agentCfg.notifyOnSignals) {
            emitSystemNotification(
                TradingNotificationCategory.LIVE_TRADE,
                "AI Opened ${dir.name} on $symbol ($tfLabel)",
                detail
            )
        }
    }

    suspend fun placeManualLiveTrade(
        symbol: String,
        direction: TradeDirection,
        granularitySeconds: Int,
        customLots: Double? = null
    ): Result<LiveTradeRecord> {
        val tDao = liveTradeDao
            ?: return Result.failure(IllegalStateException("Trade desk storage unavailable"))
        val symEntity = symbolDao.getSymbolOnce(symbol)
            ?: return Result.failure(IllegalArgumentException("Unknown instrument: $symbol"))
        val candles = candleDao.getCandlesOnce(symbol, granularitySeconds).map { it.toDomain() }
        val spotPrice = symEntity.lastSpot ?: candles.lastOrNull()?.close
            ?: return Result.failure(IllegalStateException("Waiting for live price quote on $symbol"))

        val group = runCatching { MarketGroup.valueOf(symEntity.marketGroup) }.getOrDefault(MarketGroup.BOOM_CRASH)
        val contractSize = MarketIndex.defaultContractSize(group, symbol)
        val agentCfg = symbolAgentConfigDao?.getConfigOnce(symbol)?.toDomain() ?: SymbolAgentConfig(symbol = symbol)
        val (baseMt5, _) = (agentSettingsDao?.getSettingsOnce() ?: AgentSettingsEntity()).toConfigs()

        val capBundle = (capitalConfigDao?.getConfigOnce() ?: CapitalConfigEntity()).toBundle()
        val transactions = ledgerTransactionDao?.getAllTransactionsOnce()?.map { it.toDomain() }.orEmpty()
        val withdrawals = withdrawalRequestDao?.getAllOnce()?.map { it.toDomain() }.orEmpty()
        val acctSnap = accountSnapshot.value
        val finState = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = transactions,
            withdrawalRequests = withdrawals,
            allocationConfig = capBundle.allocation,
            protectionRules = capBundle.protection,
            liveAuthorisedBalance = acctSnap.balance,
            liveOpenExposure = acctSnap.openExposureUsd,
            liveUnrealisedPnl = acctSnap.unrealisedPnlUsd,
            liveUsedMargin = acctSnap.openExposureUsd * 0.25,
            providerConfirmedWithdrawable = if (acctSnap.withdrawalSupported) acctSnap.balance else null,
            currency = acctSnap.currency
        )

        if (finState.deployableTradingCapital <= 1.0) {
            return Result.failure(IllegalStateException("Insufficient available margin ($${String.format(Locale.US, "%.2f", finState.deployableTradingCapital)})"))
        }

        val atr = if (candles.size >= 15) {
            var sumTr = 0.0
            for (i in (candles.size - 14) until candles.size) {
                val c = candles[i]
                val prevClose = candles[i - 1].close
                val tr = maxOf(c.high - c.low, abs(c.high - prevClose), abs(c.low - prevClose))
                sumTr += tr
            }
            (sumTr / 14.0).coerceAtLeast(spotPrice * 0.0005)
        } else {
            spotPrice * 0.0012
        }

        val slDist = atr * agentCfg.slAtrMult.coerceAtLeast(0.8)
        val tpDist = atr * agentCfg.tpAtrMult.coerceAtLeast(1.2)
        val sl = if (direction == TradeDirection.BUY) spotPrice - slDist else spotPrice + slDist
        val tp = if (direction == TradeDirection.BUY) spotPrice + tpDist else spotPrice - tpDist

        val lots = (customLots ?: run {
            val riskUsd = finState.deployableTradingCapital * (agentCfg.riskPercentOverride / 100.0)
            val lossPerLot = (slDist * contractSize).coerceAtLeast(1.0)
            (riskUsd / lossPerLot).coerceIn(baseMt5.minLot, baseMt5.maxLot)
        }).let { kotlin.math.round(it * 100.0) / 100.0 }.coerceAtLeast(0.01)

        val now = System.currentTimeMillis()
        val entity = LiveTradeEntity(
            symbol = symbol,
            granularitySeconds = granularitySeconds,
            direction = direction.name,
            status = "OPEN",
            lots = lots,
            entryPrice = spotPrice,
            currentPrice = spotPrice,
            stopLoss = sl,
            takeProfit = tp,
            trailingStopAtrMult = agentCfg.trailingAtrMult,
            unrealisedPnlUsd = 0.0,
            realisedPnlUsd = 0.0,
            exitReason = "",
            agentSummary = "Instant Market ${direction.name}",
            modelName = "Manual Order",
            openedAtMs = now,
            closedAtMs = 0L
        )
        val id = tDao.upsertTrade(entity)
        val saved = entity.copy(id = id).toDomain()
        subscribePinnedLiveTicks()

        val tfLabel = Timeframe.fromSeconds(granularitySeconds).label
        val detail = "${direction.name} ${String.format(Locale.US, "%.2f", lots)} lots @ ${String.format(Locale.US, "%.4f", spotPrice)}"
        logSystemEvent("MARKET", "INFO", "Order Opened: $symbol ($tfLabel)", detail)
        emitSystemNotification(
            TradingNotificationCategory.LIVE_TRADE,
            "Opened ${direction.name} on $symbol",
            detail
        )
        return Result.success(saved)
    }

    suspend fun closeAllLiveTrades(): Int {
        val openTrades = liveTradeDao?.getOpenTradesOnce().orEmpty()
        var closedCount = 0
        for (trade in openTrades) {
            closeLiveTradeManually(trade.id)
            closedCount++
        }
        return closedCount
    }

    suspend fun closeLiveTradeManually(tradeId: Long) {
        val trade = liveTradeDao?.getById(tradeId) ?: return
        if (trade.status != "OPEN") return
        val symEntity = symbolDao.getSymbolOnce(trade.symbol)
        val group = symEntity?.let {
            runCatching { MarketGroup.valueOf(it.marketGroup) }.getOrDefault(MarketGroup.BOOM_CRASH)
        } ?: MarketGroup.BOOM_CRASH
        val contractSize = MarketIndex.defaultContractSize(group, trade.symbol)
        val closePx = symEntity?.lastSpot ?: trade.currentPrice
        closeLiveTradeInternal(trade, closePx, contractSize, TradeExitReason.MANUAL_CLOSE)
    }

    private suspend fun closeLiveTradeInternal(
        trade: LiveTradeEntity,
        exitPrice: Double,
        contractSize: Double,
        reason: TradeExitReason
    ) {
        val tDao = liveTradeDao ?: return
        val isBuy = trade.direction == TradeDirection.BUY.name
        val sign = if (isBuy) 1.0 else -1.0
        val pnl = sign * (exitPrice - trade.entryPrice) * trade.lots * contractSize
        val closed = trade.copy(
            status = "CLOSED",
            currentPrice = exitPrice,
            unrealisedPnlUsd = 0.0,
            realisedPnlUsd = pnl,
            exitReason = reason.label,
            closedAtMs = System.currentTimeMillis()
        )
        tDao.upsertTrade(closed)

        ledgerTransactionDao?.insert(
            LedgerTransactionEntity(
                externalRef = "live_trade_${trade.id}",
                type = LedgerTransactionType.REALISED_TRADE.name,
                amountUsd = pnl,
                currency = "USD",
                note = "AI ${trade.symbol} ${trade.direction} (${reason.label})",
                createdAtMs = System.currentTimeMillis()
            )
        )

        val pnlStr = String.format(Locale.US, "%+.2f$", pnl)
        val detail = "${trade.direction} ${String.format(Locale.US, "%.2f", trade.lots)} lots closed (${reason.label}) • PnL $pnlStr"
        logSystemEvent("MARKET", if (pnl >= 0) "INFO" else "WARN", "Live AI Trade Closed: ${trade.symbol}", detail)
        emitSystemNotification(
            TradingNotificationCategory.LIVE_TRADE,
            "AI Closed ${trade.symbol}: $pnlStr",
            detail
        )
        checkWithdrawalMilestoneAndNotify()
    }

    private suspend fun checkWithdrawalMilestoneAndNotify() {
        val capBundle = (capitalConfigDao?.getConfigOnce() ?: CapitalConfigEntity()).toBundle()
        val transactions = ledgerTransactionDao?.getAllTransactionsOnce()?.map { it.toDomain() }.orEmpty()
        val withdrawals = withdrawalRequestDao?.getAllOnce()?.map { it.toDomain() }.orEmpty()
        val acctSnap = accountSnapshot.value
        val state = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = transactions,
            withdrawalRequests = withdrawals,
            allocationConfig = capBundle.allocation,
            protectionRules = capBundle.protection,
            liveAuthorisedBalance = acctSnap.balance,
            providerConfirmedWithdrawable = if (acctSnap.withdrawalSupported) acctSnap.balance else null,
            currency = acctSnap.currency
        )
        val (ready, note) = CapitalAndWithdrawalEngine.evaluateWithdrawalTrigger(state, capBundle.withdrawal)
        val now = System.currentTimeMillis()
        if (ready && now - lastWithdrawalMilestoneNotifiedMs > 180_000L) {
            lastWithdrawalMilestoneNotifiedMs = now
            logSystemEvent("WITHDRAWAL", "INFO", "Withdrawal Milestone Triggered", note)
            emitSystemNotification(
                TradingNotificationCategory.WITHDRAWAL,
                "Profit Milestone Reached — Withdrawal Ready",
                note
            )
        }
    }

    private fun emitSystemNotification(
        category: TradingNotificationCategory,
        title: String,
        body: String
    ) {
        _notificationEvents.tryEmit("$title: $body")
        notificationManager?.postNotification(category, title, body)
    }

    suspend fun updateTrainingSettingsWithUndo(
        newConfig: TrainingConfig,
        newArch: NeuralNetArchitecture,
        description: String
    ) {
        val current = preferencesManager.preferences.first()
        preferencesManager.setTrainingAndArch(newConfig, newArch)
        val payload = JSONObject()
            .put("oldConfig", PreferencesManager.encodeTrainingConfig(current.trainingConfig))
            .put("oldArch", PreferencesManager.encodeArch(current.nnArchitecture))
            .put("newConfig", PreferencesManager.encodeTrainingConfig(newConfig))
            .put("newArch", PreferencesManager.encodeArch(newArch))
        recordUndoableAction(ACTION_UPDATE_TRAINING_SETTINGS, description, payload)
    }

    suspend fun updateTrainingSpeedOnly(delayMs: Long) {
        val current = preferencesManager.preferences.first()
        preferencesManager.setTrainingAndArch(
            current.trainingConfig.copy(simulationStepDelayMs = delayMs.coerceIn(0L, 2000L)),
            current.nnArchitecture
        )
    }

    fun requestPauseTraining() {
        trainingPauseFlag.set(true)
    }

    suspend fun trainAndPersistNeuralModel(
        symbol: String,
        granularitySeconds: Int,
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        arch: NeuralNetArchitecture,
        trainingConfig: TrainingConfig,
        mt5Config: Mt5BacktestConfig = Mt5BacktestConfig(),
        modelName: String,
        resumeActiveModel: Boolean,
        backtestForErrorMining: Mt5BacktestReport? = null,
        errorMineAuto: Boolean = false,
        stepDelayMsProvider: () -> Long = { trainingConfig.simulationStepDelayMs },
        onEpochProgress: (EpochTelemetry) -> Unit
    ): Result<Pair<SpmModelMetadata, TrainingOutcome>> {
        if (candles.size < 45) {
            return Result.failure(IllegalArgumentException("Need at least 45 cached candles to train the causal neural network"))
        }
        trainingPauseFlag.set(false)
        val activeRec = modelRecordDao?.getActiveModelOnce()
        val symbolExisting = perSymbolNeuralNets[symbol]
        val existingNet = if (resumeActiveModel) (symbolExisting ?: _activeNeuralNetState.value) else null
        val net = if (existingNet != null &&
            existingNet.arch.dModel == arch.dModel &&
            existingNet.arch.numHeads == arch.numHeads &&
            existingNet.arch.numBlocks == arch.numBlocks
        ) {
            existingNet
        } else {
            SpikePilotNeuralNet(arch)
        }

        val mtf = _mtfBundles.value[symbol]
        val matrix = FeatureEngineer.extractCausalFeatures(
            candles = candles,
            category = category,
            levels = levels,
            m15Candles = mtf?.m15.orEmpty(),
            h1Candles = mtf?.h1.orEmpty(),
            h4Candles = mtf?.h4.orEmpty(),
            d1Candles = mtf?.d1.orEmpty()
        )
        val trainEndIdx = ((candles.size * trainingConfig.trainSplitRatio).toInt()).coerceIn(20, candles.size - 8)
        val effectiveReport = when {
            backtestForErrorMining != null -> backtestForErrorMining
            errorMineAuto -> {
                val headCfg = (agentSettingsDao?.getSettingsOnce() ?: AgentSettingsEntity()).toConfigs().second
                backtester.runBacktest(
                    candles = candles.take(trainEndIdx),
                    category = category,
                    levels = levels,
                    mt5Config = mt5Config,
                    headConfig = headCfg,
                    configHash = "errormine_${symbol}_$trainEndIdx"
                )
            }
            else -> null
        }
        val minedSamples = if (effectiveReport != null) {
            net.mineHardExamplesFromBacktest(candles, matrix, effectiveReport, trainEndIdx)
        } else {
            emptyList()
        }

        val prevBestVal = net.bestValLoss
        val snapshotBefore = net.cloneWeights()
        val outcome = net.trainEpisodesWithSimulation(
            featureMatrix = matrix,
            candles = candles,
            config = trainingConfig.copy(resumeFromCurrentState = resumeActiveModel),
            mt5Config = mt5Config,
            pauseFlag = trainingPauseFlag,
            stepDelayMsProvider = stepDelayMsProvider,
            onSimFrame = { frame ->
                _trainingSimFrame.value = frame
            },
            onEpochProgress = onEpochProgress,
            extraHardSamples = minedSamples
        )
        _trainingSimFrame.value = _trainingSimFrame.value?.copy(isLiveRunning = false)

        // Promotion gate for post-backtest error mining: reject degraded candidate models
        val isErrorMiningRun = minedSamples.isNotEmpty()
        var promoted = outcome.promotedCandidate
        if (isErrorMiningRun && prevBestVal.isFinite() && outcome.finalValLoss > prevBestVal * 1.12) {
            net.restoreWeights(snapshotBefore)
            promoted = false
            logSystemEvent(
                "TRAINING",
                "WARN",
                "Candidate rejected by out-of-sample gate",
                "Error-mined valLoss ${String.format(Locale.US, "%.3f", outcome.finalValLoss)} exceeded baseline ${String.format(Locale.US, "%.3f", prevBestVal)}"
            )
        }

        val modelsDir = File(appFilesDir ?: File(System.getProperty("java.io.tmpdir")), "models")
        val modelId = if (resumeActiveModel && activeRec != null) {
            activeRec.modelId
        } else {
            "spm_${symbol.lowercase(Locale.US)}_${System.currentTimeMillis()}"
        }
        val createdAt = activeRec?.takeIf { it.modelId == modelId }?.createdAtMs ?: System.currentTimeMillis()
        val meta = SpmModelStorage.saveAtomic(
            modelsDir = modelsDir,
            net = net,
            modelId = modelId,
            modelName = modelName.ifBlank { "$symbol AttentionNet" },
            symbol = symbol,
            createdAtMs = createdAt,
            walkForwardScore = outcome.walkForwardScore,
            isActive = true
        )

        modelRecordDao?.let { dao ->
            dao.upsertModel(meta.toEntity())
            dao.setActiveModel(meta.modelId)
        }
        perSymbolNeuralNets[symbol] = net
        _activeNeuralNetState.value = net

        trainingSessionDao?.insert(
            TrainingSessionEntity(
                modelId = meta.modelId,
                symbol = symbol,
                granularitySeconds = granularitySeconds,
                epochsCompleted = outcome.epochsCompleted,
                finalTrainLoss = outcome.finalTrainLoss,
                finalValLoss = outcome.finalValLoss,
                valAccuracyPct = outcome.valAccuracyPct,
                walkForwardScore = outcome.walkForwardScore,
                pausedEarly = outcome.pausedEarly,
                errorMined = isErrorMiningRun,
                historyJson = epochHistoryToJson(outcome.history)
            )
        )

        val statusLabel = if (outcome.pausedEarly) "Training paused & saved" else "Training completed"
        logSystemEvent(
            "TRAINING",
            "INFO",
            "$statusLabel (${meta.modelName})",
            "Epoch ${meta.epoch} • ValLoss ${String.format(Locale.US, "%.3f", meta.valLoss)} • Acc ${String.format(Locale.US, "%.1f%%", meta.valAccuracyPct)} • .spm SHA ${meta.sha256Hex.take(10)}"
        )
        emitSystemNotification(
            TradingNotificationCategory.ALERT_TRAINING,
            "$statusLabel ($symbol)",
            "${meta.modelName} saved to .spm • ValAcc ${String.format(Locale.US, "%.1f%%", meta.valAccuracyPct)}"
        )
        return Result.success(meta to outcome.copy(promotedCandidate = promoted))
    }

    suspend fun activateModelWithUndo(modelId: String): Result<SpmModelMetadata> {
        val dao = modelRecordDao ?: return Result.failure(IllegalStateException("Model DB unavailable"))
        val prevActive = dao.getActiveModelOnce()
        val target = dao.getById(modelId) ?: return Result.failure(IllegalArgumentException("Model not found"))
        val loaded = runCatching {
            SpmModelStorage.loadWithRecovery(File(target.filePath), isActive = true)
        }.getOrElse { err ->
            return Result.failure(err)
        }
        dao.setActiveModel(modelId)
        perSymbolNeuralNets[target.symbol] = loaded.network
        _activeNeuralNetState.value = loaded.network

        val payload = JSONObject()
            .put("oldId", prevActive?.modelId ?: "")
            .put("newId", modelId)
        recordUndoableAction(ACTION_ACTIVATE_MODEL, "Activate model ${target.modelName}", payload)
        logSystemEvent("TRAINING", "INFO", "Activated model ${target.modelName}", "Loaded .spm epoch ${target.epoch}")
        return Result.success(loaded.metadata)
    }

    suspend fun deleteSavedModel(modelId: String) {
        val dao = modelRecordDao ?: return
        val rec = dao.getById(modelId) ?: return
        dao.deleteById(modelId)
        File(rec.filePath).delete()
        File("${rec.filePath}.bak").delete()
        if (rec.isActive) {
            _activeNeuralNetState.value = null
        }
        loadActiveNeuralModelFromDisk()
        logSystemEvent("TRAINING", "INFO", "Deleted model ${rec.modelName}", "Removed .spm weights")
    }

    // --- MT5 Backtesting & Settings ---

    suspend fun updateAgentSettingsWithUndo(
        newMt5: Mt5BacktestConfig,
        newHeads: AgentHeadConfig,
        description: String
    ) {
        val dao = agentSettingsDao ?: return
        val oldEntity = dao.getSettingsOnce() ?: AgentSettingsEntity()
        val normalizedHeads = newHeads.normalized()
        val newEntity = AgentSettingsEntity(
            id = 1,
            initialDeposit = newMt5.initialDeposit,
            leverage = newMt5.leverage,
            spreadPoints = newMt5.spreadPoints,
            commissionPerLot = newMt5.commissionPerLot,
            slippagePoints = newMt5.slippagePoints,
            swapLongPerNight = newMt5.swapLongPerNight,
            swapShortPerNight = newMt5.swapShortPerNight,
            trailingStopAtrMultiplier = newMt5.trailingStopAtrMultiplier,
            riskPercent = newMt5.riskPercent,
            slAtrMultiplier = newMt5.slAtrMultiplier,
            tpAtrMultiplier = newMt5.tpAtrMultiplier,
            signalThreshold = newMt5.signalThreshold,
            trendWeight = normalizedHeads.trendWeight,
            spikeWeight = normalizedHeads.spikeWeight,
            structureWeight = normalizedHeads.structureWeight,
            riskWeight = normalizedHeads.riskWeight,
            autoCalibrated = normalizedHeads.autoCalibrated,
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertSettings(newEntity)

        val payload = JSONObject()
            .put("old", settingsEntityToJson(oldEntity))
            .put("new", settingsEntityToJson(newEntity))
        recordUndoableAction(ACTION_UPDATE_AGENT_SETTINGS, description, payload)
    }

    suspend fun autoCalibrateAgentWithUndo(
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig
    ): AgentHeadConfig {
        val bestHeads = attentionTrader.calibrateWeightsOnHistory(
            candles = candles,
            category = category,
            levels = levels,
            mt5Config = mt5Config,
            backtester = backtester
        )
        updateAgentSettingsWithUndo(mt5Config, bestHeads, "Auto-calibrate AI head weights")
        return bestHeads
    }

    suspend fun runOrLoadCachedBacktest(
        symbol: String,
        granularitySeconds: Int,
        candles: List<Candle>,
        category: IndexCategory,
        levels: List<PriceLevel>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig,
        forceRecompute: Boolean = false
    ): Mt5BacktestReport {
        val hash = computeBacktestConfigHash(symbol, granularitySeconds, candles, mt5Config, headConfig)
        if (!forceRecompute && backtestRunDao != null) {
            val cached = backtestRunDao.getByHash(hash)
            if (cached != null) {
                preferencesManager.incrementFullFetchesSaved()
                val decision = evaluateLatestDecision(candles, category, levels, mt5Config, headConfig)
                return cached.toDomain(fromCache = true, lastDecision = decision)
            }
        }

        val computed = backtester.runBacktest(
            candles = candles,
            category = category,
            levels = levels,
            mt5Config = mt5Config,
            headConfig = headConfig,
            configHash = hash
        )

        val insertedId = backtestRunDao?.insertRun(computed.toEntity()) ?: 0L
        logSystemEvent(
            "MARKET",
            "INFO",
            "Backtest completed on $symbol",
            "${computed.totalTrades} trades • PF ${String.format(Locale.US, "%.2f", computed.profitFactor)} • Net $${String.format(Locale.US, "%.2f", computed.netProfit)}"
        )
        return computed.copy(runId = insertedId, fromCache = false)
    }

    suspend fun deleteBacktestRunWithUndo(runId: Long) {
        val dao = backtestRunDao ?: return
        val entity = dao.getById(runId) ?: return
        dao.deleteById(runId)
        recordUndoableAction(
            actionType = ACTION_DELETE_BACKTEST_RUN,
            description = "Delete ${entity.symbol} backtest",
            payload = backtestEntityToJson(entity)
        )
    }

    // --- Capital, Authorised Account & Withdrawal Management ---

    suspend fun connectAuthorisedDerivAccount(apiToken: String, appId: String): Result<DerivAccountSnapshot> {
        val svc = accountService ?: return Result.failure(IllegalStateException("Account service unavailable"))
        tokenStore?.saveCredentials(apiToken, appId)
        val res = svc.connectAndAuthorize(apiToken, appId)
        res.onSuccess { snap ->
            syncStatementToLedger(snap.currency)
            logSystemEvent("ACCOUNT", "INFO", "Connected ${snap.loginId}", "${snap.currency} • Withdrawals supported: ${snap.withdrawalSupported}")
            _notificationEvents.tryEmit("Connected Deriv account ${snap.loginId} (${snap.currency})")
        }.onFailure { err ->
            logSystemEvent("ACCOUNT", "ALERT", "Deriv authorisation error", err.message ?: "Auth failed")
        }
        return res
    }

    suspend fun refreshAuthorisedAccountData() {
        val svc = accountService ?: return
        svc.refreshStatement()
        svc.refreshPortfolio()
        syncStatementToLedger(svc.accountSnapshot.value.currency)
    }

    fun disconnectAuthorisedAccount() {
        tokenStore?.clearToken()
        accountService?.disconnect()
        scope.launch {
            logSystemEvent("ACCOUNT", "INFO", "Disconnected Deriv token", "Returned to unauthenticated public market feed")
        }
    }

    private suspend fun syncStatementToLedger(currency: String) {
        val dao = ledgerTransactionDao ?: return
        val entries = accountService?.statementEntries?.value ?: return
        for (item in entries) {
            val ref = "deriv_${item.transactionId}"
            if (dao.getByExternalRef(ref) != null) continue
            val txType = when (item.actionType.lowercase(Locale.US)) {
                "deposit" -> LedgerTransactionType.DEPOSIT
                "withdrawal" -> LedgerTransactionType.WITHDRAWAL
                else -> LedgerTransactionType.REALISED_TRADE
            }
            dao.insert(
                LedgerTransactionEntity(
                    externalRef = ref,
                    type = txType.name,
                    amountUsd = item.amount,
                    currency = currency,
                    note = item.shortCode.ifBlank { "Deriv statement #${item.referenceId}" },
                    createdAtMs = item.transactionTimeSec * 1000L
                )
            )
        }
    }

    suspend fun updateCapitalBundleWithUndo(
        newBundle: FullCapitalConfigBundle,
        description: String
    ) {
        val dao = capitalConfigDao ?: return
        val oldEntity = dao.getConfigOnce() ?: CapitalConfigEntity()
        val newEntity = newBundle.toEntity()
        dao.upsertConfig(newEntity)
        val payload = JSONObject()
            .put("old", capitalEntityToJson(oldEntity))
            .put("new", capitalEntityToJson(newEntity))
        recordUndoableAction(ACTION_UPDATE_CAPITAL_CONFIG, description, payload)
        logSystemEvent("CAPITAL", "INFO", description, "Updated allocation & protection rules")
    }

    suspend fun setInitialDepositWithUndo(amountUsd: Double, currency: String = "USD"): Result<Double> {
        if (amountUsd < 10.0 || amountUsd.isNaN() || amountUsd.isInfinite()) {
            return Result.failure(IllegalArgumentException("Initial deposit must be at least 10.00 $currency"))
        }
        val dao = ledgerTransactionDao ?: return Result.failure(IllegalStateException("Ledger DB unavailable"))
        val existing = dao.getByExternalRef("initial_deposit")
        val oldAmount = existing?.amountUsd ?: 0.0
        val newEntity = LedgerTransactionEntity(
            id = existing?.id ?: 0L,
            externalRef = "initial_deposit",
            type = LedgerTransactionType.DEPOSIT.name,
            amountUsd = amountUsd,
            currency = currency.ifBlank { "USD" },
            note = "Initial Account Deposit",
            createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis()
        )
        val insertedId = dao.insert(newEntity)

        agentSettingsDao?.let { sDao ->
            val oldSettings = sDao.getSettingsOnce() ?: AgentSettingsEntity()
            sDao.upsertSettings(oldSettings.copy(initialDeposit = amountUsd, updatedAtMs = System.currentTimeMillis()))
        }

        val payload = JSONObject()
            .put("id", insertedId)
            .put("hadOld", existing != null)
            .put("oldAmount", oldAmount)
            .put("newAmount", amountUsd)
            .put("currency", newEntity.currency)
            .put("createdAtMs", newEntity.createdAtMs)
        recordUndoableAction(ACTION_SET_INITIAL_DEPOSIT, "Set initial deposit $${String.format(Locale.US, "%.2f", amountUsd)}", payload)
        logSystemEvent("CAPITAL", "INFO", "Initial account deposit updated", "$${String.format(Locale.US, "%.2f", amountUsd)} $currency")
        return Result.success(amountUsd)
    }

    suspend fun recordLedgerTransactionWithUndo(
        type: LedgerTransactionType,
        amountUsd: Double,
        currency: String,
        note: String
    ) {
        val dao = ledgerTransactionDao ?: return
        val normalizedAmt = when (type) {
            LedgerTransactionType.DEPOSIT -> kotlin.math.abs(amountUsd)
            LedgerTransactionType.WITHDRAWAL -> -kotlin.math.abs(amountUsd)
            else -> amountUsd
        }
        val entity = LedgerTransactionEntity(
            externalRef = "local_${UUID.randomUUID().toString().take(8)}",
            type = type.name,
            amountUsd = normalizedAmt,
            currency = currency.ifBlank { "USD" },
            note = note.ifBlank { type.label },
            createdAtMs = System.currentTimeMillis()
        )
        val id = dao.insert(entity)
        val payload = JSONObject()
            .put("id", id)
            .put("externalRef", entity.externalRef)
            .put("type", entity.type)
            .put("amountUsd", entity.amountUsd)
            .put("currency", entity.currency)
            .put("note", entity.note)
            .put("createdAtMs", entity.createdAtMs)
        recordUndoableAction(ACTION_ADD_LEDGER_TX, "Record ${type.label} ($${String.format(Locale.US, "%.2f", normalizedAmt)})", payload)
        logSystemEvent("CAPITAL", "INFO", "${type.label} recorded", "$${String.format(Locale.US, "%.2f", normalizedAmt)} • ${entity.note}")
    }

    suspend fun createWithdrawalDraftWithUndo(
        amountUsd: Double,
        currency: String,
        destinationLabel: String,
        method: String,
        financialState: AccountFinancialState
    ): Result<WithdrawalRequest> {
        val dao = withdrawalRequestDao ?: return Result.failure(IllegalStateException("Withdrawal DB unavailable"))
        val existing = dao.getAllOnce().map { it.toDomain() }
        val key = "wd_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val validated = CapitalAndWithdrawalEngine.createAndValidateDraft(
            amountUsd = amountUsd,
            currency = currency,
            destinationLabel = destinationLabel,
            method = method,
            idempotencyKey = key,
            financialState = financialState,
            existingRequests = existing
        )
        return validated.map { req ->
            val insertedId = dao.upsert(req.toEntity())
            val saved = req.copy(id = insertedId)
            val payload = withdrawalToJson(saved)
            recordUndoableAction(
                ACTION_CREATE_WITHDRAWAL,
                "Prepare withdrawal $${String.format(Locale.US, "%.2f", saved.amountUsd)}",
                payload
            )
            val detail = "$${String.format(Locale.US, "%.2f", saved.amountUsd)} ${saved.currency} -> ${saved.destinationLabel}"
            logSystemEvent("WITHDRAWAL", "INFO", "Withdrawal draft awaiting confirmation", detail)
            emitSystemNotification(
                TradingNotificationCategory.WITHDRAWAL,
                "Withdrawal Request Staged (#${saved.id})",
                "$detail • Confirm in Capital tab to submit."
            )
            saved
        }
    }

    suspend fun confirmAndSubmitWithdrawal(request: WithdrawalRequest): Result<WithdrawalRequest> {
        val dao = withdrawalRequestDao ?: return Result.failure(IllegalStateException("Withdrawal DB unavailable"))
        val transitioned = CapitalAndWithdrawalEngine.transitionWithdrawal(
            request = request,
            targetStatus = WithdrawalStatus.SUBMITTED,
            userConfirmedExplicitly = true,
            note = "User explicitly confirmed withdrawal request."
        ).getOrElse { return Result.failure(it) }

        val svc = accountService
        val finalReq = if (svc != null && svc.accountSnapshot.value.withdrawalSupported) {
            val cashierRes = svc.queryCashierWithdrawalUrl()
            cashierRes.fold(
                onSuccess = { c ->
                    CapitalAndWithdrawalEngine.transitionWithdrawal(
                        transitioned,
                        WithdrawalStatus.REQUIRES_ACTION,
                        userConfirmedExplicitly = true,
                        note = if (c.supported) "Cashier URL issued; complete Deriv email/2FA confirmation." else c.statusMessage
                    ).getOrDefault(transitioned)
                },
                onFailure = { err ->
                    CapitalAndWithdrawalEngine.transitionWithdrawal(
                        transitioned,
                        WithdrawalStatus.FAILED,
                        userConfirmedExplicitly = true,
                        note = err.message ?: "Provider submission failed"
                    ).getOrDefault(transitioned)
                }
            )
        } else {
            CapitalAndWithdrawalEngine.transitionWithdrawal(
                transitioned,
                WithdrawalStatus.REQUIRES_ACTION,
                userConfirmedExplicitly = true,
                note = svc?.accountSnapshot?.value?.withdrawalCapabilityNote
                    ?: "Confirmed locally. Connect an Authorised real Deriv token with 'payments' scope or complete via Deriv Cashier."
            ).getOrDefault(transitioned)
        }

        dao.upsert(finalReq.toEntity())
        val detail = "${finalReq.currency} ${String.format(Locale.US, "%.2f", finalReq.amountUsd)} • ${finalReq.statusNote}"
        logSystemEvent(
            "WITHDRAWAL",
            if (finalReq.status == WithdrawalStatus.FAILED) "ALERT" else "INFO",
            "Withdrawal ${finalReq.status.label}",
            detail
        )
        emitSystemNotification(
            TradingNotificationCategory.WITHDRAWAL,
            "Withdrawal #${finalReq.id}: ${finalReq.status.label}",
            detail
        )
        return Result.success(finalReq)
    }

    suspend fun cancelWithdrawalWithUndo(request: WithdrawalRequest): Result<WithdrawalRequest> {
        val dao = withdrawalRequestDao ?: return Result.failure(IllegalStateException("Withdrawal DB unavailable"))
        val cancelled = CapitalAndWithdrawalEngine.transitionWithdrawal(
            request = request,
            targetStatus = WithdrawalStatus.CANCELLED,
            note = "Cancelled by user"
        ).getOrElse { return Result.failure(it) }
        dao.upsert(cancelled.toEntity())
        val payload = JSONObject()
            .put("old", withdrawalToJson(request))
            .put("new", withdrawalToJson(cancelled))
        recordUndoableAction(ACTION_CANCEL_WITHDRAWAL, "Cancel withdrawal #${request.id}", payload)
        val detail = "#${request.id} (${request.currency} ${String.format(Locale.US, "%.2f", request.amountUsd)})"
        logSystemEvent("WITHDRAWAL", "INFO", "Withdrawal cancelled", detail)
        emitSystemNotification(
            TradingNotificationCategory.WITHDRAWAL,
            "Withdrawal Cancelled",
            detail
        )
        return Result.success(cancelled)
    }

    // --- Existing Undoable Mutations + Extended Undo/Redo ---

    suspend fun togglePinWithUndo(symbol: String) {
        val current = symbolDao.getSymbolOnce(symbol) ?: return
        val newPinned = !current.isPinned
        symbolDao.setPinned(symbol, newPinned)
        subscribePinnedLiveTicks()

        val payload = JSONObject()
            .put("symbol", symbol)
            .put("oldPinned", current.isPinned)
            .put("newPinned", newPinned)

        val verb = if (newPinned) "Pin" else "Unpin"
        recordUndoableAction(ACTION_PIN_TOGGLE, "$verb $symbol", payload)
    }

    suspend fun addPriceLevelWithUndo(
        symbol: String,
        price: Double,
        label: String,
        type: PriceLevelType,
        note: String = ""
    ): PriceLevel {
        val createdAt = System.currentTimeMillis()
        val insertedId = priceLevelDao.insertLevel(
            PriceLevelEntity(
                symbol = symbol,
                price = price,
                label = label,
                type = type.name,
                isTriggered = false,
                note = note,
                createdAtMs = createdAt
            )
        )

        val payload = JSONObject()
            .put("id", insertedId)
            .put("symbol", symbol)
            .put("price", price)
            .put("label", label)
            .put("type", type.name)
            .put("isTriggered", false)
            .put("note", note)
            .put("createdAtMs", createdAt)

        recordUndoableAction(ACTION_ADD_LEVEL, "Add ${type.displayLabel} on $symbol", payload)

        return PriceLevel(insertedId, symbol, price, label, type, false, note, createdAt)
    }

    suspend fun updatePriceLevelWithUndo(
        id: Long,
        newPrice: Double,
        newLabel: String,
        newType: PriceLevelType,
        newNote: String
    ) {
        val old = priceLevelDao.getById(id) ?: return
        priceLevelDao.updateLevel(id, newPrice, newLabel, newNote, newType.name)

        val payload = JSONObject()
            .put("id", id)
            .put("symbol", old.symbol)
            .put("oldPrice", old.price)
            .put("oldLabel", old.label)
            .put("oldType", old.type)
            .put("oldNote", old.note)
            .put("newPrice", newPrice)
            .put("newLabel", newLabel)
            .put("newType", newType.name)
            .put("newNote", newNote)

        recordUndoableAction(ACTION_UPDATE_LEVEL, "Edit ${old.symbol} level", payload)
    }

    suspend fun deletePriceLevelWithUndo(level: PriceLevel) {
        priceLevelDao.deleteById(level.id)
        val payload = JSONObject()
            .put("id", level.id)
            .put("symbol", level.symbol)
            .put("price", level.price)
            .put("label", level.label)
            .put("type", level.type.name)
            .put("isTriggered", level.isTriggered)
            .put("note", level.note)
            .put("createdAtMs", level.createdAtMs)

        recordUndoableAction(ACTION_DELETE_LEVEL, "Delete ${level.type.displayLabel} on ${level.symbol}", payload)
    }

    suspend fun rearmAlertWithUndo(level: PriceLevel) {
        if (!level.isTriggered) return
        priceLevelDao.setTriggered(level.id, false)
        val payload = JSONObject()
            .put("id", level.id)
            .put("oldTriggered", true)
            .put("newTriggered", false)

        recordUndoableAction(ACTION_REARM_ALERT, "Re-arm ${level.symbol} alert", payload)
    }

    suspend fun undo(): String? {
        val action = undoRedoDao.peekUndo() ?: return null
        val json = JSONObject(action.payloadJson)

        when (action.actionType) {
            ACTION_PIN_TOGGLE -> {
                symbolDao.setPinned(json.getString("symbol"), json.getBoolean("oldPinned"))
                subscribePinnedLiveTicks()
            }

            ACTION_ADD_LEVEL -> priceLevelDao.deleteById(json.getLong("id"))

            ACTION_DELETE_LEVEL -> {
                val entity = levelEntityFromJson(json)
                val restoredId = priceLevelDao.insertLevel(entity)
                if (restoredId != entity.id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
            }

            ACTION_UPDATE_LEVEL -> priceLevelDao.updateLevel(
                json.getLong("id"),
                json.getDouble("oldPrice"),
                json.getString("oldLabel"),
                json.getString("oldNote"),
                json.getString("oldType")
            )

            ACTION_REARM_ALERT -> priceLevelDao.setTriggered(json.getLong("id"), json.getBoolean("oldTriggered"))

            ACTION_UPDATE_AGENT_SETTINGS -> {
                agentSettingsDao?.upsertSettings(settingsEntityFromJson(json.getJSONObject("old")))
            }

            ACTION_DELETE_BACKTEST_RUN -> {
                val entity = backtestEntityFromJson(json)
                val restoredId = backtestRunDao?.insertRun(entity) ?: entity.id
                if (restoredId != entity.id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
            }

            ACTION_UPDATE_CAPITAL_CONFIG -> {
                capitalConfigDao?.upsertConfig(capitalEntityFromJson(json.getJSONObject("old")))
            }

            ACTION_ADD_LEDGER_TX -> {
                ledgerTransactionDao?.deleteById(json.getLong("id"))
            }

            ACTION_CREATE_WITHDRAWAL -> {
                withdrawalRequestDao?.deleteById(json.getLong("id"))
            }

            ACTION_CANCEL_WITHDRAWAL -> {
                withdrawalRequestDao?.upsert(withdrawalFromJson(json.getJSONObject("old")).toEntity())
            }

            ACTION_ACTIVATE_MODEL -> {
                val oldId = json.optString("oldId")
                if (oldId.isNotEmpty()) {
                    modelRecordDao?.setActiveModel(oldId)
                    loadActiveNeuralModelFromDisk()
                }
            }

            ACTION_UPDATE_TRAINING_SETTINGS -> {
                preferencesManager.setTrainingAndArch(
                    PreferencesManager.decodeTrainingConfig(json.optString("oldConfig")),
                    PreferencesManager.decodeArch(json.optString("oldArch"))
                )
            }

            ACTION_UPDATE_SYMBOL_AGENT -> {
                if (json.getBoolean("hadOld")) {
                    symbolAgentConfigDao?.upsertConfig(symbolAgentFromJson(json.getJSONObject("old")))
                } else {
                    symbolAgentConfigDao?.deleteBySymbol(json.getString("symbol"))
                }
            }

            ACTION_SET_INITIAL_DEPOSIT -> {
                val id = json.getLong("id")
                val hadOld = json.getBoolean("hadOld")
                if (hadOld) {
                    val oldAmt = json.getDouble("oldAmount")
                    ledgerTransactionDao?.insert(
                        LedgerTransactionEntity(
                            id = id,
                            externalRef = "initial_deposit",
                            type = LedgerTransactionType.DEPOSIT.name,
                            amountUsd = oldAmt,
                            currency = json.optString("currency", "USD"),
                            note = "Initial Account Deposit",
                            createdAtMs = json.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                    agentSettingsDao?.let { sDao ->
                        val s = sDao.getSettingsOnce() ?: AgentSettingsEntity()
                        sDao.upsertSettings(s.copy(initialDeposit = oldAmt))
                    }
                } else {
                    ledgerTransactionDao?.deleteById(id)
                }
            }
        }

        undoRedoDao.setUndone(action.id, true)
        return action.description
    }

    suspend fun redo(): String? {
        val action = undoRedoDao.peekRedo() ?: return null
        val json = JSONObject(action.payloadJson)

        when (action.actionType) {
            ACTION_PIN_TOGGLE -> {
                symbolDao.setPinned(json.getString("symbol"), json.getBoolean("newPinned"))
                subscribePinnedLiveTicks()
            }

            ACTION_ADD_LEVEL -> {
                val entity = levelEntityFromJson(json)
                val restoredId = priceLevelDao.insertLevel(entity)
                if (restoredId != entity.id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
            }

            ACTION_DELETE_LEVEL -> priceLevelDao.deleteById(json.getLong("id"))

            ACTION_UPDATE_LEVEL -> priceLevelDao.updateLevel(
                json.getLong("id"),
                json.getDouble("newPrice"),
                json.getString("newLabel"),
                json.getString("newNote"),
                json.getString("newType")
            )

            ACTION_REARM_ALERT -> priceLevelDao.setTriggered(json.getLong("id"), json.getBoolean("newTriggered"))

            ACTION_UPDATE_AGENT_SETTINGS -> {
                agentSettingsDao?.upsertSettings(settingsEntityFromJson(json.getJSONObject("new")))
            }

            ACTION_DELETE_BACKTEST_RUN -> backtestRunDao?.deleteById(json.getLong("id"))

            ACTION_UPDATE_CAPITAL_CONFIG -> {
                capitalConfigDao?.upsertConfig(capitalEntityFromJson(json.getJSONObject("new")))
            }

            ACTION_ADD_LEDGER_TX -> {
                val entity = LedgerTransactionEntity(
                    id = json.optLong("id", 0L),
                    externalRef = json.optString("externalRef", ""),
                    type = json.getString("type"),
                    amountUsd = json.getDouble("amountUsd"),
                    currency = json.optString("currency", "USD"),
                    note = json.optString("note", ""),
                    createdAtMs = json.optLong("createdAtMs", System.currentTimeMillis())
                )
                val restoredId = ledgerTransactionDao?.insert(entity) ?: entity.id
                if (restoredId != entity.id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
            }

            ACTION_CREATE_WITHDRAWAL -> {
                val req = withdrawalFromJson(json)
                val restoredId = withdrawalRequestDao?.upsert(req.toEntity()) ?: req.id
                if (restoredId != req.id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
            }

            ACTION_CANCEL_WITHDRAWAL -> {
                withdrawalRequestDao?.upsert(withdrawalFromJson(json.getJSONObject("new")).toEntity())
            }

            ACTION_ACTIVATE_MODEL -> {
                val newId = json.optString("newId")
                if (newId.isNotEmpty()) {
                    modelRecordDao?.setActiveModel(newId)
                    loadActiveNeuralModelFromDisk()
                }
            }

            ACTION_UPDATE_TRAINING_SETTINGS -> {
                preferencesManager.setTrainingAndArch(
                    PreferencesManager.decodeTrainingConfig(json.optString("newConfig")),
                    PreferencesManager.decodeArch(json.optString("newArch"))
                )
            }

            ACTION_UPDATE_SYMBOL_AGENT -> {
                symbolAgentConfigDao?.upsertConfig(symbolAgentFromJson(json.getJSONObject("new")))
            }

            ACTION_SET_INITIAL_DEPOSIT -> {
                val id = json.getLong("id")
                val newAmt = json.getDouble("newAmount")
                val restoredId = ledgerTransactionDao?.insert(
                    LedgerTransactionEntity(
                        id = if (json.getBoolean("hadOld")) id else 0L,
                        externalRef = "initial_deposit",
                        type = LedgerTransactionType.DEPOSIT.name,
                        amountUsd = newAmt,
                        currency = json.optString("currency", "USD"),
                        note = "Initial Account Deposit",
                        createdAtMs = json.optLong("createdAtMs", System.currentTimeMillis())
                    )
                ) ?: id
                if (restoredId != id) {
                    json.put("id", restoredId)
                    undoRedoDao.updatePayload(action.id, json.toString())
                }
                agentSettingsDao?.let { sDao ->
                    val s = sDao.getSettingsOnce() ?: AgentSettingsEntity()
                    sDao.upsertSettings(s.copy(initialDeposit = newAmt))
                }
            }
        }

        undoRedoDao.setUndone(action.id, false)
        return action.description
    }

    suspend fun logSystemEvent(category: String, level: String, title: String, detail: String) {
        systemLogDao?.insert(
            SystemLogEntity(
                category = category,
                level = level,
                title = title,
                detail = detail,
                createdAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearSystemLogs() {
        systemLogDao?.clearAll()
    }

    private fun computeBacktestConfigHash(
        symbol: String,
        granularitySeconds: Int,
        candles: List<Candle>,
        mt5Config: Mt5BacktestConfig,
        headConfig: AgentHeadConfig
    ): String {
        val norm = headConfig.normalized()
        val firstEpoch = candles.firstOrNull()?.epoch ?: 0L
        val lastEpoch = candles.lastOrNull()?.epoch ?: 0L
        val lastClose = candles.lastOrNull()?.close ?: 0.0
        val raw = String.format(
            Locale.US,
            "%s|%d|%d|%d|%d|%.4f|%.2f|%d|%.3f|%.3f|%.3f|%.2f|%.2f|%.2f|%.2f|%.2f|%.3f|%.3f|%.3f|%.3f",
            symbol, granularitySeconds, candles.size, firstEpoch, lastEpoch, lastClose,
            mt5Config.initialDeposit, mt5Config.leverage, mt5Config.spreadPoints,
            mt5Config.commissionPerLot, mt5Config.slippagePoints, mt5Config.trailingStopAtrMultiplier,
            mt5Config.riskPercent, mt5Config.slAtrMultiplier, mt5Config.tpAtrMultiplier,
            mt5Config.signalThreshold, norm.trendWeight, norm.spikeWeight, norm.structureWeight, norm.riskWeight
        )
        return raw.hashCode().toString()
    }

    private suspend fun recordUndoableAction(
        actionType: String,
        description: String,
        payload: JSONObject
    ) {
        undoRedoDao.clearRedoStack()
        undoRedoDao.insert(
            UndoRedoActionEntity(
                actionType = actionType,
                description = description,
                payloadJson = payload.toString(),
                isUndone = false
            )
        )
    }

    private suspend fun checkAlertsForPrice(symbol: String, spotPrice: Double) {
        val levels = priceLevelDao.observeLevelsForSymbol(symbol).first()
        val symEntity = symbolDao.getSymbolOnce(symbol)
        val prevSpot = symEntity?.previousSpot ?: spotPrice
        levels.filter { it.type == PriceLevelType.ALERT.name && !it.isTriggered }.forEach { alert ->
            val crossedUp = prevSpot < alert.price && spotPrice >= alert.price
            val crossedDown = prevSpot > alert.price && spotPrice <= alert.price
            val exactHit = kotlin.math.abs(spotPrice - alert.price) <= 0.05
            if (crossedUp || crossedDown || exactHit) {
                priceLevelDao.setTriggered(alert.id, true)
                _alertTriggeredEvents.tryEmit(
                    AlertTriggeredEvent(symbol, alert.label, alert.price, spotPrice)
                )
                emitSystemNotification(
                    TradingNotificationCategory.ALERT_TRAINING,
                    "Price Alert Triggered: $symbol",
                    "${alert.label} crossed @ $spotPrice (target ${alert.price})"
                )
            }
        }
    }

    private fun symbolAgentToJson(e: SymbolAgentConfigEntity): JSONObject = JSONObject()
        .put("symbol", e.symbol)
        .put("isLiveEnabled", e.isLiveEnabled)
        .put("granularitySeconds", e.granularitySeconds)
        .put("riskPercentOverride", e.riskPercentOverride)
        .put("slAtrMult", e.slAtrMult)
        .put("tpAtrMult", e.tpAtrMult)
        .put("trailingAtrMult", e.trailingAtrMult)
        .put("signalThreshold", e.signalThreshold)
        .put("notifyOnSignals", e.notifyOnSignals)
        .put("updatedAtMs", e.updatedAtMs)

    private fun symbolAgentFromJson(j: JSONObject): SymbolAgentConfigEntity = SymbolAgentConfigEntity(
        symbol = j.getString("symbol"),
        isLiveEnabled = j.optBoolean("isLiveEnabled", false),
        granularitySeconds = j.optInt("granularitySeconds", 60),
        riskPercentOverride = j.optDouble("riskPercentOverride", 2.0),
        slAtrMult = j.optDouble("slAtrMult", 1.6),
        tpAtrMult = j.optDouble("tpAtrMult", 2.8),
        trailingAtrMult = j.optDouble("trailingAtrMult", 1.2),
        signalThreshold = j.optDouble("signalThreshold", 0.22),
        notifyOnSignals = j.optBoolean("notifyOnSignals", true),
        updatedAtMs = j.optLong("updatedAtMs", System.currentTimeMillis())
    )

    private fun withdrawalToJson(w: WithdrawalRequest): JSONObject = JSONObject()
        .put("id", w.id)
        .put("idempotencyKey", w.idempotencyKey)
        .put("amountUsd", w.amountUsd)
        .put("currency", w.currency)
        .put("destinationLabel", w.destinationLabel)
        .put("method", w.method)
        .put("status", w.status.name)
        .put("userConfirmed", w.userConfirmed)
        .put("providerReference", w.providerReference ?: "")
        .put("statusNote", w.statusNote)
        .put("createdAtMs", w.createdAtMs)
        .put("updatedAtMs", w.updatedAtMs)

    private fun withdrawalFromJson(j: JSONObject): WithdrawalRequest = WithdrawalRequest(
        id = j.optLong("id", 0L),
        idempotencyKey = j.getString("idempotencyKey"),
        amountUsd = j.getDouble("amountUsd"),
        currency = j.optString("currency", "USD"),
        destinationLabel = j.getString("destinationLabel"),
        method = j.optString("method", "Deriv Cashier"),
        status = runCatching { WithdrawalStatus.valueOf(j.getString("status")) }.getOrDefault(WithdrawalStatus.DRAFT),
        userConfirmed = j.optBoolean("userConfirmed", false),
        providerReference = j.optString("providerReference").takeIf { it.isNotBlank() },
        statusNote = j.optString("statusNote", ""),
        createdAtMs = j.optLong("createdAtMs", System.currentTimeMillis()),
        updatedAtMs = j.optLong("updatedAtMs", System.currentTimeMillis())
    )
}
