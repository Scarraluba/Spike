package com.example.data.remote

import com.example.data.model.Candle
import com.example.data.model.ConnectionStatus
import com.example.data.model.IndexCategory
import com.example.data.model.MarketGroup
import com.example.data.model.MarketIndex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class LiveTickEvent(
    val symbol: String,
    val quote: Double,
    val epoch: Long,
    val pipSize: Int? = null
)

data class LiveOhlcEvent(
    val candle: Candle,
    val pipSize: Int? = null
)

/**
 * Unauthenticated public Deriv WebSocket client for market data discovery & streaming.
 * Uses Deriv's public market data endpoint (`wss://api.derivws.com/trading/v1/options/ws/public`)
 * with automatic endpoint fallback, requiring no Deriv login, account, or token.
 * Account/withdrawal operations are strictly isolated in [DerivAccountService].
 */
class DerivWebSocketClient(
    private val endpoints: List<String> = DEFAULT_PUBLIC_ENDPOINTS
) {
    companion object {
        const val DERIV_PUBLIC_OPTIONS_WS_URL = "wss://api.derivws.com/trading/v1/options/ws/public"
        const val DERIV_LEGACY_PUBLIC_WS_URL = "wss://ws.derivws.com/websockets/v3?app_id=1089"
        val DEFAULT_PUBLIC_ENDPOINTS = listOf(
            DERIV_PUBLIC_OPTIONS_WS_URL,
            DERIV_LEGACY_PUBLIC_WS_URL
        )
        private const val PING_INTERVAL_MS = 25_000L
        private const val REQUEST_TIMEOUT_MS = 12_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val reqCounter = AtomicInteger(100)
    private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTING)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _liveTicks = MutableSharedFlow<LiveTickEvent>(extraBufferCapacity = 64)
    val liveTicks: SharedFlow<LiveTickEvent> = _liveTicks.asSharedFlow()

    private val _liveOhlc = MutableSharedFlow<LiveOhlcEvent>(extraBufferCapacity = 64)
    val liveOhlc: SharedFlow<LiveOhlcEvent> = _liveOhlc.asSharedFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile
    private var webSocket: WebSocket? = null
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0
    private var endpointIndex = 0
    @Volatile
    private var isManuallyClosed = false

    fun connect() {
        isManuallyClosed = false
        if (_connectionStatus.value == ConnectionStatus.CONNECTED && webSocket != null) return
        openSocket()
    }

    fun reconnectNow() {
        reconnectJob?.cancel()
        reconnectAttempts = 0
        endpointIndex = 0
        webSocket?.close(1000, "Manual reconnect")
        webSocket = null
        openSocket()
    }

    fun disconnect() {
        isManuallyClosed = true
        reconnectJob?.cancel()
        pingJob?.cancel()
        webSocket?.close(1000, "Client closed")
        webSocket = null
        _connectionStatus.value = ConnectionStatus.OFFLINE
    }

    private fun openSocket() {
        _connectionStatus.value = if (reconnectAttempts > 0) {
            ConnectionStatus.RECONNECTING
        } else {
            ConnectionStatus.CONNECTING
        }

        val targetUrl = endpoints[endpointIndex % endpoints.size]
        val request = Request.Builder().url(targetUrl).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempts = 0
                _lastError.value = null
                _connectionStatus.value = ConnectionStatus.CONNECTED
                startPingLoop()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val codeInfo = response?.code?.let { " (HTTP $it)" } ?: ""
                _lastError.value = (t.message ?: "Connection failed") + codeInfo
                endpointIndex = (endpointIndex + 1) % endpoints.size
                handleSocketDrop()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleSocketDrop()
            }
        })
    }

    private fun handleSocketDrop() {
        pingJob?.cancel()
        webSocket = null
        pendingRequests.values.forEach { deferred ->
            if (!deferred.isCompleted) {
                deferred.completeExceptionally(IllegalStateException("WebSocket disconnected"))
            }
        }
        pendingRequests.clear()

        if (isManuallyClosed) {
            _connectionStatus.value = ConnectionStatus.OFFLINE
            return
        }

        _connectionStatus.value = ConnectionStatus.OFFLINE
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffMs = minOf(15_000L, 1_500L * (1 shl minOf(reconnectAttempts, 3)))
            reconnectAttempts++
            delay(backoffMs)
            if (!isManuallyClosed && isActive) {
                openSocket()
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && _connectionStatus.value == ConnectionStatus.CONNECTED) {
                delay(PING_INTERVAL_MS)
                sendFireAndForget(JSONObject().put("ping", 1))
            }
        }
    }

    private fun handleIncomingMessage(rawJson: String) {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val reqId = json.optInt("req_id", -1)
        if (reqId > 0) {
            pendingRequests.remove(reqId)?.let { deferred ->
                deferred.complete(json)
            }
        }

        when (json.optString("msg_type")) {
            "tick" -> {
                json.optJSONObject("tick")?.let { tickObj ->
                    val symbol = tickObj.optString("symbol")
                    val quote = parseJsonDouble(tickObj, "quote")
                    val epoch = tickObj.optLong("epoch", 0L)
                    val pipSize = if (tickObj.has("pip_size")) tickObj.optInt("pip_size", -1).takeIf { it >= 0 } else null
                    if (symbol.isNotEmpty() && !quote.isNaN() && epoch > 0L) {
                        _liveTicks.tryEmit(LiveTickEvent(symbol, quote, epoch, pipSize))
                    }
                }
            }

            "ohlc" -> {
                json.optJSONObject("ohlc")?.let { ohlcObj ->
                    val pipSize = if (ohlcObj.has("pip_size")) ohlcObj.optInt("pip_size", -1).takeIf { it >= 0 } else null
                    parseOhlcCandle(ohlcObj)?.let { candle ->
                        _liveOhlc.tryEmit(LiveOhlcEvent(candle, pipSize))
                    }
                }
            }
        }
    }

    private fun parseOhlcCandle(obj: JSONObject): Candle? {
        val symbol = obj.optString("symbol")
        val granularity = obj.optInt("granularity", 60)
        val openTime = obj.optLong("open_time", obj.optLong("epoch", 0L))
        val open = parseJsonDouble(obj, "open")
        val high = parseJsonDouble(obj, "high")
        val low = parseJsonDouble(obj, "low")
        val close = parseJsonDouble(obj, "close")
        if (symbol.isEmpty() || openTime <= 0L || open.isNaN() || high.isNaN() || low.isNaN() || close.isNaN()) {
            return null
        }
        return Candle(
            symbol = symbol,
            granularitySeconds = granularity,
            epoch = openTime,
            open = open,
            high = high,
            low = low,
            close = close
        )
    }

    private fun parseJsonDouble(obj: JSONObject, key: String): Double {
        val str = obj.optString(key, "")
        str.toDoubleOrNull()?.let { return it }
        return obj.optDouble(key, Double.NaN)
    }

    private fun sendFireAndForget(payload: JSONObject): Boolean {
        val ws = webSocket ?: return false
        return ws.send(payload.toString())
    }

    private suspend fun sendRequest(payload: JSONObject): Result<JSONObject> {
        val ws = webSocket ?: return Result.failure(IllegalStateException("WebSocket not connected"))
        val reqId = reqCounter.incrementAndGet()
        payload.put("req_id", reqId)
        val deferred = CompletableDeferred<JSONObject>()
        pendingRequests[reqId] = deferred

        val sent = ws.send(payload.toString())
        if (!sent) {
            pendingRequests.remove(reqId)
            return Result.failure(IllegalStateException("Failed to send WebSocket message"))
        }

        return try {
            val response = withTimeout(REQUEST_TIMEOUT_MS) { deferred.await() }
            if (response.has("error")) {
                val errObj = response.optJSONObject("error")
                val msg = errObj?.optString("message") ?: "Deriv API error"
                Result.failure(IllegalStateException(msg))
            } else {
                Result.success(response)
            }
        } catch (t: Throwable) {
            pendingRequests.remove(reqId)
            Result.failure(t)
        }
    }

    /**
     * Discovers all actually available instruments across Boom/Crash, Volatility Indices,
     * Forex majors/minors, and Commodities (e.g., XAUUSD) from Deriv `active_symbols`,
     * merging with the known Boom & Crash catalog.
     */
    suspend fun fetchAllMarketSymbols(): Result<List<MarketIndex>> {
        val req = JSONObject()
            .put("active_symbols", "brief")
            .put("product_type", "basic")

        return sendRequest(req).map { json ->
            val arr = json.optJSONArray("active_symbols") ?: JSONArray()
            val discovered = LinkedHashMap<String, MarketIndex>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol")
                if (symbol.isBlank()) continue
                val displayName = item.optString("display_name").ifEmpty { symbol }
                val marketRaw = item.optString("market").lowercase()
                val submarketRaw = item.optString("submarket").lowercase()
                val upper = symbol.uppercase()

                val isBoom = upper.startsWith("BOOM") || displayName.contains("Boom", ignoreCase = true)
                val isCrash = upper.startsWith("CRASH") || displayName.contains("Crash", ignoreCase = true)
                val isVolatility = marketRaw == "synthetic_index" &&
                    (upper.startsWith("R_") || upper.startsWith("1HZ") || submarketRaw.contains("random"))
                val isCommodity = marketRaw == "commodities" || upper.contains("XAU") || upper.contains("XAG") ||
                    upper.contains("WLDX") || submarketRaw.contains("metals")
                val isForex = marketRaw == "forex" || upper.startsWith("FRX") && !isCommodity

                val group = when {
                    isBoom || isCrash -> MarketGroup.BOOM_CRASH
                    isVolatility -> MarketGroup.VOLATILITY
                    isCommodity -> MarketGroup.COMMODITIES
                    isForex -> MarketGroup.FOREX
                    else -> continue
                }

                val category = when {
                    isBoom -> IndexCategory.BOOM
                    isCrash -> IndexCategory.CRASH
                    else -> IndexCategory.NEUTRAL
                }

                val pip = item.optDouble("pip", if (group == MarketGroup.FOREX) 0.0001 else 0.001)
                val pipSize = calculatePipDecimals(pip)

                discovered[symbol] = MarketIndex(
                    symbol = symbol,
                    displayName = displayName,
                    category = category,
                    marketGroup = group,
                    pipSize = pipSize,
                    lastSpot = null,
                    previousSpot = null,
                    lastSpotEpoch = null,
                    lastFetchedAtMs = 0L,
                    isPinned = symbol in DEFAULT_PINNED_SYMBOLS,
                    sortOrder = defaultSortOrderForSymbol(symbol, group, i)
                )
            }

            // Preserve core Boom & Crash catalog even if options endpoint omits CFD symbols from active_symbols
            defaultBoomCrashCatalog().forEach { fallback ->
                if (!discovered.containsKey(fallback.symbol)) {
                    discovered[fallback.symbol] = fallback
                }
            }

            discovered.values.sortedBy { it.sortOrder }
        }
    }

    /**
     * Legacy alias kept for compatibility.
     */
    suspend fun fetchBoomCrashSymbols(): Result<List<MarketIndex>> {
        return fetchAllMarketSymbols().map { list ->
            list.filter { it.marketGroup == MarketGroup.BOOM_CRASH }
        }
    }

    /**
     * Fetches historical OHLC candles (initial fill, incremental delta sync, or older backfill).
     * Optionally subscribes to live OHLC updates for the active chart.
     */
    suspend fun fetchCandles(
        symbol: String,
        granularitySeconds: Int,
        startEpoch: Long? = null,
        endEpoch: Long? = null,
        count: Int? = null,
        subscribe: Boolean = false
    ): Result<List<Candle>> {
        if (subscribe) {
            forgetAll("ohlc")
        }

        val req = JSONObject()
            .put("ticks_history", symbol)
            .put("adjust_start_time", 1)
            .put("granularity", granularitySeconds)
            .put("style", "candles")

        if (startEpoch != null) {
            req.put("start", startEpoch)
        }
        if (endEpoch != null) {
            req.put("end", endEpoch)
        } else {
            req.put("end", "latest")
        }
        if (count != null && startEpoch == null) {
            req.put("count", count)
        }
        if (subscribe) {
            req.put("subscribe", 1)
        }

        return sendRequest(req).map { json ->
            val arr = json.optJSONArray("candles") ?: JSONArray()
            val candles = ArrayList<Candle>(arr.length())
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val epoch = c.optLong("epoch", 0L)
                val open = parseJsonDouble(c, "open")
                val high = parseJsonDouble(c, "high")
                val low = parseJsonDouble(c, "low")
                val close = parseJsonDouble(c, "close")
                if (epoch > 0L && !open.isNaN() && !high.isNaN() && !low.isNaN() && !close.isNaN()) {
                    candles.add(
                        Candle(
                            symbol = symbol,
                            granularitySeconds = granularitySeconds,
                            epoch = epoch,
                            open = open,
                            high = high,
                            low = low,
                            close = close
                        )
                    )
                }
            }
            candles
        }
    }

    /**
     * Fetches the latest 2 ticks (non-subscribed) to update cached spot & session delta efficiently.
     */
    suspend fun fetchLatestSpotQuote(symbol: String): Result<Pair<Double, Double?>?> {
        val req = JSONObject()
            .put("ticks_history", symbol)
            .put("end", "latest")
            .put("count", 2)
            .put("style", "ticks")

        return sendRequest(req).map { json ->
            val history = json.optJSONObject("history") ?: return@map null
            val prices = history.optJSONArray("prices") ?: return@map null
            if (prices.length() == 0) return@map null
            val latest = prices.optDouble(prices.length() - 1, Double.NaN)
            val prev = if (prices.length() >= 2) prices.optDouble(prices.length() - 2, Double.NaN) else Double.NaN
            if (latest.isNaN()) null else Pair(latest, if (prev.isNaN()) null else prev)
        }
    }

    /**
     * Subscribes to live tick updates for a small set of pinned symbols.
     */
    fun subscribeTicksForSymbols(symbols: List<String>) {
        forgetAll("ticks")
        symbols.take(6).forEach { symbol ->
            val req = JSONObject()
                .put("ticks", symbol)
                .put("subscribe", 1)
            sendFireAndForget(req)
        }
    }

    private fun forgetAll(streamType: String) {
        val req = JSONObject().put("forget_all", streamType)
        sendFireAndForget(req)
    }

    private fun calculatePipDecimals(pip: Double): Int {
        if (pip <= 0.0 || pip >= 1.0) return 2
        var decimals = 0
        var v = pip
        while (v < 0.999 && decimals < 6) {
            v *= 10.0
            decimals++
        }
        return maxOf(2, decimals)
    }

    private fun defaultSortOrderForSymbol(
        symbol: String,
        group: MarketGroup,
        fallbackIndex: Int
    ): Int {
        val boomCrashOrder = listOf(
            "BOOM1000", "CRASH1000",
            "BOOM500", "CRASH500",
            "BOOM300N", "CRASH300N",
            "BOOM600", "CRASH600",
            "BOOM900", "CRASH900"
        )
        val idx = boomCrashOrder.indexOf(symbol.uppercase())
        if (idx >= 0) return idx
        return when (group) {
            MarketGroup.BOOM_CRASH -> 20 + fallbackIndex
            MarketGroup.VOLATILITY -> 100 + fallbackIndex
            MarketGroup.COMMODITIES -> 300 + fallbackIndex
            MarketGroup.FOREX -> 400 + fallbackIndex
        }
    }
}

val DEFAULT_PINNED_SYMBOLS = setOf("BOOM1000", "CRASH1000", "BOOM500", "CRASH500")

fun defaultBoomCrashCatalog(): List<MarketIndex> = listOf(
    MarketIndex("BOOM1000", "Boom 1000 Index", IndexCategory.BOOM, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, true, 0),
    MarketIndex("CRASH1000", "Crash 1000 Index", IndexCategory.CRASH, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, true, 1),
    MarketIndex("BOOM500", "Boom 500 Index", IndexCategory.BOOM, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, true, 2),
    MarketIndex("CRASH500", "Crash 500 Index", IndexCategory.CRASH, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, true, 3),
    MarketIndex("BOOM300N", "Boom 300 Index", IndexCategory.BOOM, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 4),
    MarketIndex("CRASH300N", "Crash 300 Index", IndexCategory.CRASH, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 5),
    MarketIndex("BOOM600", "Boom 600 Index", IndexCategory.BOOM, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 6),
    MarketIndex("CRASH600", "Crash 600 Index", IndexCategory.CRASH, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 7),
    MarketIndex("BOOM900", "Boom 900 Index", IndexCategory.BOOM, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 8),
    MarketIndex("CRASH900", "Crash 900 Index", IndexCategory.CRASH, MarketGroup.BOOM_CRASH, 3, null, null, null, 0L, false, 9)
)
