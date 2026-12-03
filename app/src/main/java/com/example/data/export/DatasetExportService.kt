package com.example.data.export

import android.content.Context
import com.example.data.model.Candle
import com.example.domain.trading.Mt5BacktestConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ExportArtifactResult(
    val fileName: String,
    val absolutePath: String,
    val byteCount: Int,
    val rowCount: Int,
    val preview: String
)

/**
 * Exports cached OHLC datasets as CSV and generates an optional MetaTrader 5 (.mq5)
 * Validation Expert Advisor script so traders can cross-check Android-native backtests
 * against the official MetaTrader 5 Strategy Tester.
 */
object DatasetExportService {

    fun buildCandlesCsv(
        symbol: String,
        granularitySeconds: Int,
        candles: List<Candle>
    ): String {
        val sb = StringBuilder(candles.size * 64 + 96)
        sb.append("epoch,utc_iso,symbol,granularity_sec,open,high,low,close,is_spike,spike_dir\n")
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        for (c in candles) {
            val iso = fmt.format(Date(c.epoch * 1000L))
            sb.append(c.epoch).append(',')
                .append(iso).append(',')
                .append(symbol).append(',')
                .append(granularitySeconds).append(',')
                .append(String.format(Locale.US, "%.6f", c.open)).append(',')
                .append(String.format(Locale.US, "%.6f", c.high)).append(',')
                .append(String.format(Locale.US, "%.6f", c.low)).append(',')
                .append(String.format(Locale.US, "%.6f", c.close)).append(',')
                .append(c.isSpike).append(',')
                .append(c.spikeDirection).append('\n')
        }
        return sb.toString()
    }

    fun buildMql5ValidationEa(
        symbol: String,
        granularitySeconds: Int,
        mt5Config: Mt5BacktestConfig
    ): String {
        val timeframeEnum = when (granularitySeconds) {
            60 -> "PERIOD_M1"
            300 -> "PERIOD_M5"
            900 -> "PERIOD_M15"
            3600 -> "PERIOD_H1"
            14400 -> "PERIOD_H4"
            86400 -> "PERIOD_D1"
            else -> "PERIOD_CURRENT"
        }
        return """
//+------------------------------------------------------------------+
//| SpikePilot_Validation.mq5                                        |
//| Cross-validation EA for official MT5 Strategy Tester.            |
//| NOTE: Android-native SpikePilot backtester simulates OHLC bars   |
//|       on device. Official MetaTrader 5 Strategy Tester uses      |
//|       broker tick modeling and server swap/contract specs.       |
//+------------------------------------------------------------------+
#property strict
#include <Trade/Trade.mqh>

input string InpSymbol          = "$symbol";
input ENUM_TIMEFRAMES InpTF     = $timeframeEnum;
input double InpRiskPercent     = ${String.format(Locale.US, "%.2f", mt5Config.riskPercent)};
input double InpSlAtrMult       = ${String.format(Locale.US, "%.2f", mt5Config.slAtrMultiplier)};
input double InpTpAtrMult       = ${String.format(Locale.US, "%.2f", mt5Config.tpAtrMultiplier)};
input double InpTrailingAtrMult = ${String.format(Locale.US, "%.2f", mt5Config.trailingStopAtrMultiplier)};
input double InpMinLot          = ${String.format(Locale.US, "%.2f", mt5Config.minLot)};
input double InpMaxLot          = ${String.format(Locale.US, "%.2f", mt5Config.maxLot)};
input int    InpAtrPeriod       = 14;
input int    InpEmaFast         = 9;
input int    InpEmaSlow         = 21;

CTrade trade;
int atrHandle = INVALID_HANDLE;
int emaFastHandle = INVALID_HANDLE;
int emaSlowHandle = INVALID_HANDLE;
datetime lastBarTime = 0;

int OnInit() {
   atrHandle = iATR(InpSymbol, InpTF, InpAtrPeriod);
   emaFastHandle = iMA(InpSymbol, InpTF, InpEmaFast, 0, MODE_EMA, PRICE_CLOSE);
   emaSlowHandle = iMA(InpSymbol, InpTF, InpEmaSlow, 0, MODE_EMA, PRICE_CLOSE);
   if (atrHandle == INVALID_HANDLE || emaFastHandle == INVALID_HANDLE || emaSlowHandle == INVALID_HANDLE)
      return(INIT_FAILED);
   return(INIT_SUCCEEDED);
}

void OnDeinit(const int reason) {
   if (atrHandle != INVALID_HANDLE) IndicatorRelease(atrHandle);
   if (emaFastHandle != INVALID_HANDLE) IndicatorRelease(emaFastHandle);
   if (emaSlowHandle != INVALID_HANDLE) IndicatorRelease(emaSlowHandle);
}

double CalcRiskLots(double stopDistPrice) {
   double balance = AccountInfoDouble(ACCOUNT_BALANCE);
   double riskMoney = balance * (InpRiskPercent / 100.0);
   double tickVal = SymbolInfoDouble(InpSymbol, SYMBOL_TRADE_TICK_VALUE);
   double tickSize = SymbolInfoDouble(InpSymbol, SYMBOL_TRADE_TICK_SIZE);
   if (tickVal <= 0 || tickSize <= 0 || stopDistPrice <= 0) return InpMinLot;
   double lossPerLot = (stopDistPrice / tickSize) * tickVal;
   double lots = (lossPerLot > 0) ? (riskMoney / lossPerLot) : InpMinLot;
   double step = SymbolInfoDouble(InpSymbol, SYMBOL_VOLUME_STEP);
   if (step <= 0) step = 0.01;
   lots = MathFloor(lots / step) * step;
   return MathMax(InpMinLot, MathMin(InpMaxLot, lots));
}

void OnTick() {
   datetime barTime = iTime(InpSymbol, InpTF, 0);
   if (barTime == lastBarTime) return;
   lastBarTime = barTime;

   double atrBuf[], fastBuf[], slowBuf[];
   if (CopyBuffer(atrHandle, 0, 1, 2, atrBuf) < 2) return;
   if (CopyBuffer(emaFastHandle, 0, 1, 2, fastBuf) < 2) return;
   if (CopyBuffer(emaSlowHandle, 0, 1, 2, slowBuf) < 2) return;

   double atr = atrBuf[0];
   if (atr <= 0) return;

   double ask = SymbolInfoDouble(InpSymbol, SYMBOL_ASK);
   double bid = SymbolInfoDouble(InpSymbol, SYMBOL_BID);

   // Update trailing stops if configured
   if (InpTrailingAtrMult > 0 && PositionSelect(InpSymbol)) {
      double trailDist = atr * InpTrailingAtrMult;
      long type = PositionGetInteger(POSITION_TYPE);
      double curSl = PositionGetDouble(POSITION_SL);
      double curTp = PositionGetDouble(POSITION_TP);
      if (type == POSITION_TYPE_BUY && bid - trailDist > curSl)
         trade.PositionModify(InpSymbol, bid - trailDist, curTp);
      else if (type == POSITION_TYPE_SELL && (curSl == 0 || ask + trailDist < curSl))
         trade.PositionModify(InpSymbol, ask + trailDist, curTp);
      return;
   }

   if (PositionSelect(InpSymbol)) return;

   bool crossUp = (fastBuf[0] > slowBuf[0]) && (fastBuf[1] <= slowBuf[1]);
   bool crossDn = (fastBuf[0] < slowBuf[0]) && (fastBuf[1] >= slowBuf[1]);
   double slDist = atr * InpSlAtrMult;
   double tpDist = atr * InpTpAtrMult;
   double lots = CalcRiskLots(slDist);

   if (crossUp) trade.Buy(lots, InpSymbol, ask, ask - slDist, ask + tpDist, "SpikePilotVal");
   else if (crossDn) trade.Sell(lots, InpSymbol, bid, bid + slDist, bid - tpDist, "SpikePilotVal");
}
//+------------------------------------------------------------------+
""".trimStart()
    }

    fun exportCsvToAppStorage(
        context: Context,
        symbol: String,
        granularitySeconds: Int,
        candles: List<Candle>
    ): ExportArtifactResult {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val fileName = "${symbol}_${granularitySeconds}s_${System.currentTimeMillis()}.csv"
        val outFile = File(dir, fileName)
        val csv = buildCandlesCsv(symbol, granularitySeconds, candles)
        outFile.writeText(csv)
        val lines = csv.lines().filter { it.isNotBlank() }
        return ExportArtifactResult(
            fileName = fileName,
            absolutePath = outFile.absolutePath,
            byteCount = csv.toByteArray().size,
            rowCount = (lines.size - 1).coerceAtLeast(0),
            preview = lines.take(6).joinToString("\n")
        )
    }

    fun exportMql5EaToAppStorage(
        context: Context,
        symbol: String,
        granularitySeconds: Int,
        mt5Config: Mt5BacktestConfig
    ): ExportArtifactResult {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val fileName = "SpikePilot_${symbol}_${granularitySeconds}s.mq5"
        val outFile = File(dir, fileName)
        val code = buildMql5ValidationEa(symbol, granularitySeconds, mt5Config)
        outFile.writeText(code)
        return ExportArtifactResult(
            fileName = fileName,
            absolutePath = outFile.absolutePath,
            byteCount = code.toByteArray().size,
            rowCount = code.lines().size,
            preview = code.lines().take(16).joinToString("\n")
        )
    }
}
