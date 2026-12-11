package com.example.rec120.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.Surface
import com.example.rec120.device.CodecCapabilityResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class VideoEncoder(
    private val codecCapability: CodecCapabilityResult,
    private val width: Int,
    private val height: Int,
    private val targetFps: Int,
    private val bitrateBps: Int,
    private val mp4Sink: Mp4Sink,
    private val timestampManager: TimestampManager,
    private val onStatsUpdate: (actualFps: Int, droppedFrames: Int, totalFrames: Long) -> Unit,
    private val onEncoderError: (Throwable) -> Unit
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    @Volatile
    private var trackIndex = -1
    private val eosLatch = CountDownLatch(1)
    private val reusableBufferInfo = MediaCodec.BufferInfo()
    private val released = AtomicBoolean(false)
    private val errorReported = AtomicBoolean(false)

    // Real cadence & drop counters measured strictly from encoded output frames
    private var windowFrames = 0
    private var windowStartMs = 0L
    private var lastFramePtsUs = -1L
    private var droppedFrames = 0
    private var totalEncodedFrames = 0L
    private var lastReportedFps = 0

    fun prepare(): Surface {
        val thread = HandlerThread("NDRARecorder-VideoWorker", Process.THREAD_PRIORITY_DEFAULT)
        thread.start()
        workerThread = thread
        val handler = Handler(thread.looper)
        workerHandler = handler

        val clampedBitrate = bitrateBps.coerceIn(
            codecCapability.supportedBitrateMinBps.coerceAtLeast(1_000_000),
            codecCapability.supportedBitrateMaxBps.coerceAtLeast(8_000_000)
        )

        val format = MediaFormat.createVideoFormat(codecCapability.mimeType, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, clampedBitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / targetFps.coerceAtLeast(30))
        }

        var encoder: MediaCodec? = null
        try {
            encoder = MediaCodec.createByCodecName(codecCapability.codecName)
            encoder.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(mc: MediaCodec, index: Int) {
                    // Surface input mode does not enqueue ByteBuffers
                }

                override fun onOutputBufferAvailable(
                    mc: MediaCodec,
                    index: Int,
                    info: MediaCodec.BufferInfo
                ) {
                    if (released.get()) {
                        runCatching { mc.releaseOutputBuffer(index, false) }
                        return
                    }
                    try {
                        val outBuf = mc.getOutputBuffer(index)
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && info.size > 0 && !isConfig && !timestampManager.isPaused() && trackIndex >= 0) {
                            val normalizedPtsUs = timestampManager.mapVideoBufferPtsUs(info.presentationTimeUs)
                            reusableBufferInfo.set(info.offset, info.size, normalizedPtsUs, info.flags)
                            mp4Sink.writeSample(trackIndex, outBuf, reusableBufferInfo)
                            measureRealFrameCadence(normalizedPtsUs)
                        }
                    } catch (t: Throwable) {
                        notifyErrorOnce(t)
                    } finally {
                        runCatching { mc.releaseOutputBuffer(index, false) }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            eosLatch.countDown()
                        }
                    }
                }

                override fun onError(mc: MediaCodec, e: MediaCodec.CodecException) {
                    eosLatch.countDown()
                    notifyErrorOnce(e)
                }

                override fun onOutputFormatChanged(mc: MediaCodec, format: MediaFormat) {
                    if (trackIndex < 0) {
                        trackIndex = mp4Sink.addTrack(format)
                    }
                }
            }, handler)

            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = encoder.createInputSurface()
            codec = encoder
            inputSurface = surface
            return surface
        } catch (t: Throwable) {
            runCatching { encoder?.release() }
            runCatching { thread.quitSafely() }
            workerThread = null
            workerHandler = null
            codec = null
            inputSurface = null
            throw t
        }
    }

    fun start() {
        windowFrames = 0
        lastFramePtsUs = -1L
        droppedFrames = 0
        totalEncodedFrames = 0L
        lastReportedFps = 0
        windowStartMs = SystemClock.elapsedRealtime()
        codec?.start()
    }

    fun setPaused(paused: Boolean) {
        val encoder = codec ?: return
        runCatching {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_SUSPEND, if (paused) 1 else 0)
                if (!paused) {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                }
            }
            encoder.setParameters(params)
        }
        if (!paused) {
            // Reset cadence window on resume so pause duration does not skew FPS or drop count
            lastFramePtsUs = -1L
            windowFrames = 0
            windowStartMs = SystemClock.elapsedRealtime()
        }
    }

    fun stopAndRelease() {
        if (released.get()) return
        runCatching {
            codec?.signalEndOfInputStream()
            eosLatch.await(1800, TimeUnit.MILLISECONDS)
        }
        released.set(true)

        // Flush partial final window stats if less than 1s elapsed since last report
        val nowMs = SystemClock.elapsedRealtime()
        val tailDurationMs = nowMs - windowStartMs
        if (windowFrames > 0 && tailDurationMs >= 150L) {
            lastReportedFps = ((windowFrames * 1000L) / tailDurationMs).toInt().coerceAtLeast(1)
            onStatsUpdate(lastReportedFps, droppedFrames, totalEncodedFrames)
        }

        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { inputSurface?.release() }
        runCatching { workerThread?.quitSafely() }
        codec = null
        inputSurface = null
        workerThread = null
        workerHandler = null
    }

    private fun notifyErrorOnce(t: Throwable) {
        if (errorReported.compareAndSet(false, true)) {
            onEncoderError(t)
        }
    }

    private fun measureRealFrameCadence(ptsUs: Long) {
        windowFrames++
        totalEncodedFrames++
        val expectedIntervalUs = 1_000_000L / targetFps.coerceAtLeast(1)
        if (lastFramePtsUs > 0L) {
            val deltaUs = ptsUs - lastFramePtsUs
            if (deltaUs > (expectedIntervalUs * 1.85).toLong()) {
                val missed = ((deltaUs / expectedIntervalUs) - 1L).toInt().coerceAtLeast(1)
                droppedFrames += missed
            }
        }
        lastFramePtsUs = ptsUs

        val nowMs = SystemClock.elapsedRealtime()
        val windowDurationMs = nowMs - windowStartMs
        if (windowDurationMs >= 1000L) {
            lastReportedFps = ((windowFrames * 1000L) / windowDurationMs).toInt()
            onStatsUpdate(lastReportedFps, droppedFrames, totalEncodedFrames)
            windowFrames = 0
            windowStartMs = nowMs
        }
    }
}
