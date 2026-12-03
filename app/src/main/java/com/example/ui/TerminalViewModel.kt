package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.FullCapitalConfigBundle
import com.example.data.MarketRepository
import com.example.data.MtfCandlesBundle
import com.example.data.SpikeAnalyzer
import com.example.data.SymbolAgentConfig
import com.example.data.LiveTradeRecord
import com.example.data.TrainingSessionSummary
import com.example.data.export.DatasetExportService
import com.example.data.export.ExportArtifactResult
import com.example.data.local.SystemLogEntity
import com.example.data.local.ThemePreference
import com.example.data.model.CacheFetchReport
import com.example.data.model.Candle
import com.example.data.model.ConnectionStatus
import com.example.data.model.IndexCategory
import com.example.data.model.MarketGroup
import com.example.data.model.MarketIndex
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.data.model.SpikeTelemetry
import com.example.data.model.Timeframe
import com.example.data.remote.DerivAccountSnapshot
import com.example.data.remote.DerivOpenPosition
import com.example.domain.trading.AccountFinancialState
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.AiPerformanceSummary
import com.example.domain.trading.AttentionDecision
import com.example.domain.trading.CapitalAndWithdrawalEngine
import com.example.domain.trading.CausalFeatureMatrix
import com.example.domain.trading.CoordinatorDecision
import com.example.domain.trading.EpochTelemetry
import com.example.domain.trading.EquityPoint
import com.example.domain.trading.FeatureEngineer
import com.example.domain.trading.LedgerTransaction
import com.example.domain.trading.LedgerTransactionType
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.Mt5BacktestReport
import com.example.domain.trading.NeuralNetArchitecture
import com.example.domain.trading.SpmModelMetadata
import com.example.domain.trading.TradeDirection
import com.example.domain.trading.TrainingConfig
import com.example.domain.trading.TrainingSimFrame
import com.example.domain.trading.WithdrawalRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TerminalUiState(
    val indices: List<MarketIndex> = emptyList(),
    val selectedSymbol: String = "BOOM1000",
    val selectedTimeframe: Timeframe = Timeframe.M1,
    val categoryFilter: String = "ALL",
    val searchQuery: String = "",
    val candles: List<Candle> = emptyList(),
    val spikeTelemetry: SpikeTelemetry = SpikeTelemetry(0, 0, 0, 0.0, 0.0, null),
    val symbolLevels: List<PriceLevel> = emptyList(),
    val allLevels: List<PriceLevel> = emptyList(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTING,
    val lastError: String? = null,
    val cacheReport: CacheFetchReport? = null,
    val fullFetchesSaved: Int = 0,
    val showSpikeMarkers: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.DARK,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoDescription: String? = null,
    val redoDescription: String? = null,
    val isLoadingCandles: Boolean = false,
    val isLoadingOlder: Boolean = false,
    val bannerMessage: String? = null,
    val mt5Config: Mt5BacktestConfig = Mt5BacktestConfig(),
    val headConfig: AgentHeadConfig = AgentHeadConfig(),
    val liveDecision: AttentionDecision? = null,
    val coordinatorDecision: CoordinatorDecision? = null,
    val activeBacktestReport: Mt5BacktestReport? = null,
    val recentBacktestRuns: List<Mt5BacktestReport> = emptyList(),
    val isRunningBacktest: Boolean = false,
    val isCalibratingHeads: Boolean = false,
    // Neural Net & Training
    val nnArch: NeuralNetArchitecture = NeuralNetArchitecture(),
    val trainingConfig: TrainingConfig = TrainingConfig(),
    val isTraining: Boolean = false,
    val liveEpochHistory: List<EpochTelemetry> = emptyList(),
    val liveTrainingSimFrame: TrainingSimFrame? = null,
    val trainingFeatureMatrix: CausalFeatureMatrix? = null,
    val savedModels: List<SpmModelMetadata> = emptyList(),
    val trainingSessions: List<TrainingSessionSummary> = emptyList(),
    // Capital, Account, Withdrawals & Exports
    val capitalBundle: FullCapitalConfigBundle = FullCapitalConfigBundle(),
    val financialState: AccountFinancialState = AccountFinancialState(),
    val ledgerTransactions: List<LedgerTransaction> = emptyList(),
    val withdrawalRequests: List<WithdrawalRequest> = emptyList(),
    val derivAccount: DerivAccountSnapshot = DerivAccountSnapshot(),
    val derivOpenPositions: List<DerivOpenPosition> = emptyList(),
    val systemLogs: List<SystemLogEntity> = emptyList(),
    val lastExportArtifact: ExportArtifactResult? = null,
    // Multi-Timeframe & Per-Symbol Live Agents
    val mtfBundle: MtfCandlesBundle? = null,
    val symbolAgentConfigs: List<SymbolAgentConfig> = emptyList(),
    val liveTrades: List<LiveTradeRecord> = emptyList(),
    val perSymbolDecisions: Map<String, CoordinatorDecision> = emptyMap(),
    val aiPerformance: AiPerformanceSummary = AiPerformanceSummary()
) {
    val activeIndex: MarketIndex?
        get() = indices.firstOrNull { it.symbol == selectedSymbol } ?: indices.firstOrNull()

    val filteredIndices: List<MarketIndex>
        get() = indices.filter { index ->
            val matchesCategory = when (categoryFilter) {
                "BOOM" -> index.category == IndexCategory.BOOM
                "CRASH" -> index.category == IndexCategory.CRASH
                "BOOM_CRASH" -> index.marketGroup == MarketGroup.BOOM_CRASH
                "VOLATILITY" -> index.marketGroup == MarketGroup.VOLATILITY
                "FOREX" -> index.marketGroup == MarketGroup.FOREX
                "COMMODITIES" -> index.marketGroup == MarketGroup.COMMODITIES
                "PINNED" -> index.isPinned
                else -> true
            }
            val matchesQuery = searchQuery.isBlank() ||
                index.symbol.contains(searchQuery, ignoreCase = true) ||
                index.displayName.contains(searchQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalViewModel(
    private val repository: MarketRepository,
    private val appContext: Context? = null
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val isLoadingCandles = MutableStateFlow(false)
    private val isLoadingOlder = MutableStateFlow(false)
    private val bannerMessage = MutableStateFlow<String?>(null)
    private val activeBacktestReport = MutableStateFlow<Mt5BacktestReport?>(null)
    private val isRunningBacktest = MutableStateFlow(false)
    private val isCalibratingHeads = MutableStateFlow(false)

    private val liveSimSpeedDelayMs = MutableStateFlow(140L)
    private val isTraining = MutableStateFlow(false)
    private val liveEpochHistory = MutableStateFlow<List<EpochTelemetry>>(emptyList())
    private val lastExportArtifact = MutableStateFlow<ExportArtifactResult?>(null)

    private val selectedPair = repository.preferences
        .map { it.selectedSymbol to it.selectedGranularity }
        .distinctUntilChanged()

    private val rawCandlesFlow = selectedPair.flatMapLatest { (symbol, granularity) ->
        repository.observeCandles(symbol, granularity)
    }

    private val symbolLevelsAndMtfFlow = repository.preferences
        .map { it.selectedSymbol }
        .distinctUntilChanged()
        .flatMapLatest { symbol ->
            combine(
                repository.observeLevelsForSymbol(symbol),
                repository.mtfBundles.map { it[symbol] }.distinctUntilChanged()
            ) { levels, mtf -> levels to mtf }
        }

    private val marketSnapshotFlow = combine(
        repository.marketIndices,
        repository.preferences,
        rawCandlesFlow,
        symbolLevelsAndMtfFlow,
        repository.allPriceLevels
    ) { indices, prefs, rawCandles, levelsAndMtf, allLevels ->
        val (symbolLevels, mtfBundle) = levelsAndMtf
        val activeCategory = indices.firstOrNull { it.symbol == prefs.selectedSymbol }?.category
            ?: inferCategory(prefs.selectedSymbol)
        val (annotatedCandles, telemetry) = SpikeAnalyzer.annotateSpikes(rawCandles, activeCategory)
        val featureMatrix = if (annotatedCandles.size >= 16) {
            FeatureEngineer.extractCausalFeatures(
                candles = annotatedCandles,
                category = activeCategory,
                levels = symbolLevels,
                m15Candles = mtfBundle?.m15.orEmpty(),
                h1Candles = mtfBundle?.h1.orEmpty(),
                h4Candles = mtfBundle?.h4.orEmpty(),
                d1Candles = mtfBundle?.d1.orEmpty()
            )
        } else {
            null
        }
        MarketSnapshot(indices, prefs, annotatedCandles, telemetry, symbolLevels, allLevels, featureMatrix, mtfBundle)
    }

    private val statusSnapshotFlow = combine(
        repository.connectionStatus,
        repository.lastError,
        repository.lastCacheReport,
        searchQuery,
        bannerMessage
    ) { conn, err, report, query, banner ->
        StatusSnapshot(conn, err, report, query, banner)
    }

    private val undoMetaFlow = combine(
        repository.canUndo,
        repository.canRedo,
        repository.nextUndoDescription,
        repository.nextRedoDescription
    ) { canUndo, canRedo, undoDesc, redoDesc ->
        UndoSnapshot(canUndo, canRedo, undoDesc, redoDesc)
    }

    private val undoSnapshotFlow = combine(
        undoMetaFlow,
        isLoadingCandles,
        isLoadingOlder,
        lastExportArtifact
    ) { undoMeta, loadingCandles, loadingOlder, exportRes ->
        UndoAndLoadingSnapshot(
            canUndo = undoMeta.canUndo,
            canRedo = undoMeta.canRedo,
            undoDescription = undoMeta.undoDescription,
            redoDescription = undoMeta.redoDescription,
            isLoadingCandles = loadingCandles,
            isLoadingOlder = loadingOlder,
            lastExportArtifact = exportRes
        )
    }

    private val agentSnapshotFlow = combine(
        repository.agentSettingsFlow,
        activeBacktestReport,
        repository.recentBacktestRuns,
        isRunningBacktest,
        isCalibratingHeads
    ) { settingsPair, activeReport, recentRuns, runningBacktest, calibrating ->
        AgentSnapshot(
            mt5Config = settingsPair.first,
            headConfig = settingsPair.second,
            activeBacktestReport = activeReport ?: recentRuns.firstOrNull(),
            recentBacktestRuns = recentRuns,
            isRunningBacktest = runningBacktest,
            isCalibratingHeads = calibrating
        )
    }

    private val trainingParamsFlow = combine(
        repository.preferences.map { it.nnArchitecture to it.trainingConfig }.distinctUntilChanged(),
        isTraining,
        liveEpochHistory,
        repository.trainingSimFrame,
        liveSimSpeedDelayMs
    ) { archAndCfg, training, hist, simFrame, speedMs ->
        TrainingParamsSnapshot(
            arch = archAndCfg.first,
            cfg = archAndCfg.second.copy(simulationStepDelayMs = speedMs),
            training = training,
            hist = hist,
            simFrame = simFrame
        )
    }

    private val neuralSnapshotFlow = combine(
        trainingParamsFlow,
        repository.savedModelsFlow,
        repository.trainingSessionsFlow,
        repository.activeNeuralNetState
    ) { params, models, sessions, _ ->
        NeuralSnapshot(
            arch = params.arch,
            trainingConfig = params.cfg,
            isTraining = params.training,
            liveEpochHistory = params.hist,
            simFrame = params.simFrame,
            savedModels = models,
            trainingSessions = sessions
        )
    }

    private val capitalInputsFlow = combine(
        repository.capitalConfigFlow,
        repository.ledgerTransactionsFlow,
        repository.withdrawalRequestsFlow,
        repository.accountSnapshot,
        repository.openPositions
    ) { bundle, txs, withdrawals, acct, openPos ->
        CapitalRawSnapshot(bundle, txs, withdrawals, acct, openPos)
    }

    private val financeAndLogsFlow = combine(
        capitalInputsFlow,
        repository.systemLogsFlow
    ) { cap, logs ->
        val reconciled = CapitalAndWithdrawalEngine.reconcileAccountState(
            transactions = cap.transactions,
            withdrawalRequests = cap.withdrawals,
            allocationConfig = cap.bundle.allocation,
            protectionRules = cap.bundle.protection,
            liveAuthorisedBalance = cap.account.balance,
            liveOpenExposure = cap.account.openExposureUsd,
            liveUnrealisedPnl = cap.account.unrealisedPnlUsd,
            liveUsedMargin = cap.account.openExposureUsd * 0.25,
            providerConfirmedWithdrawable = if (cap.account.withdrawalSupported) cap.account.balance else null,
            currency = cap.account.currency
        )
        FinanceAndLogsSnapshot(cap, reconciled, logs)
    }

    private val liveAgentsSnapshotFlow = combine(
        repository.symbolAgentConfigsFlow,
        repository.liveTradesFlow,
        repository.perSymbolAgentDecisions
    ) { configs, trades, decisions ->
        LiveAgentsSnapshot(configs, trades, decisions)
    }

    private val opsSnapshotFlow = combine(
        agentSnapshotFlow,
        neuralSnapshotFlow,
        financeAndLogsFlow,
        liveAgentsSnapshotFlow
    ) { agent, neural, fin, liveAgents ->
        OpsSnapshot(agent, neural, fin, liveAgents)
    }

    val uiState: StateFlow<TerminalUiState> = combine(
        marketSnapshotFlow,
        statusSnapshotFlow,
        undoSnapshotFlow,
        opsSnapshotFlow
    ) { market, status, undoLoading, ops ->
        val agent = ops.agent
        val neural = ops.neural
        val fin = ops.finance
        val liveAgents = ops.liveAgents
        val activeCategory = market.indices.firstOrNull { it.symbol == market.prefs.selectedSymbol }?.category
            ?: inferCategory(market.prefs.selectedSymbol)

        val coordDecision = repository.evaluateCoordinatorDecision(
            symbol = market.prefs.selectedSymbol,
            candles = market.candles,
            category = activeCategory,
            levels = market.symbolLevels,
            mt5Config = agent.mt5Config,
            headConfig = agent.headConfig,
            capitalState = fin.reconciledState,
            capitalBundle = fin.raw.bundle,
            latestReport = agent.activeBacktestReport
        )

        val liveDecision = coordDecision?.baseDecision ?: repository.evaluateLatestDecision(
            candles = market.candles,
            category = activeCategory,
            levels = market.symbolLevels,
            mt5Config = agent.mt5Config,
            headConfig = agent.headConfig
        )

        val aiPerformance = buildAiPerformanceSummary(
            trades = liveAgents.trades,
            initialDeposit = fin.reconciledState.totalDeposits.takeIf { it > 0.0 } ?: agent.mt5Config.initialDeposit,
            sessions = neural.trainingSessions
        )

        TerminalUiState(
            indices = market.indices,
            selectedSymbol = market.prefs.selectedSymbol,
            selectedTimeframe = Timeframe.fromSeconds(market.prefs.selectedGranularity),
            categoryFilter = market.prefs.categoryFilter,
            searchQuery = status.searchQuery,
            candles = market.candles,
            spikeTelemetry = market.telemetry,
            symbolLevels = market.symbolLevels,
            allLevels = market.allLevels,
            connectionStatus = status.connectionStatus,
            lastError = status.lastError,
            cacheReport = status.cacheReport,
            fullFetchesSaved = market.prefs.fullFetchesSaved,
            showSpikeMarkers = market.prefs.showSpikeMarkers,
            themePreference = market.prefs.themePreference,
            canUndo = undoLoading.canUndo,
            canRedo = undoLoading.canRedo,
            undoDescription = undoLoading.undoDescription,
            redoDescription = undoLoading.redoDescription,
            isLoadingCandles = undoLoading.isLoadingCandles,
            isLoadingOlder = undoLoading.isLoadingOlder,
            bannerMessage = status.bannerMessage,
            mt5Config = agent.mt5Config,
            headConfig = agent.headConfig,
            liveDecision = liveDecision,
            coordinatorDecision = coordDecision,
            activeBacktestReport = agent.activeBacktestReport,
            recentBacktestRuns = agent.recentBacktestRuns,
            isRunningBacktest = agent.isRunningBacktest,
            isCalibratingHeads = agent.isCalibratingHeads,
            nnArch = neural.arch,
            trainingConfig = neural.trainingConfig,
            isTraining = neural.isTraining,
            liveEpochHistory = neural.liveEpochHistory,
            liveTrainingSimFrame = neural.simFrame,
            trainingFeatureMatrix = market.featureMatrix,
            savedModels = neural.savedModels,
            trainingSessions = neural.trainingSessions,
            capitalBundle = fin.raw.bundle,
            financialState = fin.reconciledState,
            ledgerTransactions = fin.raw.transactions,
            withdrawalRequests = fin.raw.withdrawals,
            derivAccount = fin.raw.account,
            derivOpenPositions = fin.raw.openPositions,
            systemLogs = fin.logs,
            lastExportArtifact = undoLoading.lastExportArtifact,
            mtfBundle = market.mtfBundle,
            symbolAgentConfigs = liveAgents.configs,
            liveTrades = liveAgents.trades,
            perSymbolDecisions = liveAgents.decisions,
            aiPerformance = aiPerformance
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TerminalUiState()
    )

    init {
        repository.startConnection()
        viewModelScope.launch {
            repository.preferences
                .map { it.trainingConfig.simulationStepDelayMs }
                .distinctUntilChanged()
                .collect { liveSimSpeedDelayMs.value = it }
        }
        viewModelScope.launch {
            repository.alertTriggeredEvents.collect { alert ->
                bannerMessage.value = "Alert triggered: ${alert.symbol} hit ${alert.label} (${alert.targetPrice})"
            }
        }
        viewModelScope.launch {
            repository.notificationEvents.collect { note ->
                bannerMessage.value = note
            }
        }
    }

    private fun inferCategory(symbol: String): IndexCategory = when {
        symbol.startsWith("CRASH", ignoreCase = true) -> IndexCategory.CRASH
        symbol.startsWith("BOOM", ignoreCase = true) -> IndexCategory.BOOM
        else -> IndexCategory.NEUTRAL
    }

    fun selectSymbol(symbol: String) {
        viewModelScope.launch {
            repository.selectSymbol(symbol)
            val granularity = uiState.value.selectedTimeframe.granularitySeconds
            isLoadingCandles.value = true
            repository.ensureCandlesLoaded(symbol, granularity, forceRefresh = false)
            isLoadingCandles.value = false
            launch { repository.ensureMultiTimeframeCandlesLoaded(symbol) }
        }
    }

    fun selectTimeframe(timeframe: Timeframe) {
        viewModelScope.launch {
            repository.selectGranularity(timeframe.granularitySeconds)
            val symbol = uiState.value.selectedSymbol
            isLoadingCandles.value = true
            repository.ensureCandlesLoaded(symbol, timeframe.granularitySeconds, forceRefresh = false)
            isLoadingCandles.value = false
            launch { repository.ensureMultiTimeframeCandlesLoaded(symbol) }
        }
    }

    fun setCategoryFilter(filter: String) {
        viewModelScope.launch { repository.setCategoryFilter(filter) }
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun toggleShowSpikeMarkers() {
        viewModelScope.launch { repository.setShowSpikeMarkers(!uiState.value.showSpikeMarkers) }
    }

    fun cycleTheme() {
        viewModelScope.launch {
            val next = when (uiState.value.themePreference) {
                ThemePreference.DARK -> ThemePreference.LIGHT
                ThemePreference.LIGHT -> ThemePreference.SYSTEM
                ThemePreference.SYSTEM -> ThemePreference.DARK
            }
            repository.setThemePreference(next)
        }
    }

    fun refreshActiveChart(force: Boolean = false) {
        viewModelScope.launch {
            if (uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                repository.reconnectNow()
            }
            isLoadingCandles.value = true
            repository.ensureCandlesLoaded(
                symbol = uiState.value.selectedSymbol,
                granularitySeconds = uiState.value.selectedTimeframe.granularitySeconds,
                forceRefresh = force
            )
            repository.refreshStaleWatchlistQuotes(force = force)
            isLoadingCandles.value = false
            launch { repository.ensureMultiTimeframeCandlesLoaded(uiState.value.selectedSymbol, force = force) }
        }
    }

    fun refreshWatchlist() {
        viewModelScope.launch {
            if (uiState.value.connectionStatus != ConnectionStatus.CONNECTED) {
                repository.reconnectNow()
            } else {
                repository.syncCatalogIfStale(force = true)
                repository.refreshStaleWatchlistQuotes(force = false)
            }
        }
    }

    fun loadOlderCandles() {
        if (isLoadingOlder.value) return
        viewModelScope.launch {
            isLoadingOlder.value = true
            val result = repository.loadOlderCandles(
                symbol = uiState.value.selectedSymbol,
                granularitySeconds = uiState.value.selectedTimeframe.granularitySeconds
            )
            result.onSuccess { count ->
                bannerMessage.value = if (count > 0) "Loaded $count older candles into local cache" else "No older candles returned"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Unable to load older candles offline"
            }
            isLoadingOlder.value = false
        }
    }

    fun clearCacheForActiveChart() {
        viewModelScope.launch {
            isLoadingCandles.value = true
            repository.clearCachedCandlesForSymbol(
                symbol = uiState.value.selectedSymbol,
                granularitySeconds = uiState.value.selectedTimeframe.granularitySeconds
            )
            isLoadingCandles.value = false
            bannerMessage.value = "Re-synced fresh candles for ${uiState.value.selectedSymbol}"
        }
    }

    // --- Export Actions ---

    fun exportCsvDataset() {
        val ctx = appContext ?: return
        val state = uiState.value
        if (state.candles.isEmpty()) {
            bannerMessage.value = "No cached candles to export"
            return
        }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                DatasetExportService.exportCsvToAppStorage(
                    context = ctx,
                    symbol = state.selectedSymbol,
                    granularitySeconds = state.selectedTimeframe.granularitySeconds,
                    candles = state.candles
                )
            }
            lastExportArtifact.value = res
            repository.logSystemEvent("MARKET", "INFO", "Exported CSV dataset", "${res.fileName} (${res.rowCount} bars)")
            bannerMessage.value = "Exported ${res.rowCount} candles to ${res.fileName}"
        }
    }

    fun exportMql5ValidationEa() {
        val ctx = appContext ?: return
        val state = uiState.value
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                DatasetExportService.exportMql5EaToAppStorage(
                    context = ctx,
                    symbol = state.selectedSymbol,
                    granularitySeconds = state.selectedTimeframe.granularitySeconds,
                    mt5Config = state.mt5Config
                )
            }
            lastExportArtifact.value = res
            repository.logSystemEvent("MARKET", "INFO", "Generated MQL5 Validation EA", res.fileName)
            bannerMessage.value = "Generated ${res.fileName} for official MT5 Strategy Tester comparison"
        }
    }

    fun clearExportPreview() {
        lastExportArtifact.value = null
    }

    // --- Price Levels & Undo/Redo ---

    fun togglePin(symbol: String) {
        viewModelScope.launch { repository.togglePinWithUndo(symbol) }
    }

    fun addPriceLevel(symbol: String, price: Double, label: String, type: PriceLevelType, note: String = "") {
        viewModelScope.launch {
            repository.addPriceLevelWithUndo(symbol, price, label, type, note)
            bannerMessage.value = "Saved ${type.displayLabel} on $symbol"
        }
    }

    fun updatePriceLevel(id: Long, price: Double, label: String, type: PriceLevelType, note: String) {
        viewModelScope.launch {
            repository.updatePriceLevelWithUndo(id, price, label, type, note)
            bannerMessage.value = "Updated level $label"
        }
    }

    fun deletePriceLevel(level: PriceLevel) {
        viewModelScope.launch {
            repository.deletePriceLevelWithUndo(level)
            bannerMessage.value = "Removed ${level.label}"
        }
    }

    fun rearmAlert(level: PriceLevel) {
        viewModelScope.launch { repository.rearmAlertWithUndo(level) }
    }

    fun undo() {
        viewModelScope.launch {
            repository.undo()?.let { bannerMessage.value = "Undone: $it" }
        }
    }

    fun redo() {
        viewModelScope.launch {
            repository.redo()?.let { bannerMessage.value = "Redone: $it" }
        }
    }

    // --- Backtest & Head Calibration ---

    fun runBacktest(forceRecompute: Boolean = false) {
        if (isRunningBacktest.value) return
        val state = uiState.value
        if (state.candles.size < 25) {
            bannerMessage.value = "Need at least 25 cached candles on ${state.selectedSymbol} to run backtest"
            return
        }
        viewModelScope.launch {
            isRunningBacktest.value = true
            val category = state.activeIndex?.category ?: inferCategory(state.selectedSymbol)
            val report = withContext(Dispatchers.Default) {
                repository.runOrLoadCachedBacktest(
                    symbol = state.selectedSymbol,
                    granularitySeconds = state.selectedTimeframe.granularitySeconds,
                    candles = state.candles,
                    category = category,
                    levels = state.symbolLevels,
                    mt5Config = state.mt5Config,
                    headConfig = state.headConfig,
                    forceRecompute = forceRecompute
                )
            }
            activeBacktestReport.value = report
            isRunningBacktest.value = false
            bannerMessage.value = if (report.fromCache) {
                "Loaded cached Android-native backtest for ${report.symbol} (${report.totalTrades} trades)"
            } else {
                "Completed backtest: ${report.totalTrades} trades, PF ${String.format(java.util.Locale.US, "%.2f", report.profitFactor)}"
            }
        }
    }

    fun autoCalibrateAgent() {
        if (isCalibratingHeads.value) return
        val state = uiState.value
        if (state.candles.size < 30) {
            bannerMessage.value = "Need at least 30 cached candles to calibrate AI heads"
            return
        }
        viewModelScope.launch {
            isCalibratingHeads.value = true
            val category = state.activeIndex?.category ?: inferCategory(state.selectedSymbol)
            val calibrated = withContext(Dispatchers.Default) {
                repository.autoCalibrateAgentWithUndo(state.candles, category, state.symbolLevels, state.mt5Config)
            }
            val report = withContext(Dispatchers.Default) {
                repository.runOrLoadCachedBacktest(
                    state.selectedSymbol, state.selectedTimeframe.granularitySeconds,
                    state.candles, category, state.symbolLevels, state.mt5Config, calibrated, false
                )
            }
            activeBacktestReport.value = report
            isCalibratingHeads.value = false
            bannerMessage.value = "Calibrated AI heads • Net ${String.format(java.util.Locale.US, "$%.2f", report.netProfit)}"
        }
    }

    fun updateAgentSettings(newMt5: Mt5BacktestConfig, newHeads: AgentHeadConfig, description: String) {
        viewModelScope.launch {
            repository.updateAgentSettingsWithUndo(newMt5, newHeads, description)
            bannerMessage.value = "Saved: $description"
        }
    }

    fun selectSavedBacktest(report: Mt5BacktestReport) {
        activeBacktestReport.value = report
    }

    fun deleteSavedBacktest(runId: Long) {
        viewModelScope.launch {
            if (activeBacktestReport.value?.runId == runId) activeBacktestReport.value = null
            repository.deleteBacktestRunWithUndo(runId)
            bannerMessage.value = "Deleted saved backtest"
        }
    }

    // --- Neural Net Training & .spm Model Management ---

    fun updateNeuralArchitecture(arch: NeuralNetArchitecture) {
        viewModelScope.launch {
            val cfg = uiState.value.trainingConfig
            repository.updateTrainingSettingsWithUndo(cfg, arch, "Update Neural Architecture (${arch.dModel}d, ${arch.numHeads}h)")
            bannerMessage.value = "Saved NN architecture (${arch.dModel}d • ${arch.numHeads} heads)"
        }
    }

    fun updateTrainingConfig(cfg: TrainingConfig, description: String = "Update training episode parameters") {
        viewModelScope.launch {
            liveSimSpeedDelayMs.value = cfg.simulationStepDelayMs
            repository.updateTrainingSettingsWithUndo(cfg, uiState.value.nnArch, description)
            bannerMessage.value = "Saved: $description"
        }
    }

    fun updateSimulationSpeed(delayMs: Long) {
        liveSimSpeedDelayMs.value = delayMs.coerceIn(0L, 2000L)
        viewModelScope.launch {
            repository.updateTrainingSpeedOnly(delayMs)
        }
    }

    fun startNeuralTraining(modelName: String, resume: Boolean, useBacktestErrorMining: Boolean = false) {
        if (isTraining.value) return
        val state = uiState.value
        if (state.candles.size < 45) {
            bannerMessage.value = "Need at least 45 cached candles on ${state.selectedSymbol} to train Neural Net"
            return
        }
        viewModelScope.launch {
            isTraining.value = true
            liveEpochHistory.value = emptyList()
            val category = state.activeIndex?.category ?: inferCategory(state.selectedSymbol)
            val res = withContext(Dispatchers.Default) {
                repository.trainAndPersistNeuralModel(
                    symbol = state.selectedSymbol,
                    granularitySeconds = state.selectedTimeframe.granularitySeconds,
                    candles = state.candles,
                    category = category,
                    levels = state.symbolLevels,
                    arch = state.nnArch,
                    trainingConfig = state.trainingConfig.copy(simulationStepDelayMs = liveSimSpeedDelayMs.value),
                    mt5Config = state.mt5Config,
                    modelName = modelName,
                    resumeActiveModel = resume,
                    backtestForErrorMining = null,
                    errorMineAuto = useBacktestErrorMining,
                    stepDelayMsProvider = { liveSimSpeedDelayMs.value },
                    onEpochProgress = { ep ->
                        liveEpochHistory.value = liveEpochHistory.value + ep
                    }
                )
            }
            isTraining.value = false
            res.onSuccess { (meta, outcome) ->
                bannerMessage.value = if (outcome.pausedEarly) {
                    "Paused training at epoch ${meta.epoch} • Saved .spm"
                } else {
                    "Trained ${meta.modelName} (${outcome.epochsCompleted} steps across ${state.trainingConfig.episodeCount} episodes, ValAcc ${String.format(java.util.Locale.US, "%.1f%%", meta.valAccuracyPct)})"
                }
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Training failed"
            }
        }
    }

    fun pauseNeuralTraining() {
        repository.requestPauseTraining()
        bannerMessage.value = "Pausing training after current step & saving .spm checkpoint…"
    }

    // --- Per-Symbol Live AI Agents & Initial Deposit ---

    fun toggleSymbolLiveAgent(symbol: String) {
        viewModelScope.launch {
            val existing = uiState.value.symbolAgentConfigs.firstOrNull { it.symbol == symbol }
                ?: SymbolAgentConfig(symbol = symbol, granularitySeconds = uiState.value.selectedTimeframe.granularitySeconds)
            val next = existing.copy(isLiveEnabled = !existing.isLiveEnabled)
            val verb = if (next.isLiveEnabled) "Enable" else "Pause"
            repository.updateSymbolAgentConfigWithUndo(next, "$verb live AI agent on $symbol")
            bannerMessage.value = "$verb live AI trading on $symbol (${Timeframe.fromSeconds(next.granularitySeconds).label})"
        }
    }

    fun setSymbolAgentTimeframe(symbol: String, timeframe: Timeframe) {
        viewModelScope.launch {
            val existing = uiState.value.symbolAgentConfigs.firstOrNull { it.symbol == symbol }
                ?: SymbolAgentConfig(symbol = symbol)
            val next = existing.copy(granularitySeconds = timeframe.granularitySeconds)
            repository.updateSymbolAgentConfigWithUndo(next, "Set $symbol live agent timeframe to ${timeframe.label}")
            bannerMessage.value = "$symbol AI agent timeframe set to ${timeframe.label}"
        }
    }

    fun updateSymbolAgentConfig(config: SymbolAgentConfig, description: String) {
        viewModelScope.launch {
            repository.updateSymbolAgentConfigWithUndo(config, description)
            bannerMessage.value = description
        }
    }

    fun evaluateSymbolAgentNow(symbol: String) {
        viewModelScope.launch {
            val dec = repository.evaluateSymbolLiveAgent(symbol, allowExecute = true)
            bannerMessage.value = if (dec != null) {
                "Evaluated $symbol AI Agent: ${dec.baseDecision.action.label} (${dec.baseDecision.convictionPct.toInt()}%)"
            } else {
                "Syncing candles for $symbol before AI evaluation…"
            }
        }
    }

    fun placeManualTrade(symbol: String, direction: TradeDirection) {
        viewModelScope.launch {
            val granularity = uiState.value.selectedTimeframe.granularitySeconds
            repository.placeManualLiveTrade(symbol, direction, granularity)
                .onSuccess { trade ->
                    bannerMessage.value = "Opened ${trade.direction.name} ${String.format(java.util.Locale.US, "%.2f", trade.lots)} lots on ${trade.symbol}"
                }
                .onFailure { err ->
                    bannerMessage.value = err.message ?: "Unable to place trade on $symbol"
                }
        }
    }

    fun closeLiveTrade(tradeId: Long) {
        viewModelScope.launch {
            repository.closeLiveTradeManually(tradeId)
            bannerMessage.value = "Position closed and booked to account history"
        }
    }

    fun closeAllLiveTrades() {
        viewModelScope.launch {
            val count = repository.closeAllLiveTrades()
            bannerMessage.value = if (count > 0) "Closed $count open positions" else "No open positions to close"
        }
    }

    fun setInitialDeposit(amountUsd: Double) {
        viewModelScope.launch {
            val currency = uiState.value.financialState.currency
            repository.setInitialDepositWithUndo(amountUsd, currency)
                .onSuccess { amt ->
                    bannerMessage.value = "Initial account deposit set to $${String.format(java.util.Locale.US, "%.2f", amt)} $currency"
                }
                .onFailure { err ->
                    bannerMessage.value = err.message ?: "Invalid deposit amount"
                }
        }
    }

    fun activateSavedModel(modelId: String) {
        viewModelScope.launch {
            repository.activateModelWithUndo(modelId).onSuccess { meta ->
                bannerMessage.value = "Activated ${meta.modelName} (.spm Epoch ${meta.epoch})"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Unable to load .spm model"
            }
        }
    }

    fun deleteSavedModel(modelId: String) {
        viewModelScope.launch {
            repository.deleteSavedModel(modelId)
            bannerMessage.value = "Deleted saved .spm model"
        }
    }

    // --- Capital, Account & Withdrawals ---

    fun connectDerivToken(apiToken: String, appId: String) {
        viewModelScope.launch {
            repository.connectAuthorisedDerivAccount(apiToken, appId).onSuccess { snap ->
                bannerMessage.value = "Authorised ${snap.loginId} (${snap.currency})"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Deriv authorisation failed"
            }
        }
    }

    fun refreshDerivAccount() {
        viewModelScope.launch {
            repository.refreshAuthorisedAccountData()
            bannerMessage.value = "Refreshed Deriv account statement & positions"
        }
    }

    fun disconnectDerivAccount() {
        repository.disconnectAuthorisedAccount()
        bannerMessage.value = "Disconnected API token; public market feed remains active"
    }

    fun updateCapitalBundle(bundle: FullCapitalConfigBundle, description: String) {
        viewModelScope.launch {
            repository.updateCapitalBundleWithUndo(bundle, description)
            bannerMessage.value = "Saved: $description"
        }
    }

    fun recordLedgerTransaction(type: LedgerTransactionType, amountUsd: Double, currency: String, note: String) {
        viewModelScope.launch {
            repository.recordLedgerTransactionWithUndo(type, amountUsd, currency, note)
            bannerMessage.value = "Recorded ${type.label}"
        }
    }

    fun prepareWithdrawalDraft(amountUsd: Double, currency: String, destination: String, method: String) {
        viewModelScope.launch {
            val res = repository.createWithdrawalDraftWithUndo(
                amountUsd = amountUsd,
                currency = currency,
                destinationLabel = destination,
                method = method,
                financialState = uiState.value.financialState
            )
            res.onSuccess { req ->
                bannerMessage.value = "Withdrawal draft #${req.id} ready — confirm explicitly to submit"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Withdrawal validation failed"
            }
        }
    }

    fun confirmAndSubmitWithdrawal(request: WithdrawalRequest) {
        viewModelScope.launch {
            repository.confirmAndSubmitWithdrawal(request).onSuccess { updated ->
                bannerMessage.value = "Withdrawal #${updated.id}: ${updated.status.label}"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Withdrawal submission failed"
            }
        }
    }

    fun cancelWithdrawal(request: WithdrawalRequest) {
        viewModelScope.launch {
            repository.cancelWithdrawalWithUndo(request).onSuccess {
                bannerMessage.value = "Cancelled withdrawal #${request.id}"
            }.onFailure { err ->
                bannerMessage.value = err.message ?: "Cannot cancel withdrawal"
            }
        }
    }

    fun clearSystemLogs() {
        viewModelScope.launch { repository.clearSystemLogs() }
    }

    fun dismissBanner() {
        bannerMessage.value = null
    }

    private fun buildAiPerformanceSummary(
        trades: List<LiveTradeRecord>,
        initialDeposit: Double,
        sessions: List<TrainingSessionSummary>
    ): AiPerformanceSummary {
        val openTrades = trades.filter { it.status == "OPEN" }
        val closedTrades = trades.filter { it.status == "CLOSED" }
            .sortedBy { if (it.closedAtMs > 0L) it.closedAtMs else it.openedAtMs }

        val wins = closedTrades.filter { it.realisedPnlUsd >= 0.0 }
        val losses = closedTrades.filter { it.realisedPnlUsd < 0.0 }
        val grossWin = wins.sumOf { it.realisedPnlUsd }
        val grossLossAbs = kotlin.math.abs(losses.sumOf { it.realisedPnlUsd })
        val netProfit = closedTrades.sumOf { it.realisedPnlUsd }
        val floatingPnl = openTrades.sumOf { it.unrealisedPnlUsd }
        val winRate = if (closedTrades.isNotEmpty()) (wins.size * 100.0) / closedTrades.size else 0.0
        val profitFactor = when {
            grossLossAbs > 1e-6 -> grossWin / grossLossAbs
            grossWin > 0.0 -> 99.0
            else -> 0.0
        }
        val avgWin = if (wins.isNotEmpty()) grossWin / wins.size else 0.0
        val avgLoss = if (losses.isNotEmpty()) grossLossAbs / losses.size else 0.0

        val bySymbol = closedTrades.groupBy { it.symbol }
            .mapValues { (_, list) -> list.sumOf { it.realisedPnlUsd } }
        val bestEntry = bySymbol.maxByOrNull { it.value }

        val baseDeposit = initialDeposit.coerceAtLeast(1.0)
        val curve = ArrayList<EquityPoint>(closedTrades.size + 2)
        val startEpoch = (closedTrades.firstOrNull()?.openedAtMs ?: System.currentTimeMillis()) / 1000L
        curve.add(EquityPoint(epoch = startEpoch, balance = baseDeposit, equity = baseDeposit, drawdownPct = 0.0))

        var runningBalance = baseDeposit
        var peakEquity = baseDeposit
        closedTrades.forEach { tr ->
            runningBalance += tr.realisedPnlUsd
            if (runningBalance > peakEquity) peakEquity = runningBalance
            val dd = if (peakEquity > 0.0) ((peakEquity - runningBalance) / peakEquity) * 100.0 else 0.0
            val ep = (if (tr.closedAtMs > 0L) tr.closedAtMs else tr.openedAtMs) / 1000L
            curve.add(EquityPoint(epoch = ep, balance = runningBalance, equity = runningBalance, drawdownPct = dd.coerceAtLeast(0.0)))
        }

        if (openTrades.isNotEmpty() || closedTrades.isNotEmpty()) {
            val liveEq = runningBalance + floatingPnl
            val peak = maxOf(peakEquity, liveEq)
            val dd = if (peak > 0.0) ((peak - liveEq) / peak) * 100.0 else 0.0
            curve.add(
                EquityPoint(
                    epoch = System.currentTimeMillis() / 1000L,
                    balance = runningBalance,
                    equity = liveEq,
                    drawdownPct = dd.coerceAtLeast(0.0)
                )
            )
        }

        return AiPerformanceSummary(
            totalClosedTrades = closedTrades.size,
            openTradesCount = openTrades.size,
            winningTrades = wins.size,
            losingTrades = losses.size,
            winRatePct = winRate,
            profitFactor = profitFactor,
            realisedNetProfit = netProfit,
            floatingPnl = floatingPnl,
            averageWin = avgWin,
            averageLoss = avgLoss,
            bestSymbol = bestEntry?.key,
            bestSymbolPnl = bestEntry?.value ?: 0.0,
            latestTrainingAccuracyPct = sessions.firstOrNull()?.valAccuracyPct,
            equityCurve = curve
        )
    }

    // Snapshot containers keeping every combine <= 5 flows
    private data class MarketSnapshot(
        val indices: List<MarketIndex>,
        val prefs: com.example.data.local.UserPreferences,
        val candles: List<Candle>,
        val telemetry: SpikeTelemetry,
        val symbolLevels: List<PriceLevel>,
        val allLevels: List<PriceLevel>,
        val featureMatrix: CausalFeatureMatrix?,
        val mtfBundle: MtfCandlesBundle?
    )

    private data class StatusSnapshot(
        val connectionStatus: ConnectionStatus,
        val lastError: String?,
        val cacheReport: CacheFetchReport?,
        val searchQuery: String,
        val bannerMessage: String?
    )

    private data class UndoSnapshot(
        val canUndo: Boolean,
        val canRedo: Boolean,
        val undoDescription: String?,
        val redoDescription: String?
    )

    private data class UndoAndLoadingSnapshot(
        val canUndo: Boolean,
        val canRedo: Boolean,
        val undoDescription: String?,
        val redoDescription: String?,
        val isLoadingCandles: Boolean,
        val isLoadingOlder: Boolean,
        val lastExportArtifact: ExportArtifactResult?
    )

    private data class AgentSnapshot(
        val mt5Config: Mt5BacktestConfig,
        val headConfig: AgentHeadConfig,
        val activeBacktestReport: Mt5BacktestReport?,
        val recentBacktestRuns: List<Mt5BacktestReport>,
        val isRunningBacktest: Boolean,
        val isCalibratingHeads: Boolean
    )

    private data class TrainingParamsSnapshot(
        val arch: NeuralNetArchitecture,
        val cfg: TrainingConfig,
        val training: Boolean,
        val hist: List<EpochTelemetry>,
        val simFrame: TrainingSimFrame?
    )

    private data class NeuralSnapshot(
        val arch: NeuralNetArchitecture,
        val trainingConfig: TrainingConfig,
        val isTraining: Boolean,
        val liveEpochHistory: List<EpochTelemetry>,
        val simFrame: TrainingSimFrame?,
        val savedModels: List<SpmModelMetadata>,
        val trainingSessions: List<TrainingSessionSummary>
    )

    private data class CapitalRawSnapshot(
        val bundle: FullCapitalConfigBundle,
        val transactions: List<LedgerTransaction>,
        val withdrawals: List<WithdrawalRequest>,
        val account: DerivAccountSnapshot,
        val openPositions: List<DerivOpenPosition>
    )

    private data class FinanceAndLogsSnapshot(
        val raw: CapitalRawSnapshot,
        val reconciledState: AccountFinancialState,
        val logs: List<SystemLogEntity>
    )

    private data class LiveAgentsSnapshot(
        val configs: List<SymbolAgentConfig>,
        val trades: List<LiveTradeRecord>,
        val decisions: Map<String, CoordinatorDecision>
    )

    private data class OpsSnapshot(
        val agent: AgentSnapshot,
        val neural: NeuralSnapshot,
        val finance: FinanceAndLogsSnapshot,
        val liveAgents: LiveAgentsSnapshot
    )

    class Factory(
        private val repository: MarketRepository,
        private val appContext: Context? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TerminalViewModel(repository, appContext) as T
        }
    }
}
