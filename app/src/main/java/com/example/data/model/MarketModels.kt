package com.example.data.model

enum class MarketGroup(val label: String) {
    BOOM_CRASH("Boom & Crash"),
    VOLATILITY("Volatility"),
    FOREX("Forex"),
    COMMODITIES("Commodities")
}

enum class IndexCategory {
    BOOM,
    CRASH,
    NEUTRAL
}

enum class Timeframe(val granularitySeconds: Int, val label: String) {
    M1(60, "1m"),
    M5(300, "5m"),
    M15(900, "15m"),
    H1(3600, "1h"),
    H4(14400, "4h"),
    D1(86400, "1d");

    companion object {
        fun fromSeconds(seconds: Int): Timeframe =
            entries.firstOrNull { it.granularitySeconds == seconds } ?: M1
    }
}

enum class PriceLevelType(val displayLabel: String) {
    SUPPORT("Support"),
    RESISTANCE("Resistance"),
    ALERT("Price Alert")
}

data class MarketIndex(
    val symbol: String,
    val displayName: String,
    val category: IndexCategory,
    val marketGroup: MarketGroup = MarketGroup.BOOM_CRASH,
    val pipSize: Int,
    val lastSpot: Double?,
    val previousSpot: Double?,
    val lastSpotEpoch: Long?,
    val lastFetchedAtMs: Long,
    val isPinned: Boolean,
    val sortOrder: Int,
    val cachedCandleCount: Int = 0,
    val contractSize: Double = defaultContractSize(marketGroup, symbol),
    val swapLongPerNight: Double = defaultSwapLong(marketGroup),
    val swapShortPerNight: Double = defaultSwapShort(marketGroup)
) {
    val changePercent: Double?
        get() {
            val current = lastSpot ?: return null
            val prev = previousSpot ?: return null
            if (prev == 0.0) return null
            return ((current - prev) / prev) * 100.0
        }

    val isUp: Boolean
        get() = (lastSpot ?: 0.0) >= (previousSpot ?: 0.0)

    companion object {
        fun defaultContractSize(group: MarketGroup, symbol: String): Double = when (group) {
            MarketGroup.FOREX -> 100_000.0
            MarketGroup.COMMODITIES -> if (symbol.contains("XAG", ignoreCase = true)) 5_000.0 else 100.0
            MarketGroup.BOOM_CRASH, MarketGroup.VOLATILITY -> 1.0
        }

        fun defaultSwapLong(group: MarketGroup): Double = when (group) {
            MarketGroup.FOREX -> -3.2
            MarketGroup.COMMODITIES -> -4.5
            MarketGroup.BOOM_CRASH, MarketGroup.VOLATILITY -> -0.35
        }

        fun defaultSwapShort(group: MarketGroup): Double = when (group) {
            MarketGroup.FOREX -> 1.1
            MarketGroup.COMMODITIES -> -1.8
            MarketGroup.BOOM_CRASH, MarketGroup.VOLATILITY -> -0.35
        }
    }
}

data class Candle(
    val symbol: String,
    val granularitySeconds: Int,
    val epoch: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val isSpike: Boolean = false,
    val spikeDirection: Int = 0 // +1 for boom spike, -1 for crash spike, 0 normal
)

data class PriceLevel(
    val id: Long = 0L,
    val symbol: String,
    val price: Double,
    val label: String,
    val type: PriceLevelType,
    val isTriggered: Boolean = false,
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class SpikeTelemetry(
    val totalCandles: Int,
    val spikeCount: Int,
    val candlesSinceLastSpike: Int,
    val averageSpikeRange: Double,
    val largestSpikeRange: Double,
    val lastSpikeEpoch: Long?
)

data class CacheFetchReport(
    val symbol: String,
    val granularitySeconds: Int,
    val cachedBeforeCount: Int,
    val newlyFetchedCount: Int,
    val totalCachedCount: Int,
    val mode: CacheSyncMode,
    val lastSyncAtMs: Long
)

enum class CacheSyncMode {
    CACHE_HIT_FRESH,
    DELTA_SYNC,
    INITIAL_FILL,
    BACKFILL_OLDER,
    OFFLINE_CACHE_ONLY
}

enum class ConnectionStatus {
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    OFFLINE
}
