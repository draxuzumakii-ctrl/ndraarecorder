package com.example.rec120

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.rec120.data.ConfigRepository
import com.example.rec120.data.RecorderConfig
import com.example.rec120.data.RecordingFile
import com.example.rec120.data.RecordingRepository
import com.example.rec120.data.RecoveryCandidate
import com.example.rec120.device.DeviceCapabilities
import com.example.rec120.device.DeviceCapabilityReport
import com.example.rec120.device.ThermalMonitor
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecordingController
import com.example.rec120.storage.RecordingRecovery
import com.example.rec120.ui.NdraRecorderApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var configRepo: ConfigRepository
    private lateinit var recordingRepo: RecordingRepository
    private lateinit var recoveryManager: RecordingRecovery
    private lateinit var thermalMonitor: ThermalMonitor

    private var capabilitiesState by mutableStateOf<DeviceCapabilityReport?>(null)
    private var recordingsState by mutableStateOf<List<RecordingFile>>(emptyList())
    private var recoveryState by mutableStateOf<List<RecoveryCandidate>>(emptyList())
    private var hasPromptedOverlayThisSession = false
    private var pendingWantAudio = true

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            RecordingController.startRecording(
                applicationContext,
                result.resultCode,
                result.data!!,
                wantAudio = pendingWantAudio
            )
        } else {
            RecordingController.updateState { it.copy(phase = RecorderPhase.IDLE) }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        requestOverlayIfNeededThenProjection()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configRepo = ConfigRepository(applicationContext)
        recordingRepo = RecordingRepository(applicationContext)
        recoveryManager = RecordingRecovery(applicationContext)
        thermalMonitor = ThermalMonitor(applicationContext).apply { start() }

        refreshDiagnosticsAndFiles()

        setContent {
            val config by configRepo.configFlow.collectAsState(initial = RecorderConfig())
            val recState by RecordingController.state.collectAsState()
            val thermal by thermalMonitor.status.collectAsState()

            NdraRecorderApp(
                config = config,
                recorderState = recState,
                capabilities = capabilitiesState,
                thermal = thermal,
                recordings = recordingsState,
                recoveryCandidates = recoveryState,
                repository = recordingRepo,
                onStartRecord = { beginPermissionAndProjectionFlow() },
                onStopRecord = { RecordingController.stopRecording(applicationContext) },
                onPauseResume = {
                    if (recState.phase == RecorderPhase.PAUSED) {
                        RecordingController.resumeRecording(applicationContext)
                    } else {
                        RecordingController.pauseRecording(applicationContext)
                    }
                },
                onAddBookmark = { RecordingController.addBookmark(applicationContext) },
                onToggleMicMute = { RecordingController.toggleMicMute(applicationContext) },
                onShowOverlay = { RecordingController.showOverlay(applicationContext) },
                onUpdateConfig = { transform ->
                    lifecycleScope.launch { configRepo.updateConfig(transform) }
                },
                onDismissError = { RecordingController.clearError() },
                onRefreshGallery = { refreshDiagnosticsAndFiles() },
                onRecoverCandidate = { cand ->
                    lifecycleScope.launch {
                        recoveryManager.exportPlayableCandidate(cand)
                        refreshDiagnosticsAndFiles()
                    }
                },
                onDiscardCandidate = { cand ->
                    lifecycleScope.launch {
                        recoveryManager.discardCandidate(cand)
                        refreshDiagnosticsAndFiles()
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDiagnosticsAndFiles()
    }

    override fun onDestroy() {
        super.onDestroy()
        thermalMonitor.stop()
    }

    private fun refreshDiagnosticsAndFiles() {
        lifecycleScope.launch(Dispatchers.IO) {
            val caps = DeviceCapabilities(applicationContext).inspect()
            val vids = recordingRepo.loadRecordings()
            val rec = recoveryManager.scanUnfinalizedSessions()
            capabilitiesState = caps
            recordingsState = vids
            recoveryState = rec
        }
    }

    private fun beginPermissionAndProjectionFlow() {
        if (RecordingController.state.value.isBusy) return
        lifecycleScope.launch {
            val cfg = configRepo.configFlow.first()
            pendingWantAudio = cfg.internalAudioEnabled || cfg.micEnabled
            val needed = mutableListOf<String>()
            if (pendingWantAudio &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_MEDIA_VIDEO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.READ_MEDIA_VIDEO)
            }

            if (needed.isNotEmpty()) {
                permissionLauncher.launch(needed.toTypedArray())
            } else {
                requestOverlayIfNeededThenProjection()
            }
        }
    }

    private fun requestOverlayIfNeededThenProjection() {
        lifecycleScope.launch {
            val cfg = configRepo.configFlow.first()
            if (cfg.overlayEnabled &&
                !hasPromptedOverlayThisSession &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                !Settings.canDrawOverlays(this@MainActivity)
            ) {
                hasPromptedOverlayThisSession = true
                val overlayIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                runCatching { startActivity(overlayIntent) }
            }
            val projMgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            RecordingController.updateState { it.copy(phase = RecorderPhase.REQUESTING_PERMISSION) }
            projectionLauncher.launch(projMgr.createScreenCaptureIntent())
        }
    }
}
