package com.example.rec120.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.recorderDataStore: DataStore<Preferences> by preferencesDataStore(name = "ndrarecorder_config")

enum class SmartPreset(val label: String) {
    SMOOTH("Smooth"),
    BALANCED("Balanced"),
    HIGH("High"),
    ULTRA("Ultra"),
    NATIVE("Native")
}

enum class VideoResolution(val label: String) {
    HD_720P("720p"),
    FHD_1080P("1080p"),
    NATIVE("Native")
}

enum class TargetFps(val fps: Int) {
    FPS_30(30),
    FPS_60(60),
    FPS_90(90),
    FPS_120(120)
}

enum class CodecPriority(val label: String) {
    HEVC_FIRST("HEVC / H.265"),
    AVC_ONLY("AVC / H.264")
}

enum class OrientationMode(val label: String) {
    AUTO("Auto"),
    LANDSCAPE("Landscape"),
    PORTRAIT("Portrait")
}

enum class SampleRateOption(val hz: Int) {
    HZ_44100(44100),
    HZ_48000(48000)
}

enum class AccentStyle(val label: String) {
    STUDIO("Studio Ember"),
    VIVID("Vivid Ember")
}

data class RecorderConfig(
    val preset: SmartPreset = SmartPreset.BALANCED,
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val fps: TargetFps = TargetFps.FPS_60,
    val bitrateMbps: Int = 16,
    val codecPriority: CodecPriority = CodecPriority.HEVC_FIRST,
    val orientation: OrientationMode = OrientationMode.AUTO,
    val internalAudioEnabled: Boolean = true,
    val internalAudioGain: Float = 1.0f,
    val micEnabled: Boolean = true,
    val micGain: Float = 0.9f,
    val micMuted: Boolean = false,
    val sampleRate: SampleRateOption = SampleRateOption.HZ_48000,
    val softClipEnabled: Boolean = true,
    val overlayEnabled: Boolean = true,
    val overlayAutoDim: Boolean = true,
    val overlayOpacity: Float = 0.92f,
    val overlayHideDuringCapture: Boolean = false,
    val thermalWarningEnabled: Boolean = true,
    val preferHardwareEncoder: Boolean = true,
    val performanceMonitoring: Boolean = true,
    val filePrefix: String = "NDRARECORDER",
    val storageWarningThresholdMb: Int = 512,
    val darkTheme: Boolean = true,
    val accentStyle: AccentStyle = AccentStyle.STUDIO,
    val hapticFeedback: Boolean = true,
    val reducedAnimations: Boolean = false
)

object ConfigMath {
    fun recommendedBitrateMbps(
        resolution: VideoResolution,
        fps: TargetFps,
        codec: CodecPriority
    ): Int {
        var base = when (resolution) {
            VideoResolution.HD_720P -> when (fps) {
                TargetFps.FPS_30 -> 8
                TargetFps.FPS_60 -> 10
                TargetFps.FPS_90 -> 13
                TargetFps.FPS_120 -> 16
            }
            VideoResolution.FHD_1080P -> when (fps) {
                TargetFps.FPS_30 -> 12
                TargetFps.FPS_60 -> 16
                TargetFps.FPS_90 -> 22
                TargetFps.FPS_120 -> 26
            }
            VideoResolution.NATIVE -> when (fps) {
                TargetFps.FPS_30 -> 16
                TargetFps.FPS_60 -> 22
                TargetFps.FPS_90 -> 26
                TargetFps.FPS_120 -> 30
            }
        }
        if (codec == CodecPriority.HEVC_FIRST) {
            base = (base * 0.85f).toInt().coerceAtLeast(8)
        }
        return base.coerceIn(8, 30)
    }

    fun resolveDimensions(
        resolution: VideoResolution,
        orientation: OrientationMode,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): Pair<Int, Int> {
        val srcLandscape = screenWidthPx >= screenHeightPx
        val wantLandscape = when (orientation) {
            OrientationMode.AUTO -> srcLandscape
            OrientationMode.LANDSCAPE -> true
            OrientationMode.PORTRAIT -> false
        }

        val (w, h) = when (resolution) {
            VideoResolution.HD_720P -> if (wantLandscape) 1280 to 720 else 720 to 1280
            VideoResolution.FHD_1080P -> if (wantLandscape) 1920 to 1080 else 1080 to 1920
            VideoResolution.NATIVE -> {
                val alignedW = (screenWidthPx / 2) * 2
                val alignedH = (screenHeightPx / 2) * 2
                if (wantLandscape && alignedH > alignedW) alignedH to alignedW
                else if (!wantLandscape && alignedW > alignedH) alignedH to alignedW
                else alignedW to alignedH
            }
        }
        return w.coerceAtLeast(640) to h.coerceAtLeast(480)
    }
}

class ConfigRepository(private val context: Context) {

    private object Keys {
        val PRESET = stringPreferencesKey("preset")
        val RESOLUTION = stringPreferencesKey("resolution")
        val FPS = intPreferencesKey("fps")
        val BITRATE_MBPS = intPreferencesKey("bitrate_mbps")
        val CODEC = stringPreferencesKey("codec_priority")
        val ORIENTATION = stringPreferencesKey("orientation")
        val INTERNAL_AUDIO = booleanPreferencesKey("internal_audio")
        val INTERNAL_GAIN = floatPreferencesKey("internal_gain")
        val MIC_ENABLED = booleanPreferencesKey("mic_enabled")
        val MIC_GAIN = floatPreferencesKey("mic_gain")
        val MIC_MUTED = booleanPreferencesKey("mic_muted")
        val SAMPLE_RATE = intPreferencesKey("sample_rate")
        val SOFT_CLIP = booleanPreferencesKey("soft_clip")
        val OVERLAY_ENABLED = booleanPreferencesKey("overlay_enabled")
        val OVERLAY_AUTODIM = booleanPreferencesKey("overlay_autodim")
        val OVERLAY_OPACITY = floatPreferencesKey("overlay_opacity")
        val OVERLAY_HIDE_CAPTURE = booleanPreferencesKey("overlay_hide_capture")
        val THERMAL_WARNING = booleanPreferencesKey("thermal_warning")
        val PREFER_HW = booleanPreferencesKey("prefer_hw_encoder")
        val PERF_MON = booleanPreferencesKey("performance_monitoring")
        val FILE_PREFIX = stringPreferencesKey("file_prefix")
        val STORAGE_WARN_MB = intPreferencesKey("storage_warn_mb")
        val ACCENT_STYLE = stringPreferencesKey("accent_style")
        val HAPTIC = booleanPreferencesKey("haptic_feedback")
        val REDUCED_ANIM = booleanPreferencesKey("reduced_animations")
    }

    val configFlow: Flow<RecorderConfig> = context.recorderDataStore.data.map { prefs ->
        RecorderConfig(
            preset = runCatching { SmartPreset.valueOf(prefs[Keys.PRESET] ?: "BALANCED") }
                .getOrDefault(SmartPreset.BALANCED),
            resolution = runCatching { VideoResolution.valueOf(prefs[Keys.RESOLUTION] ?: "FHD_1080P") }
                .getOrDefault(VideoResolution.FHD_1080P),
            fps = TargetFps.entries.firstOrNull { it.fps == prefs[Keys.FPS] } ?: TargetFps.FPS_60,
            bitrateMbps = (prefs[Keys.BITRATE_MBPS] ?: 16).coerceIn(8, 30),
            codecPriority = runCatching { CodecPriority.valueOf(prefs[Keys.CODEC] ?: "HEVC_FIRST") }
                .getOrDefault(CodecPriority.HEVC_FIRST),
            orientation = runCatching { OrientationMode.valueOf(prefs[Keys.ORIENTATION] ?: "AUTO") }
                .getOrDefault(OrientationMode.AUTO),
            internalAudioEnabled = prefs[Keys.INTERNAL_AUDIO] ?: true,
            internalAudioGain = (prefs[Keys.INTERNAL_GAIN] ?: 1.0f).coerceIn(0f, 1.5f),
            micEnabled = prefs[Keys.MIC_ENABLED] ?: true,
            micGain = (prefs[Keys.MIC_GAIN] ?: 0.9f).coerceIn(0f, 1.5f),
            micMuted = prefs[Keys.MIC_MUTED] ?: false,
            sampleRate = SampleRateOption.entries.firstOrNull { it.hz == prefs[Keys.SAMPLE_RATE] }
                ?: SampleRateOption.HZ_48000,
            softClipEnabled = prefs[Keys.SOFT_CLIP] ?: true,
            overlayEnabled = prefs[Keys.OVERLAY_ENABLED] ?: true,
            overlayAutoDim = prefs[Keys.OVERLAY_AUTODIM] ?: true,
            overlayOpacity = (prefs[Keys.OVERLAY_OPACITY] ?: 0.92f).coerceIn(0.45f, 1.0f),
            overlayHideDuringCapture = prefs[Keys.OVERLAY_HIDE_CAPTURE] ?: false,
            thermalWarningEnabled = prefs[Keys.THERMAL_WARNING] ?: true,
            preferHardwareEncoder = prefs[Keys.PREFER_HW] ?: true,
            performanceMonitoring = prefs[Keys.PERF_MON] ?: true,
            filePrefix = prefs[Keys.FILE_PREFIX] ?: "NDRARECORDER",
            storageWarningThresholdMb = (prefs[Keys.STORAGE_WARN_MB] ?: 512).coerceIn(128, 4096),
            accentStyle = runCatching { AccentStyle.valueOf(prefs[Keys.ACCENT_STYLE] ?: "STUDIO") }
                .getOrDefault(AccentStyle.STUDIO),
            hapticFeedback = prefs[Keys.HAPTIC] ?: true,
            reducedAnimations = prefs[Keys.REDUCED_ANIM] ?: false
        )
    }

    suspend fun updateConfig(transform: (RecorderConfig) -> RecorderConfig) {
        context.recorderDataStore.edit { prefs ->
            val current = RecorderConfig(
                preset = runCatching { SmartPreset.valueOf(prefs[Keys.PRESET] ?: "BALANCED") }
                    .getOrDefault(SmartPreset.BALANCED),
                resolution = runCatching { VideoResolution.valueOf(prefs[Keys.RESOLUTION] ?: "FHD_1080P") }
                    .getOrDefault(VideoResolution.FHD_1080P),
                fps = TargetFps.entries.firstOrNull { it.fps == prefs[Keys.FPS] } ?: TargetFps.FPS_60,
                bitrateMbps = (prefs[Keys.BITRATE_MBPS] ?: 16).coerceIn(8, 30),
                codecPriority = runCatching { CodecPriority.valueOf(prefs[Keys.CODEC] ?: "HEVC_FIRST") }
                    .getOrDefault(CodecPriority.HEVC_FIRST),
                orientation = runCatching { OrientationMode.valueOf(prefs[Keys.ORIENTATION] ?: "AUTO") }
                    .getOrDefault(OrientationMode.AUTO),
                internalAudioEnabled = prefs[Keys.INTERNAL_AUDIO] ?: true,
                internalAudioGain = (prefs[Keys.INTERNAL_GAIN] ?: 1.0f).coerceIn(0f, 1.5f),
                micEnabled = prefs[Keys.MIC_ENABLED] ?: true,
                micGain = (prefs[Keys.MIC_GAIN] ?: 0.9f).coerceIn(0f, 1.5f),
                micMuted = prefs[Keys.MIC_MUTED] ?: false,
                sampleRate = SampleRateOption.entries.firstOrNull { it.hz == prefs[Keys.SAMPLE_RATE] }
                    ?: SampleRateOption.HZ_48000,
                softClipEnabled = prefs[Keys.SOFT_CLIP] ?: true,
                overlayEnabled = prefs[Keys.OVERLAY_ENABLED] ?: true,
                overlayAutoDim = prefs[Keys.OVERLAY_AUTODIM] ?: true,
                overlayOpacity = (prefs[Keys.OVERLAY_OPACITY] ?: 0.92f).coerceIn(0.45f, 1.0f),
                overlayHideDuringCapture = prefs[Keys.OVERLAY_HIDE_CAPTURE] ?: false,
                thermalWarningEnabled = prefs[Keys.THERMAL_WARNING] ?: true,
                preferHardwareEncoder = prefs[Keys.PREFER_HW] ?: true,
                performanceMonitoring = prefs[Keys.PERF_MON] ?: true,
                filePrefix = prefs[Keys.FILE_PREFIX] ?: "NDRARECORDER",
                storageWarningThresholdMb = (prefs[Keys.STORAGE_WARN_MB] ?: 512).coerceIn(128, 4096),
                accentStyle = runCatching { AccentStyle.valueOf(prefs[Keys.ACCENT_STYLE] ?: "STUDIO") }
                    .getOrDefault(AccentStyle.STUDIO),
                hapticFeedback = prefs[Keys.HAPTIC] ?: true,
                reducedAnimations = prefs[Keys.REDUCED_ANIM] ?: false
            )
            val updated = transform(current)
            prefs[Keys.PRESET] = updated.preset.name
            prefs[Keys.RESOLUTION] = updated.resolution.name
            prefs[Keys.FPS] = updated.fps.fps
            prefs[Keys.BITRATE_MBPS] = updated.bitrateMbps.coerceIn(8, 30)
            prefs[Keys.CODEC] = updated.codecPriority.name
            prefs[Keys.ORIENTATION] = updated.orientation.name
            prefs[Keys.INTERNAL_AUDIO] = updated.internalAudioEnabled
            prefs[Keys.INTERNAL_GAIN] = updated.internalAudioGain
            prefs[Keys.MIC_ENABLED] = updated.micEnabled
            prefs[Keys.MIC_GAIN] = updated.micGain
            prefs[Keys.MIC_MUTED] = updated.micMuted
            prefs[Keys.SAMPLE_RATE] = updated.sampleRate.hz
            prefs[Keys.SOFT_CLIP] = updated.softClipEnabled
            prefs[Keys.OVERLAY_ENABLED] = updated.overlayEnabled
            prefs[Keys.OVERLAY_AUTODIM] = updated.overlayAutoDim
            prefs[Keys.OVERLAY_OPACITY] = updated.overlayOpacity
            prefs[Keys.OVERLAY_HIDE_CAPTURE] = updated.overlayHideDuringCapture
            prefs[Keys.THERMAL_WARNING] = updated.thermalWarningEnabled
            prefs[Keys.PREFER_HW] = updated.preferHardwareEncoder
            prefs[Keys.PERF_MON] = updated.performanceMonitoring
            prefs[Keys.FILE_PREFIX] = updated.filePrefix
            prefs[Keys.STORAGE_WARN_MB] = updated.storageWarningThresholdMb
            prefs[Keys.ACCENT_STYLE] = updated.accentStyle.name
            prefs[Keys.HAPTIC] = updated.hapticFeedback
            prefs[Keys.REDUCED_ANIM] = updated.reducedAnimations
        }
    }
}
