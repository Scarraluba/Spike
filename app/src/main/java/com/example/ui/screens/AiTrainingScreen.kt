package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SymbolAgentConfig
import com.example.data.TrainingSessionSummary
import com.example.data.model.Timeframe
import com.example.domain.trading.AgentHeadConfig
import com.example.domain.trading.EpochTelemetry
import com.example.domain.trading.Mt5BacktestConfig
import com.example.domain.trading.NeuralNetArchitecture
import com.example.domain.trading.SpmModelMetadata
import com.example.domain.trading.TrainingConfig
import com.example.ui.TerminalUiState
import com.example.ui.components.TrainingSimulationChart
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class AiTrainSubTab(val label: String) {
    LIVE_AGENTS("Live Bots"),
    TRAIN_CENTRE("Train Bot"),
    MODEL_MANAGER("Saved Models")
}

@Composable
fun AiTrainingScreen(
    uiState: TerminalUiState,
    hasNotificationPermission: Boolean,
    onRequestNotifications: () -> Unit,
    onSelectSymbol: (String) -> Unit,
    onSelectTimeframe: (Timeframe) -> Unit,
    onUpdateArch: (NeuralNetArchitecture) -> Unit,
    onUpdateTrainingConfig: (TrainingConfig, String) -> Unit,
    onUpdateAgentSettings: (Mt5BacktestConfig, AgentHeadConfig, String) -> Unit,
    onChangeSimulationSpeed: (Long) -> Unit,
    onStartTraining: (modelName: String, resume: Boolean, errorMineAuto: Boolean) -> Unit,
    onPauseTraining: () -> Unit,
    onActivateModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onToggleSymbolLiveAgent: (String) -> Unit,
    onSetSymbolAgentTimeframe: (String, Timeframe) -> Unit,
    onUpdateSymbolAgentConfig: (SymbolAgentConfig, String) -> Unit,
    onEvaluateSymbolAgentNow: (String) -> Unit,
    onCloseLiveTrade: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var subTab by rememberSaveable { mutableStateOf(AiTrainSubTab.LIVE_AGENTS) }
    var modelNameDraft by rememberSaveable(uiState.selectedSymbol) {
        mutableStateOf("Bot_${uiState.selectedSymbol}")
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiTrainSubTab.entries.forEach { tab ->
                FilterChip(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("ai_subtab_${tab.name.lowercase()}")
                )
            }
        }

        when (subTab) {
            AiTrainSubTab.LIVE_AGENTS -> {
                LiveAgentsTabContent(
                    uiState = uiState,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestNotifications = onRequestNotifications,
                    onSelectSymbol = onSelectSymbol,
                    onToggleSymbolLiveAgent = onToggleSymbolLiveAgent,
                    onSetSymbolAgentTimeframe = onSetSymbolAgentTimeframe,
                    onUpdateSymbolAgentConfig = onUpdateSymbolAgentConfig,
                    onEvaluateSymbolAgentNow = onEvaluateSymbolAgentNow,
                    onCloseLiveTrade = onCloseLiveTrade
                )
            }

            AiTrainSubTab.TRAIN_CENTRE -> {
                TrainingCentreContent(
                    uiState = uiState,
                    modelName = modelNameDraft,
                    onModelNameChange = { modelNameDraft = it },
                    onSelectSymbol = onSelectSymbol,
                    onSelectTimeframe = onSelectTimeframe,
                    onUpdateArch = onUpdateArch,
                    onUpdateTrainingConfig = onUpdateTrainingConfig,
                    onUpdateAgentSettings = onUpdateAgentSettings,
                    onChangeSimulationSpeed = onChangeSimulationSpeed,
                    onStartTraining = onStartTraining,
                    onPauseTraining = onPauseTraining
                )
            }

            AiTrainSubTab.MODEL_MANAGER -> {
                ModelManagerContent(
                    models = uiState.savedModels,
                    onActivate = onActivateModel,
                    onDelete = onDeleteModel
                )
            }
        }
    }
}

@Composable
private fun TrainingCentreContent(
    uiState: TerminalUiState,
    modelName: String,
    onModelNameChange: (String) -> Unit,
    onSelectSymbol: (String) -> Unit,
    onSelectTimeframe: (Timeframe) -> Unit,
    onUpdateArch: (NeuralNetArchitecture) -> Unit,
    onUpdateTrainingConfig: (TrainingConfig, String) -> Unit,
    onUpdateAgentSettings: (Mt5BacktestConfig, AgentHeadConfig, String) -> Unit,
    onChangeSimulationSpeed: (Long) -> Unit,
    onStartTraining: (modelName: String, resume: Boolean, errorMineAuto: Boolean) -> Unit,
    onPauseTraining: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val cfg = uiState.trainingConfig
    val arch = uiState.nnArch
    val pipSize = uiState.activeIndex?.pipSize ?: 4

    var showAdvancedSettings by rememberSaveable { mutableStateOf(false) }

    var epCountText by remember(cfg.episodeCount) { mutableStateOf(cfg.episodeCount.toString()) }
    var epLenText by remember(cfg.episodeLengthBars) { mutableStateOf(cfg.episodeLengthBars.toString()) }
    var epochsPerEpText by remember(cfg.epochsPerEpisode) { mutableStateOf(cfg.epochsPerEpisode.toString()) }
    var batchSizeText by remember(cfg.batchSize) { mutableStateOf(cfg.batchSize.toString()) }
    var lrText by remember(cfg.initialLearningRate) { mutableStateOf(cfg.initialLearningRate.toString()) }
    var horizonText by remember(cfg.forwardHorizonBars) { mutableStateOf(cfg.forwardHorizonBars.toString()) }
    var splitPctFloat by remember(cfg.trainSplitRatio) { mutableStateOf((cfg.trainSplitRatio * 100.0).toFloat()) }

    fun buildEditedConfig(): TrainingConfig {
        val epCount = (epCountText.toIntOrNull() ?: cfg.episodeCount).coerceIn(1, 200)
        val epLen = (epLenText.toIntOrNull() ?: cfg.episodeLengthBars).coerceIn(15, 500)
        val epPer = (epochsPerEpText.toIntOrNull() ?: cfg.epochsPerEpisode).coerceIn(1, 50)
        val bSize = (batchSizeText.toIntOrNull() ?: cfg.batchSize).coerceIn(2, 64)
        val lrVal = (lrText.toDoubleOrNull() ?: cfg.initialLearningRate).coerceIn(0.0001, 0.05)
        val horVal = (horizonText.toIntOrNull() ?: cfg.forwardHorizonBars).coerceIn(2, 32)
        val split = (splitPctFloat / 100.0).coerceIn(0.50, 0.90)
        return cfg.copy(
            episodeCount = epCount,
            episodeLengthBars = epLen,
            epochsPerEpisode = epPer,
            epochs = epCount * epPer,
            batchSize = bSize,
            initialLearningRate = lrVal,
            forwardHorizonBars = horVal,
            trainSplitRatio = split
        )
    }

    val quickSymbols = remember(uiState.indices, uiState.selectedSymbol) {
        (listOf(uiState.selectedSymbol) + uiState.indices.filter { it.isPinned }.map { it.symbol } +
            listOf("BOOM1000", "CRASH1000", "BOOM500", "CRASH500", "R_100"))
            .distinct()
            .filter { sym -> uiState.indices.any { it.symbol == sym } }
    }

    val activeChartHistory = if (uiState.liveEpochHistory.isNotEmpty()) {
        uiState.liveEpochHistory
    } else {
        uiState.trainingSessions.firstOrNull()?.history.orEmpty()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Market Quick Switcher
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickSymbols.forEach { sym ->
                    FilterChip(
                        selected = sym == uiState.selectedSymbol,
                        onClick = { onSelectSymbol(sym) },
                        enabled = !uiState.isTraining,
                        label = { Text(sym) },
                        modifier = Modifier.testTag("train_sym_$sym")
                    )
                }
            }
        }

        // Open Live Episode Training & Multi-Timeframe Analysis Chart
        item {
            TrainingSimulationChart(
                symbol = uiState.selectedSymbol,
                selectedTimeframe = uiState.selectedTimeframe,
                candles = uiState.candles,
                featureMatrix = uiState.trainingFeatureMatrix,
                simFrame = uiState.liveTrainingSimFrame,
                livePrediction = uiState.coordinatorDecision?.neuralPrediction,
                pipSize = pipSize,
                simulationStepDelayMs = cfg.simulationStepDelayMs,
                isTraining = uiState.isTraining,
                onSelectTimeframe = onSelectTimeframe,
                onChangeSimulationSpeed = onChangeSimulationSpeed,
                onStartOrResumeTraining = {
                    val edited = buildEditedConfig()
                    if (edited != cfg) {
                        onUpdateTrainingConfig(edited, "Update training settings")
                    }
                    onStartTraining(modelName, uiState.savedModels.any { it.symbol == uiState.selectedSymbol } || uiState.savedModels.isNotEmpty(), false)
                },
                onPauseTraining = onPauseTraining
            )
        }

        // Clean Primary Training Controls Card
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
                    Text(
                        text = "Train AI Bot (${uiState.selectedSymbol})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Teach your bot on historical price action, watch trades replay live on the chart, or continue refining an existing model.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = modelName,
                        onValueChange = onModelNameChange,
                        label = { Text("Bot Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Simple Mode Presets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = cfg.episodeCount <= 4 && cfg.episodeLengthBars <= 45,
                            onClick = {
                                val next = cfg.copy(episodeCount = 3, episodeLengthBars = 40, epochsPerEpisode = 2, epochs = 6)
                                onUpdateTrainingConfig(next, "Quick Tune preset")
                            },
                            label = { Text("Quick Tune (3 rounds)") }
                        )
                        FilterChip(
                            selected = cfg.episodeCount in 5..8,
                            onClick = {
                                val next = cfg.copy(episodeCount = 6, episodeLengthBars = 70, epochsPerEpisode = 3, epochs = 18)
                                onUpdateTrainingConfig(next, "Balanced preset")
                            },
                            label = { Text("Balanced (6 rounds)") }
                        )
                        FilterChip(
                            selected = cfg.episodeCount >= 9,
                            onClick = {
                                val next = cfg.copy(episodeCount = 12, episodeLengthBars = 100, epochsPerEpisode = 4, epochs = 48)
                                onUpdateTrainingConfig(next, "Deep Train preset")
                            },
                            label = { Text("Deep Train (12 rounds)") }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val edited = buildEditedConfig()
                                if (edited != cfg) {
                                    onUpdateTrainingConfig(edited, "Apply training settings")
                                }
                                onStartTraining(modelName, false, false)
                            },
                            enabled = !uiState.isTraining,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("train_new_nn_button")
                        ) {
                            if (uiState.isTraining) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Train New")
                        }

                        OutlinedButton(
                            onClick = {
                                val edited = buildEditedConfig()
                                if (edited != cfg) {
                                    onUpdateTrainingConfig(edited, "Apply retrain settings")
                                }
                                onStartTraining(modelName, true, false)
                            },
                            enabled = !uiState.isTraining && uiState.savedModels.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("continue_training_button")
                        ) {
                            Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Continue")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val edited = buildEditedConfig()
                                if (edited != cfg) {
                                    onUpdateTrainingConfig(edited, "Apply auto-improve settings")
                                }
                                onStartTraining(modelName, true, true)
                            },
                            enabled = !uiState.isTraining && uiState.candles.size >= 45,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("error_mine_retrain_button")
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Auto-Improve")
                        }

                        if (uiState.isTraining) {
                            OutlinedButton(
                                onClick = onPauseTraining,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.alertAmber),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause & Save")
                            }
                        }
                    }

                    // Bot Risk & Execution Quick Chips
                    val mt5 = uiState.mt5Config
                    val heads = uiState.headConfig
                    Text("Bot Risk & Trade Protection", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1.0, 2.0, 3.0).forEach { risk ->
                            FilterChip(
                                selected = abs(mt5.riskPercent - risk) < 0.05,
                                onClick = { onUpdateAgentSettings(mt5.copy(riskPercent = risk), heads, "Set risk $risk%") },
                                label = { Text("${risk.toInt()}% Risk") }
                            )
                        }
                        listOf(0.0, 1.2, 2.0).forEach { tr ->
                            FilterChip(
                                selected = abs(mt5.trailingStopAtrMultiplier - tr) < 0.05,
                                onClick = { onUpdateAgentSettings(mt5.copy(trailingStopAtrMultiplier = tr), heads, "Set trailing ${tr}x") },
                                label = { Text(if (tr == 0.0) "Fixed SL" else "Trailing ${tr}x") }
                            )
                        }
                        listOf(100, 200, 500).forEach { lev ->
                            FilterChip(
                                selected = mt5.leverage == lev,
                                onClick = { onUpdateAgentSettings(mt5.copy(leverage = lev), heads, "Set leverage 1:$lev") },
                                label = { Text("1:$lev") }
                            )
                        }
                    }

                    // Collapsible Advanced Settings (Preserves all episode & neural network parameters)
                    TextButton(
                        onClick = { showAdvancedSettings = !showAdvancedSettings },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (showAdvancedSettings) "Hide Advanced Parameters" else "Advanced Training & AI Settings")
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (showAdvancedSettings) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(visible = showAdvancedSettings) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = epCountText,
                                    onValueChange = { epCountText = it.filter(Char::isDigit) },
                                    label = { Text("Episodes (1-200)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("input_episode_count")
                                )
                                OutlinedTextField(
                                    value = epLenText,
                                    onValueChange = { epLenText = it.filter(Char::isDigit) },
                                    label = { Text("Bars / Episode (15-500)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("input_episode_length")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = epochsPerEpText,
                                    onValueChange = { epochsPerEpText = it.filter(Char::isDigit) },
                                    label = { Text("Passes / Episode") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = batchSizeText,
                                    onValueChange = { batchSizeText = it.filter(Char::isDigit) },
                                    label = { Text("Batch Size (2-64)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = lrText,
                                    onValueChange = { lrText = it },
                                    label = { Text("Learning Rate") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = horizonText,
                                    onValueChange = { horizonText = it.filter(Char::isDigit) },
                                    label = { Text("Lookahead Bars") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Text(
                                text = "Train / Validation Split: ${splitPctFloat.toInt()}% / ${100 - splitPctFloat.toInt()}%",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = splitPctFloat,
                                onValueChange = { splitPctFloat = it },
                                valueRange = 55f..88f
                            )

                            OutlinedButton(
                                onClick = {
                                    val edited = buildEditedConfig()
                                    onUpdateTrainingConfig(edited, "Save ${edited.episodeCount}x${edited.episodeLengthBars} training config")
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("save_training_config_button")
                            ) {
                                Text("Save Custom Training Settings")
                            }

                            Text("Model Size & Attention Heads", style = MaterialTheme.typography.labelLarge)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(32 to 64, 64 to 128, 128 to 256).forEach { (d, ffn) ->
                                    FilterChip(
                                        selected = arch.dModel == d,
                                        onClick = { onUpdateArch(arch.copy(dModel = d, ffnDim = ffn)) },
                                        label = { Text("${d}d") }
                                    )
                                }
                                listOf(2, 3, 4, 8).forEach { h ->
                                    FilterChip(
                                        selected = arch.numHeads == h,
                                        onClick = { onUpdateArch(arch.copy(numHeads = h)) },
                                        label = { Text("$h Heads") }
                                    )
                                }
                                listOf(1, 2, 3, 4).forEach { b ->
                                    FilterChip(
                                        selected = arch.numBlocks == b,
                                        onClick = { onUpdateArch(arch.copy(numBlocks = b)) },
                                        label = { Text("$b Layers") }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activeChartHistory.isNotEmpty()) {
            item {
                TrainingProgressCard(history = activeChartHistory)
            }
        }

        if (uiState.trainingSessions.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Training Runs (${uiState.trainingSessions.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(uiState.trainingSessions, key = { it.id }) { session ->
                TrainingSessionCard(session = session)
            }
        }
    }
}

@Composable
private fun TrainingProgressCard(history: List<EpochTelemetry>) {
    val palette = LocalTerminalPalette.current
    val latest = history.last()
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
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Learning Curve", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${String.format(Locale.US, "%.1f%%", latest.valDirectionalAccuracyPct)} Accuracy",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.boomBull
                )
            }

            if (history.size >= 2) {
                val maxLoss = history.maxOf { maxOf(it.trainLoss, it.valLoss) }.coerceAtLeast(0.1)
                val minLoss = history.minOf { minOf(it.trainLoss, it.valLoss) }
                val span = (maxLoss - minLoss).coerceAtLeast(0.05)

                val trainColor = MaterialTheme.colorScheme.primary
                val valColor = palette.alertAmber

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .padding(10.dp)
                ) {
                    val trainPath = Path()
                    val valPath = Path()
                    val stepX = size.width / (history.size - 1).coerceAtLeast(1)
                    history.forEachIndexed { idx, ep ->
                        val x = idx * stepX
                        val yTrain = size.height - ((ep.trainLoss - minLoss) / span).toFloat() * size.height
                        val yVal = size.height - ((ep.valLoss - minLoss) / span).toFloat() * size.height
                        if (idx == 0) {
                            trainPath.moveTo(x, yTrain)
                            valPath.moveTo(x, yVal)
                        } else {
                            trainPath.lineTo(x, yTrain)
                            valPath.lineTo(x, yVal)
                        }
                        drawCircle(trainColor, 3.dp.toPx(), Offset(x, yTrain))
                        drawCircle(valColor, 3.dp.toPx(), Offset(x, yVal))
                    }
                    drawPath(trainPath, trainColor, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(valPath, valColor, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrainStatTile("Step", "${latest.epoch}", Modifier.weight(1f))
                TrainStatTile("Error Score", String.format(Locale.US, "%.3f", latest.valLoss), Modifier.weight(1f))
                TrainStatTile("Accuracy", "${String.format(Locale.US, "%.1f", latest.valDirectionalAccuracyPct)}%", Modifier.weight(1f), palette.boomBull)
            }
        }
    }
}

@Composable
private fun TrainingSessionCard(session: TrainingSessionSummary) {
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.getDefault()) }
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${session.symbol} • ${session.epochsCompleted} steps" + if (session.errorMined) " • Improved" else "",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = fmt.format(Date(session.createdAtMs)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = String.format(Locale.US, "%.1f%% acc", session.valAccuracyPct),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ModelManagerContent(
    models: List<SpmModelMetadata>,
    onActivate: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val palette = LocalTerminalPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Saved Bot Models (${models.size})",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Models are saved locally on your phone with automatic backup protection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (models.isEmpty()) {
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
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                        Text("No trained bots saved yet", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Train a bot in Train Bot to save it for live trading.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(models, key = { it.modelId }) { meta ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = if (meta.isActive) 1.5.dp else 1.dp,
                            color = if (meta.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    Text(meta.modelName, style = MaterialTheme.typography.titleSmall)
                                    if (meta.isActive) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = palette.boomContainer
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(12.dp), tint = palette.boomBull)
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = palette.boomBull)
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = "${meta.symbol} • ${String.format(Locale.US, "%.1f%%", meta.valAccuracyPct)} accuracy • Step ${meta.epoch}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!meta.isActive) {
                                    OutlinedButton(onClick = { onActivate(meta.modelId) }) {
                                        Text("Use")
                                    }
                                }
                                IconButton(
                                    onClick = { onDelete(meta.modelId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete bot model",
                                        tint = palette.crashBear
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainStatTile(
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
