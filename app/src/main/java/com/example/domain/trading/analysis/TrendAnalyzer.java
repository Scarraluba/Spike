package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.List;

/** Classifies directional trend from causal EMA values. */
public final class TrendAnalyzer {
    /** Trend state. */
    public enum Trend { BULLISH, BEARISH, RANGING, INSUFFICIENT_DATA }

    /** Immutable trend snapshot. */
    public static final class Result {
        private final Trend trend;
        private final double fastEma;
        private final double slowEma;
        private final double normalizedSpread;
        /** Creates a trend result. */
        public Result(Trend trend, double fastEma, double slowEma, double normalizedSpread) {
            this.trend = trend; this.fastEma = fastEma; this.slowEma = slowEma; this.normalizedSpread = normalizedSpread;
        }
        /** Returns trend state. */
        public Trend getTrend() { return trend; }
        /** Returns fast EMA. */
        public double getFastEma() { return fastEma; }
        /** Returns slow EMA. */
        public double getSlowEma() { return slowEma; }
        /** Returns EMA spread normalized by close. */
        public double getNormalizedSpread() { return normalizedSpread; }
    }

    /** Creates a trend analyzer. */
    public TrendAnalyzer() {}

    /** Calculates a causal EMA trend using the supplied periods and threshold. */
    public Result analyze(List<Candle> candles, int fastPeriod, int slowPeriod, double threshold) {
        if (candles == null) throw new IllegalArgumentException("candles cannot be null");
        if (fastPeriod < 1 || slowPeriod <= fastPeriod) throw new IllegalArgumentException("invalid EMA periods");
        if (threshold < 0.0) throw new IllegalArgumentException("threshold cannot be negative");
        if (candles.size() < slowPeriod) return new Result(Trend.INSUFFICIENT_DATA, 0.0, 0.0, 0.0);
        double fast = ema(candles, fastPeriod);
        double slow = ema(candles, slowPeriod);
        double close = candles.get(candles.size() - 1).getClose();
        double spread = close == 0.0 ? 0.0 : (fast - slow) / Math.abs(close);
        Trend trend = spread > threshold ? Trend.BULLISH : spread < -threshold ? Trend.BEARISH : Trend.RANGING;
        return new Result(trend, fast, slow, spread);
    }

    /** Calculates the latest EMA using only candles in the supplied list. */
    private double ema(List<Candle> candles, int period) {
        double alpha = 2.0 / (period + 1.0);
        double value = candles.get(0).getClose();
        for (int i = 1; i < candles.size(); i++) value = alpha * candles.get(i).getClose() + (1.0 - alpha) * value;
        return value;
    }
}
