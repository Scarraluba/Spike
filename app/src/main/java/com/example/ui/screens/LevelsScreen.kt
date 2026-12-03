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
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import com.example.ui.TerminalUiState
import com.example.ui.components.LevelEditorDialog

@Composable
fun LevelsScreen(
    uiState: TerminalUiState,
    onAddLevel: (symbol: String, price: Double, label: String, type: PriceLevelType, note: String) -> Unit,
    onUpdateLevel: (id: Long, price: Double, label: String, type: PriceLevelType, note: String) -> Unit,
    onDeleteLevel: (PriceLevel) -> Unit,
    onRearmAlert: (PriceLevel) -> Unit,
    onJumpToChart: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterMode by remember { mutableStateOf("ALL") }
    var showDialog by remember { mutableStateOf(false) }
    var editingLevel by remember { mutableStateOf<PriceLevel?>(null) }

    val filteredLevels = remember(uiState.allLevels, filterMode) {
        when (filterMode) {
            "ALERTS" -> uiState.allLevels.filter { it.type == PriceLevelType.ALERT }
            "TRIGGERED" -> uiState.allLevels.filter { it.isTriggered }
            "ZONES" -> uiState.allLevels.filter { it.type != PriceLevelType.ALERT }
            else -> uiState.allLevels
        }
    }

    val pipLookup = remember(uiState.indices) {
        uiState.indices.associate { it.symbol to it.pipSize }
    }

    if (showDialog) {
        val targetSymbol = editingLevel?.symbol ?: uiState.selectedSymbol
        val defaultPrice = editingLevel?.price ?: uiState.activeIndex?.lastSpot
        LevelEditorDialog(
            symbol = targetSymbol,
            defaultPrice = defaultPrice,
            editingLevel = editingLevel,
            onDismiss = {
                showDialog = false
                editingLevel = null
            },
            onConfirm = { price, label, type, note ->
                val current = editingLevel
                if (current == null) {
                    onAddLevel(targetSymbol, price, label, type, note)
                } else {
                    onUpdateLevel(current.id, price, label, type, note)
                }
                showDialog = false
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Saved Levels & Alerts",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Persisted locally across sessions with full Undo/Redo history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingLevel = null
                        showDialog = true
                    },
                    modifier = Modifier.testTag("levels_add_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddAlert,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New")
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All (${uiState.allLevels.size})",
                    "ALERTS" to "Alerts",
                    "TRIGGERED" to "Triggered",
                    "ZONES" to "S/R Zones"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filterMode == key,
                        onClick = { filterMode = key },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (filteredLevels.isEmpty()) {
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = stringResource(R.string.empty_levels_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.empty_levels_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredLevels, key = { it.id }) { level ->
                PriceLevelItemCard(
                    level = level,
                    pipSize = pipLookup[level.symbol] ?: 4,
                    onEdit = {
                        editingLevel = level
                        showDialog = true
                    },
                    onDelete = { onDeleteLevel(level) },
                    onRearm = { onRearmAlert(level) },
                    onSelectSymbol = { onJumpToChart(level.symbol) }
                )
            }
        }
    }
}
