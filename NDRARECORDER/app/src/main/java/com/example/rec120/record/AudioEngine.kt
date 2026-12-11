package com.example.rec120.record

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Pure PCM16 mixing & sample-frame clock utilities shared with unit tests.
 */
object AudioMixMath {
    fun zeroFillTail(buf: ShortArray, validSamples: Int, targetCount: Int) {
        if (validSamples < targetCount) {
            buf.fill(0, fromIndex = validSamples.coerceAtLeast(0), toIndex = targetCount.coerceAtMost(buf.size))
        }
    }

    fun mixAndSoftClipKotlin(
        internalBuf: ShortArray,
        hasInt: Boolean,
        internalGain: Float,
        micBuf: ShortArray,
        hasMic: Boolean,
        micGain: Float,
        softClipEnabled: Boolean,
        count: Int,
        outBuf: ShortArray,
        outStats: FloatArray
    ) {
        if (count <= 0) return
        var sumSqInt = 0.0
        var sumSqMic = 0.0
        var peak = 0f
        var clipped = false
        for (i in 0 until count) {
            val sInt = if (hasInt) (internalBuf[i] / 32768f) * internalGain else 0f
            val sMic = if (hasMic) (micBuf[i] / 32768f) * micGain else 0f
            sumSqInt += sInt * sInt
            sumSqMic += sMic * sMic
            var mix = sInt + sMic
            if (softClipEnabled && kotlin.math.abs(mix) > 0.55f) {
                clipped = true
                mix = kotlin.math.tanh(mix * 1.45f) / kotlin.math.tanh(1.45f)
            }
            mix = mix.coerceIn(-1f, 1f)
            val absMix = kotlin.math.abs(mix)
            if (absMix > peak) peak = absMix
            outBuf[i] = (mix * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
        fun db(v: Double): Float =
            if (v <= 0.00001) -60f else (20.0 * log10(v)).toFloat().coerceIn(-60f, 0f)
        outStats[0] = if (hasInt) db(sqrt(sumSqInt / count)) else -60f
        outStats[1] = if (hasMic) db(sqrt(sumSqMic / count)) else -60f
        outStats[2] = db(peak.toDouble())
        outStats[3] = if (clipped) 1f else 0f
    }

    fun advanceSampleClockUs(
        previousPtsUs: Long,
        timelineUs: Long,
        sampleCount: Int,
        sampleRateHz: Int,
        resyncOnPause: Boolean
    ): Pair<Long, Long> {
        val anchoredPts = when {
            previousPtsUs < 0L || resyncOnPause -> maxOf(previousPtsUs + 1L, timelineUs)
            kotlin.math.abs(timelineUs - previousPtsUs) > 45_000L -> maxOf(previousPtsUs + 1L, timelineUs)
            else -> previousPtsUs
        }
        val frameDurationUs = (sampleCount.toLong() * 1_000_000L) / sampleRateHz.coerceAtLeast(8000)
        return anchoredPts to (anchoredPts + frameDurationUs)
    }
}

class AudioEngine(
    private val sampleRateHz: Int,
    private val enableInternalAudio: Boolean,
    private val enableMic: Boolean,
    private val mp4Sink: Mp4Sink,
    private val timestampManager: TimestampManager,
    private val onTelemetry: (AudioTelemetry) -> Unit,
    private val onError: (Throwable) -> Unit
) {
    companion object {
        private var nativeLoaded = false

        init {
            nativeLoaded = runCatching {
                System.loadLibrary("ndrarecorder_native")
                true
            }.getOrDefault(false)
        }
    }

    private external fun nativeMixAndSoftClipPcm16(
        internalPcm: ShortArray?,
        hasInternal: Boolean,
        internalGain: Float,
        micPcm: ShortArray?,
        hasMic: Boolean,
        micGain: Float,
        softClipEnabled: Boolean,
        sampleCount: Int,
        outPcm: ShortArray,
        outStats: FloatArray
    )

    private external fun nativeGetMonotonicNanos(): Long

    private var internalRecord: AudioRecord? = null
    private var micRecord: AudioRecord? = null
    private var aacCodec: MediaCodec? = null
    private var workerThread: Thread? = null

    private val running = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    @Volatile
    private var internalGain = 1.0f
    @Volatile
    private var micGain = 0.9f
    @Volatile
    private var micMuted = false
    @Volatile
    private var softClipEnabled = true

    private var audioTrackIndex = -1

    fun updateParameters(
        internalGain: Float,
        micGain: Float,
        micMuted: Boolean,
        softClipEnabled: Boolean
    ) {
        this.internalGain = internalGain
        this.micGain = micGain
        this.micMuted = micMuted
        this.softClipEnabled = softClipEnabled
    }

    @SuppressLint("MissingPermission")
    fun prepareAndStart(
        mediaProjection: MediaProjection?,
        hasRecordAudioPermission: Boolean = true
    ): Boolean {
        if (!hasRecordAudioPermission || (!enableInternalAudio && !enableMic)) {
            onTelemetry(
                AudioTelemetry(
                    internalCaptureAvailable = false,
                    micCaptureAvailable = false,
                    audioStatusLabel = if (!hasRecordAudioPermission && (enableInternalAudio || enableMic)) {
                        "Video Only (No Audio Perm)"
                    } else {
                        "Video Only"
                    }
                )
            )
            return false
        }

        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBufBytes = AudioRecord.getMinBufferSize(sampleRateHz, channelConfig, encoding)
            .coerceAtLeast(2048)
        val samplesPerFrame = 1024 // Standard AAC-LC frame size

        var hasInternalTrack = false
        if (enableInternalAudio && mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val captureCfg = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                val rec = AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRateHz)
                            .setChannelMask(channelConfig)
                            .build()
                    )
                    .setBufferSizeInBytes(minBufBytes * 2)
                    .setAudioPlaybackCaptureConfig(captureCfg)
                    .build()
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    internalRecord = rec
                    hasInternalTrack = true
                } else {
                    rec.release()
                }
            }
        }

        var hasMicTrack = false
        if (enableMic) {
            runCatching {
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRateHz,
                    channelConfig,
                    encoding,
                    minBufBytes * 2
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    micRecord = rec
                    hasMicTrack = true
                } else {
                    rec.release()
                }
            }
        }

        if (!hasInternalTrack && !hasMicTrack) {
            onTelemetry(
                AudioTelemetry(
                    internalCaptureAvailable = false,
                    micCaptureAvailable = false,
                    audioStatusLabel = "Video Only (Audio Unavailable)"
                )
            )
            return false
        }

        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRateHz,
            1
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, samplesPerFrame * 2)
        }

        val codec = runCatching {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        }.getOrElse { err ->
            runCatching { internalRecord?.release() }
            runCatching { micRecord?.release() }
            internalRecord = null
            micRecord = null
            onError(err)
            return false
        }

        val startedInt = if (hasInternalTrack) {
            runCatching { internalRecord?.startRecording(); true }.getOrDefault(false).also { ok ->
                if (!ok) {
                    runCatching { internalRecord?.release() }
                    internalRecord = null
                }
            }
        } else false

        val startedMic = if (hasMicTrack) {
            runCatching { micRecord?.startRecording(); true }.getOrDefault(false).also { ok ->
                if (!ok) {
                    runCatching { micRecord?.release() }
                    micRecord = null
                }
            }
        } else false

        if (!startedInt && !startedMic) {
            runCatching { codec.stop(); codec.release() }
            onTelemetry(
                AudioTelemetry(
                    internalCaptureAvailable = false,
                    micCaptureAvailable = false,
                    audioStatusLabel = "Video Only (Audio Unavailable)"
                )
            )
            return false
        }

        aacCodec = codec
        released.set(false)
        running.set(true)

        onTelemetry(
            AudioTelemetry(
                internalCaptureAvailable = startedInt,
                micCaptureAvailable = startedMic,
                audioStatusLabel = buildStatusLabel(startedInt, startedMic)
            )
        )

        workerThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            runAudioLoop(samplesPerFrame, startedInt, startedMic)
        }, "NDRARecorder-AudioWorker").apply { start() }
        return true
    }

    private fun buildStatusLabel(internalActive: Boolean, micActive: Boolean): String = when {
        internalActive && micActive -> if (micMuted) "Internal + Mic (Muted)" else "Internal + Mic"
        internalActive -> "Internal Only"
        micActive -> if (micMuted) "Mic (Muted)" else "Mic Only"
        else -> "Video Only"
    }

    private fun runAudioLoop(
        samplesPerFrame: Int,
        initialInternalAvailable: Boolean,
        initialMicAvailable: Boolean
    ) {
        val internalBuf = ShortArray(samplesPerFrame)
        val micBuf = ShortArray(samplesPerFrame)
        val mixedBuf = ShortArray(samplesPerFrame)
        val pcmBytes = ByteArray(samplesPerFrame * 2)
        val stats = FloatArray(4)
        val outInfo = MediaCodec.BufferInfo()
        val codec = aacCodec ?: return

        var internalActive = initialInternalAvailable
        var micActive = initialMicAvailable
        var samplePtsUs = -1L
        var wasPaused = false
        var lastTelemetryNanos = 0L

        try {
            while (running.get()) {
                val intRec = internalRecord
                val mRec = micRecord
                if (intRec == null && mRec == null) {
                    break
                }

                // Non-blocking reads prevent shutdown stalls and keep mic alive if internal capture stalls
                val readInt = if (intRec != null) {
                    val r = runCatching {
                        intRec.read(internalBuf, 0, samplesPerFrame, AudioRecord.READ_NON_BLOCKING)
                    }.getOrDefault(-1)
                    if (r < 0) {
                        runCatching { intRec.stop(); intRec.release() }
                        internalRecord = null
                        internalActive = false
                        0
                    } else r
                } else 0

                val readMic = if (mRec != null) {
                    val r = runCatching {
                        mRec.read(micBuf, 0, samplesPerFrame, AudioRecord.READ_NON_BLOCKING)
                    }.getOrDefault(-1)
                    if (r < 0) {
                        runCatching { mRec.stop(); mRec.release() }
                        micRecord = null
                        micActive = false
                        0
                    } else r
                } else 0

                if (timestampManager.isPaused()) {
                    wasPaused = true
                    drainCodecOutput(codec, outInfo, endOfStream = false)
                    Thread.sleep(6L)
                    continue
                }

                val sampleCount = maxOf(readInt, readMic)
                if (sampleCount <= 0) {
                    drainCodecOutput(codec, outInfo, endOfStream = false)
                    Thread.sleep(3L)
                    continue
                }

                // Zero-fill any asymmetric read shortfall so stale samples never leak into mix
                AudioMixMath.zeroFillTail(internalBuf, readInt, sampleCount)
                AudioMixMath.zeroFillTail(micBuf, readMic, sampleCount)

                val hasIntSamples = readInt > 0
                val hasMicSamples = readMic > 0 && !micMuted

                if (nativeLoaded) {
                    nativeMixAndSoftClipPcm16(
                        internalPcm = if (hasIntSamples) internalBuf else null,
                        hasInternal = hasIntSamples,
                        internalGain = internalGain,
                        micPcm = if (hasMicSamples) micBuf else null,
                        hasMic = hasMicSamples,
                        micGain = micGain,
                        softClipEnabled = softClipEnabled,
                        sampleCount = sampleCount,
                        outPcm = mixedBuf,
                        outStats = stats
                    )
                } else {
                    AudioMixMath.mixAndSoftClipKotlin(
                        internalBuf,
                        hasIntSamples,
                        internalGain,
                        micBuf,
                        hasMicSamples,
                        micGain,
                        softClipEnabled,
                        sampleCount,
                        mixedBuf,
                        stats
                    )
                }

                val nowNanos = if (nativeLoaded) nativeGetMonotonicNanos() else System.nanoTime()
                if (nowNanos - lastTelemetryNanos >= 80_000_000L) {
                    lastTelemetryNanos = nowNanos
                    onTelemetry(
                        AudioTelemetry(
                            internalRmsDb = stats[0],
                            micRmsDb = stats[1],
                            masterPeakDb = stats[2],
                            limiterEngaged = stats[3] > 0.5f,
                            internalCaptureAvailable = internalActive,
                            micCaptureAvailable = micActive,
                            audioStatusLabel = buildStatusLabel(internalActive, micActive)
                        )
                    )
                }

                // Sample-frame clock anchored to monotonic Video/Bookmark timeline
                val timelineUs = timestampManager.presentationTimeUs(nowNanos)
                val (currentPtsUs, nextPtsUs) = AudioMixMath.advanceSampleClockUs(
                    previousPtsUs = samplePtsUs,
                    timelineUs = timelineUs,
                    sampleCount = sampleCount,
                    sampleRateHz = sampleRateHz,
                    resyncOnPause = wasPaused
                )
                wasPaused = false
                samplePtsUs = nextPtsUs

                val byteCount = sampleCount * 2
                for (i in 0 until sampleCount) {
                    val s = mixedBuf[i].toInt()
                    val offset = i shl 1
                    pcmBytes[offset] = (s and 0xFF).toByte()
                    pcmBytes[offset + 1] = ((s ushr 8) and 0xFF).toByte()
                }

                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf: ByteBuffer? = codec.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        inBuf.put(pcmBytes, 0, byteCount)
                        codec.queueInputBuffer(inIdx, 0, byteCount, currentPtsUs, 0)
                    } else {
                        codec.queueInputBuffer(inIdx, 0, 0, currentPtsUs, 0)
                    }
                }

                drainCodecOutput(codec, outInfo, endOfStream = false)
            }

            // Signal EOS cleanly before exiting worker thread
            val inIdx = codec.dequeueInputBuffer(10_000L)
            if (inIdx >= 0) {
                codec.queueInputBuffer(
                    inIdx,
                    0,
                    0,
                    maxOf(0L, samplePtsUs),
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainCodecOutput(codec, outInfo, endOfStream = true)
        } catch (t: Throwable) {
            onError(t)
        }
    }

    private fun drainCodecOutput(
        codec: MediaCodec,
        outInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean
    ) {
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var eosAttempts = 0
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(outInfo, timeoutUs)
            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
                eosAttempts++
                if (eosAttempts >= 60) break // Prevent infinite wait if codec stalls during shutdown
                continue
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (audioTrackIndex < 0) {
                    val added = mp4Sink.addTrack(codec.outputFormat)
                    if (added < 0) {
                        // Muxer already started video-only before audio registered; stop audio cleanly
                        running.set(false)
                        break
                    }
                    audioTrackIndex = added
                }
            } else if (outIdx >= 0) {
                val outBuf = codec.getOutputBuffer(outIdx)
                if (outBuf != null && outInfo.size > 0 && audioTrackIndex >= 0) {
                    if ((outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        mp4Sink.writeSample(audioTrackIndex, outBuf, outInfo)
                    }
                }
                codec.releaseOutputBuffer(outIdx, false)
                if ((outInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break
                }
            }
        }
    }

    fun stopAndRelease() {
        if (!released.compareAndSet(false, true)) return
        running.set(false)
        // Stop AudioRecords first so any native HAL call releases immediately without blocking join
        runCatching { internalRecord?.stop() }
        runCatching { micRecord?.stop() }
        runCatching { workerThread?.join(1500) }
        runCatching { internalRecord?.release() }
        runCatching { micRecord?.release() }
        runCatching { aacCodec?.stop() }
        runCatching { aacCodec?.release() }
        internalRecord = null
        micRecord = null
        aacCodec = null
        workerThread = null
    }
}
