package com.example.rec120.device

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaFormat
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import com.example.rec120.data.CodecPriority
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.SmartPreset
import com.example.rec120.data.TargetFps
import com.example.rec120.data.VideoResolution

data class PresetEvaluation(
    val preset: SmartPreset,
    val resolution: VideoResolution,
    val fps: TargetFps,
    val recommendedBitrateMbps: Int,
    val supported: Boolean,
    val advisoryReason: String?,
    val fallbackSuggestion: String?
)

data class DeviceCapabilityReport(
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val currentRefreshHz: Int,
    val maxDisplayRefreshHz: Int,
    val hevcSupported: Boolean,
    val avcSupported: Boolean,
    val hevcDetails: CodecCapabilityResult?,
    val avcDetails: CodecCapabilityResult?,
    val internalAudioSupported: Boolean,
    val availableStorageBytes: Long,
    val totalStorageBytes: Long,
    val presetEvaluations: Map<SmartPreset, PresetEvaluation>
)

class DeviceCapabilities(private val context: Context) {

    private val codecDetector = CodecDetector()

    fun inspect(): DeviceCapabilityReport {
        val (screenW, screenH) = readScreenResolution()
        val (currentHz, maxHz) = readDisplayRefreshRates()

        val hevc = codecDetector.inspectCodec(
            MediaFormat.MIMETYPE_VIDEO_HEVC,
            width = if (screenW >= screenH) 1920 else 1080,
            height = if (screenW >= screenH) 1080 else 1920
        )
        val avc = codecDetector.inspectCodec(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            width = if (screenW >= screenH) 1920 else 1080,
            height = if (screenW >= screenH) 1080 else 1920
        )
        val best1080Fps = maxOf(hevc?.maxFrameRateAt1080p ?: 0, avc?.maxFrameRateAt1080p ?: 60)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val availableBytes = statFs.availableBytes
        val totalBytes = statFs.totalBytes

        val codecPref = if (hevc != null) CodecPriority.HEVC_FIRST else CodecPriority.AVC_ONLY

        val smooth = evaluatePreset(
            SmartPreset.SMOOTH,
            VideoResolution.HD_720P,
            TargetFps.FPS_60,
            maxHz,
            best1080Fps,
            codecPref
        )
        val balanced = evaluatePreset(
            SmartPreset.BALANCED,
            VideoResolution.FHD_1080P,
            TargetFps.FPS_60,
            maxHz,
            best1080Fps,
            codecPref
        )
        val high = evaluatePreset(
            SmartPreset.HIGH,
            VideoResolution.FHD_1080P,
            TargetFps.FPS_90,
            maxHz,
            best1080Fps,
            codecPref
        )
        val ultra = evaluatePreset(
            SmartPreset.ULTRA,
            VideoResolution.FHD_1080P,
            TargetFps.FPS_120,
            maxHz,
            best1080Fps,
            codecPref
        )

        val nativeFps = when {
            maxHz >= 115 && best1080Fps >= 115 -> TargetFps.FPS_120
            maxHz >= 85 && best1080Fps >= 85 -> TargetFps.FPS_90
            else -> TargetFps.FPS_60
        }
        val nativeEval = evaluatePreset(
            SmartPreset.NATIVE,
            VideoResolution.NATIVE,
            nativeFps,
            maxHz,
            best1080Fps,
            codecPref
        )

        return DeviceCapabilityReport(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            apiLevel = Build.VERSION.SDK_INT,
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            currentRefreshHz = currentHz,
            maxDisplayRefreshHz = maxHz,
            hevcSupported = hevc != null,
            avcSupported = avc != null,
            hevcDetails = hevc,
            avcDetails = avc,
            internalAudioSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
            availableStorageBytes = availableBytes,
            totalStorageBytes = totalBytes,
            presetEvaluations = mapOf(
                SmartPreset.SMOOTH to smooth,
                SmartPreset.BALANCED to balanced,
                SmartPreset.HIGH to high,
                SmartPreset.ULTRA to ultra,
                SmartPreset.NATIVE to nativeEval
            )
        )
    }

    private fun evaluatePreset(
        preset: SmartPreset,
        resolution: VideoResolution,
        fps: TargetFps,
        maxDisplayHz: Int,
        maxEncoderFps: Int,
        codecPref: CodecPriority
    ): PresetEvaluation {
        val bitrate = ConfigMath.recommendedBitrateMbps(resolution, fps, codecPref)
        val displayOk = maxDisplayHz >= (fps.fps - 5)
        val encoderOk = maxEncoderFps >= (fps.fps - 5)
        val supported = displayOk && encoderOk

        val reason = when {
            !displayOk -> "Layar perangkat mendukung hingga $maxDisplayHz Hz; target ${fps.fps} FPS tidak dapat dicapai."
            !encoderOk -> "Encoder hardware melaporkan batas ~$maxEncoderFps FPS pada 1080p."
            else -> null
        }

        val fallback = if (!supported) {
            val realisticFps = minOf(maxDisplayHz, maxEncoderFps).let {
                when {
                    it >= 85 -> "90 FPS"
                    it >= 55 -> "60 FPS"
                    else -> "30 FPS"
                }
            }
            "Gunakan Balanced 1080p 60 FPS atau sesuaikan ke $realisticFps."
        } else null

        return PresetEvaluation(
            preset = preset,
            resolution = resolution,
            fps = fps,
            recommendedBitrateMbps = bitrate,
            supported = supported,
            advisoryReason = reason,
            fallbackSuggestion = fallback
        )
    }

    private fun readScreenResolution(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun readDisplayRefreshRates(): Pair<Int, Int> {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display: Display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60 to 60
        val currentHz = display.refreshRate.toInt().coerceAtLeast(30)
        val maxHz = display.supportedModes.maxOfOrNull { it.refreshRate.toInt() } ?: currentHz
        return currentHz to maxOf(currentHz, maxHz)
    }
}
