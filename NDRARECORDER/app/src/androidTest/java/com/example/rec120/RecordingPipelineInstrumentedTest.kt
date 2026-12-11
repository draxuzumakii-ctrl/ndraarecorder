package com.example.rec120

import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.rec120.device.CodecDetector
import com.example.rec120.record.AudioEngine
import com.example.rec120.record.Mp4Sink
import com.example.rec120.record.TimestampManager
import com.example.rec120.record.VideoEncoder
import com.example.rec120.storage.RecordingRecovery
import com.example.rec120.storage.StorageManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

@RunWith(AndroidJUnit4::class)
class RecordingPipelineInstrumentedTest {

    private fun testContext() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun videoOnlyEncoderAndMp4SinkProducePlayableMp4WithIdempotentStop() {
        val ctx = testContext()
        val outFile = File(ctx.cacheDir, "test_video_only_${System.currentTimeMillis()}.mp4")
        try {
            val detector = CodecDetector()
            val cap = detector.detectBestVideoEncoder(
                preferHevc = true,
                preferHardware = true,
                targetWidth = 1280,
                targetHeight = 720,
                targetFps = 60
            )
            assertNotNull(cap)

            val tm = TimestampManager().apply { resetAndStart() }
            val sink = Mp4Sink(outFile, initialExpectedTracks = 1)
            var measuredFps = 0
            var encoderErr: Throwable? = null

            val encoder = VideoEncoder(
                codecCapability = cap!!,
                width = cap.negotiatedWidth,
                height = cap.negotiatedHeight,
                targetFps = cap.negotiatedFps,
                bitrateBps = 6_000_000,
                mp4Sink = sink,
                timestampManager = tm,
                onStatsUpdate = { fps, _, _ -> measuredFps = fps },
                onEncoderError = { encoderErr = it }
            )

            val surface = encoder.prepare()
            encoder.start()

            for (i in 0 until 35) {
                val canvas: Canvas = surface.lockCanvas(null)
                canvas.drawColor(if (i % 2 == 0) Color.DKGRAY else Color.RED)
                surface.unlockCanvasAndPost(canvas)
                SystemClock.sleep(16)
            }

            encoder.stopAndRelease()
            // First stopAndRelease returns true, repeated stop returns false safely
            assertTrue(sink.stopAndRelease())
            assertFalse(sink.stopAndRelease())
            assertNull(encoderErr)
            assertTrue(outFile.exists() && outFile.length() > 4096L)

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(outFile.absolutePath)
                assertEquals(1, extractor.trackCount)
                val mime = extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME) ?: ""
                assertTrue(mime.startsWith("video/"))
            } finally {
                extractor.release()
            }
            assertTrue(measuredFps >= 0)
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun audioFallbackUnblocksMp4FinalizationWithoutDeadlock() {
        val ctx = testContext()
        val outFile = File(ctx.cacheDir, "test_audio_fallback_${System.currentTimeMillis()}.mp4")
        try {
            val detector = CodecDetector()
            val cap = detector.detectBestVideoEncoder(
                preferHevc = false,
                preferHardware = true,
                targetWidth = 1280,
                targetHeight = 720,
                targetFps = 30
            )!!
            val tm = TimestampManager().apply { resetAndStart() }
            val sink = Mp4Sink(outFile, initialExpectedTracks = 2)

            // Simulate denied RECORD_AUDIO permission -> AudioEngine returns false immediately
            val audioEngine = AudioEngine(
                sampleRateHz = 48_000,
                enableInternalAudio = true,
                enableMic = true,
                mp4Sink = sink,
                timestampManager = tm,
                onTelemetry = {},
                onError = {}
            )
            val audioStarted = audioEngine.prepareAndStart(
                mediaProjection = null,
                hasRecordAudioPermission = false
            )
            assertFalse(audioStarted)
            sink.markTrackUnavailable()

            val encoder = VideoEncoder(
                codecCapability = cap,
                width = cap.negotiatedWidth,
                height = cap.negotiatedHeight,
                targetFps = cap.negotiatedFps,
                bitrateBps = 4_000_000,
                mp4Sink = sink,
                timestampManager = tm,
                onStatsUpdate = { _, _, _ -> },
                onEncoderError = {}
            )
            val surface = encoder.prepare()
            encoder.start()
            for (i in 0 until 15) {
                val canvas = surface.lockCanvas(null)
                canvas.drawColor(Color.BLUE)
                surface.unlockCanvasAndPost(canvas)
                SystemClock.sleep(20)
            }
            encoder.stopAndRelease()
            assertTrue(sink.stopAndRelease())
            assertTrue(outFile.length() > 2048L)
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun videoPlusSyntheticAacTrackAndPauseResumeFinalizesCleanly() {
        val ctx = testContext()
        val outFile = File(ctx.cacheDir, "test_av_pause_${System.currentTimeMillis()}.mp4")
        try {
            val cap = CodecDetector().detectBestVideoEncoder(
                preferHevc = false,
                preferHardware = true,
                targetWidth = 1280,
                targetHeight = 720,
                targetFps = 30
            )!!
            val tm = TimestampManager().apply { resetAndStart() }
            val sink = Mp4Sink(outFile, initialExpectedTracks = 2)

            // Configure a real AAC encoder fed with synthetic silence frames
            val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48_000, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2048)
            }
            val aacCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aacCodec.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aacCodec.start()

            val videoEncoder = VideoEncoder(
                codecCapability = cap,
                width = cap.negotiatedWidth,
                height = cap.negotiatedHeight,
                targetFps = cap.negotiatedFps,
                bitrateBps = 4_000_000,
                mp4Sink = sink,
                timestampManager = tm,
                onStatsUpdate = { _, _, _ -> },
                onEncoderError = {}
            )
            val surface = videoEncoder.prepare()
            videoEncoder.start()

            var audioTrackIdx = -1
            val outInfo = MediaCodec.BufferInfo()
            val silence = ByteArray(2048)
            var audioPtsUs = 0L

            for (i in 0 until 20) {
                if (i == 8) {
                    tm.pause()
                    videoEncoder.setPaused(true)
                    SystemClock.sleep(150)
                    tm.resume()
                    videoEncoder.setPaused(false)
                }

                val canvas = surface.lockCanvas(null)
                canvas.drawColor(Color.GREEN)
                surface.unlockCanvasAndPost(canvas)

                val inIdx = aacCodec.dequeueInputBuffer(5000)
                if (inIdx >= 0) {
                    val buf: ByteBuffer = aacCodec.getInputBuffer(inIdx)!!
                    buf.clear()
                    buf.put(silence)
                    aacCodec.queueInputBuffer(inIdx, 0, silence.size, audioPtsUs, 0)
                    audioPtsUs += 21_333L
                }
                while (true) {
                    val outIdx = aacCodec.dequeueOutputBuffer(outInfo, 0)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (audioTrackIdx < 0) audioTrackIdx = sink.addTrack(aacCodec.outputFormat)
                    } else if (outIdx >= 0) {
                        val outBuf = aacCodec.getOutputBuffer(outIdx)
                        if (outBuf != null && audioTrackIdx >= 0 && outInfo.size > 0 &&
                            (outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            sink.writeSample(audioTrackIdx, outBuf, outInfo)
                        }
                        aacCodec.releaseOutputBuffer(outIdx, false)
                    }
                }
                SystemClock.sleep(20)
            }

            videoEncoder.stopAndRelease()
            aacCodec.stop()
            aacCodec.release()

            assertTrue(sink.stopAndRelease())

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(outFile.absolutePath)
                assertEquals(2, extractor.trackCount)
            } finally {
                extractor.release()
            }
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun incompleteEmptyMuxerFileIsNotFinalizedAsPlayable() = runBlocking {
        val ctx = testContext()
        val storage = StorageManager(ctx)
        val emptyFile = storage.createTempRecordingFile("TEST_EMPTY")
        try {
            val sink = Mp4Sink(emptyFile, initialExpectedTracks = 1)
            // Stop without registering tracks or writing samples -> must return false
            assertFalse(sink.stopAndRelease())

            val recovery = RecordingRecovery(ctx)
            val candidates = recovery.scanUnfinalizedSessions()
            val match = candidates.firstOrNull { it.fileName == emptyFile.name }
            assertNotNull(match)
            assertFalse(match!!.isPlayableContainer)
        } finally {
            emptyFile.delete()
        }
    }
}
