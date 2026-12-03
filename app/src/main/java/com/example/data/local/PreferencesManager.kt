package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.trading.NeuralNetArchitecture
import com.example.domain.trading.TrainingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "spikepulse_prefs")

enum class ThemePreference {
    DARK,
    LIGHT,
    SYSTEM
}

data class UserPreferences(
    val selectedSymbol: String = "BOOM1000",
    val selectedGranularity: Int = 60,
    val categoryFilter: String = "ALL",
    val showSpikeMarkers: Boolean = true,
    val lastCatalogSyncMs: Long = 0L,
    val fullFetchesSaved: Int = 0,
    val themePreference: ThemePreference = ThemePreference.DARK,
    val trainingConfig: TrainingConfig = TrainingConfig(),
    val nnArchitecture: NeuralNetArchitecture = NeuralNetArchitecture()
)

class PreferencesManager(private val context: Context) {
    private object Keys {
        val SELECTED_SYMBOL = stringPreferencesKey("selected_symbol")
        val SELECTED_GRANULARITY = intPreferencesKey("selected_granularity")
        val CATEGORY_FILTER = stringPreferencesKey("category_filter")
        val SHOW_SPIKE_MARKERS = booleanPreferencesKey("show_spike_markers")
        val LAST_CATALOG_SYNC_MS = longPreferencesKey("last_catalog_sync_ms")
        val FULL_FETCHES_SAVED = intPreferencesKey("full_fetches_saved")
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val TRAINING_CONFIG_JSON = stringPreferencesKey("training_config_json")
        val NN_ARCH_JSON = stringPreferencesKey("nn_arch_json")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            selectedSymbol = prefs[Keys.SELECTED_SYMBOL] ?: "BOOM1000",
            selectedGranularity = prefs[Keys.SELECTED_GRANULARITY] ?: 60,
            categoryFilter = prefs[Keys.CATEGORY_FILTER] ?: "ALL",
            showSpikeMarkers = prefs[Keys.SHOW_SPIKE_MARKERS] ?: true,
            lastCatalogSyncMs = prefs[Keys.LAST_CATALOG_SYNC_MS] ?: 0L,
            fullFetchesSaved = prefs[Keys.FULL_FETCHES_SAVED] ?: 0,
            themePreference = runCatching {
                ThemePreference.valueOf(prefs[Keys.THEME_PREFERENCE] ?: ThemePreference.DARK.name)
            }.getOrDefault(ThemePreference.DARK),
            trainingConfig = decodeTrainingConfig(prefs[Keys.TRAINING_CONFIG_JSON]),
            nnArchitecture = decodeArch(prefs[Keys.NN_ARCH_JSON])
        )
    }

    suspend fun setSelectedSymbol(symbol: String) {
        context.dataStore.edit { it[Keys.SELECTED_SYMBOL] = symbol }
    }

    suspend fun setSelectedGranularity(granularity: Int) {
        context.dataStore.edit { it[Keys.SELECTED_GRANULARITY] = granularity }
    }

    suspend fun setCategoryFilter(filter: String) {
        context.dataStore.edit { it[Keys.CATEGORY_FILTER] = filter }
    }

    suspend fun setShowSpikeMarkers(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_SPIKE_MARKERS] = show }
    }

    suspend fun setLastCatalogSyncMs(timestampMs: Long) {
        context.dataStore.edit { it[Keys.LAST_CATALOG_SYNC_MS] = timestampMs }
    }

    suspend fun incrementFullFetchesSaved() {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FULL_FETCHES_SAVED] ?: 0
            prefs[Keys.FULL_FETCHES_SAVED] = current + 1
        }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME_PREFERENCE] = theme.name }
    }

    suspend fun setTrainingAndArch(trainingConfig: TrainingConfig, arch: NeuralNetArchitecture) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TRAINING_CONFIG_JSON] = encodeTrainingConfig(trainingConfig)
            prefs[Keys.NN_ARCH_JSON] = encodeArch(arch)
        }
    }

    companion object {
        fun encodeTrainingConfig(c: TrainingConfig): String = JSONObject()
            .put("episodeCount", c.episodeCount)
            .put("episodeLengthBars", c.episodeLengthBars)
            .put("epochsPerEpisode", c.epochsPerEpisode)
            .put("epochs", c.epochs)
            .put("batchSize", c.batchSize)
            .put("simulationStepDelayMs", c.simulationStepDelayMs)
            .put("initialLearningRate", c.initialLearningRate)
            .put("gradClipNorm", c.gradClipNorm)
            .put("trainSplitRatio", c.trainSplitRatio)
            .put("earlyStoppingPatience", c.earlyStoppingPatience)
            .put("walkForwardFolds", c.walkForwardFolds)
            .put("forwardHorizonBars", c.forwardHorizonBars)
            .put("resumeFromCurrentState", c.resumeFromCurrentState)
            .toString()

        fun decodeTrainingConfig(raw: String?): TrainingConfig {
            if (raw.isNullOrBlank()) return TrainingConfig()
            val d = TrainingConfig()
            return runCatching {
                val j = JSONObject(raw)
                TrainingConfig(
                    episodeCount = j.optInt("episodeCount", d.episodeCount),
                    episodeLengthBars = j.optInt("episodeLengthBars", d.episodeLengthBars),
                    epochsPerEpisode = j.optInt("epochsPerEpisode", d.epochsPerEpisode),
                    epochs = j.optInt("epochs", d.epochs),
                    batchSize = j.optInt("batchSize", d.batchSize),
                    simulationStepDelayMs = j.optLong("simulationStepDelayMs", d.simulationStepDelayMs),
                    initialLearningRate = j.optDouble("initialLearningRate", d.initialLearningRate),
                    gradClipNorm = j.optDouble("gradClipNorm", d.gradClipNorm),
                    trainSplitRatio = j.optDouble("trainSplitRatio", d.trainSplitRatio),
                    earlyStoppingPatience = j.optInt("earlyStoppingPatience", d.earlyStoppingPatience),
                    walkForwardFolds = j.optInt("walkForwardFolds", d.walkForwardFolds),
                    forwardHorizonBars = j.optInt("forwardHorizonBars", d.forwardHorizonBars),
                    resumeFromCurrentState = j.optBoolean("resumeFromCurrentState", d.resumeFromCurrentState)
                )
            }.getOrDefault(d)
        }

        fun encodeArch(a: NeuralNetArchitecture): String = JSONObject()
            .put("inputDim", a.inputDim)
            .put("dModel", a.dModel)
            .put("ffnDim", a.ffnDim)
            .put("numBlocks", a.numBlocks)
            .put("numHeads", a.numHeads)
            .put("seqLen", a.seqLen)
            .put("dropoutRate", a.dropoutRate)
            .toString()

        fun decodeArch(raw: String?): NeuralNetArchitecture {
            if (raw.isNullOrBlank()) return NeuralNetArchitecture()
            val d = NeuralNetArchitecture()
            return runCatching {
                val j = JSONObject(raw)
                NeuralNetArchitecture(
                    inputDim = j.optInt("inputDim", d.inputDim),
                    dModel = j.optInt("dModel", d.dModel),
                    ffnDim = j.optInt("ffnDim", d.ffnDim),
                    numBlocks = j.optInt("numBlocks", d.numBlocks),
                    numHeads = j.optInt("numHeads", d.numHeads),
                    seqLen = j.optInt("seqLen", d.seqLen),
                    dropoutRate = j.optDouble("dropoutRate", d.dropoutRate)
                )
            }.getOrDefault(d)
        }
    }
}
