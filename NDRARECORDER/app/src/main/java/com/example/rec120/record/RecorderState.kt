package com.example.rec120.record

import com.example.rec120.data.AppError
import com.example.rec120.data.BookmarkMetadata

enum class RecorderPhase {
    IDLE,
    REQUESTING_PERMISSION,
    PREPARING,
    RECORDING,
    PAUSED,
    STOPPING,
    FINALIZING,
    COMPLETED,
    ERROR
}

data class AudioTelemetry(
    val internalRmsDb: Float = -60f,
    val micRmsDb: Float = -60f,
    val masterPeakDb: Float = -60f,
    val limiterEngaged: Boolean = false,
    val internalCaptureAvailable: Boolean = true,
    val micCaptureAvailable: Boolean = true,
    val audioStatusLabel: String = "Standby"
)

data class PerformanceTelemetry(
    val targetFps: Int = 60,
    val actualFps: Int = 0,
    val droppedFrames: Int = 0,
    val totalEncodedFrames: Long = 0L,
    val encodingStatus: String = "Standby",
    val codecUsed: String = "HEVC / AVC",
    val width: Int = 1920,
    val height: Int = 1080,
    val fallbackNotice: String? = null
)

data class RecorderState(
    val phase: RecorderPhase = RecorderPhase.IDLE,
    val elapsedMs: Long = 0L,
    val micMuted: Boolean = false,
    val bookmarks: List<BookmarkMetadata> = emptyList(),
    val audioTelemetry: AudioTelemetry = AudioTelemetry(),
    val performance: PerformanceTelemetry = PerformanceTelemetry(),
    val overlayHidden: Boolean = false,
    val lastCompletedFileName: String? = null,
    val error: AppError? = null
) {
    val isActive: Boolean
        get() = phase == RecorderPhase.RECORDING || phase == RecorderPhase.PAUSED

    val isBusy: Boolean
        get() = phase == RecorderPhase.REQUESTING_PERMISSION ||
            phase == RecorderPhase.PREPARING ||
            phase == RecorderPhase.RECORDING ||
            phase == RecorderPhase.PAUSED ||
            phase == RecorderPhase.STOPPING ||
            phase == RecorderPhase.FINALIZING
}
