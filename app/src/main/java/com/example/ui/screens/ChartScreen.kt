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
import androidx.compose.material.icons.outlined.AddAlert
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CacheSyncMode
import com.example.data.model.IndexCategory
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.data.model.Timeframe
import com.example.ui.TerminalUiState
import com.example.ui.components.InteractiveCandlestickChart
import com.example.ui.components.LevelEditorDialog
import com.example.ui.components.formatPrice
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.util.Locale

import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.Color
import com.example.data.model.MarketGroup
import com.example.domain.trading.TradeDirection

@Composable
fun ChartScreen(
    uiState: TerminalUiState,
    onSelectTimeframe: (Timeframe) -> Unit,
    onToggleSpikeMarkers: () -> Unit,
    onRefreshChart: (force: Boolean) -> Unit,
    onLoadOlder: () -> Unit,
    onClearCacheResync: () -> Unit,
    onExportCsv: () -> Unit,
    onExportMql5Ea: () -> Unit,
    onDismissExportPreview: () -> Unit,
    onPlaceOrder: (symbol: String, direction: TradeDirection) -> Unit,
    onAddLevel: (symbol: String, price: Double, label: String, type: PriceLevelType, note: String) -> Unit,
    onUpdateLevel: (id: Long, price: Double, label: String, type: PriceLevelType, note: String) -> Unit,
    onDeleteLevel: (PriceLevel) -> Unit,
    onRearmAlert: (PriceLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTerminalPalette.current
    val activeIndex = uiState.activeIndex
    val pipSize = activeIndex?.pipSize ?: 4
    val isBoom = activeIndex?.category == IndexCategory.BOOM
    val isCrash = activeIndex?.category == IndexCategory.CRASH
    val accentColor = when (activeIndex?.category) {
        IndexCategory.BOOM -> palette.boomBull
        IndexCategory.CRASH -> palette.crashBear
        else -> MaterialTheme.colorScheme.primary
    }
    val categoryBadge = when {
        isBoom -> "BOOM"
        isCrash -> "CRASH"
        activeIndex?.marketGroup == MarketGroup.VOLATILITY -> "VOLATILITY"
        activeIndex?.marketGroup == MarketGroup.FOREX -> "FOREX"
        activeIndex?.marketGroup == MarketGroup.COMMODITIES -> "COMMODITY"
        else -> "MARKET"
    }

    var dialogDefaultPrice by remember { mutableStateOf<Double?>(null) }
    var editingLevel by remember { mutableStateOf<PriceLevel?>(null) }
    var showLevelDialog by remember { mutableStateOf(false) }

    uiState.lastExportArtifact?.let { artifact ->
        AlertDialog(
            onDismissRequest = onDismissExportPreview,
            title = { Text(artifact.fileName, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${artifact.rowCount} rows • ${artifact.byteCount} bytes\nSaved: ${artifact.absolutePath}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = artifact.preview,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            maxLines = 10,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissExportPreview) {
                    Text("Done")
                }
            }
        )
    }

    if (showLevelDialog) {
        LevelEditorDialog(
            symbol = uiState.selectedSymbol,
            defaultPrice = dialogDefaultPrice ?: activeIndex?.lastSpot ?: uiState.candles.lastOrNull()?.close,
            editingLevel = editingLevel,
            onDismiss = {
                showLevelDialog = false
                editingLevel = null
            },
            onConfirm = { price, label, type, note ->
                val editing = editingLevel
                if (editing == null) {
                    onAddLevel(uiState.selectedSymbol, price, label, type, note)
                } else {
                    onUpdateLevel(editing.id, price, label, type, note)
                }
                showLevelDialog = false
                editingLevel = null
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            // Symbol & Spot Header
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = uiState.selectedSymbol,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = accentColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = categoryBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = activeIndex?.displayName ?: uiState.selectedSymbol,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            val liveSpot = activeIndex?.lastSpot ?: uiState.candles.lastOrNull()?.close
                            Text(
                                text = liveSpot?.let { formatPrice(it, pipSize) } ?: "—",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = JetBrainsMonoFamily
                                ),
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            val delta = activeIndex?.changePercent
                            if (delta != null) {
                                val sign = if (delta >= 0) "+" else ""
                                Text(
                                    text = "$sign${String.format(Locale.US, "%.3f", delta)}% tick",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (delta >= 0) palette.boomBull else palette.crashBear
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Timeframe selector + Spike toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Timeframe.entries.forEach { tf ->
                            FilterChip(
                                selected = uiState.selectedTimeframe == tf,
                                onClick = { onSelectTimeframe(tf) },
                                label = { Text(tf.label) },
                                modifier = Modifier.testTag("tf_chip_${tf.label}")
                            )
                        }
                        FilterChip(
                            selected = uiState.showSpikeMarkers,
                            onClick = onToggleSpikeMarkers,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Bolt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Spikes") },
                            modifier = Modifier.testTag("toggle_spikes_chip")
                        )
                    }

                    val mtfFeatures = uiState.trainingFeatureMatrix?.features?.lastOrNull()
                    if (mtfFeatures != null && mtfFeatures.size >= 57) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("M15" to mtfFeatures[48], "H1" to mtfFeatures[50], "H4" to mtfFeatures[52], "D1" to mtfFeatures[54])
                                .forEach { (tfName, valBias) ->
                                    val c = when {
                                        valBias > 0.15 -> palette.boomBull
                                        valBias < -0.15 -> palette.crashBear
                                        else -> palette.alertAmber
                                    }
                                    val arrow = when {
                                        valBias > 0.15 -> "↑"
                                        valBias < -0.15 -> "↓"
                                        else -> "="
                                    }
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        color = c.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = "$tfName $arrow",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                            fontWeight = FontWeight.Bold,
                                            color = c,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                        }
                    }
                }
            }
        }

        if (uiState.connectionStatus != com.example.data.model.ConnectionStatus.CONNECTED && uiState.lastError != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.crashContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.crashBear,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { onRefreshChart(false) }) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        item {
            // Compact Chart Tools & Offline Status Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.isLoadingCandles) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
                AssistChip(
                    onClick = onLoadOlder,
                    enabled = !uiState.isLoadingOlder,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(if (uiState.isLoadingOlder) "Loading…" else "Older Bars")
                    },
                    modifier = Modifier.testTag("load_older_button")
                )
                AssistChip(
                    onClick = { onRefreshChart(false) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Refresh (${uiState.candles.size})") },
                    modifier = Modifier.testTag("delta_sync_button")
                )
                AssistChip(
                    onClick = onExportCsv,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Export CSV") },
                    modifier = Modifier.testTag("export_csv_button")
                )
                AssistChip(
                    onClick = onExportMql5Ea,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Code,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("MT5 Script") },
                    modifier = Modifier.testTag("export_mql5_button")
                )
                AssistChip(
                    onClick = onClearCacheResync,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Cached,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Re-sync") },
                    modifier = Modifier.testTag("reset_cache_button")
                )
            }
        }

        item {
            InteractiveCandlestickChart(
                symbol = uiState.selectedSymbol,
                candles = uiState.candles,
                levels = uiState.symbolLevels,
                pipSize = pipSize,
                showSpikeMarkers = uiState.showSpikeMarkers,
                onAddLevelAtPrice = { tappedPrice ->
                    editingLevel = null
                    dialogDefaultPrice = tappedPrice
                    showLevelDialog = true
                }
            )
        }

        // One-Tap Order Execution Bar below Chart
        item {
            val liveSpot = activeIndex?.lastSpot ?: uiState.candles.lastOrNull()?.close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { onPlaceOrder(uiState.selectedSymbol, TradeDirection.SELL) },
                    enabled = liveSpot != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.crashBear,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("chart_quick_sell")
                ) {
                    Icon(Icons.AutoMirrored.Filled.TrendingDown, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("SELL", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { onPlaceOrder(uiState.selectedSymbol, TradeDirection.BUY) },
                    enabled = liveSpot != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.boomBull,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("chart_quick_buy")
                ) {
                    Icon(Icons.AutoMirrored.Filled.TrendingUp, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("BUY", fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            // Market Pulse & Spike Summary Card
            val telemetry = uiState.spikeTelemetry
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = when {
                            isBoom -> "Boom Spike Activity"
                            isCrash -> "Crash Spike Activity"
                            else -> "Market Volatility Pulse"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryCell(
                            label = "Bars Since Spike",
                            value = "${telemetry.candlesSinceLastSpike}",
                            valueColor = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryCell(
                            label = "Spikes Tracked",
                            value = "${telemetry.spikeCount}",
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryCell(
                            label = "Avg Spike Move",
                            value = formatPrice(telemetry.averageSpikeRange, pipSize),
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryCell(
                            label = "Peak Spike Move",
                            value = formatPrice(telemetry.largestSpikeRange, pipSize),
                            valueColor = accentColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${uiState.selectedSymbol} Levels & Alerts (${uiState.symbolLevels.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedButton(
                    onClick = {
                        editingLevel = null
                        dialogDefaultPrice = activeIndex?.lastSpot ?: uiState.candles.lastOrNull()?.close
                        showLevelDialog = true
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("chart_add_level_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddAlert,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Level")
                }
            }
        }

        if (uiState.symbolLevels.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                ) {
                    Text(
                        text = "Long-press anywhere on the candlestick chart or tap Add Level to save a persistent Support, Resistance, or Price Alert target.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(uiState.symbolLevels, key = { it.id }) { level ->
                PriceLevelItemCard(
                    level = level,
                    pipSize = pipSize,
                    onEdit = {
                        editingLevel = level
                        dialogDefaultPrice = level.price
                        showLevelDialog = true
                    },
                    onDelete = { onDeleteLevel(level) },
                    onRearm = { onRearmAlert(level) }
                )
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
        }
    }
}

@Composable
fun PriceLevelItemCard(
    level: PriceLevel,
    pipSize: Int,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRearm: () -> Unit,
    onSelectSymbol: (() -> Unit)? = null
) {
    val palette = LocalTerminalPalette.current
    val typeColor = when (level.type) {
        PriceLevelType.SUPPORT -> palette.supportLine
        PriceLevelType.RESISTANCE -> palette.resistanceLine
        PriceLevelType.ALERT -> if (level.isTriggered) palette.crashBear else palette.alertAmber
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .testTag("level_card_${level.id}")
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
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = typeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (level.isTriggered) "TRIGGERED" else level.type.displayLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = typeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (onSelectSymbol != null) {
                        TextButton(
                            onClick = onSelectSymbol,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text(level.symbol, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${level.label} • ${formatPrice(level.price, pipSize)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (level.note.isNotBlank()) {
                    Text(
                        text = level.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (level.type == PriceLevelType.ALERT && level.isTriggered) {
                    IconButton(
                        onClick = onRearm,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Restore,
                            contentDescription = "Re-arm alert",
                            tint = palette.alertAmber
                        )
                    }
                } else if (level.type == PriceLevelType.ALERT) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = "Active alert",
                        tint = palette.alertAmber,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(18.dp)
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit level",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_level_${level.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete level",
                        tint = palette.crashBear
                    )
                }
            }
        }
    }
}
