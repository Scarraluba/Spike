package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.MarketRepository
import com.example.data.local.PreferencesManager
import com.example.data.local.SpikePulseDatabase
import com.example.data.remote.DerivAccountService
import com.example.data.remote.DerivWebSocketClient
import com.example.data.security.SecureTokenStore
import com.example.notifications.TradingNotificationManager
import com.example.ui.SpikePulseApp
import com.example.ui.TerminalViewModel
import com.example.ui.theme.SpikePulseTheme

class MainActivity : ComponentActivity() {

    private val database by lazy { SpikePulseDatabase.getInstance(applicationContext) }
    private val preferencesManager by lazy { PreferencesManager(applicationContext) }
    private val derivWsClient by lazy { DerivWebSocketClient() }
    private val derivAccountService by lazy { DerivAccountService() }
    private val secureTokenStore by lazy { SecureTokenStore(applicationContext) }
    private val tradingNotificationManager by lazy { TradingNotificationManager(applicationContext) }

    private val repository by lazy {
        MarketRepository(
            symbolDao = database.marketSymbolDao(),
            candleDao = database.candleDao(),
            cacheMetaDao = database.candleCacheMetaDao(),
            priceLevelDao = database.priceLevelDao(),
            undoRedoDao = database.undoRedoDao(),
            preferencesManager = preferencesManager,
            wsClient = derivWsClient,
            agentSettingsDao = database.agentSettingsDao(),
            backtestRunDao = database.backtestRunDao(),
            capitalConfigDao = database.capitalConfigDao(),
            ledgerTransactionDao = database.ledgerTransactionDao(),
            withdrawalRequestDao = database.withdrawalRequestDao(),
            modelRecordDao = database.modelRecordDao(),
            trainingSessionDao = database.trainingSessionDao(),
            systemLogDao = database.systemLogDao(),
            accountService = derivAccountService,
            tokenStore = secureTokenStore,
            appFilesDir = applicationContext.filesDir,
            symbolAgentConfigDao = database.symbolAgentConfigDao(),
            liveTradeDao = database.liveTradeDao(),
            notificationManager = tradingNotificationManager
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val terminalViewModel: TerminalViewModel = viewModel(
                factory = TerminalViewModel.Factory(repository, applicationContext)
            )
            val uiState by terminalViewModel.uiState.collectAsStateWithLifecycle()

            SpikePulseTheme(themePreference = uiState.themePreference) {
                SpikePulseApp(viewModel = terminalViewModel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            derivWsClient.disconnect()
            derivAccountService.disconnect()
        }
    }
}
