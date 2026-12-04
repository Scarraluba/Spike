package com.example.domain.trading.analysis;

import com.example.data.model.Candle;
import java.util.Collections;
import java.util.List;

/** Runs independent price-action detectors and returns one combined analysis snapshot. */
public final class AnalysisEngine {
    /** Combined result from the individual analysis modules. */
    public static final class Result {
        private final List<SwingDetector.SwingPoint> swings;
        private final List<StructureDetector.StructureEvent> structureEvents;
        private final List<LiquidityAnalyzer.LiquidityPool> liquidityPools;
        private final List<LiquidityAnalyzer.SweepEvent> liquiditySweeps;
        private final List<FvgDetector.Gap> fairValueGaps;
        private final List<OrderBlockDetector.OrderBlock> orderBlocks;
        private final TrendAnalyzer.Result trend;
        /** Creates a combined analysis result. */
        public Result(List<SwingDetector.SwingPoint> swings, List<StructureDetector.StructureEvent> structureEvents,
                      List<LiquidityAnalyzer.LiquidityPool> liquidityPools, List<LiquidityAnalyzer.SweepEvent> liquiditySweeps,
                      List<FvgDetector.Gap> fairValueGaps, List<OrderBlockDetector.OrderBlock> orderBlocks,
                      TrendAnalyzer.Result trend) {
            this.swings = Collections.unmodifiableList(swings);
            this.structureEvents = Collections.unmodifiableList(structureEvents);
            this.liquidityPools = Collections.unmodifiableList(liquidityPools);
            this.liquiditySweeps = Collections.unmodifiableList(liquiditySweeps);
            this.fairValueGaps = Collections.unmodifiableList(fairValueGaps);
            this.orderBlocks = Collections.unmodifiableList(orderBlocks);
            this.trend = trend;
        }
        /** Returns detected swings. */
        public List<SwingDetector.SwingPoint> getSwings() { return swings; }
        /** Returns BOS/CHoCH events. */
        public List<StructureDetector.StructureEvent> getStructureEvents() { return structureEvents; }
        /** Returns equal-high/equal-low pools. */
        public List<LiquidityAnalyzer.LiquidityPool> getLiquidityPools() { return liquidityPools; }
        /** Returns liquidity sweeps. */
        public List<LiquidityAnalyzer.SweepEvent> getLiquiditySweeps() { return liquiditySweeps; }
        /** Returns detected FVGs. */
        public List<FvgDetector.Gap> getFairValueGaps() { return fairValueGaps; }
        /** Returns order blocks linked to structure breaks. */
        public List<OrderBlockDetector.OrderBlock> getOrderBlocks() { return orderBlocks; }
        /** Returns latest trend classification. */
        public TrendAnalyzer.Result getTrend() { return trend; }
    }

    private final SwingDetector swingDetector = new SwingDetector();
    private final StructureDetector structureDetector = new StructureDetector();
    private final LiquidityAnalyzer liquidityAnalyzer = new LiquidityAnalyzer();
    private final FvgDetector fvgDetector = new FvgDetector();
    private final OrderBlockDetector orderBlockDetector = new OrderBlockDetector();
    private final TrendAnalyzer trendAnalyzer = new TrendAnalyzer();

    /** Creates the analysis engine. */
    public AnalysisEngine() {}

    /** Runs all modules over a chronologically ordered candle series. */
    public Result analyze(List<Candle> candles, int swingStrength, double liquidityTolerance,
                          int fastEmaPeriod, int slowEmaPeriod, double trendThreshold, int orderBlockLookback) {
        if (candles == null) throw new IllegalArgumentException("candles cannot be null");
        List<SwingDetector.SwingPoint> swings = swingDetector.detect(candles, swingStrength);
        List<StructureDetector.StructureEvent> structure = structureDetector.detect(candles, swings);
        List<LiquidityAnalyzer.LiquidityPool> pools = liquidityAnalyzer.findPools(swings, liquidityTolerance);
        List<LiquidityAnalyzer.SweepEvent> sweeps = liquidityAnalyzer.detectSweeps(candles, pools);
        List<FvgDetector.Gap> fvgs = fvgDetector.detect(candles);
        List<OrderBlockDetector.OrderBlock> blocks = orderBlockDetector.detect(candles, structure, orderBlockLookback);
        TrendAnalyzer.Result trend = trendAnalyzer.analyze(candles, fastEmaPeriod, slowEmaPeriod, trendThreshold);
        return new Result(swings, structure, pools, sweeps, fvgs, blocks, trend);
    }
}
