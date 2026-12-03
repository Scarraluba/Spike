package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.TopTerminalBar
import com.example.ui.screens.AiTrainingScreen
import com.example.ui.screens.CapitalWithdrawalScreen
import com.example.ui.screens.ChartScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LevelsScreen
import com.example.ui.screens.MarketsScreen
import com.example.ui.screens.TradesAndPerformanceScreen
import com.example.ui.screens.TradesSubTab

enum class TerminalTab(val label: String) {
    HOME("Home"),
    MARKETS("Markets"),
    TRADES("Trades"),
    AI_BOTS("AI Bots"),
    WALLET("Wallet")
}

private enum class MarketsSubTab(val label: String) {
    WATCHLIST("Quotes"),
    CHART("Chart"),
    LEVELS("Price Alerts")
}

@Composable
fun SpikePulseApp(
    viewModel: TerminalViewModel
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by rememberSaveable { mutableStateOf(TerminalTab.HOME) }
    var marketsSubTab by rememberSaveable { mutableStateOf(MarketsSubTab.WATCHLIST) }
    var preferredTradesSubTab by rememberSaveable { mutableStateOf(TradesSubTab.POSITIONS) }
    val snackbarHostState = remember { SnackbarHostState() }

    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasNotifPermission = true
        }
    }

    LaunchedEffect(uiState.bannerMessage) {
        val msg = uiState.bannerMessage ?: return@LaunchedEffect
        val isUndoOffer = uiState.canUndo && !msg.startsWith("Undone:") && !msg.startsWith("Redone:")
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = if (isUndoOffer) "Undo" else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undo()
        }
        viewModel.dismissBanner()
    }

    BackHandler(enabled = activeTab != TerminalTab.HOME || (activeTab == TerminalTab.MARKETS && marketsSubTab != MarketsSubTab.WATCHLIST)) {
        if (activeTab == TerminalTab.MARKETS && marketsSubTab != MarketsSubTab.WATCHLIST) {
            marketsSubTab = MarketsSubTab.WATCHLIST
        } else {
            activeTab = TerminalTab.HOME
        }
    }

    val openPositionsCount = uiState.liveTrades.count { it.status == "OPEN" } + uiState.derivOpenPositions.size

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 680.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopTerminalBar(
                    connectionStatus = uiState.connectionStatus,
                    authState = uiState.derivAccount.authState,
                    canUndo = uiState.canUndo,
                    canRedo = uiState.canRedo,
                    undoDescription = uiState.undoDescription,
                    redoDescription = uiState.redoDescription,
                    themePreference = uiState.themePreference,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
                    onReconnect = { viewModel.refreshActiveChart(force = false) },
                    onCycleTheme = viewModel::cycleTheme
                )
            },
            bottomBar = {
                if (!isExpandedLayout) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TerminalTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val icon = tabIcon(tab, selected)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (tab == TerminalTab.TRADES) {
                                        preferredTradesSubTab = TradesSubTab.POSITIONS
                                    }
                                    activeTab = tab
                                },
                                icon = {
                                    if (tab == TerminalTab.TRADES && openPositionsCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$openPositionsCount") } }) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState)
            }
        ) { innerPadding ->
            if (isExpandedLayout) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TerminalTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val icon = tabIcon(tab, selected)
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab == TerminalTab.TRADES) {
                                        preferredTradesSubTab = TradesSubTab.POSITIONS
                                    }
                                    activeTab = tab
                                },
                                icon = {
                                    if (tab == TerminalTab.TRADES && openPositionsCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$openPositionsCount") } }) {
                                            Icon(icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }

                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (activeTab) {
                            TerminalTab.HOME -> DashboardScreen(
                                uiState = uiState,
                                hasNotificationPermission = hasNotifPermission,
                                onRequestNotifications = requestNotifications,
                                onJumpToChart = {
                                    activeTab = TerminalTab.MARKETS
                                    marketsSubTab = MarketsSubTab.CHART
                                },
                                onJumpToTrades = { sub ->
                                    preferredTradesSubTab = sub
                                    activeTab = TerminalTab.TRADES
                                },
                                onJumpToTrain = { activeTab = TerminalTab.AI_BOTS },
                                onJumpToCapital = { activeTab = TerminalTab.WALLET },
                                onCloseLiveTrade = viewModel::closeLiveTrade,
                                onConnectDerivToken = viewModel::connectDerivToken,
                                onRefreshDerivAccount = viewModel::refreshDerivAccount,
                                onDisconnectDerivAccount = viewModel::disconnectDerivAccount,
                                onClearLogs = viewModel::clearSystemLogs
                            )

                            TerminalTab.MARKETS -> {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    MarketsScreen(
                                        uiState = uiState,
                                        onSelectIndex = { symbol ->
                                            viewModel.selectSymbol(symbol)
                                        },
                                        onTogglePin = viewModel::togglePin,
                                        onSelectFilter = viewModel::setCategoryFilter,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onRefreshWatchlist = viewModel::refreshWatchlist,
                                        modifier = Modifier
                                            .width(330.dp)
                                            .fillMaxHeight()
                                    )
                                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        MarketsSubTabBar(
                                            selected = if (marketsSubTab == MarketsSubTab.LEVELS) MarketsSubTab.LEVELS else MarketsSubTab.CHART,
                                            includeWatchlist = false,
                                            onSelect = { marketsSubTab = it }
                                        )
                                        if (marketsSubTab == MarketsSubTab.LEVELS) {
                                            LevelsScreen(
                                                uiState = uiState,
                                                onAddLevel = viewModel::addPriceLevel,
                                                onUpdateLevel = viewModel::updatePriceLevel,
                                                onDeleteLevel = viewModel::deletePriceLevel,
                                                onRearmAlert = viewModel::rearmAlert,
                                                onJumpToChart = { sym ->
                                                    viewModel.selectSymbol(sym)
                                                    marketsSubTab = MarketsSubTab.CHART
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        } else {
                                            ChartScreen(
                                                uiState = uiState,
                                                onSelectTimeframe = viewModel::selectTimeframe,
                                                onToggleSpikeMarkers = viewModel::toggleShowSpikeMarkers,
                                                onRefreshChart = viewModel::refreshActiveChart,
                                                onLoadOlder = viewModel::loadOlderCandles,
                                                onClearCacheResync = viewModel::clearCacheForActiveChart,
                                                onExportCsv = viewModel::exportCsvDataset,
                                                onExportMql5Ea = viewModel::exportMql5ValidationEa,
                                                onDismissExportPreview = viewModel::clearExportPreview,
                                                onPlaceOrder = viewModel::placeManualTrade,
                                                onAddLevel = viewModel::addPriceLevel,
                                                onUpdateLevel = viewModel::updatePriceLevel,
                                                onDeleteLevel = viewModel::deletePriceLevel,
                                                onRearmAlert = viewModel::rearmAlert,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }

                            TerminalTab.TRADES -> TradesAndPerformanceScreen(
                                uiState = uiState,
                                initialSubTab = preferredTradesSubTab,
                                onPlaceOrder = viewModel::placeManualTrade,
                                onCloseTrade = viewModel::closeLiveTrade,
                                onCloseAllTrades = viewModel::closeAllLiveTrades,
                                onJumpToMarkets = {
                                    activeTab = TerminalTab.MARKETS
                                    marketsSubTab = MarketsSubTab.CHART
                                },
                                onJumpToBots = { activeTab = TerminalTab.AI_BOTS }
                            )

                            TerminalTab.AI_BOTS -> AiTrainingScreen(
                                uiState = uiState,
                                hasNotificationPermission = hasNotifPermission,
                                onRequestNotifications = requestNotifications,
                                onSelectSymbol = viewModel::selectSymbol,
                                onSelectTimeframe = viewModel::selectTimeframe,
                                onUpdateArch = viewModel::updateNeuralArchitecture,
                                onUpdateTrainingConfig = viewModel::updateTrainingConfig,
                                onUpdateAgentSettings = viewModel::updateAgentSettings,
                                onChangeSimulationSpeed = viewModel::updateSimulationSpeed,
                                onStartTraining = viewModel::startNeuralTraining,
                                onPauseTraining = viewModel::pauseNeuralTraining,
                                onActivateModel = viewModel::activateSavedModel,
                                onDeleteModel = viewModel::deleteSavedModel,
                                onToggleSymbolLiveAgent = viewModel::toggleSymbolLiveAgent,
                                onSetSymbolAgentTimeframe = viewModel::setSymbolAgentTimeframe,
                                onUpdateSymbolAgentConfig = viewModel::updateSymbolAgentConfig,
                                onEvaluateSymbolAgentNow = viewModel::evaluateSymbolAgentNow,
                                onCloseLiveTrade = viewModel::closeLiveTrade
                            )

                            TerminalTab.WALLET -> CapitalWithdrawalScreen(
                                uiState = uiState,
                                hasNotificationPermission = hasNotifPermission,
                                onRequestNotifications = requestNotifications,
                                onSetInitialDeposit = viewModel::setInitialDeposit,
                                onUpdateCapitalBundle = viewModel::updateCapitalBundle,
                                onRecordLedgerTransaction = viewModel::recordLedgerTransaction,
                                onPrepareWithdrawalDraft = viewModel::prepareWithdrawalDraft,
                                onConfirmSubmitWithdrawal = viewModel::confirmAndSubmitWithdrawal,
                                onCancelWithdrawal = viewModel::cancelWithdrawal
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (activeTab) {
                        TerminalTab.HOME -> DashboardScreen(
                            uiState = uiState,
                            hasNotificationPermission = hasNotifPermission,
                            onRequestNotifications = requestNotifications,
                            onJumpToChart = {
                                activeTab = TerminalTab.MARKETS
                                marketsSubTab = MarketsSubTab.CHART
                            },
                            onJumpToTrades = { sub ->
                                preferredTradesSubTab = sub
                                activeTab = TerminalTab.TRADES
                            },
                            onJumpToTrain = { activeTab = TerminalTab.AI_BOTS },
                            onJumpToCapital = { activeTab = TerminalTab.WALLET },
                            onCloseLiveTrade = viewModel::closeLiveTrade,
                            onConnectDerivToken = viewModel::connectDerivToken,
                            onRefreshDerivAccount = viewModel::refreshDerivAccount,
                            onDisconnectDerivAccount = viewModel::disconnectDerivAccount,
                            onClearLogs = viewModel::clearSystemLogs
                        )

                        TerminalTab.MARKETS -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                MarketsSubTabBar(
                                    selected = marketsSubTab,
                                    includeWatchlist = true,
                                    onSelect = { marketsSubTab = it }
                                )
                                when (marketsSubTab) {
                                    MarketsSubTab.WATCHLIST -> MarketsScreen(
                                        uiState = uiState,
                                        onSelectIndex = { symbol ->
                                            viewModel.selectSymbol(symbol)
                                            marketsSubTab = MarketsSubTab.CHART
                                        },
                                        onTogglePin = viewModel::togglePin,
                                        onSelectFilter = viewModel::setCategoryFilter,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onRefreshWatchlist = viewModel::refreshWatchlist,
                                        modifier = Modifier.weight(1f)
                                    )

                                    MarketsSubTab.CHART -> ChartScreen(
                                        uiState = uiState,
                                        onSelectTimeframe = viewModel::selectTimeframe,
                                        onToggleSpikeMarkers = viewModel::toggleShowSpikeMarkers,
                                        onRefreshChart = viewModel::refreshActiveChart,
                                        onLoadOlder = viewModel::loadOlderCandles,
                                        onClearCacheResync = viewModel::clearCacheForActiveChart,
                                        onExportCsv = viewModel::exportCsvDataset,
                                        onExportMql5Ea = viewModel::exportMql5ValidationEa,
                                        onDismissExportPreview = viewModel::clearExportPreview,
                                        onPlaceOrder = viewModel::placeManualTrade,
                                        onAddLevel = viewModel::addPriceLevel,
                                        onUpdateLevel = viewModel::updatePriceLevel,
                                        onDeleteLevel = viewModel::deletePriceLevel,
                                        onRearmAlert = viewModel::rearmAlert,
                                        modifier = Modifier.weight(1f)
                                    )

                                    MarketsSubTab.LEVELS -> LevelsScreen(
                                        uiState = uiState,
                                        onAddLevel = viewModel::addPriceLevel,
                                        onUpdateLevel = viewModel::updatePriceLevel,
                                        onDeleteLevel = viewModel::deletePriceLevel,
                                        onRearmAlert = viewModel::rearmAlert,
                                        onJumpToChart = { sym ->
                                            viewModel.selectSymbol(sym)
                                            marketsSubTab = MarketsSubTab.CHART
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        TerminalTab.TRADES -> TradesAndPerformanceScreen(
                            uiState = uiState,
                            initialSubTab = preferredTradesSubTab,
                            onPlaceOrder = viewModel::placeManualTrade,
                            onCloseTrade = viewModel::closeLiveTrade,
                            onCloseAllTrades = viewModel::closeAllLiveTrades,
                            onJumpToMarkets = {
                                activeTab = TerminalTab.MARKETS
                                marketsSubTab = MarketsSubTab.CHART
                            },
                            onJumpToBots = { activeTab = TerminalTab.AI_BOTS }
                        )

                        TerminalTab.AI_BOTS -> AiTrainingScreen(
                            uiState = uiState,
                            hasNotificationPermission = hasNotifPermission,
                            onRequestNotifications = requestNotifications,
                            onSelectSymbol = viewModel::selectSymbol,
                            onSelectTimeframe = viewModel::selectTimeframe,
                            onUpdateArch = viewModel::updateNeuralArchitecture,
                            onUpdateTrainingConfig = viewModel::updateTrainingConfig,
                            onUpdateAgentSettings = viewModel::updateAgentSettings,
                            onChangeSimulationSpeed = viewModel::updateSimulationSpeed,
                            onStartTraining = viewModel::startNeuralTraining,
                            onPauseTraining = viewModel::pauseNeuralTraining,
                            onActivateModel = viewModel::activateSavedModel,
                            onDeleteModel = viewModel::deleteSavedModel,
                            onToggleSymbolLiveAgent = viewModel::toggleSymbolLiveAgent,
                            onSetSymbolAgentTimeframe = viewModel::setSymbolAgentTimeframe,
                            onUpdateSymbolAgentConfig = viewModel::updateSymbolAgentConfig,
                            onEvaluateSymbolAgentNow = viewModel::evaluateSymbolAgentNow,
                            onCloseLiveTrade = viewModel::closeLiveTrade
                        )

                        TerminalTab.WALLET -> CapitalWithdrawalScreen(
                            uiState = uiState,
                            hasNotificationPermission = hasNotifPermission,
                            onRequestNotifications = requestNotifications,
                            onSetInitialDeposit = viewModel::setInitialDeposit,
                            onUpdateCapitalBundle = viewModel::updateCapitalBundle,
                            onRecordLedgerTransaction = viewModel::recordLedgerTransaction,
                            onPrepareWithdrawalDraft = viewModel::prepareWithdrawalDraft,
                            onConfirmSubmitWithdrawal = viewModel::confirmAndSubmitWithdrawal,
                            onCancelWithdrawal = viewModel::cancelWithdrawal
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketsSubTabBar(
    selected: MarketsSubTab,
    includeWatchlist: Boolean,
    onSelect: (MarketsSubTab) -> Unit
) {
    val entries = if (includeWatchlist) {
        MarketsSubTab.entries
    } else {
        listOf(MarketsSubTab.CHART, MarketsSubTab.LEVELS)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        entries.forEach { tab ->
            FilterChip(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                label = { Text(tab.label) },
                modifier = Modifier.testTag("markets_subtab_${tab.name.lowercase()}")
            )
        }
    }
}

private fun tabIcon(tab: TerminalTab, selected: Boolean) = when (tab) {
    TerminalTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    TerminalTab.MARKETS -> if (selected) Icons.Filled.ShowChart else Icons.Outlined.ShowChart
    TerminalTab.TRADES -> if (selected) Icons.AutoMirrored.Filled.ReceiptLong else Icons.AutoMirrored.Outlined.ReceiptLong
    TerminalTab.AI_BOTS -> if (selected) Icons.Filled.SmartToy else Icons.Outlined.SmartToy
    TerminalTab.WALLET -> if (selected) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet
}
