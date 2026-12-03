package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.AccountAuthState
import com.example.domain.trading.TradeAction
import com.example.ui.TerminalUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DashboardSubTab(val label: String) {
    OVERVIEW("Portfolio"),
    LIVE_MONITOR("Broker Link"),
    SYSTEM_LOGS("Activity")
}

@Composable
fun DashboardScreen(
    uiState: TerminalUiState,
    hasNotificationPermission: Boolean,
    onRequestNotifications: () -> Unit,
    onJumpToChart: () -> Unit,
    onJumpToTrades: (TradesSubTab) -> Unit,
    onJumpToTrain: () -> Unit,
    onJumpToCapital: () -> Unit,
    onCloseLiveTrade: (Long) -> Unit,
    onConnectDerivToken: (token: String, appId: String) -> Unit,
    onRefreshDerivAccount: () -> Unit,
    onDisconnectDerivAccount: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalPalette.current
    var subTab by rememberSaveable { mutableStateOf(DashboardSubTab.OVERVIEW) }
    var showTokenDialog by rememberSaveable { mutableStateOf(false) }

    if (showTokenDialog) {
        DerivTokenConnectDialog(
            onDismiss = { showTokenDialog = false },
            onConnect = { tok, appId ->
                onConnectDerivToken(tok, appId)
                showTokenDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DashboardSubTab.entries.forEach { tab ->
                    FilterChip(
                        selected = subTab == tab,
                        onClick = { subTab = tab },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("dash_sub_${tab.name.lowercase()}")
                    )
                }
            }
        }

        when (subTab) {
            DashboardSubTab.OVERVIEW -> {
                item {
                    val fin = uiState.financialState
                    val perf = uiState.aiPerformance
                    val liveAgentsOn = uiState.symbolAgentConfigs.count { it.isLiveEnabled }
                    val openTradesCount = uiState.liveTrades.count { it.status == "OPEN" }
                    val totalEquity = fin.equity + perf.floatingPnl

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                )
                            )
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Account Equity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "$${String.format(Locale.US, "%.2f", totalEquity)}",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "$liveAgentsOn Active AI Bots • $openTradesCount Open Positions",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            val floatColor = if (perf.floatingPnl >= 0) palette.boomBull else palette.crashBear
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = floatColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%+.2f$ Open", perf.floatingPnl),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    fontWeight = FontWeight.Bold,
                                    color = floatColor,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DashTile("Initial Deposit", "$${String.format(Locale.US, "%.2f", fin.totalDeposits)}", Modifier.weight(1f))
                            DashTile("Balance", "$${String.format(Locale.US, "%.2f", fin.accountBalance)}", Modifier.weight(1f))
                            DashTile("Withdrawable", "$${String.format(Locale.US, "%.2f", fin.estimatedWithdrawable)}", Modifier.weight(1f))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DashTile(
                                "Net Profit",
                                "${if (fin.realisedTradingProfit >= 0) "+" else ""}$${String.format(Locale.US, "%.2f", fin.realisedTradingProfit)}",
                                Modifier.weight(1f),
                                valueColor = if (fin.realisedTradingProfit >= 0) palette.boomBull else palette.crashBear
                            )
                            DashTile("Free Margin", "$${String.format(Locale.US, "%.2f", fin.deployableTradingCapital)}", Modifier.weight(1f))
                            DashTile("Pending Payout", "$${String.format(Locale.US, "%.2f", fin.pendingWithdrawals)}", Modifier.weight(1f))
                        }
                    }
                }

                // AI Performance Snapshot Card
                item {
                    val perf = uiState.aiPerformance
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
                                    Text("AI Performance", style = MaterialTheme.typography.titleMedium)
                                }
                                TextButton(onClick = { onJumpToTrades(TradesSubTab.AI_PERFORMANCE) }) {
                                    Text("Full Report")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DashTile(
                                    "Win Rate",
                                    "${String.format(Locale.US, "%.1f", perf.winRatePct)}%",
                                    Modifier.weight(1f),
                                    valueColor = if (perf.winRatePct >= 50.0) palette.boomBull else MaterialTheme.colorScheme.onSurface
                                )
                                DashTile(
                                    "Profit Factor",
                                    if (perf.profitFactor >= 90.0) "MAX" else String.format(Locale.US, "%.2f", perf.profitFactor),
                                    Modifier.weight(1f)
                                )
                                DashTile(
                                    "Closed Trades",
                                    "${perf.totalClosedTrades}",
                                    Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Live Open Positions Preview
                val openPositions = uiState.liveTrades.filter { it.status == "OPEN" }
                if (openPositions.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Open Positions (${openPositions.size})", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { onJumpToTrades(TradesSubTab.POSITIONS) }) {
                                Text("Manage All")
                            }
                        }
                    }
                    items(openPositions.take(2), key = { "home_open_${it.id}" }) { tr ->
                        val pip = uiState.indices.firstOrNull { it.symbol == tr.symbol }?.pipSize ?: 4
                        PositionTicketCard(
                            trade = tr,
                            pipSize = pip,
                            onClose = { onCloseLiveTrade(tr.id) }
                        )
                    }
                }

                // Active Market Signal Summary
                uiState.coordinatorDecision?.let { coord ->
                    item {
                        val badgeColor = if (coord.isVetoedByRisk) {
                            palette.crashBear
                        } else when (coord.baseDecision.action) {
                            TradeAction.BUY, TradeAction.STRONG_BUY -> palette.boomBull
                            TradeAction.SELL, TradeAction.STRONG_SELL -> palette.crashBear
                            TradeAction.HOLD -> palette.alertAmber
                        }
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column {
                                            Text("${uiState.selectedSymbol} • ${uiState.selectedTimeframe.label}", style = MaterialTheme.typography.titleSmall)
                                            Text(coord.regime.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = badgeColor.copy(alpha = 0.16f)) {
                                        Text(
                                            text = if (coord.isVetoedByRisk) "RISK PAUSE" else coord.baseDecision.action.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (coord.isVetoedByRisk) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = palette.crashContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Risk Protection Active: ${coord.vetoReasons.joinToString(" • ")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.crashBear,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = coord.withdrawalReadinessNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Notifications Status Strip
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
                                        "Trade, alert & withdrawal notifications enabled"
                                    } else {
                                        "Turn on alerts for live trades, price targets & withdrawals"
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

                // Clean Quick Navigation Actions
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = onJumpToChart, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.ShowChart, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Trade Chart")
                        }
                        OutlinedButton(onClick = onJumpToTrain, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.SmartToy, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI Bots")
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = onJumpToCapital, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.AccountBalanceWallet, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Wallet, Deposit & Withdrawals")
                    }
                }
            }

            DashboardSubTab.LIVE_MONITOR -> {
                item {
                    val acct = uiState.derivAccount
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Broker Account Link (Optional)", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Live market charts work with no login. Link a Deriv API token to sync your real broker balance, open positions, and payout eligibility.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (acct.authState == AccountAuthState.AUTHORISED) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DashTile("Account", acct.loginId ?: "—", Modifier.weight(1f))
                                    DashTile("Balance", "${acct.currency} ${String.format(Locale.US, "%.2f", acct.balance ?: 0.0)}", Modifier.weight(1f))
                                    DashTile("Open Pos", "${acct.openPositionsCount}", Modifier.weight(1f))
                                }
                                Text(
                                    text = acct.withdrawalCapabilityNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (acct.withdrawalSupported) palette.boomBull else palette.alertAmber
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = onRefreshDerivAccount, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Refresh")
                                    }
                                    OutlinedButton(onClick = onDisconnectDerivAccount, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Unlink")
                                    }
                                }
                            } else {
                                if (acct.errorMessage != null) {
                                    Text(
                                        text = acct.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.crashBear
                                    )
                                }
                                Button(
                                    onClick = { showTokenDialog = true },
                                    modifier = Modifier.fillMaxWidth().testTag("connect_deriv_token_button")
                                ) {
                                    Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Link Broker Account")
                                }
                            }
                        }
                    }
                }
            }

            DashboardSubTab.SYSTEM_LOGS -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Recent Activity (${uiState.systemLogs.size})", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onClearLogs) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }
                if (uiState.systemLogs.isEmpty()) {
                    item {
                        Text(
                            text = "No recent activity yet. Trades, AI alerts, training runs, and withdrawal updates will appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(uiState.systemLogs, key = { it.id }) { log ->
                        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
                        val lvlColor = when (log.level) {
                            "ALERT" -> palette.crashBear
                            "WARN" -> palette.alertAmber
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(log.title, style = MaterialTheme.typography.labelLarge, color = lvlColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(fmt.format(Date(log.createdAtMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(log.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily), fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DerivTokenConnectDialog(
    onDismiss: () -> Unit,
    onConnect: (String, String) -> Unit
) {
    var token by rememberSaveable { mutableStateOf("") }
    var appId by rememberSaveable { mutableStateOf("1089") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link Deriv Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Optional: enter a Deriv API token to sync your account balance and open positions. Your token is encrypted on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Deriv API Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = appId,
                    onValueChange = { appId = it },
                    label = { Text("App ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConnect(token, appId) },
                enabled = token.isNotBlank()
            ) {
                Text("Link")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
