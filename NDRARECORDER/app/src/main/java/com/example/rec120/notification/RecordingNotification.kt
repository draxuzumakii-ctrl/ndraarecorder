package com.example.rec120.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.rec120.MainActivity
import com.example.rec120.record.RecorderPhase
import com.example.rec120.record.RecorderService
import java.util.Locale

class RecordingNotification(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "ndrarecorder_recording_channel"
        const val NOTIFICATION_ID = 1201
    }

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "NDRARECORDER Recording Session",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Menampilkan status perekaman aktif dan kontrol cepat."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun buildNotification(
        phase: RecorderPhase,
        elapsedMs: Long,
        micMuted: Boolean,
        bookmarkCount: Int
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formattedTime = formatElapsed(elapsedMs)
        val title = when (phase) {
            RecorderPhase.PREPARING -> "NDRARECORDER · Menyiapkan pipeline..."
            RecorderPhase.PAUSED -> "NDRARECORDER · Dijeda ($formattedTime)"
            RecorderPhase.STOPPING,
            RecorderPhase.FINALIZING -> "NDRARECORDER · Menyimpan MP4..."
            else -> "NDRARECORDER · Merekam ($formattedTime)"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(title)
            .setContentText("Bookmarks: $bookmarkCount · Mic: ${if (micMuted) "Muted" else "Active"}")
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)

        if (phase == RecorderPhase.RECORDING || phase == RecorderPhase.PAUSED) {
            val pauseAction = if (phase == RecorderPhase.PAUSED) {
                RecorderService.ACTION_RESUME to "Resume"
            } else {
                RecorderService.ACTION_PAUSE to "Pause"
            }
            builder.addAction(
                0,
                pauseAction.second,
                servicePendingIntent(pauseAction.first, 201)
            )
            builder.addAction(
                0,
                if (micMuted) "Unmute" else "Mute",
                servicePendingIntent(RecorderService.ACTION_TOGGLE_MUTE, 202)
            )
            builder.addAction(
                0,
                "Bookmark",
                servicePendingIntent(RecorderService.ACTION_BOOKMARK, 203)
            )
            builder.addAction(
                0,
                "Stop",
                servicePendingIntent(RecorderService.ACTION_STOP, 204)
            )
        }

        return builder.build()
    }

    fun notifyUpdate(notification: Notification) {
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, RecorderService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatElapsed(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val h = sec / 3600L
        val m = (sec % 3600L) / 60L
        val s = sec % 60L
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }
}
