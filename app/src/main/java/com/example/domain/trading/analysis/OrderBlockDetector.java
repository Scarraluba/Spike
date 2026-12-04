package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Locates the last opposing candle before a confirmed structure break. */
public final class OrderBlockDetector {
    /** Order-block direction. */
    public enum Direction { BULLISH, BEARISH }

    /** Immutable order-block price zone. */
    public static final class OrderBlock {
        private final int sourceCandleIndex;
        private final int breakCandleIndex;
        private final double lower;
        private final double upper;
        private final Direction direction;
        /** Creates an order block. */
        public OrderBlock(int sourceCandleIndex, int breakCandleIndex, double lower, double upper, Direction direction) {
            this.sourceCandleIndex = sourceCandleIndex; this.breakCandleIndex = breakCandleIndex;
            this.lower = lower; this.upper = upper; this.direction = direction;
        }
        /** Returns source candle index. */
        public int getSourceCandleIndex() { return sourceCandleIndex; }
        /** Returns break candle index. */
        public int getBreakCandleIndex() { return breakCandleIndex; }
        /** Returns lower zone boundary. */
        public double getLower() { return lower; }
        /** Returns upper zone boundary. */
        public double getUpper() { return upper; }
        /** Returns direction. */
        public Direction getDirection() { return direction; }
    }

    /** Creates an order-block detector. */
    public OrderBlockDetector() {}

    /** Finds the nearest opposite-colour candle before each BOS/CHoCH event. */
    public List<OrderBlock> detect(List<Candle> candles, List<StructureDetector.StructureEvent> events, int lookback) {
        if (candles == null || events == null) throw new IllegalArgumentException("inputs cannot be null");
        if (lookback < 1) throw new IllegalArgumentException("lookback must be at least 1");
        List<OrderBlock> blocks = new ArrayList<>();
        for (StructureDetector.StructureEvent event : events) {
            boolean bullish = event.getType() == StructureDetector.EventType.BOS_BULL
                    || event.getType() == StructureDetector.EventType.CHOCH_BULL;
            int start = Math.max(0, event.getCandleIndex() - lookback);
            for (int i = event.getCandleIndex() - 1; i >= start; i--) {
                Candle candle = candles.get(i);
                boolean opposing = bullish ? candle.getClose() < candle.getOpen()
                        : candle.getClose() > candle.getOpen();
                if (opposing) {
                    blocks.add(new OrderBlock(i, event.getCandleIndex(), candle.getLow(), candle.getHigh(),
                            bullish ? Direction.BULLISH : Direction.BEARISH));
                    break;
                }
            }
        }
        return Collections.unmodifiableList(blocks);
    }
}
