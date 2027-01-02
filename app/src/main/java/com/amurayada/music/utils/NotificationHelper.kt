package com.amurayada.music.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.amurayada.music.R
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.service.DownloadActionReceiver
import com.amurayada.music.service.MediaDownloadService
import com.amurayada.music.MainActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

object NotificationHelper {
    const val CHANNEL_DOWNLOADS_ID = "omnivault_downloads"
    const val CHANNEL_COMPLETED_ID = "omnivault_completed"
    const val CHANNEL_CLIPBOARD_ID = "omnivault_clipboard"
    const val CHANNEL_UPDATES_ID = "omnivault_updates"

    private const val CLIPBOARD_NOTIFICATION_ID = 9001
    private const val UPDATE_NOTIFICATION_ID = 9002
    private const val SUMMARY_COMPLETED_ID = 4999
    private const val GROUP_COMPLETED = "aura_downloads_completed"
    private const val AURA_ACCENT_COLOR = 0xFF00E5FF.toInt()
    private const val AURA_ERROR_COLOR = 0xFFFF5252.toInt()
    const val NOTIFICATION_ID_BASE = 5000
    private const val NOTIFICATION_ID_BUCKETS = 100_000
    private const val MAX_THUMB_BYTES = 4_000_000
    private val channelsCreated = AtomicBoolean(false)

    private fun notificationIdFor(id: String): Int =
        NOTIFICATION_ID_BASE + ((id.hashCode() and 0x7FFFFFFF) % NOTIFICATION_ID_BUCKETS)

    /**
     * Descarga o decodifica en background una miniatura pequeña para `setLargeIcon`.
     * Debe llamarse siempre fuera del hilo principal (Dispatchers.IO).
     */
    fun loadThumbnailBitmap(source: String?, maxSizePx: Int = 192): Bitmap? {
        if (source.isNullOrBlank()) return null
        return try {
            val bytes = if (source.startsWith("http://") || source.startsWith("https://")) {
                if (!SafeHttpUrlValidator.isSafeHttpUrl(source, allowHttp = false)) return null
                val conn = (URL(source).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    instanceFollowRedirects = false
                }
                conn.useInputStreamBytes()
            } else {
                val f = File(source)
                if (f.exists() && f.length() in 1L..MAX_THUMB_BYTES.toLong()) f.readBytes() else null
            } ?: return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxSizePx * 2 || bounds.outHeight / sampleSize > maxSizePx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    private fun HttpURLConnection.useInputStreamBytes(): ByteArray? = try {
        if (responseCode in 200..299) {
            val len = contentLengthLong
            if (len > MAX_THUMB_BYTES) return null
            inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_THUMB_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } else null
    } finally {
        disconnect()
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && channelsCreated.compareAndSet(false, true)) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Canal 1: Progreso de descargas (silencioso para no molestar continuamente)
            val downloadChannel = NotificationChannel(
                CHANNEL_DOWNLOADS_ID,
                "Descargas en Curso",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progreso en tiempo real de descargas activas"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }

            // Canal 2: Descargas completadas (con sonido y vibración)
            val completedChannel = NotificationChannel(
                CHANNEL_COMPLETED_ID,
                "Descargas Completadas",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones de archivos descargados con éxito"
                enableVibration(true)
                setShowBadge(true)
            }

            // Canal 3: Detección estilo Snaptube
            val clipboardChannel = NotificationChannel(
                CHANNEL_CLIPBOARD_ID,
                "Detección de Enlaces (Estilo Snaptube)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisos rápidos cuando copias un enlace multimedia"
                enableVibration(true)
                setShowBadge(true)
            }

            // Canal 4: Actualizaciones oficiales del sistema
            val updatesChannel = NotificationChannel(
                CHANNEL_UPDATES_ID,
                "Actualizaciones de OmniVault",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones de nuevas versiones disponibles"
                enableVibration(true)
                setShowBadge(true)
            }

            manager.createNotificationChannel(downloadChannel)
            manager.createNotificationChannel(completedChannel)
            manager.createNotificationChannel(clipboardChannel)
            manager.createNotificationChannel(updatesChannel)
        }
    }

    // =========================================================================
    // NOTIFICACIONES DE FOREGROUND SERVICE (segundo plano persistente)
    // =========================================================================

    /**
     * Notificación mínima inicial que el Foreground Service publica inmediatamente al crearse.
     * Requerida por Android 8+ antes de cualquier trabajo asíncrono.
     */
    fun buildForegroundServiceNotification(context: Context): NotificationCompat.Builder {
        createNotificationChannels(context)
        val openPendingIntent = openMainActivityPendingIntent(context, 300)
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle("Aura Player")
            .setContentText("Listo para descargar…")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPendingIntent)
    }

    /**
     * Notificación del Foreground Service mostrando el progreso de la descarga activa.
     * Se actualiza continuamente vía startForeground() mientras el servicio esté vivo.
     *
     * @param title         Título del contenido que se está descargando
     * @param progress      Porcentaje 0-100
     * @param speed         Texto de velocidad, ej. "1.4 MB/s"
     * @param indeterminate true cuando no se conoce el tamaño total (anima infinitamente)
     */
    fun buildForegroundProgressNotification(
        context: Context,
        title: String,
        progress: Int,
        speed: String,
        indeterminate: Boolean = false,
        cancelTaskId: String? = null,
        cancelAll: Boolean = false
    ): NotificationCompat.Builder {
        createNotificationChannels(context)
        val openPendingIntent = openMainActivityPendingIntent(context, 301)

        val progressText = when {
            indeterminate || progress <= 0 -> speed.ifBlank { "Preparando descarga…" }
            else                           -> "$progress%  •  $speed"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setColor(AURA_ACCENT_COLOR)
            .setSubText("Descargando")
            .setContentTitle(title)
            .setContentText(progressText)
            .setProgress(100, if (indeterminate) 0 else progress, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openPendingIntent)

        if (cancelAll) {
            val cancelAllIntent = Intent(context, com.amurayada.music.service.DownloadActionReceiver::class.java).apply {
                action = com.amurayada.music.service.DownloadActionReceiver.ACTION_CANCEL_ALL
            }
            val cancelAllPendingIntent = PendingIntent.getBroadcast(
                context,
                302,
                cancelAllIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar todas", cancelAllPendingIntent)
        } else if (!cancelTaskId.isNullOrBlank()) {
            val cancelIntent = Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_CANCEL_SINGLE
                putExtra(MediaDownloadService.EXTRA_TASK_ID, cancelTaskId)
            }
            val cancelPendingIntent = PendingIntent.getBroadcast(
                context,
                cancelTaskId.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelPendingIntent)
        }
        return builder
    }

    // =========================================================================
    // NOTIFICACIÓN INDIVIDUAL POR DESCARGA (con botón Cancelar)
    // =========================================================================

    /**
     * Construye la notificación de progreso individual en tiempo real.
     * Cada descarga tiene su propia notificación con ID único.
     */
    fun buildProgressNotification(context: Context, item: DownloadItem): NotificationCompat.Builder {
        createNotificationChannels(context)
        val cancelIntent = Intent(context, DownloadActionReceiver::class.java).apply {
            action = DownloadActionReceiver.ACTION_CANCEL_SINGLE
            putExtra(MediaDownloadService.EXTRA_TASK_ID, item.id)
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            item.id.hashCode(),
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isIndeterminate = item.status.name == "FETCHING_METADATA" ||
            item.status.name == "PROCESSING" ||
            item.status.name == "QUEUED" ||
            item.progress <= 0
        val progressText = when {
            item.status.name == "FETCHING_METADATA" -> item.speedText.ifBlank { "Preparando descarga…" }
            item.status.name == "PROCESSING"        -> item.speedText.ifBlank { "Procesando audio y metadatos…" }
            item.progress > 0 -> "${item.progress}%  •  ${item.speedText}"
            else -> item.speedText.ifBlank { "Preparando descarga…" }
        }

        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle(item.title.ifBlank { "Descargando…" })
            .setContentText(progressText)
            .setProgress(100, if (isIndeterminate) 0 else item.progress, isIndeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openMainActivityPendingIntent(context, 201))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelPendingIntent)
    }

    // =========================================================================
    // NOTIFICACIÓN DE COMPLETADO
    // =========================================================================

    /**
     * Muestra la notificación de descarga completada con carátula, agrupación y reproducción directa en Aura Player.
     */
    fun showCompletedNotification(
        context: Context,
        item: DownloadItem,
        largeIcon: Bitmap? = null
    ) {
        createNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifId = notificationIdFor(item.id)

        val localPath = item.localFilePath
        val mediaUri: Uri? = when {
            localPath.isNullOrBlank() -> null
            localPath.startsWith("content://") -> Uri.parse(localPath)
            else -> {
                val file = File(localPath)
                if (file.exists()) {
                    try {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    } catch (_: Exception) {
                        null
                    }
                } else null
            }
        }

        val extLabel = item.format.extension.uppercase()
        val detailText = buildString {
            append(extLabel)
            if (item.fileSizeFormatted.isNotBlank()) {
                append(" • ")
                append(item.fileSizeFormatted)
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETED_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setColor(AURA_ACCENT_COLOR)
            .setSubText("Descarga completada")
            .setContentTitle(item.title.ifBlank { "Archivo descargado" })
            .setContentText(detailText)
            .setGroup(GROUP_COMPLETED)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        if (mediaUri != null) {
            try {
                // Toque sobre la notificación o "Reproducir" → abre y reproduce dentro de Aura Player
                val playIntent = Intent(context, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_PLAY_DOWNLOADED
                    putExtra(MainActivity.EXTRA_MEDIA_PATH, localPath ?: "")
                    putExtra(MainActivity.EXTRA_MEDIA_URI, mediaUri.toString())
                    putExtra(MainActivity.EXTRA_MEDIA_TITLE, item.title)
                    putExtra(MainActivity.EXTRA_MEDIA_IS_VIDEO, !item.format.isAudio)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                val playPendingIntent = PendingIntent.getActivity(
                    context, notifId * 10 + 1, playIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.setContentIntent(playPendingIntent)
                builder.addAction(android.R.drawable.ic_media_play, "Reproducir", playPendingIntent)

                // Acción de Compartir con ClipData y permisos propagados en API 29–36
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = item.format.mimeType
                    putExtra(Intent.EXTRA_STREAM, mediaUri)
                    clipData = ClipData.newRawUri(item.title, mediaUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val shareIntent = Intent.createChooser(sendIntent, "Compartir ${item.title}").apply {
                    clipData = ClipData.newRawUri(item.title, mediaUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val sharePendingIntent = PendingIntent.getActivity(
                    context, notifId * 10 + 2, shareIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_menu_share, "Compartir", sharePendingIntent)

            } catch (_: Exception) {}
        } else {
            builder.setContentIntent(openMainActivityPendingIntent(context, notifId * 10 + 3))
        }

        manager.notify(notifId, builder.build())

        // Si hay 2+ descargas completadas visibles, mostrar resumen agrupado
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val activeCount = manager.activeNotifications.count {
                    it.groupKey?.contains(GROUP_COMPLETED) == true && it.id != SUMMARY_COMPLETED_ID
                }
                if (activeCount >= 2) {
                    val summary = NotificationCompat.Builder(context, CHANNEL_COMPLETED_ID)
                        .setSmallIcon(R.drawable.ic_notification_download)
                        .setColor(AURA_ACCENT_COLOR)
                        .setSubText("Aura Player")
                        .setContentTitle("$activeCount descargas completadas")
                        .setContentText("Toca para ver en tu biblioteca")
                        .setGroup(GROUP_COMPLETED)
                        .setGroupSummary(true)
                        .setAutoCancel(true)
                        .setContentIntent(openMainActivityPendingIntent(context, SUMMARY_COMPLETED_ID))
                        .build()
                    manager.notify(SUMMARY_COMPLETED_ID, summary)
                }
            } catch (_: Exception) {}
        }
    }

    // =========================================================================
    // NOTIFICACIÓN DE ERROR
    // =========================================================================

    /**
     * Muestra la notificación de error en caso de fallo con botón real de Reintentar vía BroadcastReceiver.
     */
    fun showErrorNotification(
        context: Context,
        item: DownloadItem,
        clipStartSec: Long? = null,
        clipEndSec: Long? = null
    ) {
        createNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifId = notificationIdFor(item.id)

        val shortReason = (item.errorReason ?: "Error de red o enlace no soportado")
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.take(120)
            ?: "Error de red o enlace no soportado"

        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setColor(AURA_ERROR_COLOR)
            .setSubText("Error al descargar")
            .setContentTitle(item.title.ifBlank { "Descarga fallida" })
            .setContentText(shortReason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shortReason))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openMainActivityPendingIntent(context, notifId * 10 + 4))

        if (item.url.isNotBlank()) {
            val retryIntent = Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_RETRY_DOWNLOAD
                putExtra(MediaDownloadService.EXTRA_URL, item.url)
                putExtra(MediaDownloadService.EXTRA_FORMAT, item.format.name)
                putExtra(MediaDownloadService.EXTRA_PROCESS_ID, item.id)
                putExtra(DownloadActionReceiver.EXTRA_NOTIF_ID, notifId)
                if (clipStartSec != null && clipEndSec != null && clipStartSec >= 0L && clipEndSec > clipStartSec) {
                    putExtra(MediaDownloadService.EXTRA_CLIP_START_SEC, clipStartSec)
                    putExtra(MediaDownloadService.EXTRA_CLIP_END_SEC, clipEndSec)
                }
            }
            val retryPendingIntent = PendingIntent.getBroadcast(
                context,
                notifId * 10 + 5,
                retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_popup_sync, "Reintentar", retryPendingIntent)
        }

        val safeErrorReason = (item.errorReason ?: shortReason).take(3000)
        val errorReport = buildString {
            appendLine("Aura Player v${com.amurayada.music.BuildConfig.VERSION_NAME}")
            if (item.title.isNotBlank()) appendLine("Título: ${item.title}")
            appendLine("URL: ${item.url}")
            appendLine("Formato: ${item.format.name}")
            appendLine("Error: $safeErrorReason")
        }.trim()
        val copyErrorIntent = Intent(context, com.amurayada.music.service.DownloadActionReceiver::class.java).apply {
            action = com.amurayada.music.service.DownloadActionReceiver.ACTION_COPY_ERROR
            putExtra(com.amurayada.music.service.DownloadActionReceiver.EXTRA_ERROR_REPORT, errorReport)
        }
        val copyErrorPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId * 10 + 6,
            copyErrorIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(android.R.drawable.ic_menu_edit, "Copiar error", copyErrorPendingIntent)

        manager.notify(notifId, builder.build())
    }

    // =========================================================================
    // DETECCIÓN DE PORTAPAPELES (Estilo Snaptube)
    // =========================================================================

    /**
     * Muestra la notificación interactiva estilo Snaptube cuando se copia un enlace.
     */
    fun showClipboardDetectedNotification(context: Context, detectedUrl: String) {
        createNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openIntent = Intent(context, com.amurayada.music.QuickDownloadActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, detectedUrl)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context, 101, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Acción: M4A HQ (audio por defecto)
        val audioIntent = Intent(context, MediaDownloadService::class.java).apply {
            action = MediaDownloadService.ACTION_START_DOWNLOAD
            putExtra(MediaDownloadService.EXTRA_URL, detectedUrl)
            putExtra(MediaDownloadService.EXTRA_FORMAT, MediaFormat.M4A.name)
        }
        val audioPendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context, 102, audioIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                context, 102, audioIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        // Acción: MP4
        val mp4Intent = Intent(context, MediaDownloadService::class.java).apply {
            action = MediaDownloadService.ACTION_START_DOWNLOAD
            putExtra(MediaDownloadService.EXTRA_URL, detectedUrl)
            putExtra(MediaDownloadService.EXTRA_FORMAT, MediaFormat.MP4_1080.name)
        }
        val mp4PendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context, 103, mp4Intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                context, 103, mp4Intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val platform = com.amurayada.music.model.PlatformType.fromUrl(detectedUrl)

        val builder = NotificationCompat.Builder(context, CHANNEL_CLIPBOARD_ID)
            .setSmallIcon(com.amurayada.music.R.drawable.ic_notification_music)
            .setContentTitle("✦ OmniVault: [${platform.displayName}] detectado")
            .setContentText("Enlace multimedia copiado. ¿Deseas descargarlo ahora?")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Enlace: $detectedUrl\nElige el formato para iniciar la descarga de inmediato.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "🎵 M4A HQ", audioPendingIntent)
            .addAction(0, "🎬 MP4 1080p", mp4PendingIntent)

        manager.notify(CLIPBOARD_NOTIFICATION_ID, builder.build())
    }

    // =========================================================================
    // ACTUALIZACIONES DE LA APP
    // =========================================================================

    /**
     * Notificación cuando hay una nueva versión oficial de OmniVault disponible.
     */
    fun showUpdateNotification(context: Context, version: String, apkUrl: String, changelog: String) {
        createNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("trigger_update", true)
            putExtra("update_version", version)
            putExtra("update_url", apkUrl)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, UPDATE_NOTIFICATION_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_UPDATES_ID)
            .setSmallIcon(com.amurayada.music.R.drawable.ic_notification_music)
            .setContentTitle("🚀 Actualización disponible: OmniVault v$version")
            .setContentText("Toca aquí para actualizar automáticamente con 1 solo toque.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("✦ Nueva versión disponible: v$version\n\n$changelog\n\nToca para descargar e instalar automáticamente.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        manager.notify(UPDATE_NOTIFICATION_ID, builder.build())
    }

    /**
     * Progreso de la descarga de actualización del APK.
     */
    fun showUpdateProgressNotification(context: Context, progress: Int, speed: String) {
        createNotificationChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val builder = NotificationCompat.Builder(context, CHANNEL_UPDATES_ID)
            .setSmallIcon(R.drawable.ic_notification_download)
            .setContentTitle("⚡ Descargando actualización OmniVault…")
            .setContentText("$progress% completado  •  $speed")
            .setProgress(100, progress, progress == 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)

        manager.notify(UPDATE_NOTIFICATION_ID, builder.build())
    }

    // =========================================================================
    // UTILIDADES
    // =========================================================================

    fun cancelNotification(context: Context, notifId: Int) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notifId)
    }

    private fun openMainActivityPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
