package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.MarketRepository
import com.example.data.local.CandleEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.SpikePulseDatabase
import com.example.data.model.PriceLevelType
import com.example.data.remote.DerivWebSocketClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: SpikePulseDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SpikePulseDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun appNameMatchesSpikePulse() {
        val appName = context.getString(R.string.app_name)
        assertEquals("SpikePulse", appName)
    }

    @Test
    fun undoRedoPersistsAcrossPriceLevelAndPinMutations() = runBlocking {
        val repo = MarketRepository(
            symbolDao = db.marketSymbolDao(),
            candleDao = db.candleDao(),
            cacheMetaDao = db.candleCacheMetaDao(),
            priceLevelDao = db.priceLevelDao(),
            undoRedoDao = db.undoRedoDao(),
            preferencesManager = PreferencesManager(context),
            wsClient = DerivWebSocketClient()
        )

        // Ensure default catalog is seeded
        val initialIndices = repo.marketIndices.first { it.isNotEmpty() }
        val boom1000 = initialIndices.first { it.symbol == "BOOM1000" }
        assertTrue(boom1000.isPinned)

        // Toggle pin -> should unpin and allow undo/redo
        repo.togglePinWithUndo("BOOM1000")
        assertFalse(db.marketSymbolDao().getSymbolOnce("BOOM1000")!!.isPinned)
        assertTrue(repo.canUndo.first())

        val undoneDesc = repo.undo()
        assertNotNull(undoneDesc)
        assertTrue(db.marketSymbolDao().getSymbolOnce("BOOM1000")!!.isPinned)
        assertTrue(repo.canRedo.first())

        val redoneDesc = repo.redo()
        assertNotNull(redoneDesc)
        assertFalse(db.marketSymbolDao().getSymbolOnce("BOOM1000")!!.isPinned)

        // Add price level -> Undo deletes it -> Redo restores it
        val created = repo.addPriceLevelWithUndo(
            symbol = "CRASH1000",
            price = 8450.25,
            label = "Major Drop Alert",
            type = PriceLevelType.ALERT,
            note = "Watch spike zone"
        )
        assertEquals(1, db.priceLevelDao().observeLevelsForSymbol("CRASH1000").first().size)

        repo.undo()
        assertEquals(0, db.priceLevelDao().observeLevelsForSymbol("CRASH1000").first().size)

        repo.redo()
        val restored = db.priceLevelDao().observeLevelsForSymbol("CRASH1000").first()
        assertEquals(1, restored.size)
        assertEquals(created.price, restored.first().price, 0.0001)
    }

    @Test
    fun cachedCandlesAvoidRedundantFetchWhenOffline() = runBlocking {
        val sampleCandles = (1..40).map { idx ->
            CandleEntity(
                symbol = "BOOM500",
                granularitySeconds = 60,
                epoch = 1_700_000_000L + idx * 60L,
                open = 4200.0 + idx,
                high = 4205.0 + idx,
                low = 4199.0 + idx,
                close = 4202.0 + idx
            )
        }
        db.candleDao().upsertCandles(sampleCandles)

        val repo = MarketRepository(
            symbolDao = db.marketSymbolDao(),
            candleDao = db.candleDao(),
            cacheMetaDao = db.candleCacheMetaDao(),
            priceLevelDao = db.priceLevelDao(),
            undoRedoDao = db.undoRedoDao(),
            preferencesManager = PreferencesManager(context),
            wsClient = DerivWebSocketClient()
        )

        repo.ensureCandlesLoaded("BOOM500", 60, forceRefresh = false)
        val report = repo.lastCacheReport.value
        assertNotNull(report)
        assertEquals(40, report!!.totalCachedCount)
        assertEquals(0, report.newlyFetchedCount)
    }

    @Test
    fun liveDerivPublicEndpointFetchesBoomCandles() = runBlocking {
        val client = DerivWebSocketClient()
        client.connect()
        val deadline = System.currentTimeMillis() + 10_000L
        while (client.connectionStatus.value != com.example.data.model.ConnectionStatus.CONNECTED &&
            System.currentTimeMillis() < deadline
        ) {
            kotlinx.coroutines.delay(100)
        }
        assertEquals(com.example.data.model.ConnectionStatus.CONNECTED, client.connectionStatus.value)
        val candlesResult = client.fetchCandles(
            symbol = "BOOM1000",
            granularitySeconds = 60,
            count = 10,
            subscribe = false
        )
        assertTrue("Expected live BOOM1000 candles, got ${candlesResult.exceptionOrNull()}", candlesResult.isSuccess)
        assertTrue(candlesResult.getOrThrow().isNotEmpty())
        client.disconnect()
    }

    @Test
    fun backtestCachingAndAgentSettingsUndoRedoPersist() = runBlocking {
        val repo = MarketRepository(
            symbolDao = db.marketSymbolDao(),
            candleDao = db.candleDao(),
            cacheMetaDao = db.candleCacheMetaDao(),
            priceLevelDao = db.priceLevelDao(),
            undoRedoDao = db.undoRedoDao(),
            preferencesManager = PreferencesManager(context),
            wsClient = DerivWebSocketClient(),
            agentSettingsDao = db.agentSettingsDao(),
            backtestRunDao = db.backtestRunDao()
        )

        val candles = (0 until 70).map { i ->
            val spike = if (i % 15 == 0) 20.0 else 0.0
            val open = 16000.0 + i * 0.3
            val close = open + if (spike > 0) spike else -1.0
            CandleEntity(
                symbol = "BOOM1000",
                granularitySeconds = 60,
                epoch = 1_796_100_000L + i * 60L,
                open = open,
                high = maxOf(open, close) + 1.0,
                low = minOf(open, close) - 1.0,
                close = close
            )
        }
        db.candleDao().upsertCandles(candles)
        val domainCandles = repo.observeCandles("BOOM1000", 60).first()
        val mt5 = com.example.domain.trading.Mt5BacktestConfig(initialDeposit = 1000.0, leverage = 200)
        val heads = com.example.domain.trading.AgentHeadConfig()

        // First run computes fresh & caches in Room
        val firstRun = repo.runOrLoadCachedBacktest(
            symbol = "BOOM1000",
            granularitySeconds = 60,
            candles = domainCandles,
            category = com.example.data.model.IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = mt5,
            headConfig = heads
        )
        assertFalse(firstRun.fromCache)

        // Second run with identical candles & params hits Room cache
        val cachedRun = repo.runOrLoadCachedBacktest(
            symbol = "BOOM1000",
            granularitySeconds = 60,
            candles = domainCandles,
            category = com.example.data.model.IndexCategory.BOOM,
            levels = emptyList(),
            mt5Config = mt5,
            headConfig = heads
        )
        assertTrue(cachedRun.fromCache)
        assertEquals(firstRun.netProfit, cachedRun.netProfit, 0.0001)

        // Update MT5 settings with Undo/Redo
        repo.updateAgentSettingsWithUndo(
            newMt5 = mt5.copy(leverage = 500, riskPercent = 3.5),
            newHeads = heads,
            description = "Set 1:500 leverage"
        )
        assertEquals(500, db.agentSettingsDao().getSettingsOnce()!!.leverage)

        repo.undo()
        assertEquals(200, db.agentSettingsDao().getSettingsOnce()!!.leverage)

        repo.redo()
        assertEquals(500, db.agentSettingsDao().getSettingsOnce()!!.leverage)
    }

    @Test
    fun manualTradeOpenAndCloseAllPersistsWithManualCloseReason() = runBlocking {
        val repo = MarketRepository(
            symbolDao = db.marketSymbolDao(),
            candleDao = db.candleDao(),
            cacheMetaDao = db.candleCacheMetaDao(),
            priceLevelDao = db.priceLevelDao(),
            undoRedoDao = db.undoRedoDao(),
            preferencesManager = PreferencesManager(context),
            wsClient = DerivWebSocketClient(),
            agentSettingsDao = db.agentSettingsDao(),
            capitalConfigDao = db.capitalConfigDao(),
            ledgerTransactionDao = db.ledgerTransactionDao(),
            withdrawalRequestDao = db.withdrawalRequestDao(),
            symbolAgentConfigDao = db.symbolAgentConfigDao(),
            liveTradeDao = db.liveTradeDao()
        )

        // Seed initial deposit and spot price on BOOM1000
        repo.setInitialDepositWithUndo(1000.0, "USD")
        repo.marketIndices.first { it.isNotEmpty() }
        db.marketSymbolDao().updateSpotPrice(
            symbol = "BOOM1000",
            spot = 16000.0,
            previousSpot = 15995.0,
            epoch = 1_796_100_000L,
            fetchedAtMs = System.currentTimeMillis()
        )

        val buyRes = repo.placeManualLiveTrade(
            symbol = "BOOM1000",
            direction = com.example.domain.trading.TradeDirection.BUY,
            granularitySeconds = 60,
            customLots = 0.20
        )
        assertTrue(buyRes.isSuccess)
        val openTrades = db.liveTradeDao().getOpenTradesOnce()
        assertEquals(1, openTrades.size)
        assertEquals("OPEN", openTrades.first().status)
        assertEquals(0.20, openTrades.first().lots, 0.0001)

        // Move spot price up and close all positions
        db.marketSymbolDao().updateSpotPrice(
            symbol = "BOOM1000",
            spot = 16010.0,
            previousSpot = 16000.0,
            epoch = 1_796_100_060L,
            fetchedAtMs = System.currentTimeMillis()
        )

        val closedCount = repo.closeAllLiveTrades()
        assertEquals(1, closedCount)
        assertTrue(db.liveTradeDao().getOpenTradesOnce().isEmpty())
        val allTrades = db.liveTradeDao().observeAllTrades().first()
        assertEquals(1, allTrades.size)
        assertEquals("CLOSED", allTrades.first().status)
        assertEquals(com.example.domain.trading.TradeExitReason.MANUAL_CLOSE.label, allTrades.first().exitReason)
        assertTrue(allTrades.first().realisedPnlUsd > 0.0)
    }
}
