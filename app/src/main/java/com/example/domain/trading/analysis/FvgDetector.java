package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Detects three-candle fair-value gaps and tracks their causal mitigation. */
public final class FvgDetector {
    /** Gap direction. */
    public enum Direction { BULLISH, BEARISH }

    /** Immutable fair-value gap. */
    public static final class Gap {
        private final int createdAtIndex;
        private final double lower;
        private final double upper;
        private final Direction direction;
        private int mitigatedAtIndex = -1;
        /** Creates a gap. */
        public Gap(int createdAtIndex, double lower, double upper, Direction direction) {
            this.createdAtIndex = createdAtIndex; this.lower = lower; this.upper = upper; this.direction = direction;
        }
        /** Returns creation index. */
        public int getCreatedAtIndex() { return createdAtIndex; }
        /** Returns lower boundary. */
        public double getLower() { return lower; }
        /** Returns upper boundary. */
        public double getUpper() { return upper; }
        /** Returns direction. */
        public Direction getDirection() { return direction; }
        /** Returns mitigation index, or -1 while active. */
        public int getMitigatedAtIndex() { return mitigatedAtIndex; }
        private void markMitigated(int index) { mitigatedAtIndex = index; }
        /** Returns whether the gap is still active. */
        public boolean isActive() { return mitigatedAtIndex < 0; }
    }

    /** Creates an FVG detector. */
    public FvgDetector() {}

    /** Detects all gaps and records the first subsequent mitigation bar. */
    public List<Gap> detect(List<Candle> candles) {
        if (candles == null) throw new IllegalArgumentException("candles cannot be null");
        List<Gap> all = new ArrayList<>();
        List<Gap> active = new ArrayList<>();
        for (int i = 2; i < candles.size(); i++) {
            Candle first = candles.get(i - 2);
            Candle current = candles.get(i);
            if (current.getLow() > first.getHigh()) {
                Gap gap = new Gap(i, first.getHigh(), current.getLow(), Direction.BULLISH);
                all.add(gap); active.add(gap);
            }
            if (current.getHigh() < first.getLow()) {
                Gap gap = new Gap(i, current.getHigh(), first.getLow(), Direction.BEARISH);
                all.add(gap); active.add(gap);
            }
            Iterator<Gap> iterator = active.iterator();
            while (iterator.hasNext()) {
                Gap gap = iterator.next();
                boolean mitigated = gap.getDirection() == Direction.BULLISH
                        ? current.getLow() <= gap.getLower()
                        : current.getHigh() >= gap.getUpper();
                if (mitigated && gap.getCreatedAtIndex() < i) {
                    gap.markMitigated(i);
                    iterator.remove();
                }
            }
        }
        return Collections.unmodifiableList(all);
    }
}
