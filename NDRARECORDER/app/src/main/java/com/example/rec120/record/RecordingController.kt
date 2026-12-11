package com.example.rec120.record

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.rec120.data.AppError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object RecordingController {

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    fun updateState(transform: (RecorderState) -> RecorderState) {
        _state.update(transform)
    }

    fun reportError(error: AppError) {
        _state.update { it.copy(phase = RecorderPhase.ERROR, error = error) }
    }

    fun clearError() {
        _state.update {
            it.copy(
                phase = if (it.phase == RecorderPhase.ERROR) RecorderPhase.IDLE else it.phase,
                error = null
            )
        }
    }

    fun startRecording(
        context: Context,
        resultCode: Int,
        data: Intent,
        wantAudio: Boolean = true
    ) {
        val currentPhase = _state.value.phase
        if (currentPhase == RecorderPhase.PREPARING ||
            currentPhase == RecorderPhase.RECORDING ||
            currentPhase == RecorderPhase.PAUSED ||
            currentPhase == RecorderPhase.STOPPING ||
            currentPhase == RecorderPhase.FINALIZING
        ) {
            return
        }
        val intent = Intent(context, RecorderService::class.java).apply {
            action = RecorderService.ACTION_START
            putExtra(RecorderService.EXTRA_RESULT_CODE, resultCode)
            putExtra(RecorderService.EXTRA_RESULT_DATA, data)
            putExtra(RecorderService.EXTRA_WANT_AUDIO, wantAudio)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopRecording(context: Context) {
        sendAction(context, RecorderService.ACTION_STOP)
    }

    fun pauseRecording(context: Context) {
        sendAction(context, RecorderService.ACTION_PAUSE)
    }

    fun resumeRecording(context: Context) {
        sendAction(context, RecorderService.ACTION_RESUME)
    }

    fun toggleMicMute(context: Context) {
        sendAction(context, RecorderService.ACTION_TOGGLE_MUTE)
    }

    fun addBookmark(context: Context) {
        sendAction(context, RecorderService.ACTION_BOOKMARK)
    }

    fun showOverlay(context: Context) {
        sendAction(context, RecorderService.ACTION_SHOW_OVERLAY)
    }

    fun hideOverlay(context: Context) {
        sendAction(context, RecorderService.ACTION_HIDE_OVERLAY)
    }

    private fun sendAction(context: Context, action: String) {
        val intent = Intent(context, RecorderService::class.java).apply {
            this.action = action
        }
        runCatching { context.startService(intent) }
    }
}
