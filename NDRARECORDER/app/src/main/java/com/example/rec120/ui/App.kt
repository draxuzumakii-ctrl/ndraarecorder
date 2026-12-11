package com.example.rec120.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.RecorderConfig
import com.example.rec120.data.RecordingFile
import com.example.rec120.data.RecordingRepository
import com.example.rec120.data.RecoveryCandidate
import com.example.rec120.data.SmartPreset
import com.example.rec120.data.TargetFps
import com.example.rec120.data.VideoInfoDetails
import com.example.rec120.data.VideoResolution
import com.example.rec120.device.DeviceCapabilityReport
import com.example.rec120.device.ThermalStatusSnapshot
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecorderState
import com.example.rec120.ui.theme.NdraColors
import com.example.rec120.ui.theme.NdraRecorderTheme
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
    HOME("Home"),
    GALLERY("Gallery"),
    SETTINGS("Settings"),
    ABOUT("About")
}

@Composable
fun NdraRecorderApp(
    config: RecorderConfig,
    recorderState: RecorderState,
    capabilities: DeviceCapabilityReport?,
    thermal: ThermalStatusSnapshot,
    recordings: List<RecordingFile>,
    recoveryCandidates: List<RecoveryCandidate>,
    repository: RecordingRepository,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onPauseResume: () -> Unit,
    onAddBookmark: () -> Unit,
    onToggleMicMute: () -> Unit,
    onShowOverlay: () -> Unit,
    onUpdateConfig: ((RecorderConfig) -> RecorderConfig) -> Unit,
    onDismissError: () -> Unit,
    onRefreshGallery: () -> Unit,
    onRecoverCandidate: (RecoveryCandidate) -> Unit,
    onDiscardCandidate: (RecoveryCandidate) -> Unit
) {
    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var selectedVideoDetails by remember { mutableStateOf<VideoInfoDetails?>(null) }
    val scope = rememberCoroutineScope()

    val applyPreset: (SmartPreset) -> Unit = { preset ->
        onUpdateConfig { cur ->
            val (res, fps) = when (preset) {
                SmartPreset.SMOOTH -> VideoResolution.HD_720P to TargetFps.FPS_60
                SmartPreset.BALANCED -> VideoResolution.FHD_1080P to TargetFps.FPS_60
                SmartPreset.HIGH -> VideoResolution.FHD_1080P to TargetFps.FPS_90
                SmartPreset.ULTRA -> VideoResolution.FHD_1080P to TargetFps.FPS_120
                SmartPreset.NATIVE -> {
                    val eval = capabilities?.presetEvaluations?.get(SmartPreset.NATIVE)
                    VideoResolution.NATIVE to (eval?.fps ?: TargetFps.FPS_60)
                }
            }
            cur.copy(
                preset = preset,
                resolution = res,
                fps = fps,
                bitrateMbps = ConfigMath.recommendedBitrateMbps(res, fps, cur.codecPriority)
            )
        }
    }

    NdraRecorderTheme(accentStyle = config.accentStyle) {
        Scaffold(
            containerColor = NdraColors.Background,
            bottomBar = {
                if (selectedVideoDetails == null) {
                    NavigationBar(containerColor = Color(0xFF22262B)) {
                        listOf(
                            AppTab.HOME to Icons.Default.Home,
                            AppTab.GALLERY to Icons.Default.VideoLibrary,
                            AppTab.SETTINGS to Icons.Default.Settings,
                            AppTab.ABOUT to Icons.Default.Info
                        ).forEach { (tab, icon) ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    currentTab = tab
                                    if (tab == AppTab.GALLERY) onRefreshGallery()
                                },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = NdraColors.TextPrimary,
                                    unselectedIconColor = NdraColors.TextMuted,
                                    unselectedTextColor = NdraColors.TextMuted,
                                    indicatorColor = NdraColors.SurfaceRaised
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                val details = selectedVideoDetails
                if (details != null) {
                    VideoInfoScreen(
                        details = details,
                        repository = repository,
                        onBack = { selectedVideoDetails = null },
                        onDetailsUpdated = { updated -> selectedVideoDetails = updated },
                        onDeleted = {
                            selectedVideoDetails = null
                            onRefreshGallery()
                        }
                    )
                } else {
                    when (currentTab) {
                        AppTab.HOME -> HomeScreen(
                            config = config,
                            recorderState = recorderState,
                            capabilities = capabilities,
                            thermal = thermal,
                            onStartRecord = onStartRecord,
                            onStopRecord = onStopRecord,
                            onPauseResume = onPauseResume,
                            onAddBookmark = onAddBookmark,
                            onToggleMicMute = onToggleMicMute,
                            onShowOverlay = onShowOverlay,
                            onUpdateConfig = onUpdateConfig,
                            onApplyPreset = applyPreset,
                            onDismissError = onDismissError,
                            onOpenSettings = { currentTab = AppTab.SETTINGS }
                        )
                        AppTab.GALLERY -> GalleryScreen(
                            repository = repository,
                            recordings = recordings,
                            onRefresh = onRefreshGallery,
                            onOpenDetails = { file ->
                                scope.launch {
                                    selectedVideoDetails = repository.extractVideoInfo(file)
                                }
                            }
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            config = config,
                            locked = recorderState.isActive ||
                                recorderState.phase == RecorderPhase.PREPARING,
                            recoveryCandidates = recoveryCandidates,
                            onUpdateConfig = onUpdateConfig,
                            onApplyPreset = applyPreset,
                            onRecoverCandidate = onRecoverCandidate,
                            onDiscardCandidate = onDiscardCandidate
                        )
                        AppTab.ABOUT -> AboutScreen(
                            capabilities = capabilities,
                            thermal = thermal
                        )
                    }
                }
            }
        }
    }
}
