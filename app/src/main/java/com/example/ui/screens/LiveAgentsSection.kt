package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LiveTradeRecord
import com.example.data.SymbolAgentConfig
import com.example.data.model.Timeframe
import com.example.domain.trading.TradeAction
import com.example.domain.trading.TradeDirection
import com.example.ui.TerminalUiState
import com.example.ui.components.SelfAttentionHeatmap
import com.example.ui.components.formatPrice
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.util.Locale

@Composable
fun LiveAgentsTabContent(
    uiState: TerminalUiState,
    hasNotificationPermission: Boolean,
    onRequestNotifications: () -> Unit,
    onSelectSymbol: (String) -> Unit,
    onToggleSymbolLiveAgent: (String) -> Unit,
    onSetSymbolAgentTimeframe: (String, Timeframe) -> Unit,
    onUpdateSymbolAgentConfig: (SymbolAgentConfig, String) -> Unit,
    onEvaluateSymbolAgentNow: (String) -> Unit,
    onCloseLiveTrade: (Long) -> Unit
) {
    val palette = LocalTerminalPalette.current
    val coord = uiState.coordinatorDecision
    val decision = uiState.liveDecision

    val configBySymbol = uiState.symbolAgentConfigs.associateBy { it.symbol }
    val switchboardSymbols = rememberSwitchboardSymbols(uiState)
    val openTrades = uiState.liveTrades.filter { it.status == "OPEN" }
    val closedTrades = uiState.liveTrades.filter { it.status == "CLOSED" }.take(10)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Android Live Notification Status Banner
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (hasNotificationPermission) {
                    palette.boomContainer
                } else {
                    palette.alertAmber.copy(alpha = 0.14f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (hasNotificationPermission) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = if (hasNotificationPermission) palette.boomBull else palette.alertAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (hasNotificationPermission) {
                                "Push alerts active for AI bot entries, closed profits & safety stops."
                            } else {
                                "Turn on alerts so AI bots notify you when trades open or close."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!hasNotificationPermission) {
                        OutlinedButton(onClick = onRequestNotifications) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        // Per-Symbol Live AI Bots Switchboard
        item {
            Text(
                text = "Live AI Trading Bots (${uiState.symbolAgentConfigs.count { it.isLiveEnabled }} Active)",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Choose a chart timeframe and risk level per market, then turn on auto-trading.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        items(switchboardSymbols, key = { it }) { symbol ->
            val index = uiState.indices.firstOrNull { it.symbol == symbol }
            val cfg = configBySymbol[symbol] ?: SymbolAgentConfig(
                symbol = symbol,
                granularitySeconds = uiState.selectedTimeframe.granularitySeconds
            )
            val symDecision = uiState.perSymbolDecisions[symbol]
                ?: if (symbol == uiState.selectedSymbol) coord else null
            val symModel = uiState.savedModels.firstOrNull { it.symbol == symbol }
                ?: uiState.savedModels.firstOrNull { it.isActive }
            val openForSym = openTrades.firstOrNull { it.symbol == symbol }

            SymbolLiveAgentCard(
                symbol = symbol,
                displayName = index?.displayName ?: symbol,
                spot = index?.lastSpot,
                pipSize = index?.pipSize ?: 4,
                isSelected = symbol == uiState.selectedSymbol,
                config = cfg,
                modelLabel = symModel?.let { "${it.modelName}" } ?: "Built-In Strategy",
                verdictLabel = symDecision?.let {
                    if (it.isVetoedByRisk) "Paused by Safety Limit"
                    else "${it.baseDecision.action.label} (${it.baseDecision.convictionPct.toInt()}%)"
                },
                verdictColor = when {
                    symDecision == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    symDecision.isVetoedByRisk -> palette.crashBear
                    symDecision.baseDecision.action == TradeAction.BUY ||
                        symDecision.baseDecision.action == TradeAction.STRONG_BUY -> palette.boomBull
                    symDecision.baseDecision.action == TradeAction.SELL ||
                        symDecision.baseDecision.action == TradeAction.STRONG_SELL -> palette.crashBear
                    else -> palette.alertAmber
                },
                openTrade = openForSym,
                onSelectSymbol = { onSelectSymbol(symbol) },
                onToggleLive = { onToggleSymbolLiveAgent(symbol) },
                onSelectTimeframe = { tf -> onSetSymbolAgentTimeframe(symbol, tf) },
                onToggleNotify = {
                    onUpdateSymbolAgentConfig(
                        cfg.copy(notifyOnSignals = !cfg.notifyOnSignals),
                        "${if (!cfg.notifyOnSignals) "Enable" else "Mute"} notifications for $symbol AI"
                    )
                },
                onAdjustRisk = { riskPct ->
                    onUpdateSymbolAgentConfig(
                        cfg.copy(riskPercentOverride = riskPct),
                        "Set $symbol AI risk to $riskPct%"
                    )
                },
                onEvalNow = { onEvaluateSymbolAgentNow(symbol) }
            )
        }

        // Open Live AI Positions
        if (openTrades.isNotEmpty()) {
            item {
                Text(
                    text = "Open Live AI Positions (${openTrades.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(openTrades, key = { "open_${it.id}" }) { trade ->
                LiveTradeCard(
                    trade = trade,
                    pipSize = uiState.indices.firstOrNull { it.symbol == trade.symbol }?.pipSize ?: 4,
                    onCloseTrade = { onCloseLiveTrade(trade.id) }
                )
            }
        }

        // Closed Live AI Trades Booked to Ledger
        if (closedTrades.isNotEmpty()) {
            item {
                Text(
                    text = "Recent AI Closed Trades (${closedTrades.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(closedTrades, key = { "closed_${it.id}" }) { trade ->
                LiveTradeCard(
                    trade = trade,
                    pipSize = uiState.indices.firstOrNull { it.symbol == trade.symbol }?.pipSize ?: 4,
                    onCloseTrade = null
                )
            }
        }

        // Active Symbol 10-Agent Coordinator Inspector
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Market Analysis • ${uiState.selectedSymbol}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${uiState.selectedTimeframe.label} • ${coord?.regime?.label ?: "Analyzing"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (decision != null) {
                            val badgeColor = when (decision.action) {
                                TradeAction.STRONG_BUY, TradeAction.BUY -> palette.boomBull
                                TradeAction.STRONG_SELL, TradeAction.SELL -> palette.crashBear
                                TradeAction.HOLD -> palette.alertAmber
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = badgeColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "${decision.action.label} • ${decision.convictionPct.toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    if (coord == null) {
                        Text(
                            text = "Open the chart on ${uiState.selectedSymbol} to load live AI signal analysis.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        if (coord.isVetoedByRisk) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.crashContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Security, null, tint = palette.crashBear)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Safety Limit Active: ${coord.vetoReasons.joinToString("; ")}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.crashBear
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MiniStatTile(
                                label = "Trade Size",
                                value = "${String.format(Locale.US, "%.2f", coord.baseDecision.suggestedLots)} lots",
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatTile(
                                label = "Reward : Risk",
                                value = String.format(Locale.US, "1 : %.2f", coord.baseDecision.riskRewardRatio),
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatTile(
                                label = "Free Margin",
                                value = String.format(Locale.US, "$%.0f", coord.deployableCapitalUsed),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = coord.withdrawalReadinessNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        SelfAttentionHeatmap(heads = coord.baseDecision.heads)
                    }
                }
            }
        }

        if (coord != null) {
            item {
                Text(
                    text = "Strategy Signals (${coord.agentReports.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(coord.agentReports, key = { it.role.name }) { report ->
                val color = when {
                    report.vetoTriggered -> palette.crashBear
                    report.directionalScore > 0.10 -> palette.boomBull
                    report.directionalScore < -0.10 -> palette.crashBear
                    else -> palette.alertAmber
                }
                val progress = ((report.directionalScore + 1.0) / 2.0).toFloat().coerceIn(0.03f, 0.97f)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(report.role.title.replace(" Agent", ""), style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (report.vetoTriggered) {
                                    "PAUSED"
                                } else {
                                    val dirWord = when {
                                        report.directionalScore > 0.1 -> "Bullish"
                                        report.directionalScore < -0.1 -> "Bearish"
                                        else -> "Neutral"
                                    }
                                    "$dirWord • ${(report.confidence * 100).toInt()}%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = color
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = color,
                            trackColor = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Text(report.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SymbolLiveAgentCard(
    symbol: String,
    displayName: String,
    spot: Double?,
    pipSize: Int,
    isSelected: Boolean,
    config: SymbolAgentConfig,
    modelLabel: String,
    verdictLabel: String?,
    verdictColor: androidx.compose.ui.graphics.Color,
    openTrade: LiveTradeRecord?,
    onSelectSymbol: () -> Unit,
    onToggleLive: () -> Unit,
    onSelectTimeframe: (Timeframe) -> Unit,
    onToggleNotify: () -> Unit,
    onAdjustRisk: (Double) -> Unit,
    onEvalNow: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val agentTf = Timeframe.fromSeconds(config.granularitySeconds)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (config.isLiveEnabled || isSelected) 1.5.dp else 1.dp,
                color = when {
                    config.isLiveEnabled -> palette.boomBull
                    isSelected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(symbol, style = MaterialTheme.typography.titleMedium)
                        if (spot != null) {
                            Text(
                                text = formatPrice(spot, pipSize),
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Text(
                        text = "$displayName • $modelLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (config.isLiveEnabled) "LIVE" else "PAUSED",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (config.isLiveEnabled) palette.boomBull else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = config.isLiveEnabled,
                        onCheckedChange = { onToggleLive() },
                        modifier = Modifier.testTag("live_agent_switch_$symbol")
                    )
                }
            }

            if (verdictLabel != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = verdictColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "Verdict (${agentTf.label}): $verdictLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = verdictColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (openTrade != null) {
                val pnlColor = if (openTrade.unrealisedPnlUsd >= 0) palette.boomBull else palette.crashBear
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "OPEN ${openTrade.direction} ${String.format(Locale.US, "%.2f", openTrade.lots)} lots @ ${formatPrice(openTrade.entryPrice, pipSize)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                        )
                        Text(
                            text = String.format(Locale.US, "%+.2f$", openTrade.unrealisedPnlUsd),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.Bold,
                            color = pnlColor
                        )
                    }
                }
            }

            // Per-symbol Timeframe chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Timeframe.entries.forEach { tf ->
                    FilterChip(
                        selected = agentTf == tf,
                        onClick = { onSelectTimeframe(tf) },
                        label = { Text(tf.label) }
                    )
                }
            }

            // Per-symbol Risk, Notifications & Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = config.notifyOnSignals,
                    onClick = onToggleNotify,
                    leadingIcon = {
                        Icon(
                            imageVector = if (config.notifyOnSignals) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (config.notifyOnSignals) "Alerts On" else "Muted") }
                )
                listOf(1.0, 2.0, 3.0).forEach { r ->
                    FilterChip(
                        selected = kotlin.math.abs(config.riskPercentOverride - r) < 0.05,
                        onClick = { onAdjustRisk(r) },
                        label = { Text("${r.toInt()}% Risk") }
                    )
                }
                OutlinedButton(onClick = onSelectSymbol) {
                    Text("View Chart")
                }
                Button(onClick = onEvalNow) {
                    Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Check Signal")
                }
            }
        }
    }
}

@Composable
private fun LiveTradeCard(
    trade: LiveTradeRecord,
    pipSize: Int,
    onCloseTrade: (() -> Unit)?
) {
    val palette = LocalTerminalPalette.current
    val isOpen = trade.status == "OPEN"
    val pnl = if (isOpen) trade.unrealisedPnlUsd else trade.realisedPnlUsd
    val pnlColor = if (pnl >= 0) palette.boomBull else palette.crashBear
    val dirColor = if (trade.direction == TradeDirection.BUY) palette.boomBull else palette.crashBear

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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${trade.symbol} • ${trade.direction}",
                        style = MaterialTheme.typography.titleSmall,
                        color = dirColor
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (isOpen) "OPEN" else trade.exitReason.ifBlank { "CLOSED" },
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${String.format(Locale.US, "%.2f", trade.lots)} lots • Entry ${formatPrice(trade.entryPrice, pipSize)} → ${formatPrice(trade.currentPrice, pipSize)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${trade.modelName} • ${trade.agentSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format(Locale.US, "%+.2f$", pnl),
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                    fontWeight = FontWeight.Bold,
                    color = pnlColor
                )
                if (onCloseTrade != null) {
                    IconButton(
                        onClick = onCloseTrade,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close live AI position",
                            tint = palette.crashBear
                        )
                    }
                }
            }
        }
    }
}

private fun rememberSwitchboardSymbols(uiState: TerminalUiState): List<String> {
    val activeLive = uiState.symbolAgentConfigs.map { it.symbol }
    val pinned = uiState.indices.filter { it.isPinned }.map { it.symbol }
    val core = listOf(uiState.selectedSymbol, "BOOM1000", "CRASH1000", "BOOM500", "CRASH500", "R_100")
    return (activeLive + pinned + core)
        .distinct()
        .filter { sym -> uiState.indices.any { it.symbol == sym } }
        .ifEmpty { uiState.indices.take(6).map { it.symbol } }
}

@Composable
private fun MiniStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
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
