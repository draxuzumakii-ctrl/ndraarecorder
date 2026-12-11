package com.example.rec120.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.rec120.data.RecorderConfig
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecordingController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

class OverlayController(
    private val context: Context,
    private val onStop: () -> Unit,
    private val onPauseResume: () -> Unit,
    private val onToggleMute: () -> Unit,
    private val onBookmark: () -> Unit,
    private val onHide: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var rootContainer: LinearLayout? = null
    private var radialMenuRow: LinearLayout? = null
    private var pillRow: LinearLayout? = null
    private var statusDot: View? = null
    private var timerText: TextView? = null
    private var fpsText: TextView? = null
    private var micText: TextView? = null
    private var pauseBtn: TextView? = null
    private var muteBtn: TextView? = null

    private var layoutParams: WindowManager.LayoutParams? = null
    private var collectJob: Job? = null
    private var radialExpanded = false
    private var baseOpacity = 0.92f
    private var autoDimEnabled = true

    private val dimRunnable = Runnable {
        if (autoDimEnabled && !radialExpanded) {
            rootContainer?.alpha = (baseOpacity * 0.55f).coerceAtLeast(0.35f)
        }
    }

    fun show(config: RecorderConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            return
        }
        if (rootContainer != null) return

        baseOpacity = config.overlayOpacity
        autoDimEnabled = config.overlayAutoDim

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 180
        }
        layoutParams = params

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            alpha = baseOpacity
        }

        val radial = buildRadialMenuRow().apply { visibility = View.GONE }
        val pill = buildCompactPillRow(params)

        root.addView(radial)
        root.addView(pill)
        rootContainer = root
        radialMenuRow = radial
        pillRow = pill

        runCatching {
            windowManager.addView(root, params)
            observeRecorderState()
            scheduleAutoDim()
        }
    }

    fun hide() {
        mainHandler.removeCallbacks(dimRunnable)
        collectJob?.cancel()
        collectJob = null
        rootContainer?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootContainer = null
        radialMenuRow = null
        pillRow = null
        radialExpanded = false
    }

    fun onScreenBoundsChanged() {
        val view = rootContainer ?: return
        val params = layoutParams ?: return
        val dm = context.resources.displayMetrics
        params.x = params.x.coerceIn(16, (dm.widthPixels - 260).coerceAtLeast(16))
        params.y = params.y.coerceIn(60, (dm.heightPixels - 140).coerceAtLeast(60))
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun buildCompactPillRow(params: WindowManager.LayoutParams): LinearLayout {
        val density = context.resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (9 * density).toInt()

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE262A2F"))
                cornerRadius = 999f
                setStroke((1 * density).toInt(), Color.parseColor("#26FFFFFF"))
            }
        }

        val dotSize = (9 * density).toInt()
        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginEnd = (8 * density).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF4D4D"))
            }
        }
        statusDot = dot

        val tText = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#F1F3F5"))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        timerText = tText

        val fText = TextView(context).apply {
            text = " · 60 FPS"
            setTextColor(Color.parseColor("#ADB5BD"))
            textSize = 11.5f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        fpsText = fText

        val mText = TextView(context).apply {
            text = " · MIC"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 11f
        }
        micText = mText

        pill.addView(dot)
        pill.addView(tText)
        pill.addView(fText)
        pill.addView(mText)

        var downRawX = 0f
        var downRawY = 0f
        var origX = 0
        var origY = 0
        var moved = false

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeOpacity()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    origX = params.x
                    origY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    val dm = context.resources.displayMetrics
                    val maxX = (dm.widthPixels - 180).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - 100).coerceAtLeast(0)
                    params.x = (origX + dx).coerceIn(0, maxX)
                    params.y = (origY + dy).coerceIn(0, maxY)
                    rootContainer?.let { runCatching { windowManager.updateViewLayout(it, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleRadialMenu()
                    }
                    scheduleAutoDim()
                    true
                }
                else -> false
            }
        }
        return pill
    }

    private fun buildRadialMenuRow(): LinearLayout {
        val density = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * density).toInt()
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F22B3036"))
                cornerRadius = 22 * density
                setStroke((1 * density).toInt(), Color.parseColor("#24FFFFFF"))
            }
        }

        fun makeActionChip(label: String, bgHex: String, textHex: String, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 11.5f
                setTextColor(Color.parseColor(textHex))
                setPadding((11 * density).toInt(), (8 * density).toInt(), (11 * density).toInt(), (8 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (4 * density).toInt()
                }
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(bgHex))
                    cornerRadius = 14 * density
                }
                setOnClickListener {
                    wakeOpacity()
                    onClick()
                    scheduleAutoDim()
                }
            }
        }

        val stopChip = makeActionChip("Stop", "#E53935", "#FFFFFF") {
            toggleRadialMenu(forceClose = true)
            onStop()
        }
        val pChip = makeActionChip("Pause", "#343A42", "#F1F3F5") { onPauseResume() }
        pauseBtn = pChip

        val mChip = makeActionChip("Mute", "#343A42", "#F1F3F5") { onToggleMute() }
        muteBtn = mChip

        val bChip = makeActionChip("Mark", "#343A42", "#F1F3F5") { onBookmark() }
        val hChip = makeActionChip("Hide", "#1F2327", "#ADB5BD") {
            toggleRadialMenu(forceClose = true)
            onHide()
        }

        row.addView(stopChip)
        row.addView(pChip)
        row.addView(mChip)
        row.addView(bChip)
        row.addView(hChip)
        return row
    }

    private fun toggleRadialMenu(forceClose: Boolean = false) {
        radialExpanded = if (forceClose) false else !radialExpanded
        radialMenuRow?.visibility = if (radialExpanded) View.VISIBLE else View.GONE
        wakeOpacity()
    }

    private fun wakeOpacity() {
        mainHandler.removeCallbacks(dimRunnable)
        rootContainer?.alpha = baseOpacity
    }

    private fun scheduleAutoDim() {
        mainHandler.removeCallbacks(dimRunnable)
        if (autoDimEnabled && !radialExpanded) {
            mainHandler.postDelayed(dimRunnable, 4000L)
        }
    }

    private fun observeRecorderState() {
        collectJob?.cancel()
        collectJob = scope.launch {
            RecordingController.state.collectLatest { st ->
                val sec = (st.elapsedMs / 1000L).coerceAtLeast(0L)
                val min = sec / 60L
                val rem = sec % 60L
                timerText?.text = String.format(Locale.US, "%02d:%02d", min, rem)
                fpsText?.text = " · ${st.performance.actualFps} FPS"
                micText?.text = if (st.micMuted) " · MUTE" else " · MIC"
                micText?.setTextColor(
                    Color.parseColor(if (st.micMuted) "#FF4D4D" else "#10B981")
                )
                pauseBtn?.text = if (st.phase == RecorderPhase.PAUSED) "Resume" else "Pause"
                muteBtn?.text = if (st.micMuted) "Unmute" else "Mute"

                val dotDrawable = statusDot?.background as? GradientDrawable
                dotDrawable?.setColor(
                    Color.parseColor(if (st.phase == RecorderPhase.PAUSED) "#F59E0B" else "#FF4D4D")
                )
            }
        }
    }
}
