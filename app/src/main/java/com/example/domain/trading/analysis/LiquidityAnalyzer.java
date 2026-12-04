package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Finds equal-high/equal-low liquidity pools and confirmed sweep-and-reclaim events. */
public final class LiquidityAnalyzer {
    /** Pool direction. */
    public enum PoolType { BUY_SIDE, SELL_SIDE }
    /** Sweep direction. */
    public enum SweepType { BULLISH_RECLAIM, BEARISH_REJECTION }

    /** A grouped liquidity level formed by nearby confirmed swing points. */
    public static final class LiquidityPool {
        private final PoolType type;
        private final double price;
        private final int firstSwingIndex;
        private final int lastSwingIndex;
        private final int touches;
        /** Creates a liquidity pool. */
        public LiquidityPool(PoolType type, double price, int firstSwingIndex, int lastSwingIndex, int touches) {
            this.type = type; this.price = price; this.firstSwingIndex = firstSwingIndex;
            this.lastSwingIndex = lastSwingIndex; this.touches = touches;
        }
        /** Returns pool type. */
        public PoolType getType() { return type; }
        /** Returns average pool price. */
        public double getPrice() { return price; }
        /** Returns first swing index. */
        public int getFirstSwingIndex() { return firstSwingIndex; }
        /** Returns last swing index. */
        public int getLastSwingIndex() { return lastSwingIndex; }
        /** Returns number of grouped swings. */
        public int getTouches() { return touches; }
    }

    /** A candle that swept a pool and closed back through it. */
    public static final class SweepEvent {
        private final int candleIndex;
        private final double level;
        private final SweepType type;
        /** Creates a sweep event. */
        public SweepEvent(int candleIndex, double level, SweepType type) {
            this.candleIndex = candleIndex; this.level = level; this.type = type;
        }
        /** Returns candle index. */
        public int getCandleIndex() { return candleIndex; }
        /** Returns swept level. */
        public double getLevel() { return level; }
        /** Returns sweep type. */
        public SweepType getType() { return type; }
    }

    /** Creates a liquidity analyzer. */
    public LiquidityAnalyzer() {}

    /** Groups confirmed swing highs/lows within the supplied absolute price tolerance. */
    public List<LiquidityPool> findPools(List<SwingDetector.SwingPoint> swings, double tolerance) {
        if (swings == null) throw new IllegalArgumentException("swings cannot be null");
        if (tolerance < 0.0) throw new IllegalArgumentException("tolerance cannot be negative");
        List<LiquidityPool> pools = new ArrayList<>();
        boolean[] used = new boolean[swings.size()];
        for (int i = 0; i < swings.size(); i++) {
            if (used[i]) continue;
            SwingDetector.SwingPoint seed = swings.get(i);
            List<SwingDetector.SwingPoint> group = new ArrayList<>();
            for (int j = i; j < swings.size(); j++) {
                SwingDetector.SwingPoint candidate = swings.get(j);
                if (!used[j] && candidate.getType() == seed.getType()
                        && Math.abs(candidate.getPrice() - seed.getPrice()) <= tolerance) {
                    group.add(candidate);
                    used[j] = true;
                }
            }
            if (group.size() >= 2) {
                double total = 0.0;
                int first = Integer.MAX_VALUE;
                int last = -1;
                for (SwingDetector.SwingPoint point : group) {
                    total += point.getPrice();
                    first = Math.min(first, point.getIndex());
                    last = Math.max(last, point.getIndex());
                }
                PoolType type = seed.getType() == SwingDetector.Type.HIGH ? PoolType.BUY_SIDE : PoolType.SELL_SIDE;
                pools.add(new LiquidityPool(type, total / group.size(), first, last, group.size()));
            }
        }
        return Collections.unmodifiableList(pools);
    }

    /** Detects wick-through and close-back reclaim/rejection of known pools. */
    public List<SweepEvent> detectSweeps(List<Candle> candles, List<LiquidityPool> pools) {
        if (candles == null || pools == null) throw new IllegalArgumentException("inputs cannot be null");
        List<SweepEvent> events = new ArrayList<>();
        for (int i = 0; i < candles.size(); i++) {
            Candle candle = candles.get(i);
            for (LiquidityPool pool : pools) {
                if (pool.getLastSwingIndex() >= i) continue;
                if (pool.getType() == PoolType.SELL_SIDE && candle.getLow() < pool.getPrice()
                        && candle.getClose() > pool.getPrice()) {
                    events.add(new SweepEvent(i, pool.getPrice(), SweepType.BULLISH_RECLAIM));
                } else if (pool.getType() == PoolType.BUY_SIDE && candle.getHigh() > pool.getPrice()
                        && candle.getClose() < pool.getPrice()) {
                    events.add(new SweepEvent(i, pool.getPrice(), SweepType.BEARISH_REJECTION));
                }
            }
        }
        return Collections.unmodifiableList(events);
    }
}
