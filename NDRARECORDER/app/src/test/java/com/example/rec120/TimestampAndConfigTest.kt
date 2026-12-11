package com.example.rec120

import com.example.rec120.data.CodecPriority
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.OrientationMode
import com.example.rec120.data.TargetFps
import com.example.rec120.data.VideoResolution
import com.example.rec120.record.TimestampManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampAndConfigTest {

    @Test
    fun monotonicTimerExcludesPausedDuration() {
        val tm = TimestampManager()
        tm.resetAndStart(nowNanos = 1_000_000_000L)
        assertEquals(500L, tm.activeElapsedMs(nowNanos = 1_500_000_000L))

        tm.pause(nowNanos = 1_500_000_000L)
        assertEquals(500L, tm.activeElapsedMs(nowNanos = 4_500_000_000L))

        tm.resume(nowNanos = 4_500_000_000L)
        assertEquals(1500L, tm.activeElapsedMs(nowNanos = 5_500_000_000L))
    }

    @Test
    fun bitrateRecommendationsStayWithinRange() {
        for (res in VideoResolution.entries) {
            for (fps in TargetFps.entries) {
                for (codec in CodecPriority.entries) {
                    val mbps = ConfigMath.recommendedBitrateMbps(res, fps, codec)
                    assertTrue(mbps in 8..30)
                }
            }
        }
    }

    @Test
    fun resolveDimensionsAlignsEvenPixels() {
        val (w, h) = ConfigMath.resolveDimensions(
            VideoResolution.NATIVE,
            OrientationMode.LANDSCAPE,
            1081,
            2401
        )
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(w > h)
    }

    @Test
    fun mapVideoBufferPtsHandlesMonotonicAndZeroBasedAcrossPause() {
        val tm = TimestampManager()
        tm.resetAndStart(nowNanos = 10_000_000_000L) // 10s -> 10_000_000 us

        // Frame at +500ms in CLOCK_MONOTONIC
        assertEquals(500_000L, tm.mapVideoBufferPtsUs(10_500_000L))

        // Pause for 2_000ms
        tm.pause(nowNanos = 10_500_000_000L)
        tm.resume(nowNanos = 12_500_000_000L)

        // Frame at 13.0s CLOCK_MONOTONIC -> should map to 1_000_000 us active
        assertEquals(1_000_000L, tm.mapVideoBufferPtsUs(13_000_000L))

        // Vendor 0-based buffer PTS (e.g. 3_000_000 us raw minus 2_000_000 us paused)
        assertEquals(1_000_000L, tm.mapVideoBufferPtsUs(3_000_000L))
    }
}
