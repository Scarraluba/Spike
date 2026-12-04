package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Detects confirmed, alternating HIGH-to-LOW swing points without future-data leakage. */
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

    private final int globalBars;

    /** Creates a detector using two candles on each side of every pivot. */
    public SwingDetector() {
        this(2);
    }

    /**
     * Creates a detector with a configurable number of candles on each side.
     *
     * @param globalBars required candles before and after the pivot
     */
    public SwingDetector(int globalBars) {
        if (globalBars < 1) {
            throw new IllegalArgumentException("globalBars must be at least 1");
        }
        this.globalBars = globalBars;
    }

    /** Returns the configured number of candles required on each side. */
    public int getGlobalBars() {
        return globalBars;
    }

    /**
     * Detects a strict HIGH, LOW, HIGH, LOW sequence.
     * Consecutive pivots of the same type are never emitted: a more extreme
     * candidate replaces the previous pivot of that type instead.
     *
     * @param candles chronological candles, oldest first
     * @param strength number of candles required on each side of a pivot
     * @return confirmed alternating swing points in chronological order
     */
    public List<SwingPoint> detect(List<Candle> candles, int strength) {
        if (candles == null) {
            throw new IllegalArgumentException("candles cannot be null");
        }
        if (strength < 1) {
            throw new IllegalArgumentException("strength must be at least 1");
        }

        List<SwingPoint> result = new ArrayList<>();

        for (int i = strength; i + strength < candles.size(); i++) {
            Candle pivot = candles.get(i);
            boolean isHigh = true;
            boolean isLow = true;

            for (int j = i - strength; j <= i + strength; j++) {
                if (j == i) {
                    continue;
                }
                if (pivot.getHigh() <= candles.get(j).getHigh()) {
                    isHigh = false;
                }
                if (pivot.getLow() >= candles.get(j).getLow()) {
                    isLow = false;
                }
                if (!isHigh && !isLow) {
                    break;
                }
            }

            if (!isHigh && !isLow) {
                continue;
            }

            Type candidateType;
            if (result.isEmpty()) {
                // The required sequence always starts with a HIGH.
                if (!isHigh) {
                    continue;
                }
                candidateType = Type.HIGH;
            } else {
                Type previousType = result.get(result.size() - 1).getType();
                Type nextType = previousType == Type.HIGH ? Type.LOW : Type.HIGH;

                // Prefer the opposite type when an outside candle qualifies
                // as both a high and a low.
                if (nextType == Type.HIGH && isHigh) {
                    candidateType = Type.HIGH;
                } else if (nextType == Type.LOW && isLow) {
                    candidateType = Type.LOW;
                } else if (previousType == Type.HIGH && isHigh) {
                    candidateType = Type.HIGH;
                } else if (previousType == Type.LOW && isLow) {
                    candidateType = Type.LOW;
                } else {
                    continue;
                }
            }

            double candidatePrice = candidateType == Type.HIGH
                    ? pivot.getHigh() : pivot.getLow();
            SwingPoint candidate = new SwingPoint(
                    i, i + strength, candidatePrice, candidateType);

            if (result.isEmpty()) {
                result.add(candidate);
                continue;
            }

            int lastIndex = result.size() - 1;
            SwingPoint previous = result.get(lastIndex);

            if (previous.getType() == candidateType) {
                boolean moreExtreme = candidateType == Type.HIGH
                        ? candidate.getPrice() > previous.getPrice()
                        : candidate.getPrice() < previous.getPrice();
                if (moreExtreme) {
                    result.set(lastIndex, candidate);
                }
            } else {
                result.add(candidate);
            }
        }

        return Collections.unmodifiableList(result);
    }

    /** Detects swings using this detector's configured global bar setting. */
    public List<SwingPoint> detect(List<Candle> candles) {
        return detect(candles, globalBars);
    }
}
