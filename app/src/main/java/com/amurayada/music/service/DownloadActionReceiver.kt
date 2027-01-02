package com.amurayada.music.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.amurayada.music.downloader.UniversalDownloadEngine
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.model.MediaFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receptor ligero de acciones de notificación de descarga.
 * Usa BroadcastReceiver con `goAsync()` para garantizar commits en Room sin
 * provocar ForegroundServiceDidNotStartInTimeException en Android 8–16.
 */
class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_ERROR = "com.omnivault.media.ACTION_COPY_ERROR"
        const val ACTION_CANCEL_ALL = "com.omnivault.media.ACTION_CANCEL_ALL"
        const val ACTION_CANCEL_SINGLE = "com.omnivault.media.ACTION_CANCEL_SINGLE"
        const val ACTION_RETRY_DOWNLOAD = "com.omnivault.media.ACTION_RETRY_DOWNLOAD"
        const val EXTRA_ERROR_REPORT = "extra_error_report"
        const val EXTRA_NOTIF_ID = "extra_notif_id"

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        when (intent?.action) {
            ACTION_COPY_ERROR -> {
                val report = intent.getStringExtra(EXTRA_ERROR_REPORT).orEmpty()
                if (report.isNotBlank()) {
                    try {
                        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Error de descarga", report))
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Toast.makeText(appContext, "Reporte de error copiado", Toast.LENGTH_SHORT).show()
                        }
                    } catch (_: Exception) {}
                }
            }

            ACTION_CANCEL_SINGLE -> {
                val taskId = intent.getStringExtra(MediaDownloadService.EXTRA_TASK_ID) ?: return
                val pendingResult = goAsync()
                receiverScope.launch {
                    try {
                        UniversalDownloadEngine.getInstance(appContext).cancelDownloadAndAwait(taskId)
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_CANCEL_ALL -> {
                val pendingResult = goAsync()
                receiverScope.launch {
                    try {
                        val engine = UniversalDownloadEngine.getInstance(appContext)
                        val activeIds = engine.downloadsState.value.values
                            .filter { engine.isActiveStatus(it.status) }
                            .map { it.processId }
                        activeIds.forEach { engine.cancelDownloadAndAwait(it) }
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_RETRY_DOWNLOAD -> {
                val url = intent.getStringExtra(MediaDownloadService.EXTRA_URL).orEmpty()
                if (url.isBlank()) return
                val formatKey = intent.getStringExtra(MediaDownloadService.EXTRA_FORMAT) ?: MediaFormat.M4A.name
                val format = MediaFormat.fromKey(formatKey)
                val processId = intent.getStringExtra(MediaDownloadService.EXTRA_PROCESS_ID)
                val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                val clipRange = if (
                    intent.hasExtra(MediaDownloadService.EXTRA_CLIP_START_SEC) &&
                    intent.hasExtra(MediaDownloadService.EXTRA_CLIP_END_SEC)
                ) {
                    VideoClipRange(
                        startSec = intent.getLongExtra(MediaDownloadService.EXTRA_CLIP_START_SEC, -1L),
                        endSec = intent.getLongExtra(MediaDownloadService.EXTRA_CLIP_END_SEC, -1L)
                    ).takeIf { it.isValid() }
                } else {
                    null
                }
                if (notifId > 0) {
                    try {
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        nm?.cancel(notifId)
                    } catch (_: Exception) {}
                }
                val pendingResult = goAsync()
                receiverScope.launch {
                    try {
                        val engine = UniversalDownloadEngine.getInstance(appContext)
                        if (!processId.isNullOrBlank()) {
                            engine.cancelDownloadAndAwait(processId)
                        }
                        val started = MediaDownloadService.startDownload(
                            context = appContext,
                            url = url,
                            format = format,
                            processId = processId,
                            clipRange = clipRange
                        )
                        if (!started) {
                            engine.enqueueDownload(url, format, processId, clipRange)
                        }
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
