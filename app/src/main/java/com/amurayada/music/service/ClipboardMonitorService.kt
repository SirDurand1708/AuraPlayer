package com.amurayada.music.service

import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.amurayada.music.R
import com.amurayada.music.utils.NotificationHelper
import com.amurayada.music.utils.UrlUtils

class ClipboardMonitorService : Service(), ClipboardManager.OnPrimaryClipChangedListener {

    private var clipboardManager: ClipboardManager? = null
    private var lastHandledUrl: String? = null

    companion object {
        const val ACTION_START_MONITORING = "com.omnivault.media.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.omnivault.media.STOP_MONITORING"
        private const val FOREGROUND_NOTIFICATION_ID = 9003

        fun startService(context: Context) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                return
            }
            val intent = Intent(context, ClipboardMonitorService::class.java).apply {
                action = ACTION_START_MONITORING
            }
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun stopService(context: Context) {
            try {
                context.stopService(Intent(context, ClipboardMonitorService::class.java))
            } catch (_: Exception) {}
        }
    }

    @Volatile
    private var failedToStartForeground = false

    override fun onCreate() {
        super.onCreate()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            failedToStartForeground = true
            stopSelf()
            return
        }
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(this)
        startForegroundServiceNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q || failedToStartForeground) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP_MONITORING) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startForegroundServiceNotification() {
        NotificationHelper.createNotificationChannels(this)

        val notification = NotificationCompat.Builder(this, NotificationHelper.CHANNEL_DOWNLOADS_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle("Aura Player Activo")
            .setContentText("Supervisando enlaces copiados...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()

        try {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            failedToStartForeground = true
            com.amurayada.music.utils.AuraLogger.e("ClipboardMonitor", "startForeground error", e)
            stopSelf()
        }
    }

    override fun onPrimaryClipChanged() {
        try {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount == 0) return

            val item = clip.getItemAt(0)
            val text = item.text?.toString() ?: return

            val extractedUrl = UrlUtils.extractUrlFromText(text) ?: return

            // Comprobar si es un enlace multimedia soportado y que no sea repetido
            if (UrlUtils.isSupportedMediaUrl(extractedUrl) && extractedUrl != lastHandledUrl) {
                lastHandledUrl = extractedUrl
                NotificationHelper.showClipboardDetectedNotification(this, extractedUrl)
            }
        } catch (_: Exception) {}
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
