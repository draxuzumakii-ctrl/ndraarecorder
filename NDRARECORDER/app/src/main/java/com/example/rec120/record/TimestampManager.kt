package com.example.rec120.record

/**
 * Single monotonic timebase (CLOCK_MONOTONIC via System.nanoTime)
 * matching SurfaceFlinger / MediaCodec Surface input timestamps and C++ clock_gettime(CLOCK_MONOTONIC).
 * Keeps video frames, audio frames, and bookmark timestamps synchronized across pause and resume.
 */
class TimestampManager {

    private val lock = Any()
    private var startMonotonicNanos: Long = 0L
    private var pauseStartNanos: Long = 0L
    private var totalPausedNanos: Long = 0L
    private var paused: Boolean = false

    fun resetAndStart(nowNanos: Long = System.nanoTime()) {
        synchronized(lock) {
            startMonotonicNanos = nowNanos
            pauseStartNanos = 0L
            totalPausedNanos = 0L
            paused = false
        }
    }

    fun pause(nowNanos: Long = System.nanoTime()) {
        synchronized(lock) {
            if (!paused && startMonotonicNanos > 0L) {
                paused = true
                pauseStartNanos = nowNanos
            }
        }
    }

    fun resume(nowNanos: Long = System.nanoTime()) {
        synchronized(lock) {
            if (paused) {
                totalPausedNanos += (nowNanos - pauseStartNanos).coerceAtLeast(0L)
                pauseStartNanos = 0L
                paused = false
            }
        }
    }

    fun isPaused(): Boolean = synchronized(lock) { paused }

    fun activeElapsedMs(nowNanos: Long = System.nanoTime()): Long {
        synchronized(lock) {
            if (startMonotonicNanos == 0L) return 0L
            val ongoingPause = if (paused) (nowNanos - pauseStartNanos).coerceAtLeast(0L) else 0L
            val activeNanos = (nowNanos - startMonotonicNanos - totalPausedNanos - ongoingPause).coerceAtLeast(0L)
            return activeNanos / 1_000_000L
        }
    }

    fun presentationTimeUs(monotonicSampleNanos: Long = System.nanoTime()): Long {
        synchronized(lock) {
            if (startMonotonicNanos == 0L) return 0L
            val ongoingPause = if (paused) (monotonicSampleNanos - pauseStartNanos).coerceAtLeast(0L) else 0L
            val activeNanos = (monotonicSampleNanos - startMonotonicNanos - totalPausedNanos - ongoingPause).coerceAtLeast(0L)
            return activeNanos / 1_000L
        }
    }

    fun mapVideoBufferPtsUs(rawBufferPtsUs: Long): Long {
        synchronized(lock) {
            if (startMonotonicNanos == 0L) return 0L
            val startUs = startMonotonicNanos / 1_000L
            val pausedUs = totalPausedNanos / 1_000L
            // Surface input buffers carry CLOCK_MONOTONIC microseconds; guard against vendor encoders emitting 0-based PTS
            return if (rawBufferPtsUs >= startUs) {
                (rawBufferPtsUs - startUs - pausedUs).coerceAtLeast(0L)
            } else {
                (rawBufferPtsUs - pausedUs).coerceAtLeast(0L)
            }
        }
    }

    fun mapBufferPtsUs(rawBufferPtsUs: Long): Long = mapVideoBufferPtsUs(rawBufferPtsUs)
}
