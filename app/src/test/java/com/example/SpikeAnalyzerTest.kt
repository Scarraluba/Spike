package com.example

import com.example.data.SpikeAnalyzer
import com.example.data.model.Candle
import com.example.data.model.IndexCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpikeAnalyzerTest {

    @Test
    fun detectsBoomUpwardSpikes() {
        val candles = (0 until 15).map { idx ->
            if (idx == 10) {
                Candle("BOOM1000", 60, 1000L + idx * 60, 10000.0, 10045.0, 9999.5, 10042.0)
            } else {
                Candle("BOOM1000", 60, 1000L + idx * 60, 10000.0, 10001.2, 9998.8, 9999.0)
            }
        }

        val (annotated, telemetry) = SpikeAnalyzer.annotateSpikes(candles, IndexCategory.BOOM)
        assertEquals(1, telemetry.spikeCount)
        assertEquals(4, telemetry.candlesSinceLastSpike)
        assertTrue(annotated[10].isSpike)
        assertEquals(1, annotated[10].spikeDirection)
        assertFalse(annotated[0].isSpike)
    }

    @Test
    fun detectsCrashDownwardSpikes() {
        val candles = (0 until 12).map { idx ->
            if (idx == 9) {
                Candle("CRASH500", 60, 2000L + idx * 60, 5000.0, 5001.0, 4950.0, 4952.0)
            } else {
                Candle("CRASH500", 60, 2000L + idx * 60, 5000.0, 5001.5, 4999.5, 5001.0)
            }
        }

        val (annotated, telemetry) = SpikeAnalyzer.annotateSpikes(candles, IndexCategory.CRASH)
        assertEquals(1, telemetry.spikeCount)
        assertEquals(2, telemetry.candlesSinceLastSpike)
        assertTrue(annotated[9].isSpike)
        assertEquals(-1, annotated[9].spikeDirection)
    }
}
