package com.skydroid.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.skydroid.app.MainActivity
import com.skydroid.app.R
import com.skydroid.app.SkydroidApplication
import com.skydroid.app.session.SessionUiState

class SkydroidForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    private var activeInstance = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        activeInstance = true
        instance = this
    }

    override fun onDestroy() {
        activeInstance = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = (application as SkydroidApplication).session
        when (intent?.action) {
            ACTION_STOP -> {
                session.stop()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL -> {
                session.cancelConfirmation()
                return START_STICKY
            }
            ACTION_SWITCH_MODE -> {
                session.cycleQuickMode()
            }
            ACTION_UPDATE -> {
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification(session.state.value))
                return START_STICKY
            }
        }
        val notification = buildNotification(session.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Skydroid Session", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Live voice agent status with quick Stop, Cancel, and Mode Switch buttons"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(state: SessionUiState): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, SkydroidForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelPi = PendingIntent.getService(
            this, 2,
            Intent(this, SkydroidForegroundService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val switchPi = PendingIntent.getService(
            this, 3,
            Intent(this, SkydroidForegroundService::class.java).setAction(ACTION_SWITCH_MODE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (state.countdown != null) "${state.label} (${state.countdown}s)" else "${state.label} · ${state.engineMode.shortTitle}"
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_skydroid)
            .setContentTitle(title)
            .setContentText(state.heard.ifBlank { "Say what you want done." })
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        if (state.countdown != null) {
            builder.addAction(0, "Cancel (${state.countdown})", cancelPi)
        } else {
            builder.addAction(0, "Stop", stopPi)
        }
        builder.addAction(0, "Switch Mode", switchPi)
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "skydroid.session"
        const val NOTIFICATION_ID = 4201
        const val ACTION_START = "skydroid.ACTION_START"
        const val ACTION_STOP = "skydroid.ACTION_STOP"
        const val ACTION_CANCEL = "skydroid.ACTION_CANCEL"
        const val ACTION_SWITCH_MODE = "skydroid.ACTION_SWITCH_MODE"
        const val ACTION_UPDATE = "skydroid.ACTION_UPDATE"

        @Volatile private var lastUpdateMs = 0L
        @Volatile private var instance: SkydroidForegroundService? = null

        fun start(context: Context) {
            val intent = Intent(context, SkydroidForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, state: SessionUiState) {
            val now = System.currentTimeMillis()
            if (now - lastUpdateMs < 250L && state.countdown == null) return
            lastUpdateMs = now
            val svc = instance ?: return
            if (!svc.activeInstance) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIFICATION_ID, svc.buildNotification(state))
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, SkydroidForegroundService::class.java))
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }
}
