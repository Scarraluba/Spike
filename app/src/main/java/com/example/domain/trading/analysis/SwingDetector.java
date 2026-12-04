package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Detects confirmed Williams-style fractal swing points without future-data leakage. */
public final class SwingDetector {
    /** Describes the type of a detected pivot. */
    public enum Type { HIGH, LOW }

    /** Immutable swing point; confirmedAtIndex is the first bar on which it is knowable. */
    public static final class SwingPoint {
        private final int index;
        private final int confirmedAtIndex;
        private final double price;
        private final Type type;

        /** Creates a swing point. */
        public SwingPoint(int index, int confirmedAtIndex, double price, Type type) {
            this.index = index;
            this.confirmedAtIndex = confirmedAtIndex;
            this.price = price;
            this.type = type;
        }
        /** Returns the pivot candle index. */
        public int getIndex() { return index; }
        /** Returns the confirmation candle index. */
        public int getConfirmedAtIndex() { return confirmedAtIndex; }
        /** Returns the pivot price. */
        public double getPrice() { return price; }
        /** Returns HIGH or LOW. */
        public Type getType() { return type; }
    }

    /** Creates a swing detector. */
    public SwingDetector() {}

    /**
     * Detects pivots using bars on both sides. A pivot at i is only returned once
     * bars through i + strength are present, so callers must use confirmedAtIndex.
     */
    public List<SwingPoint> detect(List<Candle> candles, int strength) {
        if (candles == null) throw new IllegalArgumentException("candles cannot be null");
        if (strength < 1) throw new IllegalArgumentException("strength must be at least 1");
        List<SwingPoint> result = new ArrayList<>();
        for (int i = strength; i + strength < candles.size(); i++) {
            Candle pivot = candles.get(i);
            boolean high = true;
            boolean low = true;
            for (int j = i - strength; j <= i + strength; j++) {
                if (j == i) continue;
                if (pivot.getHigh() <= candles.get(j).getHigh()) high = false;
                if (pivot.getLow() >= candles.get(j).getLow()) low = false;
                if (!high && !low) break;
            }
            if (high) result.add(new SwingPoint(i, i + strength, pivot.getHigh(), Type.HIGH));
            if (low) result.add(new SwingPoint(i, i + strength, pivot.getLow(), Type.LOW));
        }
        return Collections.unmodifiableList(result);
    }

    /** Detects standard five-bar fractals. */
    public List<SwingPoint> detect(List<Candle> candles) {
        return detect(candles, 2);
    }
}
