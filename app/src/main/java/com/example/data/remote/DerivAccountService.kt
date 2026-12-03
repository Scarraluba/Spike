package com.example.data.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

enum class AccountAuthState {
    UNCONFIGURED,
    CONNECTING,
    AUTHORISED,
    ERROR
}

data class DerivAccountSnapshot(
    val authState: AccountAuthState = AccountAuthState.UNCONFIGURED,
    val loginId: String? = null,
    val currency: String = "USD",
    val balance: Double? = null,
    val isVirtual: Boolean? = null,
    val country: String? = null,
    val scopes: List<String> = emptyList(),
    val withdrawalSupported: Boolean = false,
    val withdrawalCapabilityNote: String = "Not connected to an authorised Deriv account.",
    val openPositionsCount: Int = 0,
    val openExposureUsd: Double = 0.0,
    val unrealisedPnlUsd: Double = 0.0,
    val lastSyncEpochSec: Long? = null,
    val errorMessage: String? = null
)

data class DerivStatementEntry(
    val transactionId: String,
    val actionType: String, // deposit, withdrawal, buy, sell, hold, release
    val amount: Double,
    val balanceAfter: Double,
    val transactionTimeSec: Long,
    val referenceId: String,
    val shortCode: String
)

data class DerivOpenPosition(
    val contractId: Long,
    val symbol: String,
    val contractType: String,
    val buyPrice: Double,
    val currentSpot: Double,
    val profitLoss: Double
)

data class DerivCashierResult(
    val supported: Boolean,
    val statusMessage: String,
    val providerReference: String? = null,
    val cashierUrl: String? = null
)

/**
 * Strictly isolated Authorised Deriv Account Service.
 * Never used for public market-data quotes/candles (which remain in [DerivWebSocketClient]).
 * Only connects when the user explicitly enters a Deriv API Token.
 * Never logs raw tokens and never simulates/fabricates financial transaction outcomes.
 */
class DerivAccountService {
    companion object {
        private const val REQUEST_TIMEOUT_MS = 12_000L
        private const val PING_INTERVAL_MS = 25_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val reqCounter = AtomicInteger(5000)
    private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()

    private val _accountSnapshot = MutableStateFlow(DerivAccountSnapshot())
    val accountSnapshot: StateFlow<DerivAccountSnapshot> = _accountSnapshot.asStateFlow()

    private val _statementEntries = MutableStateFlow<List<DerivStatementEntry>>(emptyList())
    val statementEntries: StateFlow<List<DerivStatementEntry>> = _statementEntries.asStateFlow()

    private val _openPositions = MutableStateFlow<List<DerivOpenPosition>>(emptyList())
    val openPositions: StateFlow<List<DerivOpenPosition>> = _openPositions.asStateFlow()

    @Volatile
    private var webSocket: WebSocket? = null
    private var pingJob: Job? = null

    suspend fun connectAndAuthorize(token: String, appId: String = "1089"): Result<DerivAccountSnapshot> {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            disconnect()
            return Result.failure(IllegalArgumentException("Deriv API token is empty"))
        }

        disconnectInternal(resetState = false)
        _accountSnapshot.value = _accountSnapshot.value.copy(
            authState = AccountAuthState.CONNECTING,
            errorMessage = null
        )

        val wsReady = CompletableDeferred<Unit>()
        val url = "wss://ws.derivws.com/websockets/v3?app_id=${appId.trim().ifEmpty { "1089" }}"
        val req = Request.Builder().url(url).build()

        webSocket = okHttpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!wsReady.isCompleted) wsReady.complete(Unit)
                startPingLoop()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val safeMsg = sanitizeError(t.message, cleaned)
                if (!wsReady.isCompleted) wsReady.completeExceptionally(IllegalStateException(safeMsg))
                pendingRequests.values.forEach { if (!it.isCompleted) it.completeExceptionally(IllegalStateException(safeMsg)) }
                pendingRequests.clear()
                _accountSnapshot.value = _accountSnapshot.value.copy(
                    authState = AccountAuthState.ERROR,
                    errorMessage = safeMsg
                )
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                pingJob?.cancel()
            }
        })

        return try {
            withTimeout(REQUEST_TIMEOUT_MS) { wsReady.await() }
            val authResp = sendRequest(JSONObject().put("authorize", cleaned), cleaned)
            authResp.map { json ->
                val auth = json.optJSONObject("authorize") ?: JSONObject()
                val loginId = auth.optString("loginid").ifEmpty { "Unknown" }
                val currency = auth.optString("currency").ifEmpty { "USD" }
                val balance = auth.optDouble("balance", Double.NaN).takeIf { !it.isNaN() }
                val isVirtual = auth.optInt("is_virtual", 0) == 1
                val country = auth.optString("country").ifEmpty { null }
                val scopesArr = auth.optJSONArray("scopes") ?: JSONArray()
                val scopes = (0 until scopesArr.length()).mapNotNull { scopesArr.optString(it).takeIf { s -> s.isNotEmpty() } }
                val hasPaymentsScope = scopes.any { it.equals("payments", ignoreCase = true) || it.equals("admin", ignoreCase = true) }

                val capabilityNote = when {
                    isVirtual -> "Virtual/demo account: real fiat/crypto withdrawals are not enabled on virtual accounts."
                    !hasPaymentsScope -> "Token lacks 'payments' scope: read-only monitoring active; withdrawal submissions disabled."
                    else -> "Payments scope detected. Cashier verification required before submission."
                }

                val snap = DerivAccountSnapshot(
                    authState = AccountAuthState.AUTHORISED,
                    loginId = loginId,
                    currency = currency,
                    balance = balance,
                    isVirtual = isVirtual,
                    country = country,
                    scopes = scopes,
                    withdrawalSupported = !isVirtual && hasPaymentsScope,
                    withdrawalCapabilityNote = capabilityNote,
                    lastSyncEpochSec = System.currentTimeMillis() / 1000L,
                    errorMessage = null
                )
                _accountSnapshot.value = snap

                // Subscribe to live balance & fetch recent statement + open portfolio
                sendFireAndForget(JSONObject().put("balance", 1).put("subscribe", 1))
                scope.launch {
                    refreshStatement()
                    refreshPortfolio()
                }
                snap
            }.onFailure { err ->
                _accountSnapshot.value = _accountSnapshot.value.copy(
                    authState = AccountAuthState.ERROR,
                    errorMessage = sanitizeError(err.message, cleaned)
                )
            }
        } catch (t: Throwable) {
            val safe = sanitizeError(t.message, cleaned)
            _accountSnapshot.value = _accountSnapshot.value.copy(
                authState = AccountAuthState.ERROR,
                errorMessage = safe
            )
            Result.failure(IllegalStateException(safe))
        }
    }

    suspend fun refreshStatement(limit: Int = 40): Result<List<DerivStatementEntry>> {
        if (_accountSnapshot.value.authState != AccountAuthState.AUTHORISED) {
            return Result.failure(IllegalStateException("Account not authorised"))
        }
        val req = JSONObject()
            .put("statement", 1)
            .put("description", 1)
            .put("limit", limit)
        return sendRequest(req, null).map { json ->
            val st = json.optJSONObject("statement") ?: JSONObject()
            val arr = st.optJSONArray("transactions") ?: JSONArray()
            val parsed = (0 until arr.length()).mapNotNull { idx ->
                val item = arr.optJSONObject(idx) ?: return@mapNotNull null
                DerivStatementEntry(
                    transactionId = item.optString("transaction_id"),
                    actionType = item.optString("action_type"),
                    amount = item.optDouble("amount", 0.0),
                    balanceAfter = item.optDouble("balance_after", 0.0),
                    transactionTimeSec = item.optLong("transaction_time", 0L),
                    referenceId = item.optString("reference_id"),
                    shortCode = item.optString("shortcode")
                )
            }
            _statementEntries.value = parsed
            parsed
        }
    }

    suspend fun refreshPortfolio(): Result<List<DerivOpenPosition>> {
        if (_accountSnapshot.value.authState != AccountAuthState.AUTHORISED) {
            return Result.failure(IllegalStateException("Account not authorised"))
        }
        val req = JSONObject().put("portfolio", 1)
        return sendRequest(req, null).map { json ->
            val pf = json.optJSONObject("portfolio") ?: JSONObject()
            val arr = pf.optJSONArray("contracts") ?: JSONArray()
            val parsed = (0 until arr.length()).mapNotNull { idx ->
                val item = arr.optJSONObject(idx) ?: return@mapNotNull null
                DerivOpenPosition(
                    contractId = item.optLong("contract_id", 0L),
                    symbol = item.optString("symbol"),
                    contractType = item.optString("contract_type"),
                    buyPrice = item.optDouble("buy_price", 0.0),
                    currentSpot = item.optDouble("current_spot", 0.0),
                    profitLoss = item.optDouble("profit", 0.0)
                )
            }
            _openPositions.value = parsed
            val exposure = parsed.sumOf { it.buyPrice }
            val unrealised = parsed.sumOf { it.profitLoss }
            _accountSnapshot.value = _accountSnapshot.value.copy(
                openPositionsCount = parsed.size,
                openExposureUsd = exposure,
                unrealisedPnlUsd = unrealised,
                lastSyncEpochSec = System.currentTimeMillis() / 1000L
            )
            parsed
        }
    }

    /**
     * Queries Deriv Cashier withdrawal endpoint only when explicitly invoked by the user
     * for a real-money authorised account with `payments` scope. Never fabricates success.
     */
    suspend fun queryCashierWithdrawalUrl(): Result<DerivCashierResult> {
        val snap = _accountSnapshot.value
        if (snap.authState != AccountAuthState.AUTHORISED) {
            return Result.success(
                DerivCashierResult(
                    supported = false,
                    statusMessage = "Authorised Deriv API connection is required before provider withdrawal validation."
                )
            )
        }
        if (snap.isVirtual == true) {
            return Result.success(
                DerivCashierResult(
                    supported = false,
                    statusMessage = "Virtual account detected: provider withdrawals are unavailable on demo accounts."
                )
            )
        }
        if (!snap.withdrawalSupported) {
            return Result.success(
                DerivCashierResult(
                    supported = false,
                    statusMessage = "Connected API token lacks 'payments' scope. Grant payments scope in Deriv API settings or use Deriv Cashier."
                )
            )
        }
        val req = JSONObject()
            .put("cashier", "withdraw")
            .put("provider", "doughflow")
            .put("dry_run", 1)
        return sendRequest(req, null).map { json ->
            val cashierVal = json.optString("cashier")
            if (cashierVal.startsWith("http")) {
                DerivCashierResult(
                    supported = true,
                    statusMessage = "Provider cashier verification ready.",
                    cashierUrl = cashierVal
                )
            } else {
                DerivCashierResult(
                    supported = false,
                    statusMessage = "Deriv cashier requires email verification code or web cashier confirmation."
                )
            }
        }
    }

    fun disconnect() {
        disconnectInternal(resetState = true)
    }

    private fun disconnectInternal(resetState: Boolean) {
        pingJob?.cancel()
        webSocket?.close(1000, "Account disconnect")
        webSocket = null
        pendingRequests.values.forEach {
            if (!it.isCompleted) it.completeExceptionally(IllegalStateException("Account socket closed"))
        }
        pendingRequests.clear()
        if (resetState) {
            _accountSnapshot.value = DerivAccountSnapshot()
            _statementEntries.value = emptyList()
            _openPositions.value = emptyList()
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && webSocket != null) {
                delay(PING_INTERVAL_MS)
                sendFireAndForget(JSONObject().put("ping", 1))
            }
        }
    }

    private fun handleIncomingMessage(rawJson: String) {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val reqId = json.optInt("req_id", -1)
        if (reqId > 0) {
            pendingRequests.remove(reqId)?.complete(json)
        }
        if (json.optString("msg_type") == "balance") {
            json.optJSONObject("balance")?.let { balObj ->
                val bal = balObj.optDouble("balance", Double.NaN).takeIf { !it.isNaN() }
                val curr = balObj.optString("currency").ifEmpty { _accountSnapshot.value.currency }
                _accountSnapshot.value = _accountSnapshot.value.copy(
                    balance = bal ?: _accountSnapshot.value.balance,
                    currency = curr,
                    lastSyncEpochSec = System.currentTimeMillis() / 1000L
                )
            }
        }
    }

    private fun sendFireAndForget(payload: JSONObject): Boolean {
        val ws = webSocket ?: return false
        return ws.send(payload.toString())
    }

    private suspend fun sendRequest(payload: JSONObject, sensitiveToken: String?): Result<JSONObject> {
        val ws = webSocket ?: return Result.failure(IllegalStateException("Account WebSocket not connected"))
        val reqId = reqCounter.incrementAndGet()
        payload.put("req_id", reqId)
        val deferred = CompletableDeferred<JSONObject>()
        pendingRequests[reqId] = deferred

        if (!ws.send(payload.toString())) {
            pendingRequests.remove(reqId)
            return Result.failure(IllegalStateException("Failed to send account request"))
        }

        return try {
            val resp = withTimeout(REQUEST_TIMEOUT_MS) { deferred.await() }
            if (resp.has("error")) {
                val msg = sanitizeError(resp.optJSONObject("error")?.optString("message"), sensitiveToken)
                Result.failure(IllegalStateException(msg))
            } else {
                Result.success(resp)
            }
        } catch (t: Throwable) {
            pendingRequests.remove(reqId)
            Result.failure(IllegalStateException(sanitizeError(t.message, sensitiveToken)))
        }
    }

    private fun sanitizeError(message: String?, token: String?): String {
        val raw = message ?: "Authorised account request failed"
        if (token.isNullOrBlank()) return raw
        return raw.replace(token, "****")
    }
}
