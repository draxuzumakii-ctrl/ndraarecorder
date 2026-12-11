package com.example.rec120.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rec120.data.AccentStyle
import com.example.rec120.data.BookmarkMetadata
import com.example.rec120.data.CodecPriority
import com.example.rec120.data.ConfigMath
import com.example.rec120.data.OrientationMode
import com.example.rec120.data.RecorderConfig
import com.example.rec120.data.RecordingFile
import com.example.rec120.data.RecordingRepository
import com.example.rec120.data.RecoveryCandidate
import com.example.rec120.data.SampleRateOption
import com.example.rec120.data.SmartPreset
import com.example.rec120.data.TargetFps
import com.example.rec120.data.VideoInfoDetails
import com.example.rec120.data.VideoResolution
import com.example.rec120.device.DeviceCapabilityReport
import com.example.rec120.device.ThermalStatusSnapshot
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecorderState
import com.example.rec120.ui.components.AudioLevelMeter
import com.example.rec120.ui.components.SegmentedSelector
import com.example.rec120.ui.components.SoftCard
import com.example.rec120.ui.components.SoftSliderRow
import com.example.rec120.ui.components.SoftToggleRow
import com.example.rec120.ui.components.formatBytes
import com.example.rec120.ui.components.formatDuration
import com.example.rec120.ui.theme.NdraColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun HomeScreen(
    config: RecorderConfig,
    recorderState: RecorderState,
    capabilities: DeviceCapabilityReport?,
    thermal: ThermalStatusSnapshot,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit,
    onPauseResume: () -> Unit,
    onAddBookmark: () -> Unit,
    onToggleMicMute: () -> Unit,
    onShowOverlay: () -> Unit,
    onUpdateConfig: ((RecorderConfig) -> RecorderConfig) -> Unit,
    onApplyPreset: (SmartPreset) -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isActive = recorderState.isActive
    val locked = recorderState.isBusy

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NDRARECORDER",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = capabilities?.let {
                            "${it.screenWidthPx}x${it.screenHeightPx} · ${it.maxDisplayRefreshHz} Hz · ${
                                if (it.hevcSupported) "HEVC Ready" else "AVC Ready"
                            }"
                        } ?: "Checking hardware capabilities...",
                        fontSize = 12.sp,
                        color = NdraColors.TextMuted
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.neuRaised(cornerRadius = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = NdraColors.TextSecondary
                    )
                }
            }
        }

        // Error Card
        recorderState.error?.let { err ->
            item {
                SoftCard {
                    Text(
                        text = "${err.title} (${err.code})",
                        color = NdraColors.EmberBright,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = err.message, color = NdraColors.TextPrimary, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Solusi: ${err.recoverySuggestion}",
                        color = NdraColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onDismissError) {
                        Text("Tutup", color = NdraColors.EmberBright)
                    }
                }
            }
        }

        // Thermal Alert
        val thermalAdvisory = thermal.advisoryMessage
        if (config.thermalWarningEnabled && thermal.level.isWarning && thermalAdvisory != null) {
            item {
                SoftCard {
                    Text(
                        text = "Thermal Warning · ${thermal.level.label}",
                        color = NdraColors.WarningAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = thermalAdvisory,
                        color = NdraColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onUpdateConfig {
                                it.copy(
                                    fps = TargetFps.FPS_60,
                                    resolution = VideoResolution.HD_720P,
                                    bitrateMbps = 10
                                )
                            }
                        }
                    ) {
                        Text("Terapkan 720p · 60 FPS", color = NdraColors.WarningAmber)
                    }
                }
            }
        }

        // Main Recording Card
        item {
            SoftCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when (recorderState.phase) {
                            RecorderPhase.RECORDING -> "RECORDING"
                            RecorderPhase.PAUSED -> "PAUSED"
                            RecorderPhase.PREPARING -> "PREPARING"
                            RecorderPhase.FINALIZING -> "FINALIZING MP4"
                            else -> "READY"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (recorderState.phase) {
                            RecorderPhase.RECORDING -> NdraColors.EmberBright
                            RecorderPhase.PAUSED -> NdraColors.WarningAmber
                            else -> NdraColors.ReadyGreen
                        }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    if (!isActive) {
                        Box(
                            modifier = Modifier
                                .size(124.dp)
                                .neuInset(cornerRadius = 999.dp)
                                .padding(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(NdraColors.EmberBright, NdraColors.EmberPrimary)
                                        )
                                    )
                                    .clickable(enabled = !locked) { onStartRecord() },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.FiberManualRecord,
                                        contentDescription = "Record",
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = "RECORD",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = formatDuration(recorderState.elapsedMs),
                            fontSize = 38.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = NdraColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(onClick = onPauseResume) {
                                Icon(
                                    imageVector = if (recorderState.phase == RecorderPhase.PAUSED) {
                                        Icons.Default.PlayArrow
                                    } else {
                                        Icons.Default.Pause
                                    },
                                    contentDescription = "Pause or Resume",
                                    tint = NdraColors.TextPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (recorderState.phase == RecorderPhase.PAUSED) "Resume" else "Pause",
                                    color = NdraColors.TextPrimary
                                )
                            }

                            OutlinedButton(onClick = onAddBookmark) {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = "Bookmark",
                                    tint = NdraColors.EmberBright
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${recorderState.bookmarks.size}",
                                    color = NdraColors.TextPrimary
                                )
                            }

                            Button(
                                onClick = onStopRecord,
                                colors = ButtonDefaults.buttonColors(containerColor = NdraColors.EmberPrimary)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop",
                                    tint = Color.White
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", color = Color.White)
                            }
                        }

                        if (config.overlayEnabled && recorderState.overlayHidden) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = onShowOverlay) {
                                Text("Tampilkan Floating Pill", color = NdraColors.TextSecondary)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Real Performance Metrics
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "Target FPS",
                            value = "${if (isActive) recorderState.performance.targetFps else config.fps.fps} FPS",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Actual FPS",
                            value = if (isActive) {
                                if (recorderState.performance.actualFps > 0) {
                                    "${recorderState.performance.actualFps} FPS"
                                } else {
                                    "Measuring..."
                                }
                            } else "--",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Dropped",
                            value = "${recorderState.performance.droppedFrames}",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricTile(
                            label = "Resolusi",
                            value = if (isActive) {
                                "${recorderState.performance.width}x${recorderState.performance.height}"
                            } else {
                                config.resolution.label
                            },
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Codec",
                            value = if (isActive) recorderState.performance.codecUsed else config.codecPriority.label,
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Thermal",
                            value = thermal.level.label,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Audio: ${recorderState.audioTelemetry.audioStatusLabel} · ${recorderState.performance.encodingStatus}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = NdraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    recorderState.performance.fallbackNotice?.let { notice ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = notice,
                            fontSize = 11.sp,
                            color = NdraColors.WarningAmber
                        )
                    }
                }
            }
        }

        // Smart Presets
        item {
            SoftCard {
                Text(text = "Smart Presets", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedSelector(
                    options = SmartPreset.entries.map { it to it.label },
                    selected = config.preset,
                    enabled = !locked,
                    onSelect = onApplyPreset
                )
                val eval = capabilities?.presetEvaluations?.get(config.preset)
                val advisoryReason = eval?.advisoryReason
                if (advisoryReason != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(text = advisoryReason, fontSize = 12.sp, color = NdraColors.WarningAmber)
                    eval?.fallbackSuggestion?.let { sug ->
                        Text(text = sug, fontSize = 12.sp, color = NdraColors.TextSecondary)
                    }
                }
            }
        }

        // Recording Config
        item {
            SoftCard {
                Text(text = "Recording Configuration", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                SegmentedSelector(
                    options = VideoResolution.entries.map { it to it.label },
                    selected = config.resolution,
                    enabled = !locked,
                    onSelect = { res ->
                        onUpdateConfig {
                            it.copy(
                                resolution = res,
                                bitrateMbps = ConfigMath.recommendedBitrateMbps(res, it.fps, it.codecPriority)
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedSelector(
                    options = TargetFps.entries.map { it to "${it.fps} FPS" },
                    selected = config.fps,
                    enabled = !locked,
                    onSelect = { fps ->
                        onUpdateConfig {
                            it.copy(
                                fps = fps,
                                bitrateMbps = ConfigMath.recommendedBitrateMbps(it.resolution, fps, it.codecPriority)
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                SoftSliderRow(
                    label = "Bitrate",
                    valueText = "${config.bitrateMbps} Mbps",
                    value = config.bitrateMbps.toFloat(),
                    valueRange = 8f..30f,
                    enabled = !locked,
                    onValueChange = { v -> onUpdateConfig { it.copy(bitrateMbps = v.toInt()) } }
                )
            }
        }

        // Audio Controls + Live Meters
        item {
            SoftCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Audio Engine", style = MaterialTheme.typography.titleMedium)
                    if (isActive && config.micEnabled) {
                        IconButton(onClick = onToggleMicMute) {
                            Icon(
                                imageVector = if (recorderState.micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Mute Mic",
                                tint = if (recorderState.micMuted) NdraColors.EmberBright else NdraColors.ReadyGreen
                            )
                        }
                    }
                }
                SoftToggleRow(
                    title = "Internal Audio",
                    subtitle = "AudioPlaybackCapture API (Android 10+ sesuai kebijakan aplikasi sumber)",
                    checked = config.internalAudioEnabled,
                    enabled = !locked,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(internalAudioEnabled = v) } }
                )
                SoftToggleRow(
                    title = "Microphone",
                    subtitle = "${config.sampleRate.hz / 1000.0} kHz · AAC Encoding",
                    checked = config.micEnabled,
                    enabled = !locked,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(micEnabled = v) } }
                )
                SoftToggleRow(
                    title = "C++ Soft-Clipping Limiter",
                    subtitle = "Mencegah distorsi saat internal audio dan mikrofon overlap",
                    checked = config.softClipEnabled,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(softClipEnabled = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                AudioLevelMeter(
                    label = "Internal Audio",
                    dbValue = recorderState.audioTelemetry.internalRmsDb,
                    active = isActive && config.internalAudioEnabled
                )
                Spacer(modifier = Modifier.height(8.dp))
                AudioLevelMeter(
                    label = "Microphone",
                    dbValue = recorderState.audioTelemetry.micRmsDb,
                    active = isActive && config.micEnabled && !recorderState.micMuted
                )
            }
        }

        // Storage Info
        item {
            SoftCard {
                Text(text = "Storage", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                val avail = capabilities?.availableStorageBytes ?: 0L
                val bytesPerMin = ((config.bitrateMbps * 1_000_000L) / 8L) * 60L
                val estMins = if (bytesPerMin > 0L) avail / bytesPerMin else 0L
                Text(
                    text = "Tersedia ${formatBytes(avail)} · Estimasi ~$estMins menit pada ${config.bitrateMbps} Mbps",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    color = NdraColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .neuInset(cornerRadius = 12.dp)
            .padding(10.dp)
    ) {
        Text(text = label, fontSize = 11.sp, color = NdraColors.TextMuted)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = NdraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private enum class GallerySortOption(val label: String) {
    NEWEST("Terbaru"),
    SIZE("Ukuran"),
    DURATION("Durasi")
}

@Composable
fun GalleryScreen(
    repository: RecordingRepository,
    recordings: List<RecordingFile>,
    onRefresh: () -> Unit,
    onOpenDetails: (RecordingFile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var filterBookmarked by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(GallerySortOption.NEWEST) }
    var pendingDelete by remember { mutableStateOf<RecordingFile?>(null) }
    var isDeleting by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }

    val displayed = remember(recordings, searchQuery, filterBookmarked, sortOption) {
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        recordings
            .filter { item ->
                (!filterBookmarked || item.bookmarkCount > 0) &&
                    (q.isEmpty() || item.displayName.lowercase(Locale.getDefault()).contains(q))
            }
            .let { list ->
                when (sortOption) {
                    GallerySortOption.NEWEST -> list.sortedByDescending { it.dateAddedSeconds }
                    GallerySortOption.SIZE -> list.sortedByDescending { it.sizeBytes }
                    GallerySortOption.DURATION -> list.sortedByDescending { it.durationMs }
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Gallery", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = if (recordings.isEmpty()) "Belum ada rekaman tersimpan di MediaStore"
                    else "${recordings.size} video · Movies/NDRARECORDER",
                    fontSize = 12.sp,
                    color = NdraColors.TextMuted
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.neuRaised(cornerRadius = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh Gallery",
                    tint = NdraColors.TextSecondary
                )
            }
        }

        deleteErrorMessage?.let { errMsg ->
            Spacer(modifier = Modifier.height(10.dp))
            SoftCard {
                Text(
                    text = errMsg,
                    color = NdraColors.EmberBright,
                    fontSize = 12.sp
                )
                TextButton(onClick = { deleteErrorMessage = null }) {
                    Text("Tutup", color = NdraColors.TextSecondary)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (recordings.isEmpty()) {
            SoftCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = NdraColors.TextMuted,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Belum Ada Rekaman",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Rekaman MP4 yang selesai akan otomatis tampil dari MediaStore perangkat.",
                        fontSize = 12.sp,
                        color = NdraColors.TextMuted
                    )
                }
            }
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text("Cari nama rekaman...", color = NdraColors.TextMuted, fontSize = 13.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = NdraColors.TextMuted
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = NdraColors.TextPrimary,
                    unfocusedTextColor = NdraColors.TextPrimary,
                    focusedBorderColor = NdraColors.EmberPrimary,
                    unfocusedBorderColor = NdraColors.BorderHairline,
                    focusedContainerColor = NdraColors.SurfaceInset,
                    unfocusedContainerColor = NdraColors.SurfaceInset
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            SegmentedSelector(
                options = listOf(false to "Semua", true to "Bookmark"),
                selected = filterBookmarked,
                onSelect = { filterBookmarked = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            SegmentedSelector(
                options = GallerySortOption.entries.map { it to it.label },
                selected = sortOption,
                onSelect = { sortOption = it }
            )
            Spacer(modifier = Modifier.height(12.dp))

            if (displayed.isEmpty()) {
                SoftCard {
                    Text(
                        text = "Tidak ada rekaman yang cocok dengan filter pencarian.",
                        color = NdraColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(displayed, key = { it.mediaStoreId }) { item ->
                        GalleryVideoCard(
                            item = item,
                            repository = repository,
                            onOpen = { onOpenDetails(item) },
                            onPlay = {
                                val playIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(item.contentUri, item.mimeType)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(playIntent) }
                            },
                            onShare = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = item.mimeType
                                    putExtra(Intent.EXTRA_STREAM, item.contentUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, item.displayName))
                                }
                            },
                            onDelete = { pendingDelete = item }
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!isDeleting) pendingDelete = null },
            containerColor = NdraColors.SurfaceRaised,
            title = { Text("Hapus Video?", color = NdraColors.TextPrimary) },
            text = {
                Text(
                    text = "File ${target.displayName} akan dihapus secara permanen dari MediaStore perangkat.",
                    color = NdraColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    enabled = !isDeleting,
                    onClick = {
                        isDeleting = true
                        scope.launch {
                            val deleted = repository.deleteRecording(target)
                            isDeleting = false
                            pendingDelete = null
                            if (deleted) {
                                deleteErrorMessage = null
                                onRefresh()
                            } else {
                                deleteErrorMessage =
                                    "Gagal menghapus ${target.displayName}. Pastikan izin penyimpanan media aktif."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NdraColors.EmberPrimary)
                ) {
                    Text(if (isDeleting) "Menghapus..." else "Hapus", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = { pendingDelete = null }
                ) {
                    Text("Batal", color = NdraColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun GalleryVideoCard(
    item: RecordingFile,
    repository: RecordingRepository,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var thumb by remember(item.mediaStoreId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.mediaStoreId) {
        thumb = repository.loadVideoThumbnail(item)
    }

    Column(
        modifier = Modifier
            .neuRaised(cornerRadius = 16.dp)
            .clickable { onOpen() }
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(NdraColors.SurfaceInset),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.VideoLibrary,
                    contentDescription = null,
                    tint = NdraColors.TextMuted
                )
            }
            Text(
                text = formatDuration(item.durationMs),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.displayName,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = NdraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${item.width}x${item.height} · ${formatBytes(item.sizeBytes)}",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = NdraColors.TextMuted,
            maxLines = 1
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onPlay) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = NdraColors.TextPrimary)
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = "Share", tint = NdraColors.TextSecondary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = NdraColors.EmberBright)
            }
        }
    }
}

@Composable
fun VideoInfoScreen(
    details: VideoInfoDetails,
    repository: RecordingRepository,
    onBack: () -> Unit,
    onDetailsUpdated: (VideoInfoDetails) -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = details.file
    var bookmarkLabelInput by remember(file.mediaStoreId) { mutableStateOf("") }
    var confirmDelete by remember(file.mediaStoreId) { mutableStateOf(false) }
    var deleteError by remember(file.mediaStoreId) { mutableStateOf<String?>(null) }

    val dateLabel = remember(file.dateAddedSeconds) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(file.dateAddedSeconds * 1000L))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.neuRaised(12.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = NdraColors.TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Video Information",
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val playIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(file.contentUri, file.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(playIntent) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NdraColors.EmberPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Putar", color = Color.White)
                }
                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = file.mimeType
                            putExtra(Intent.EXTRA_STREAM, file.contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, file.displayName))
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = NdraColors.TextPrimary)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Bagikan", color = NdraColors.TextPrimary)
                }
                OutlinedButton(
                    onClick = { confirmDelete = true }
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = NdraColors.EmberBright)
                }
            }
        }

        deleteError?.let { msg ->
            item {
                SoftCard {
                    Text(text = msg, color = NdraColors.EmberBright, fontSize = 12.sp)
                }
            }
        }

        item {
            SoftCard {
                InfoRow("File Name", file.displayName)
                InfoRow("Duration", formatDuration(file.durationMs))
                InfoRow("Resolution", "${file.width}x${file.height}")
                InfoRow("FPS", details.fpsEstimate?.let { "$it FPS" } ?: "Unavailable")
                InfoRow("Codec", details.codecLabel)
                InfoRow(
                    "Bitrate",
                    details.bitrateBps?.let { "${it / 1_000_000} Mbps" } ?: "Unavailable"
                )
                InfoRow("Audio", details.audioInfo)
                InfoRow("File Size", formatBytes(file.sizeBytes))
                InfoRow("Recorded", dateLabel)
                InfoRow("Bookmarks", "${details.bookmarks.size}")
            }
        }

        item {
            SoftCard {
                Text(text = "Bookmarks (${details.bookmarks.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = bookmarkLabelInput,
                        onValueChange = { bookmarkLabelInput = it },
                        singleLine = true,
                        placeholder = {
                            Text("Label bookmark baru...", color = NdraColors.TextMuted, fontSize = 12.sp)
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NdraColors.TextPrimary,
                            unfocusedTextColor = NdraColors.TextPrimary,
                            focusedBorderColor = NdraColors.EmberPrimary,
                            unfocusedBorderColor = NdraColors.BorderHairline,
                            focusedContainerColor = NdraColors.SurfaceInset,
                            unfocusedContainerColor = NdraColors.SurfaceInset
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val idx = details.bookmarks.size + 1
                            val newBm = BookmarkMetadata(
                                id = UUID.randomUUID().toString(),
                                relativeMs = (file.durationMs / 2L).coerceAtLeast(0L),
                                wallClockMillis = System.currentTimeMillis(),
                                label = bookmarkLabelInput.trim().ifEmpty { "Highlight $idx" }
                            )
                            val updatedList = (details.bookmarks + newBm).sortedBy { it.relativeMs }
                            bookmarkLabelInput = ""
                            scope.launch {
                                repository.saveBookmarksForName(file.displayName, updatedList)
                                onDetailsUpdated(
                                    details.copy(
                                        file = file.copy(bookmarkCount = updatedList.size),
                                        bookmarks = updatedList
                                    )
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NdraColors.EmberPrimary)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Tambah Bookmark", tint = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (details.bookmarks.isEmpty()) {
                    Text(
                        text = "Belum ada bookmark pada video ini.",
                        fontSize = 12.sp,
                        color = NdraColors.TextMuted
                    )
                } else {
                    details.bookmarks.forEach { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatDuration(bm.relativeMs),
                                    fontFamily = FontFamily.Monospace,
                                    color = NdraColors.EmberBright,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = bm.label,
                                    color = NdraColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    val updatedList = details.bookmarks.filterNot { it.id == bm.id }
                                    scope.launch {
                                        repository.saveBookmarksForName(file.displayName, updatedList)
                                        onDetailsUpdated(
                                            details.copy(
                                                file = file.copy(bookmarkCount = updatedList.size),
                                                bookmarks = updatedList
                                            )
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Hapus Bookmark",
                                    tint = NdraColors.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NdraColors.SurfaceRaised,
            title = { Text("Hapus Video?", color = NdraColors.TextPrimary) },
            text = {
                Text(
                    text = "File ${file.displayName} akan dihapus dari penyimpanan perangkat.",
                    color = NdraColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            val deleted = repository.deleteRecording(file)
                            if (deleted) {
                                onDeleted()
                            } else {
                                deleteError = "Gagal menghapus ${file.displayName}. Periksa izin penyimpanan."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NdraColors.EmberPrimary)
                ) {
                    Text("Hapus", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Batal", color = NdraColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 13.sp, color = NdraColors.TextMuted)
        Text(
            text = value,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            color = NdraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SettingsScreen(
    config: RecorderConfig,
    locked: Boolean,
    recoveryCandidates: List<RecoveryCandidate>,
    onUpdateConfig: ((RecorderConfig) -> RecorderConfig) -> Unit,
    onApplyPreset: (SmartPreset) -> Unit,
    onRecoverCandidate: (RecoveryCandidate) -> Unit,
    onDiscardCandidate: (RecoveryCandidate) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(text = "Settings", style = MaterialTheme.typography.headlineSmall)
        }

        // Recording
        item {
            SoftCard {
                Text(text = "Recording", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedSelector(
                    options = CodecPriority.entries.map { it to it.label },
                    selected = config.codecPriority,
                    enabled = !locked,
                    onSelect = { c -> onUpdateConfig { it.copy(codecPriority = c) } }
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedSelector(
                    options = OrientationMode.entries.map { it to it.label },
                    selected = config.orientation,
                    enabled = !locked,
                    onSelect = { o -> onUpdateConfig { it.copy(orientation = o) } }
                )
            }
        }

        // Audio
        item {
            SoftCard {
                Text(text = "Audio", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedSelector(
                    options = SampleRateOption.entries.map { it to "${it.hz / 1000.0} kHz" },
                    selected = config.sampleRate,
                    enabled = !locked,
                    onSelect = { sr -> onUpdateConfig { it.copy(sampleRate = sr) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                SoftSliderRow(
                    label = "Internal Gain",
                    valueText = "${(config.internalAudioGain * 100).toInt()}%",
                    value = config.internalAudioGain,
                    valueRange = 0f..1.5f,
                    onValueChange = { g -> onUpdateConfig { it.copy(internalAudioGain = g) } }
                )
                SoftSliderRow(
                    label = "Mic Gain",
                    valueText = "${(config.micGain * 100).toInt()}%",
                    value = config.micGain,
                    valueRange = 0f..1.5f,
                    onValueChange = { g -> onUpdateConfig { it.copy(micGain = g) } }
                )
            }
        }

        // Floating Overlay
        item {
            SoftCard {
                Text(text = "Floating Overlay", style = MaterialTheme.typography.titleMedium)
                SoftToggleRow(
                    title = "Enable Floating Pill",
                    checked = config.overlayEnabled,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(overlayEnabled = v) } }
                )
                SoftToggleRow(
                    title = "Auto-Dim",
                    checked = config.overlayAutoDim,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(overlayAutoDim = v) } }
                )
                SoftToggleRow(
                    title = "Hide During Recording",
                    subtitle = "Mencegah overlay ikut tertangkap oleh MediaProjection",
                    checked = config.overlayHideDuringCapture,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(overlayHideDuringCapture = v) } }
                )
                SoftSliderRow(
                    label = "Transparency",
                    valueText = "${(config.overlayOpacity * 100).toInt()}%",
                    value = config.overlayOpacity,
                    valueRange = 0.45f..1.0f,
                    onValueChange = { op -> onUpdateConfig { it.copy(overlayOpacity = op) } }
                )
            }
        }

        // Performance & Storage
        item {
            SoftCard {
                Text(text = "Performance & Storage", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedSelector(
                    options = SmartPreset.entries.map { it to it.label },
                    selected = config.preset,
                    enabled = !locked,
                    onSelect = onApplyPreset
                )
                SoftToggleRow(
                    title = "Thermal Warning",
                    checked = config.thermalWarningEnabled,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(thermalWarningEnabled = v) } }
                )
                SoftToggleRow(
                    title = "Hardware Encoder Preference",
                    checked = config.preferHardwareEncoder,
                    enabled = !locked,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(preferHardwareEncoder = v) } }
                )
                SoftToggleRow(
                    title = "Performance Monitoring",
                    checked = config.performanceMonitoring,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(performanceMonitoring = v) } }
                )
            }
        }

        // Appearance
        item {
            SoftCard {
                Text(text = "Appearance", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedSelector(
                    options = AccentStyle.entries.map { it to it.label },
                    selected = config.accentStyle,
                    onSelect = { a -> onUpdateConfig { it.copy(accentStyle = a) } }
                )
                SoftToggleRow(
                    title = "Haptic Feedback",
                    checked = config.hapticFeedback,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(hapticFeedback = v) } }
                )
                SoftToggleRow(
                    title = "Reduced Animations",
                    checked = config.reducedAnimations,
                    onCheckedChange = { v -> onUpdateConfig { it.copy(reducedAnimations = v) } }
                )
            }
        }

        // Recovery Queue
        if (recoveryCandidates.isNotEmpty()) {
            item {
                SoftCard {
                    Text(text = "Recording Recovery", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    recoveryCandidates.forEach { cand ->
                        Text(
                            text = "${cand.fileName} (${formatBytes(cand.sizeBytes)})",
                            fontSize = 13.sp,
                            color = NdraColors.TextPrimary
                        )
                        Text(
                            text = cand.statusDescription,
                            fontSize = 12.sp,
                            color = NdraColors.TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (cand.isPlayableContainer) {
                                TextButton(onClick = { onRecoverCandidate(cand) }) {
                                    Text("Ekspor ke Gallery", color = NdraColors.ReadyGreen)
                                }
                            }
                            TextButton(onClick = { onDiscardCandidate(cand) }) {
                                Text("Hapus File Sementara", color = NdraColors.EmberBright)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(
    capabilities: DeviceCapabilityReport?,
    thermal: ThermalStatusSnapshot
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(text = "About NDRARECORDER", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "High Quality Recording · Smooth Gameplay · Reliable Performance",
                fontSize = 12.sp,
                color = NdraColors.TextMuted
            )
        }

        item {
            SoftCard {
                Text(text = "Hardware & Codec Capabilities", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                if (capabilities != null) {
                    InfoRow("Device", capabilities.deviceModel)
                    InfoRow("OS", "${capabilities.androidVersion} (API ${capabilities.apiLevel})")
                    InfoRow("Display", "${capabilities.screenWidthPx}x${capabilities.screenHeightPx} · Max ${capabilities.maxDisplayRefreshHz} Hz")
                    InfoRow("HEVC / H.265", if (capabilities.hevcSupported) capabilities.hevcDetails?.codecName ?: "Supported" else "Unavailable")
                    InfoRow("AVC / H.264", if (capabilities.avcSupported) capabilities.avcDetails?.codecName ?: "Supported" else "Unavailable")
                    InfoRow("Thermal Status", thermal.level.label)
                    InfoRow("Free Storage", formatBytes(capabilities.availableStorageBytes))
                }
            }
        }
    }
}
