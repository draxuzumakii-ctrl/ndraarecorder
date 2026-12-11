package com.example.rec120

import android.media.MediaFormat
import com.example.rec120.data.CodecPriority
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.OrientationMode
import com.example.rec120.data.TargetFps
import com.example.rec120.data.VideoResolution
import com.example.rec120.device.CodecCandidateProfile
import com.example.rec120.device.CodecDetector
import com.example.rec120.record.AudioMixMath
import com.example.rec120.record.MuxerTrackCoordinator
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecorderState
import com.example.rec120.record.TimestampManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingEngineUnitTest {

    @Test
    fun muxerCoordinatorSupportsVideoOnlyStart() {
        val coord = MuxerTrackCoordinator(initialExpectedTracks = 1)
        assertTrue(coord.canAddTrack(isClosed = false))
        val shouldStart = coord.onTrackAdded()
        assertTrue(shouldStart)
        coord.markStarted()
        assertFalse(coord.canAddTrack(isClosed = false))
    }

    @Test
    fun muxerCoordinatorWaitsForAudioThenStartsOnBothTracks() {
        val coord = MuxerTrackCoordinator(initialExpectedTracks = 2)
        // Video registers first -> waits for audio
        assertFalse(coord.onTrackAdded())
        // Audio registers second -> starts muxer
        assertTrue(coord.onTrackAdded())
        coord.markStarted()
        assertTrue(coord.isStarted())
    }

    @Test
    fun muxerCoordinatorAudioFallbackUnblocksVideoOnlyStart() {
        val coord = MuxerTrackCoordinator(initialExpectedTracks = 2)
        // Video registers first
        assertFalse(coord.onTrackAdded())
        // Audio fails or permission denied -> mark optional track unavailable
        val shouldStartNow = coord.markOptionalTrackUnavailable()
        assertTrue(shouldStartNow)
        coord.markStarted()
        // Late audio registration must be rejected safely without throwing
        assertFalse(coord.canAddTrack(isClosed = false))
    }

    @Test
    fun muxerCoordinatorEnforcesStrictlyMonotonicPtsPerTrack() {
        val coord = MuxerTrackCoordinator(initialExpectedTracks = 2)
        assertEquals(1000L, coord.enforceMonotonicPts(0, 1000L))
        // Duplicate or backward timestamp on track 0 advances by +1us
        assertEquals(1001L, coord.enforceMonotonicPts(0, 1000L))
        assertEquals(1002L, coord.enforceMonotonicPts(0, 500L))
        // Track 1 maintains independent monotonic ordering
        assertEquals(900L, coord.enforceMonotonicPts(1, 900L))
    }

    @Test
    fun audioMixSupportsInternalOnlyMicOnlyAndDualWithSoftClip() {
        val count = 8
        val internal = ShortArray(count) { 26000 }
        val mic = ShortArray(count) { 26000 }
        val out = ShortArray(count)
        val stats = FloatArray(4)

        // Internal + Mic with soft clipping prevents overflow wrap-around
        AudioMixMath.mixAndSoftClipKotlin(
            internalBuf = internal,
            hasInt = true,
            internalGain = 1.0f,
            micBuf = mic,
            hasMic = true,
            micGain = 1.0f,
            softClipEnabled = true,
            count = count,
            outBuf = out,
            outStats = stats
        )
        assertTrue(out.all { it > 0 && it <= 32767 })
        assertEquals(1f, stats[3], 0.001f)

        // Mic-only fallback when internal unavailable
        AudioMixMath.mixAndSoftClipKotlin(
            internalBuf = internal,
            hasInt = false,
            internalGain = 1.0f,
            micBuf = mic,
            hasMic = true,
            micGain = 0.8f,
            softClipEnabled = true,
            count = count,
            outBuf = out,
            outStats = stats
        )
        assertEquals(-60f, stats[0], 0.001f)
        assertTrue(stats[1] > -10f)
    }

    @Test
    fun audioMixZeroFillPreventsStaleTailBleed() {
        val micBuf = ShortArray(1024) { 12345 }
        AudioMixMath.zeroFillTail(micBuf, validSamples = 256, targetCount = 1024)
        assertEquals(12345.toShort(), micBuf[255])
        assertEquals(0.toShort(), micBuf[256])
        assertEquals(0.toShort(), micBuf[1023])
    }

    @Test
    fun codecDetectorPrefersHevcThenFallsBackToAvcAndLowerLimits() {
        val hevc60Only = CodecCandidateProfile(
            mimeType = MediaFormat.MIMETYPE_VIDEO_HEVC,
            codecName = "c2.vendor.hevc.encoder",
            isHardwareAccelerated = true,
            supportsSurface = true,
            maxSupportedWidth = 3840,
            maxSupportedHeight = 2160,
            maxFrameRateForTarget = 60,
            sizeSupported = true,
            rateSupported = false
        )
        val avc120 = CodecCandidateProfile(
            mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
            codecName = "c2.vendor.avc.encoder",
            isHardwareAccelerated = true,
            supportsSurface = true,
            maxSupportedWidth = 1920,
            maxSupportedHeight = 1080,
            maxFrameRateForTarget = 120,
            sizeSupported = true,
            rateSupported = true
        )

        val picked120 = CodecDetector.selectFromProfiles(
            profiles = listOf(hevc60Only, avc120),
            preferHevc = true,
            preferHardware = true,
            targetWidth = 1920,
            targetHeight = 1080,
            targetFps = 120
        )
        assertNotNull(picked120)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, picked120!!.mimeType)
        assertEquals(120, picked120.negotiatedFps)
        assertNotNull(picked120.fallbackReason)

        // When target resolution exceeds all encoders, falls back safely to 720p AVC
        val limitedAvc = CodecCandidateProfile(
            mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
            codecName = "c2.sw.avc",
            isHardwareAccelerated = false,
            supportsSurface = true,
            maxSupportedWidth = 1280,
            maxSupportedHeight = 720,
            maxFrameRateForTarget = 60,
            sizeSupported = false,
            rateSupported = false
        )
        val pickedSafe = CodecDetector.selectFromProfiles(
            profiles = listOf(limitedAvc),
            preferHevc = true,
            preferHardware = true,
            targetWidth = 2400,
            targetHeight = 1080,
            targetFps = 90
        )
        assertNotNull(pickedSafe)
        assertEquals(1280, pickedSafe!!.negotiatedWidth)
        assertEquals(720, pickedSafe.negotiatedHeight)
        assertEquals(60, pickedSafe.negotiatedFps)
    }

    @Test
    fun orientationChangeDimensionsStayEvenAndRespectAspect() {
        val (landW, landH) = ConfigMath.resolveDimensions(
            VideoResolution.FHD_1080P,
            OrientationMode.LANDSCAPE,
            1080,
            2400
        )
        assertEquals(1920, landW)
        assertEquals(1080, landH)

        val (portW, portH) = ConfigMath.resolveDimensions(
            VideoResolution.FHD_1080P,
            OrientationMode.PORTRAIT,
            2400,
            1080
        )
        assertEquals(1080, portW)
        assertEquals(1920, portH)
    }

    @Test
    fun longDurationRecordingRemainsOverflowFreeOverThreeHours() {
        val tm = TimestampManager()
        val startNanos = 5_000_000_000_000L
        tm.resetAndStart(startNanos)

        // Pause 10 minutes
        val pauseAt = startNanos + 600_000_000_000L
        tm.pause(pauseAt)
        val resumeAt = pauseAt + 600_000_000_000L
        tm.resume(resumeAt)

        // 3 active hours later (10,800 seconds active + 600s pause)
        val threeHoursPlusPauseNanos = startNanos + (11_400L * 1_000_000_000L)
        val activeMs = tm.activeElapsedMs(threeHoursPlusPauseNanos)
        assertEquals(10_800_000L, activeMs)

        val ptsUs = tm.mapVideoBufferPtsUs(threeHoursPlusPauseNanos / 1_000L)
        assertEquals(10_800_000_000L, ptsUs)

        // Audio sample clock remains aligned at 3-hour mark without 32-bit overflow
        val (curAudioPts, nextAudioPts) = AudioMixMath.advanceSampleClockUs(
            previousPtsUs = ptsUs - 21_333L,
            timelineUs = ptsUs,
            sampleCount = 1024,
            sampleRateHz = 48_000,
            resyncOnPause = false
        )
        assertTrue(curAudioPts > 0L)
        assertTrue(nextAudioPts > curAudioPts)
    }

    @Test
    fun recorderStateBusyGuardsPreventDuplicateSessionStart() {
        val busyPhases = listOf(
            RecorderPhase.REQUESTING_PERMISSION,
            RecorderPhase.PREPARING,
            RecorderPhase.RECORDING,
            RecorderPhase.PAUSED,
            RecorderPhase.STOPPING,
            RecorderPhase.FINALIZING
        )
        busyPhases.forEach { phase ->
            assertTrue(RecorderState(phase = phase).isBusy)
        }
        assertFalse(RecorderState(phase = RecorderPhase.IDLE).isBusy)
        assertFalse(RecorderState(phase = RecorderPhase.COMPLETED).isBusy)
        assertFalse(RecorderState(phase = RecorderPhase.ERROR).isBusy)

        // Bitrate bounds check
        val mbps = ConfigMath.recommendedBitrateMbps(
            VideoResolution.FHD_1080P,
            TargetFps.FPS_120,
            CodecPriority.AVC_ONLY
        )
        assertTrue(mbps in 8..30)
    }
}
