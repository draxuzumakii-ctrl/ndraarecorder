package com.example.rec120.device

import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThermalLevel(val label: String, val isWarning: Boolean) {
    NONE("Normal", false),
    LIGHT("Warm", false),
    MODERATE("Elevated", true),
    SEVERE("Throttling", true),
    CRITICAL("Critical Heat", true)
}

data class ThermalStatusSnapshot(
    val level: ThermalLevel = ThermalLevel.NONE,
    val advisoryMessage: String? = null
)

class ThermalMonitor(context: Context) {

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val _status = MutableStateFlow(ThermalStatusSnapshot())
    val status: StateFlow<ThermalStatusSnapshot> = _status.asStateFlow()

    private var registered = false
    private val listener: PowerManager.OnThermalStatusChangedListener? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager.OnThermalStatusChangedListener { thermalStatus ->
                publishStatus(thermalStatus)
            }
        } else {
            null
        }

    fun start() {
        if (registered) return
        val activeListener = listener
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeListener != null) {
            publishStatus(powerManager.currentThermalStatus)
            powerManager.addThermalStatusListener(activeListener)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        val activeListener = listener
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeListener != null) {
            runCatching { powerManager.removeThermalStatusListener(activeListener) }
        }
        registered = false
    }

    private fun publishStatus(rawStatus: Int) {
        val level = when (rawStatus) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NONE
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalLevel.CRITICAL
            else -> ThermalLevel.NONE
        }

        val message = when (level) {
            ThermalLevel.MODERATE -> "Suhu perangkat meningkat. Pertimbangkan menurunkan FPS ke 60 atau resolusi ke 720p."
            ThermalLevel.SEVERE -> "Thermal throttling terdeteksi! Disarankan menurunkan FPS dan bitrate untuk mencegah frame drop."
            ThermalLevel.CRITICAL -> "Suhu kritis! Segera hentikan atau turunkan kualitas rekaman agar sistem tetap stabil."
            else -> null
        }

        _status.value = ThermalStatusSnapshot(level = level, advisoryMessage = message)
    }
}
