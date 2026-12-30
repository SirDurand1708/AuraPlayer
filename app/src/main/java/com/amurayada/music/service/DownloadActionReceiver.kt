package com.amurayada.music.service

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.amurayada.music.downloader.UniversalDownloadEngine

/**
 * Receptor ligero de acciones de notificación de descarga.
 * Usa BroadcastReceiver en vez de ForegroundService para evitar
 * ForegroundServiceDidNotStartInTimeException y no consumir cuota dataSync en Android 15/16.
 */
class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_ERROR = "com.omnivault.media.ACTION_COPY_ERROR"
        const val ACTION_CANCEL_ALL = "com.omnivault.media.ACTION_CANCEL_ALL"
        const val EXTRA_ERROR_REPORT = "extra_error_report"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_COPY_ERROR -> {
                val report = intent.getStringExtra(EXTRA_ERROR_REPORT).orEmpty()
                if (report.isNotBlank()) {
                    try {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Error de descarga", report))
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            Toast.makeText(context, "Reporte de error copiado", Toast.LENGTH_SHORT).show()
                        }
                    } catch (_: Exception) {}
                }
            }

            ACTION_CANCEL_ALL -> {
                try {
                    val engine = UniversalDownloadEngine.getInstance(context)
                    val activeIds = engine.downloadsState.value.values
                        .filter { engine.isActiveStatus(it.status) }
                        .map { it.processId }
                    activeIds.forEach { engine.cancelDownload(it) }
                } catch (_: Exception) {}
            }
        }
    }
}
