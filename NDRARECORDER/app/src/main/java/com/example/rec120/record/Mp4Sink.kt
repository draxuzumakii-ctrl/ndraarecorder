package com.example.rec120.record

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Pure state/PTS coordinator extracted so track readiness and monotonic PTS
 * logic can be verified directly by JVM unit tests without hardware MediaMuxer.
 */
class MuxerTrackCoordinator(initialExpectedTracks: Int) {
    private var expectedTracks = initialExpectedTracks.coerceAtLeast(1)
    private var registeredTracks = 0
    private var started = false
    private val lastPtsByTrack = mutableMapOf<Int, Long>()

    fun canAddTrack(isClosed: Boolean): Boolean = !isClosed && !started

    fun onTrackAdded(): Boolean {
        registeredTracks++
        return shouldStart()
    }

    fun markOptionalTrackUnavailable(): Boolean {
        if (started) return false
        if (expectedTracks > 1) {
            expectedTracks--
        }
        return shouldStart()
    }

    fun markStarted() {
        started = true
    }

    fun isStarted(): Boolean = started

    fun expectedCount(): Int = expectedTracks

    fun registeredCount(): Int = registeredTracks

    fun enforceMonotonicPts(trackIndex: Int, candidatePtsUs: Long): Long {
        val safeCandidate = candidatePtsUs.coerceAtLeast(0L)
        val prev = lastPtsByTrack[trackIndex]
        val safe = if (prev != null && safeCandidate <= prev) prev + 1L else safeCandidate
        lastPtsByTrack[trackIndex] = safe
        return safe
    }

    private fun shouldStart(): Boolean = !started && registeredTracks > 0 && registeredTracks >= expectedTracks
}

/**
 * Thread-safe MP4 MediaMuxer wrapper.
 * Buffers initial frames until all expected tracks register their output formats,
 * enforces strictly monotonic presentation timestamps per track, and safely finalizes MP4.
 */
class Mp4Sink(
    outputFile: File,
    initialExpectedTracks: Int,
    private val onMuxerError: ((Throwable) -> Unit)? = null
) {
    private data class PendingSample(
        val trackId: Int,
        val data: ByteArray,
        val flags: Int,
        val ptsUs: Long
    )

    private val lock = Any()
    private val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val coordinator = MuxerTrackCoordinator(initialExpectedTracks)
    private val pendingSamples = mutableListOf<PendingSample>()
    private val reusableBufferInfo = MediaCodec.BufferInfo()

    private var stopped = false
    private var released = false
    private var writeFailed = false
    private var errorNotified = false
    private var totalSamplesWritten = 0L

    fun addTrack(format: MediaFormat): Int {
        synchronized(lock) {
            if (!coordinator.canAddTrack(released || stopped || writeFailed)) return -1
            val trackIndex = muxer.addTrack(format)
            if (coordinator.onTrackAdded()) {
                startMuxerAndFlushLocked()
            }
            return trackIndex
        }
    }

    /**
     * Called when an optional track (such as audio) fails to initialize so
     * the muxer does not stall waiting for a second track that will never register.
     */
    fun markTrackUnavailable() {
        synchronized(lock) {
            if (released || stopped || writeFailed || coordinator.isStarted()) return
            if (coordinator.markOptionalTrackUnavailable()) {
                startMuxerAndFlushLocked()
            }
        }
    }

    private fun startMuxerAndFlushLocked() {
        if (coordinator.isStarted() || released || stopped || writeFailed) return
        try {
            muxer.start()
            coordinator.markStarted()
            flushPendingSamplesLocked()
        } catch (t: Throwable) {
            writeFailed = true
            notifyErrorLocked(t)
        }
    }

    fun writeSample(trackIndex: Int, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.size <= 0) return
        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) return

        synchronized(lock) {
            if (released || stopped || writeFailed || trackIndex < 0) return

            val safePtsUs = coordinator.enforceMonotonicPts(trackIndex, info.presentationTimeUs)
            if (!coordinator.isStarted()) {
                // Buffer early samples up to a reasonable ceiling until all tracks start
                if (pendingSamples.size < 240) {
                    val dup = buffer.duplicate()
                    dup.position(info.offset)
                    dup.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size)
                    dup.get(bytes)
                    pendingSamples.add(PendingSample(trackIndex, bytes, info.flags, safePtsUs))
                }
                return
            }

            try {
                reusableBufferInfo.set(info.offset, info.size, safePtsUs, info.flags)
                muxer.writeSampleData(trackIndex, buffer, reusableBufferInfo)
                totalSamplesWritten++
            } catch (t: Throwable) {
                writeFailed = true
                notifyErrorLocked(t)
            }
        }
    }

    fun stopAndRelease(): Boolean {
        synchronized(lock) {
            if (released) return false
            var cleanFinalization = false
            try {
                if (coordinator.isStarted() && !stopped && !writeFailed && totalSamplesWritten > 0L) {
                    muxer.stop()
                    cleanFinalization = true
                }
                stopped = true
            } catch (_: Throwable) {
                cleanFinalization = false
            } finally {
                runCatching { muxer.release() }
                released = true
                pendingSamples.clear()
            }
            return cleanFinalization
        }
    }

    private fun flushPendingSamplesLocked() {
        val iterator = pendingSamples.iterator()
        while (iterator.hasNext()) {
            val sample = iterator.next()
            val buf = ByteBuffer.wrap(sample.data)
            reusableBufferInfo.set(0, sample.data.size, sample.ptsUs, sample.flags)
            muxer.writeSampleData(sample.trackId, buf, reusableBufferInfo)
            totalSamplesWritten++
            iterator.remove()
        }
    }

    private fun notifyErrorLocked(t: Throwable) {
        if (!errorNotified) {
            errorNotified = true
            onMuxerError?.invoke(t)
        }
    }
}
