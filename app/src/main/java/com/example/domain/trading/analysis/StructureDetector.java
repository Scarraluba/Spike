package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Detects close-confirmed breaks of confirmed swing levels and classifies BOS/CHoCH. */
public final class StructureDetector {
    /** Structure event type. */
    public enum EventType { BOS_BULL, BOS_BEAR, CHOCH_BULL, CHOCH_BEAR }

    /** Immutable market-structure event. */
    public static final class StructureEvent {
        private final int candleIndex;
        private final double brokenLevel;
        private final EventType type;
        /** Creates a structure event. */
        public StructureEvent(int candleIndex, double brokenLevel, EventType type) {
            this.candleIndex = candleIndex;
            this.brokenLevel = brokenLevel;
            this.type = type;
        }
        /** Returns the event candle index. */
        public int getCandleIndex() { return candleIndex; }
        /** Returns the broken swing level. */
        public double getBrokenLevel() { return brokenLevel; }
        /** Returns the event type. */
        public EventType getType() { return type; }
    }

    /** Creates a structure detector. */
    public StructureDetector() {}

    /** Detects BOS and CHoCH using only confirmed swings and closed candle prices. */
    public List<StructureEvent> detect(List<Candle> candles, List<SwingDetector.SwingPoint> swings) {
        if (candles == null || swings == null) throw new IllegalArgumentException("inputs cannot be null");
        List<StructureEvent> events = new ArrayList<>();
        Set<Integer> broken = new HashSet<>();
        int bias = 0;
        for (int i = 1; i < candles.size(); i++) {
            Candle current = candles.get(i);
            Candle previous = candles.get(i - 1);
            for (int s = 0; s < swings.size(); s++) {
                SwingDetector.SwingPoint point = swings.get(s);
                if (point.getConfirmedAtIndex() >= i || broken.contains(s)) continue;
                boolean crossed = point.getType() == SwingDetector.Type.HIGH
                        ? previous.getClose() <= point.getPrice() && current.getClose() > point.getPrice()
                        : previous.getClose() >= point.getPrice() && current.getClose() < point.getPrice();
                if (!crossed) continue;
                EventType type;
                if (point.getType() == SwingDetector.Type.HIGH) {
                    type = bias == -1 ? EventType.CHOCH_BULL : EventType.BOS_BULL;
                    bias = 1;
                } else {
                    type = bias == 1 ? EventType.CHOCH_BEAR : EventType.BOS_BEAR;
                    bias = -1;
                }
                events.add(new StructureEvent(i, point.getPrice(), type));
                broken.add(s);
            }
        }
        return Collections.unmodifiableList(events);
    }
}
