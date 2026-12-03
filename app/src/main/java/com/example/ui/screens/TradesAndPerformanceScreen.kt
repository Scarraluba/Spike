package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LiveTradeRecord
import com.example.data.model.Timeframe
import com.example.domain.trading.TradeDirection
import com.example.ui.TerminalUiState
import com.example.ui.components.Mt5EquityCurveChart
import com.example.ui.components.formatPrice
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TradesSubTab(val label: String) {
    POSITIONS("Positions"),
    HISTORY("History"),
    AI_PERFORMANCE("AI Performance")
}

@Composable
fun TradesAndPerformanceScreen(
    uiState: TerminalUiState,
    initialSubTab: TradesSubTab = TradesSubTab.POSITIONS,
    onPlaceOrder: (symbol: String, direction: TradeDirection) -> Unit,
    onCloseTrade: (Long) -> Unit,
    onCloseAllTrades: () -> Unit,
    onJumpToMarkets: () -> Unit,
    onJumpToBots: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSubTab by rememberSaveable(initialSubTab) { mutableStateOf(initialSubTab) }
    val palette = LocalTerminalPalette.current
    val fin = uiState.financialState
    val perf = uiState.aiPerformance
    val openTrades = remember(uiState.liveTrades) { uiState.liveTrades.filter { it.status == "OPEN" } }
    val closedTrades = remember(uiState.liveTrades) { uiState.liveTrades.filter { it.status == "CLOSED" } }

    Column(modifier = modifier.fillMaxSize()) {
        // Account Summary Bar (Clean MT-style top strip)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TradeSummaryMetric(
                        label = "Balance",
                        value = "$${fmtMoney(fin.accountBalance)}",
                        modifier = Modifier.weight(1f)
                    )
                    TradeSummaryMetric(
                        label = "Equity",
                        value = "$${fmtMoney(fin.equity + perf.floatingPnl)}",
                        modifier = Modifier.weight(1f)
                    )
                    val floatColor = if (perf.floatingPnl >= 0) palette.boomBull else palette.crashBear
                    TradeSummaryMetric(
                        label = "Open P&L",
                        value = String.format(Locale.US, "%+.2f$", perf.floatingPnl),
                        valueColor = floatColor,
                        modifier = Modifier.weight(1f)
                    )
                    TradeSummaryMetric(
                        label = "Free Margin",
                        value = "$${fmtMoney(fin.deployableTradingCapital)}",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = activeSubTab == TradesSubTab.POSITIONS,
                        onClick = { activeSubTab = TradesSubTab.POSITIONS },
                        label = { Text("Positions (${openTrades.size + uiState.derivOpenPositions.size})") },
                        modifier = Modifier.testTag("trades_subtab_positions")
                    )
                    FilterChip(
                        selected = activeSubTab == TradesSubTab.HISTORY,
                        onClick = { activeSubTab = TradesSubTab.HISTORY },
                        label = { Text("History (${closedTrades.size})") },
                        modifier = Modifier.testTag("trades_subtab_history")
                    )
                    FilterChip(
                        selected = activeSubTab == TradesSubTab.AI_PERFORMANCE,
                        onClick = { activeSubTab = TradesSubTab.AI_PERFORMANCE },
                        label = { Text("AI Performance") },
                        modifier = Modifier.testTag("trades_subtab_ai_performance")
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when (activeSubTab) {
            TradesSubTab.POSITIONS -> PositionsTabContent(
                uiState = uiState,
                openTrades = openTrades,
                onPlaceOrder = onPlaceOrder,
                onCloseTrade = onCloseTrade,
                onCloseAllTrades = onCloseAllTrades,
                onJumpToMarkets = onJumpToMarkets,
                onJumpToBots = onJumpToBots
            )

            TradesSubTab.HISTORY -> TradeHistoryTabContent(
                uiState = uiState,
                closedTrades = closedTrades
            )

            TradesSubTab.AI_PERFORMANCE -> AiPerformanceTabContent(
                uiState = uiState,
                onJumpToBots = onJumpToBots
            )
        }
    }
}

@Composable
private fun PositionsTabContent(
    uiState: TerminalUiState,
    openTrades: List<LiveTradeRecord>,
    onPlaceOrder: (String, TradeDirection) -> Unit,
    onCloseTrade: (Long) -> Unit,
    onCloseAllTrades: () -> Unit,
    onJumpToMarkets: () -> Unit,
    onJumpToBots: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val activeSymbol = uiState.selectedSymbol
    val activeIdx = uiState.activeIndex
    val spot = activeIdx?.lastSpot ?: uiState.candles.lastOrNull()?.close
    val pipSize = activeIdx?.pipSize ?: 4

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Order Ticket for Selected Market
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Quick Market Order", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "$activeSymbol • ${spot?.let { formatPrice(it, pipSize) } ?: "Syncing price…"}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onJumpToMarkets) {
                            Text("Switch Pair")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onPlaceOrder(activeSymbol, TradeDirection.SELL) },
                            enabled = spot != null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.crashBear,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("trades_quick_sell")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.TrendingDown, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("SELL", fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { onPlaceOrder(activeSymbol, TradeDirection.BUY) },
                            enabled = spot != null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.boomBull,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("trades_quick_buy")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.TrendingUp, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("BUY", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (openTrades.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Open Positions (${openTrades.size})", style = MaterialTheme.typography.titleMedium)
                    if (openTrades.size > 1) {
                        TextButton(onClick = onCloseAllTrades) {
                            Text("Close All", color = palette.crashBear)
                        }
                    }
                }
            }

            items(openTrades, key = { "pos_${it.id}" }) { trade ->
                val tradePip = uiState.indices.firstOrNull { it.symbol == trade.symbol }?.pipSize ?: 4
                PositionTicketCard(
                    trade = trade,
                    pipSize = tradePip,
                    onClose = { onCloseTrade(trade.id) }
                )
            }
        }

        if (uiState.derivOpenPositions.isNotEmpty()) {
            item {
                Text("Linked Broker Positions (${uiState.derivOpenPositions.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(uiState.derivOpenPositions, key = { "broker_${it.contractId}" }) { pos ->
                val pnlColor = if (pos.profitLoss >= 0) palette.boomBull else palette.crashBear
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("${pos.symbol} • ${pos.contractType}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Stake $${fmtMoney(pos.buyPrice)} • ID ${pos.contractId}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%+.2f$", pos.profitLoss),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.Bold,
                            color = pnlColor
                        )
                    }
                }
            }
        }

        if (openTrades.isEmpty() && uiState.derivOpenPositions.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ShowChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text("No open positions", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Place a Buy or Sell order above, open one from the live chart, or turn on an AI Trading Bot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onJumpToMarkets) {
                                Text("Browse Markets")
                            }
                            Button(onClick = onJumpToBots) {
                                Icon(Icons.Outlined.SmartToy, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI Bots")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TradeHistoryTabContent(
    uiState: TerminalUiState,
    closedTrades: List<LiveTradeRecord>
) {
    val palette = LocalTerminalPalette.current
    val perf = uiState.aiPerformance
    var filter by rememberSaveable { mutableStateOf("ALL") }

    val displayed = remember(closedTrades, filter) {
        when (filter) {
            "WINS" -> closedTrades.filter { it.realisedPnlUsd >= 0.0 }
            "LOSSES" -> closedTrades.filter { it.realisedPnlUsd < 0.0 }
            else -> closedTrades
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val netColor = if (perf.realisedNetProfit >= 0) palette.boomBull else palette.crashBear
                    TradeSummaryMetric(
                        label = "Closed P&L",
                        value = String.format(Locale.US, "%+.2f$", perf.realisedNetProfit),
                        valueColor = netColor,
                        modifier = Modifier.weight(1f)
                    )
                    TradeSummaryMetric(
                        label = "Win Rate",
                        value = "${String.format(Locale.US, "%.1f", perf.winRatePct)}%",
                        modifier = Modifier.weight(1f)
                    )
                    TradeSummaryMetric(
                        label = "Wins / Losses",
                        value = "${perf.winningTrades} / ${perf.losingTrades}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "All (${closedTrades.size})", "WINS" to "Winners (${perf.winningTrades})", "LOSSES" to "Losses (${perf.losingTrades})")
                    .forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label) }
                        )
                    }
            }
        }

        if (displayed.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.ReceiptLong, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                        Text("No closed trades yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Closed AI bot and manual positions appear here with entry, exit, and realised profit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(displayed, key = { "hist_${it.id}" }) { trade ->
                val pip = uiState.indices.firstOrNull { it.symbol == trade.symbol }?.pipSize ?: 4
                HistoryTradeCard(trade = trade, pipSize = pip)
            }
        }
    }
}

@Composable
private fun AiPerformanceTabContent(
    uiState: TerminalUiState,
    onJumpToBots: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val perf = uiState.aiPerformance
    val activeBots = uiState.symbolAgentConfigs.count { it.isLiveEnabled }
    val baseDeposit = uiState.financialState.totalDeposits.takeIf { it > 0.0 } ?: uiState.mt5Config.initialDeposit
    val coord = uiState.coordinatorDecision

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Equity Curve Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.AutoGraph, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Account Growth Curve", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Starting Deposit $${fmtMoney(baseDeposit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = String.format(Locale.US, "%+.2f$", perf.realisedNetProfit + perf.floatingPnl),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.Bold,
                            color = if ((perf.realisedNetProfit + perf.floatingPnl) >= 0) palette.boomBull else palette.crashBear
                        )
                    }

                    Mt5EquityCurveChart(
                        equityCurve = perf.equityCurve,
                        initialDeposit = baseDeposit
                    )
                }
            }
        }

        // Key AI Trading Metrics
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AI Trading Scoreboard", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "$activeBots Bots Active",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Win Rate Gauge
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Win Rate", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${String.format(Locale.US, "%.1f", perf.winRatePct)}% (${perf.winningTrades}W / ${perf.losingTrades}L)",
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (perf.winRatePct >= 50.0) palette.boomBull else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (perf.winRatePct / 100.0).toFloat().coerceIn(0.02f, 1f) },
                            color = if (perf.winRatePct >= 50.0) palette.boomBull else palette.alertAmber,
                            trackColor = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TradeSummaryMetric(
                            label = "Profit Factor",
                            value = if (perf.profitFactor >= 90.0) "MAX" else String.format(Locale.US, "%.2f", perf.profitFactor),
                            valueColor = if (perf.profitFactor >= 1.2) palette.boomBull else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TradeSummaryMetric(
                            label = "Avg Win",
                            value = "+$${fmtMoney(perf.averageWin)}",
                            valueColor = palette.boomBull,
                            modifier = Modifier.weight(1f)
                        )
                        TradeSummaryMetric(
                            label = "Avg Loss",
                            value = "-$${fmtMoney(perf.averageLoss)}",
                            valueColor = palette.crashBear,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TradeSummaryMetric(
                            label = "Total Trades",
                            value = "${perf.totalClosedTrades}",
                            modifier = Modifier.weight(1f)
                        )
                        TradeSummaryMetric(
                            label = "Training Acc.",
                            value = perf.latestTrainingAccuracyPct?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "Untrained",
                            modifier = Modifier.weight(1f)
                        )
                        TradeSummaryMetric(
                            label = "Trained Models",
                            value = "${uiState.savedModels.size}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Top Performing Symbol
        if (perf.bestSymbol != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.boomContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.EmojiEvents, null, tint = palette.boomBull)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Top Performing Market", style = MaterialTheme.typography.labelLarge)
                                Text(perf.bestSymbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = String.format(Locale.US, "%+.2f$", perf.bestSymbolPnl),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.Bold,
                            color = palette.boomBull
                        )
                    }
                }
            }
        }

        // Strategy Pillars on Current Market
        if (coord != null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Current AI Strategy Consensus", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${uiState.selectedSymbol} • ${coord.regime.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = onJumpToBots) {
                                Text("Manage Bots")
                            }
                        }

                        coord.agentReports.take(6).forEach { report ->
                            val c = when {
                                report.vetoTriggered -> palette.crashBear
                                report.directionalScore > 0.1 -> palette.boomBull
                                report.directionalScore < -0.1 -> palette.crashBear
                                else -> palette.alertAmber
                            }
                            val biasLabel = when {
                                report.vetoTriggered -> "Paused"
                                report.directionalScore > 0.1 -> "Bullish"
                                report.directionalScore < -0.1 -> "Bearish"
                                else -> "Neutral"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = report.role.title.replace(" Agent", ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.width(120.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { ((report.directionalScore + 1.0) / 2.0).toFloat().coerceIn(0.05f, 0.95f) },
                                    color = c,
                                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                                Text(
                                    text = biasLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c,
                                    modifier = Modifier.width(56.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PositionTicketCard(
    trade: LiveTradeRecord,
    pipSize: Int,
    onClose: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val isBuy = trade.direction == TradeDirection.BUY
    val dirColor = if (isBuy) palette.boomBull else palette.crashBear
    val pnlColor = if (trade.unrealisedPnlUsd >= 0) palette.boomBull else palette.crashBear
    val tfLabel = Timeframe.fromSeconds(trade.granularitySeconds).label

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(trade.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Surface(shape = RoundedCornerShape(6.dp), color = dirColor.copy(alpha = 0.16f)) {
                        Text(
                            text = "${trade.direction.name} ${String.format(Locale.US, "%.2f", trade.lots)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = dirColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = if (trade.modelName == "Manual Order") "Manual • $tfLabel" else "AI Bot • $tfLabel",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = String.format(Locale.US, "%+.2f$", trade.unrealisedPnlUsd),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${formatPrice(trade.entryPrice, pipSize)} → ${formatPrice(trade.currentPrice, pipSize)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "SL ${formatPrice(trade.stopLoss, pipSize)}  •  TP ${formatPrice(trade.takeProfit, pipSize)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("close_position_${trade.id}")
                ) {
                    Icon(Icons.Outlined.Close, null, modifier = Modifier.size(15.dp), tint = palette.crashBear)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Close", color = palette.crashBear)
                }
            }
        }
    }
}

@Composable
private fun HistoryTradeCard(
    trade: LiveTradeRecord,
    pipSize: Int
) {
    val palette = LocalTerminalPalette.current
    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }
    val isBuy = trade.direction == TradeDirection.BUY
    val dirColor = if (isBuy) palette.boomBull else palette.crashBear
    val pnlColor = if (trade.realisedPnlUsd >= 0) palette.boomBull else palette.crashBear
    val ts = if (trade.closedAtMs > 0L) trade.closedAtMs else trade.openedAtMs

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(trade.symbol, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${trade.direction.name} ${String.format(Locale.US, "%.2f", trade.lots)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = dirColor
                    )
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = trade.exitReason.ifBlank { "Closed" },
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${formatPrice(trade.entryPrice, pipSize)} → ${formatPrice(trade.currentPrice, pipSize)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${fmt.format(Date(ts))} • ${if (trade.modelName == "Manual Order") "Manual Order" else trade.modelName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format(Locale.US, "%+.2f$", trade.realisedPnlUsd),
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
                if (trade.realisedPnlUsd >= 0) {
                    Icon(Icons.Outlined.CheckCircle, null, tint = palette.boomBull, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun TradeSummaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun fmtMoney(v: Double): String = String.format(Locale.US, "%.2f", v)
