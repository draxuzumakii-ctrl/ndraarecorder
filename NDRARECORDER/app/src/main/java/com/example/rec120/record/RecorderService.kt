package com.example.rec120.record

import android.Manifest
import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.rec120.data.AppError
import com.example.rec120.data.CodecPriority
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.ConfigRepository
import com.example.rec120.data.RecorderConfig
import com.example.rec120.data.RecordingRepository
import com.example.rec120.device.CodecCapabilityResult
import com.example.rec120.device.CodecDetector
import com.example.rec120.device.DeviceCapabilities
import com.example.rec120.notification.RecordingNotification
import com.example.rec120.overlay.OverlayController
import com.example.rec120.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class RecorderService : Service() {

    companion object {
        const val ACTION_START = "com.example.rec120.action.START"
        const val ACTION_STOP = "com.example.rec120.action.STOP"
        const val ACTION_PAUSE = "com.example.rec120.action.PAUSE"
        const val ACTION_RESUME = "com.example.rec120.action.RESUME"
        const val ACTION_TOGGLE_MUTE = "com.example.rec120.action.TOGGLE_MUTE"
        const val ACTION_BOOKMARK = "com.example.rec120.action.BOOKMARK"
        const val ACTION_HIDE_OVERLAY = "com.example.rec120.action.HIDE_OVERLAY"
        const val ACTION_SHOW_OVERLAY = "com.example.rec120.action.SHOW_OVERLAY"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_WANT_AUDIO = "extra_want_audio"

        private const val CRITICAL_FREE_STORAGE_BYTES = 64L * 1024L * 1024L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Dedicated scope for MP4 finalization so onDestroy() never aborts in-flight MediaMuxer/MediaStore save
    private val finalizationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var configRepo: ConfigRepository
    private lateinit var recordingRepo: RecordingRepository
    private lateinit var storageManager: StorageManager
    private lateinit var notificationHelper: RecordingNotification
    private lateinit var overlayController: OverlayController

    private val timestampManager = TimestampManager()
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoEncoder: VideoEncoder? = null
    private var audioEngine: AudioEngine? = null
    private var mp4Sink: Mp4Sink? = null
    private var tempOutputFile: File? = null
    private var currentConfig: RecorderConfig = RecorderConfig()

    private var timerJob: Job? = null
    private var configSyncJob: Job? = null
    private val sessionActive = AtomicBoolean(false)
    private val stopInitiated = AtomicBoolean(false)
    private val finalizing = AtomicBoolean(false)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (sessionActive.get()) {
                stopAndFinalizeSession()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        configRepo = ConfigRepository(applicationContext)
        recordingRepo = RecordingRepository(applicationContext)
        storageManager = StorageManager(applicationContext)
        notificationHelper = RecordingNotification(applicationContext)
        overlayController = OverlayController(
            context = applicationContext,
            onStop = { sendServiceAction(ACTION_STOP) },
            onPauseResume = {
                val isPaused = RecordingController.state.value.phase == RecorderPhase.PAUSED
                sendServiceAction(if (isPaused) ACTION_RESUME else ACTION_PAUSE)
            },
            onToggleMute = { sendServiceAction(ACTION_TOGGLE_MUTE) },
            onBookmark = { sendServiceAction(ACTION_BOOKMARK) },
            onHide = { sendServiceAction(ACTION_HIDE_OVERLAY) }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val incomingIntent = intent ?: return START_NOT_STICKY
        when (incomingIntent.action) {
            ACTION_START -> {
                if (sessionActive.get() || finalizing.get()) {
                    return START_NOT_STICKY
                }
                val resultCode = incomingIntent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    incomingIntent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    incomingIntent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val wantAudioExtra = incomingIntent.getBooleanExtra(EXTRA_WANT_AUDIO, true)
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val hasAudioPerm = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    startForegroundCompat(includeMic = wantAudioExtra && hasAudioPerm)
                    stopInitiated.set(false)
                    sessionActive.set(true)
                    serviceScope.launch { startRecordingSession(resultCode, data, hasAudioPerm) }
                } else {
                    RecordingController.reportError(
                        AppError(
                            code = "PROJECTION_DENIED",
                            title = "Izin MediaProjection Ditolak",
                            message = "Izin rekam layar diperlukan untuk memulai sesi.",
                            technicalDetail = "resultCode=$resultCode, dataNull=${data == null}",
                            recoverySuggestion = "Tekan Record dan pilih Izinkan pada dialog sistem."
                        )
                    )
                    stopSelf()
                }
            }
            ACTION_STOP -> stopAndFinalizeSession()
            ACTION_PAUSE -> pauseSession()
            ACTION_RESUME -> resumeSession()
            ACTION_TOGGLE_MUTE -> toggleMicMute()
            ACTION_BOOKMARK -> addBookmark()
            ACTION_HIDE_OVERLAY -> {
                overlayController.hide()
                RecordingController.updateState { it.copy(overlayHidden = true) }
            }
            ACTION_SHOW_OVERLAY -> {
                if (sessionActive.get() && currentConfig.overlayEnabled) {
                    overlayController.show(currentConfig)
                    RecordingController.updateState { it.copy(overlayHidden = false) }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (sessionActive.get()) {
            mainHandler.post { overlayController.onScreenBoundsChanged() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        if (sessionActive.get()) {
            stopAndFinalizeSession()
        }
        overlayController.hide()
        // Cancel polling jobs, but intentionally keep finalizationScope alive so MP4 stop/publish finishes safely
        serviceScope.cancel()
    }

    private fun startForegroundCompat(includeMic: Boolean) {
        val notification = notificationHelper.buildNotification(
            phase = RecorderPhase.PREPARING,
            elapsedMs = 0L,
            micMuted = false,
            bookmarkCount = 0
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && includeMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            startForeground(RecordingNotification.NOTIFICATION_ID, notification, type)
        } else {
            startForeground(RecordingNotification.NOTIFICATION_ID, notification)
        }
    }

    private suspend fun startRecordingSession(
        resultCode: Int,
        data: Intent,
        hasAudioPermission: Boolean
    ) {
        RecordingController.updateState {
            it.copy(
                phase = RecorderPhase.PREPARING,
                elapsedMs = 0L,
                bookmarks = emptyList(),
                error = null
            )
        }

        try {
            currentConfig = configRepo.configFlow.first()
            val caps = DeviceCapabilities(applicationContext).inspect()

            if (!storageManager.hasEnoughSpace(currentConfig.storageWarningThresholdMb)) {
                throw IllegalStateException(
                    "Ruang penyimpanan kurang dari ambang minimum ${currentConfig.storageWarningThresholdMb} MB."
                )
            }

            val projMgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projMgr.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection tidak tersedia.")
            projection.registerCallback(projectionCallback, mainHandler)
            mediaProjection = projection

            val (requestedW, requestedH) = ConfigMath.resolveDimensions(
                currentConfig.resolution,
                currentConfig.orientation,
                caps.screenWidthPx,
                caps.screenHeightPx
            )
            val requestedFps = currentConfig.fps.fps
            val requestedBitrateBps = currentConfig.bitrateMbps * 1_000_000

            val detector = CodecDetector()
            var selectedCodec = detector.detectBestVideoEncoder(
                preferHevc = currentConfig.codecPriority == CodecPriority.HEVC_FIRST,
                preferHardware = currentConfig.preferHardwareEncoder,
                targetWidth = requestedW,
                targetHeight = requestedH,
                targetFps = requestedFps
            ) ?: throw IllegalStateException("Tidak ditemukan encoder video Surface yang kompatibel.")

            val wantAudio = (currentConfig.internalAudioEnabled || currentConfig.micEnabled) && hasAudioPermission
            val expectedTracks = if (wantAudio) 2 else 1

            val tempFile = storageManager.createTempRecordingFile(currentConfig.filePrefix)
            tempOutputFile = tempFile
            val sink = Mp4Sink(
                outputFile = tempFile,
                initialExpectedTracks = expectedTracks,
                onMuxerError = { err ->
                    RecordingController.reportError(
                        AppError(
                            code = "MUXER_WRITE_ERROR",
                            title = "Penulisan Video Terganggu",
                            message = "Gagal menulis sampel ke MP4 (kemungkinan penyimpanan penuh).",
                            technicalDetail = err.message ?: err.javaClass.simpleName,
                            recoverySuggestion = "Kosongkan ruang penyimpanan perangkat sebelum merekam ulang."
                        )
                    )
                    stopAndFinalizeSession()
                }
            )
            mp4Sink = sink

            timestampManager.resetAndStart()

            // Prepare VideoEncoder with runtime fallback to AVC/H.264 if HEVC/high-FPS configure throws
            val (vEncoder, surface, finalCodec) = prepareEncoderWithFallback(
                detector = detector,
                initialCodec = selectedCodec,
                requestedBitrateBps = requestedBitrateBps,
                sink = sink
            )
            videoEncoder = vEncoder

            val activeW = finalCodec.negotiatedWidth
            val activeH = finalCodec.negotiatedHeight
            val activeFps = finalCodec.negotiatedFps

            val densityDpi = resources.displayMetrics.densityDpi
            virtualDisplay = projection.createVirtualDisplay(
                "NDRARECORDER_Display",
                activeW,
                activeH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                mainHandler
            )

            vEncoder.start()

            var initialAudioStatus = if (!hasAudioPermission && (currentConfig.internalAudioEnabled || currentConfig.micEnabled)) {
                "Video Only (No Audio Perm)"
            } else {
                "Video Only"
            }

            if (wantAudio) {
                val aEngine = AudioEngine(
                    sampleRateHz = currentConfig.sampleRate.hz,
                    enableInternalAudio = currentConfig.internalAudioEnabled,
                    enableMic = currentConfig.micEnabled,
                    mp4Sink = sink,
                    timestampManager = timestampManager,
                    onTelemetry = { telemetry ->
                        RecordingController.updateState { it.copy(audioTelemetry = telemetry) }
                    },
                    onError = { err ->
                        sink.markTrackUnavailable()
                        RecordingController.updateState { st ->
                            st.copy(
                                audioTelemetry = st.audioTelemetry.copy(
                                    audioStatusLabel = "Audio Fallback (Video Only)"
                                ),
                                performance = st.performance.copy(
                                    encodingStatus = "Audio Fallback: ${err.message ?: "Video Only"}"
                                )
                            )
                        }
                    }
                )
                aEngine.updateParameters(
                    internalGain = currentConfig.internalAudioGain,
                    micGain = currentConfig.micGain,
                    micMuted = currentConfig.micMuted,
                    softClipEnabled = currentConfig.softClipEnabled
                )
                val audioStarted = aEngine.prepareAndStart(projection, hasRecordAudioPermission = true)
                if (audioStarted) {
                    audioEngine = aEngine
                    initialAudioStatus = RecordingController.state.value.audioTelemetry.audioStatusLabel
                } else {
                    // Prevents MediaMuxer from stalling waiting for track 2
                    sink.markTrackUnavailable()
                    initialAudioStatus = "Video Only (Audio Unavailable)"
                }
            }

            RecordingController.updateState {
                it.copy(
                    phase = RecorderPhase.RECORDING,
                    micMuted = currentConfig.micMuted,
                    overlayHidden = currentConfig.overlayHideDuringCapture,
                    audioTelemetry = it.audioTelemetry.copy(audioStatusLabel = initialAudioStatus),
                    performance = PerformanceTelemetry(
                        targetFps = activeFps,
                        actualFps = 0, // Populated strictly from real encoded frames via VideoEncoder
                        droppedFrames = 0,
                        totalEncodedFrames = 0L,
                        encodingStatus = "Encoding Active",
                        codecUsed = if (finalCodec.mimeType.contains("hevc", true)) "HEVC / H.265" else "AVC / H.264",
                        width = activeW,
                        height = activeH,
                        fallbackNotice = finalCodec.fallbackReason
                    )
                )
            }

            if (currentConfig.overlayEnabled && !currentConfig.overlayHideDuringCapture) {
                mainHandler.post { overlayController.show(currentConfig) }
            }

            startTimerLoop()
            startLiveConfigSync()
        } catch (t: Throwable) {
            releaseAllMediaResources()
            mp4Sink?.stopAndRelease()
            mp4Sink = null
            tempOutputFile?.let { f -> if (f.exists() && f.length() == 0L) f.delete() }
            tempOutputFile = null
            sessionActive.set(false)
            RecordingController.reportError(
                AppError(
                    code = "PREPARE_FAILED",
                    title = "Gagal Memulai Perekaman",
                    message = t.message ?: "Inisialisasi pipeline perekaman gagal.",
                    technicalDetail = t.stackTraceToString().take(320),
                    recoverySuggestion = "Periksa izin audio/penyimpanan dan coba preset Balanced."
                )
            )
            stopSelf()
        }
    }

    private fun prepareEncoderWithFallback(
        detector: CodecDetector,
        initialCodec: CodecCapabilityResult,
        requestedBitrateBps: Int,
        sink: Mp4Sink
    ): Triple<VideoEncoder, android.view.Surface, CodecCapabilityResult> {
        fun buildEncoder(cap: CodecCapabilityResult): VideoEncoder {
            return VideoEncoder(
                codecCapability = cap,
                width = cap.negotiatedWidth,
                height = cap.negotiatedHeight,
                targetFps = cap.negotiatedFps,
                bitrateBps = requestedBitrateBps,
                mp4Sink = sink,
                timestampManager = timestampManager,
                onStatsUpdate = { actualFps, dropped, totalFrames ->
                    RecordingController.updateState { st ->
                        st.copy(
                            performance = st.performance.copy(
                                actualFps = actualFps,
                                droppedFrames = dropped,
                                totalEncodedFrames = totalFrames,
                                encodingStatus = if (st.phase == RecorderPhase.PAUSED) "Paused" else "Encoding Active"
                            )
                        )
                    }
                },
                onEncoderError = { err ->
                    RecordingController.reportError(
                        AppError(
                            code = "ENCODER_ERROR",
                            title = "Error Video Encoder",
                            message = "Encoder mengalami gangguan saat memproses frame.",
                            technicalDetail = err.message ?: err.javaClass.simpleName,
                            recoverySuggestion = "Coba turunkan resolusi atau ganti ke codec AVC/H.264."
                        )
                    )
                    stopAndFinalizeSession()
                }
            )
        }

        val firstEncoder = buildEncoder(initialCodec)
        return try {
            val surface = firstEncoder.prepare()
            Triple(firstEncoder, surface, initialCodec)
        } catch (primaryErr: Throwable) {
            val fallbackCap = detector.detectFallbackAvcEncoder(
                targetWidth = minOf(initialCodec.negotiatedWidth, 1920),
                targetHeight = minOf(initialCodec.negotiatedHeight, 1080),
                targetFps = minOf(initialCodec.negotiatedFps, 60),
                preferHardware = currentConfig.preferHardwareEncoder
            )?.copy(
                fallbackReason = "Encoder utama (${initialCodec.codecName}) gagal dikonfigurasi; fallback otomatis ke H.264."
            ) ?: throw primaryErr

            val fallbackEncoder = buildEncoder(fallbackCap)
            val fallbackSurface = fallbackEncoder.prepare()
            Triple(fallbackEncoder, fallbackSurface, fallbackCap)
        }
    }

    private fun pauseSession() {
        if (!sessionActive.get() || RecordingController.state.value.phase != RecorderPhase.RECORDING) return
        timestampManager.pause()
        videoEncoder?.setPaused(true)
        RecordingController.updateState {
            it.copy(
                phase = RecorderPhase.PAUSED,
                performance = it.performance.copy(encodingStatus = "Paused")
            )
        }
        refreshNotification()
    }

    private fun resumeSession() {
        if (!sessionActive.get() || RecordingController.state.value.phase != RecorderPhase.PAUSED) return
        timestampManager.resume()
        videoEncoder?.setPaused(false)
        RecordingController.updateState {
            it.copy(
                phase = RecorderPhase.RECORDING,
                performance = it.performance.copy(encodingStatus = "Encoding Active")
            )
        }
        refreshNotification()
    }

    private fun toggleMicMute() {
        val nextMuted = !RecordingController.state.value.micMuted
        audioEngine?.updateParameters(
            internalGain = currentConfig.internalAudioGain,
            micGain = currentConfig.micGain,
            micMuted = nextMuted,
            softClipEnabled = currentConfig.softClipEnabled
        )
        RecordingController.updateState { it.copy(micMuted = nextMuted) }
        refreshNotification()
    }

    private fun addBookmark() {
        if (!sessionActive.get()) return
        val relMs = timestampManager.activeElapsedMs()
        val existing = RecordingController.state.value.bookmarks
        val nextIndex = existing.size + 1
        val item = com.example.rec120.data.BookmarkMetadata(
            id = "bm_${System.currentTimeMillis()}_$nextIndex",
            relativeMs = relMs,
            wallClockMillis = System.currentTimeMillis(),
            label = "Highlight $nextIndex"
        )
        RecordingController.updateState { it.copy(bookmarks = it.bookmarks + item) }
        refreshNotification()
    }

    private fun stopAndFinalizeSession() {
        if (!stopInitiated.compareAndSet(false, true)) {
            if (!sessionActive.get() && !finalizing.get()) {
                stopSelf()
            }
            return
        }
        if (!sessionActive.compareAndSet(true, false)) {
            if (!finalizing.get()) {
                stopSelf()
            }
            return
        }

        finalizing.set(true)
        timerJob?.cancel()
        configSyncJob?.cancel()

        RecordingController.updateState {
            it.copy(
                phase = RecorderPhase.STOPPING,
                performance = it.performance.copy(encodingStatus = "Stopping pipeline")
            )
        }
        mainHandler.post { overlayController.hide() }

        finalizationScope.launch {
            try {
                RecordingController.updateState {
                    it.copy(
                        phase = RecorderPhase.FINALIZING,
                        performance = it.performance.copy(encodingStatus = "Finalizing MP4")
                    )
                }

                val tempFile = tempOutputFile
                val bookmarksSnapshot = RecordingController.state.value.bookmarks

                releaseAllMediaResources()

                val muxedOk = mp4Sink?.stopAndRelease() ?: false
                mp4Sink = null

                if (muxedOk && tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
                    val finalName = storageManager.publishTempMp4ToMediaStore(tempFile)
                    if (finalName != null) {
                        recordingRepo.saveBookmarksForName(finalName, bookmarksSnapshot)
                        RecordingController.updateState {
                            it.copy(
                                phase = RecorderPhase.COMPLETED,
                                lastCompletedFileName = finalName,
                                performance = it.performance.copy(encodingStatus = "Saved to Gallery")
                            )
                        }
                    } else {
                        RecordingController.reportError(
                            AppError(
                                code = "MEDIASTORE_PUBLISH_FAILED",
                                title = "Gagal Menyimpan ke MediaStore",
                                message = "File rekaman sementara tidak dapat dipublikasikan ke Galeri.",
                                technicalDetail = "tempFile=${tempFile.absolutePath}",
                                recoverySuggestion = "Gunakan fitur Pemulihan Sesi di Settings untuk meninjau file sementara."
                            )
                        )
                    }
                } else {
                    if (tempFile != null && tempFile.exists() && tempFile.length() == 0L) {
                        tempFile.delete()
                    }
                    if (RecordingController.state.value.error == null) {
                        RecordingController.reportError(
                            AppError(
                                code = "MUXER_FINALIZE_FAILED",
                                title = "Finalisasi MP4 Gagal",
                                message = "MediaMuxer gagal menutup kontainer MP4 secara utuh; file rusak tidak dipublikasikan.",
                                technicalDetail = "muxedOk=$muxedOk, fileSize=${tempFile?.length() ?: 0}",
                                recoverySuggestion = "Periksa kapasitas penyimpanan dan ulangi perekaman."
                            )
                        )
                    }
                }
            } finally {
                tempOutputFile = null
                finalizing.set(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun releaseAllMediaResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { videoEncoder?.stopAndRelease() }
        videoEncoder = null
        runCatching { audioEngine?.stopAndRelease() }
        audioEngine = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
    }

    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            var tick = 0
            while (isActive && sessionActive.get()) {
                val elapsed = timestampManager.activeElapsedMs()
                RecordingController.updateState { it.copy(elapsedMs = elapsed) }
                refreshNotification()
                tick++
                if (tick % 10 == 0) {
                    val freeBytes = runCatching { storageManager.availableStorageBytes() }
                        .getOrDefault(Long.MAX_VALUE)
                    if (freeBytes < CRITICAL_FREE_STORAGE_BYTES) {
                        RecordingController.updateState { st ->
                            st.copy(
                                performance = st.performance.copy(
                                    fallbackNotice = "Penyimpanan hampir habis (<64 MB); rekaman dihentikan aman untuk menyelamatkan MP4."
                                )
                            )
                        }
                        stopAndFinalizeSession()
                        break
                    }
                }
                delay(500L)
            }
        }
    }

    private fun startLiveConfigSync() {
        configSyncJob?.cancel()
        configSyncJob = serviceScope.launch {
            configRepo.configFlow.collect { latest ->
                currentConfig = latest
                audioEngine?.updateParameters(
                    internalGain = latest.internalAudioGain,
                    micGain = latest.micGain,
                    micMuted = RecordingController.state.value.micMuted,
                    softClipEnabled = latest.softClipEnabled
                )
            }
        }
    }

    private fun refreshNotification() {
        val state = RecordingController.state.value
        val notification = notificationHelper.buildNotification(
            phase = state.phase,
            elapsedMs = state.elapsedMs,
            micMuted = state.micMuted,
            bookmarkCount = state.bookmarks.size
        )
        notificationHelper.notifyUpdate(notification)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(applicationContext, RecorderService::class.java).apply {
            this.action = action
        }
        runCatching { startService(intent) }
    }
}
