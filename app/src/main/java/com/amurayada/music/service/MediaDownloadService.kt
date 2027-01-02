package com.amurayada.music.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.amurayada.music.downloader.DownloadEvent
import com.amurayada.music.downloader.UniversalDownloadEngine
import com.amurayada.music.downloader.UniversalDownloadState
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.NotificationHelper
import com.amurayada.music.utils.StorageHelper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Servicio en segundo plano (Foreground Service) oficial de OmniVault.
 *
 * Mantiene la descarga activa al 100% incluso cuando:
 *  - La aplicación está minimizada
 *  - El usuario usa otra aplicación
 *  - La pantalla del celular está apagada / bloqueada (vía WakeLock parcial)
 */
class MediaDownloadService : Service() {

    companion object {
        const val ACTION_START_DOWNLOAD = "com.omnivault.media.START_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.omnivault.media.CANCEL_DOWNLOAD"
        const val ACTION_CANCEL_ALL = "com.omnivault.media.CANCEL_ALL"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_FORMAT = "extra_format"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_PROCESS_ID = "extra_process_id"
        const val EXTRA_CLIP_START_SEC = "extra_clip_start_sec"
        const val EXTRA_CLIP_END_SEC = "extra_clip_end_sec"

        const val FOREGROUND_SERVICE_NOTIF_ID = 4001
        private const val WAKELOCK_TAG = "OmniVault:MediaDownloadWakeLock"
        private const val PROGRESS_NOTIFY_THROTTLE_MS = 500L
        private val downloadEventObserverStarted = java.util.concurrent.atomic.AtomicBoolean(false)

        /** Scope de aplicación para que `onDestroy()` jamás cancele la notificación de completado/error. */
        private val notificationScope = CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO +
                CoroutineExceptionHandler { _, t ->
                    com.amurayada.music.utils.LocalCrashLogger.logError("MediaDownloadService", "Error en notificationScope", t)
                }
        )

        /**
         * Lanza el servicio en segundo plano de forma segura para Android 8+.
         * Devuelve `true` si el sistema aceptó iniciar el servicio, o `false` si fue bloqueado.
         */
        fun startDownload(
            context: Context,
            url: String,
            format: MediaFormat,
            processId: String? = null,
            clipRange: VideoClipRange? = null
        ): Boolean {
            NotificationHelper.createNotificationChannels(context)
            val intent = Intent(context, MediaDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_FORMAT, format.name)
                if (processId != null) {
                    putExtra(EXTRA_PROCESS_ID, processId)
                }
                if (clipRange != null && clipRange.isValid()) {
                    putExtra(EXTRA_CLIP_START_SEC, clipRange.startSec)
                    putExtra(EXTRA_CLIP_END_SEC, clipRange.endSec)
                }
            }
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("MediaDownloadService", "startForegroundService failed, falling back to startService", e)
                try {
                    context.startService(intent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }

        /** Cancela una descarga activa */
        fun cancelDownload(context: Context, taskId: String) {
            try {
                UniversalDownloadEngine.getInstance(context).cancelDownload(taskId)
            } catch (_: Exception) {}
        }
    }

    private var universalEngine: UniversalDownloadEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var isInForeground = false

    @Volatile
    private var failedToStartForeground = false

    @Volatile
    private var hasObservedActiveDownload = false

    private var lastProgressNotifMs = 0L
    private var lastNotifSignature = ""

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createNotificationChannels(this)
        universalEngine = UniversalDownloadEngine.getInstance(this)

        try {
            val initialNotif = NotificationHelper.buildForegroundServiceNotification(this).build()
            if (!promoteToForeground(initialNotif)) {
                failedToStartForeground = true
                stopSelf()
                return
            }
        } catch (e: Exception) {
            failedToStartForeground = true
            com.amurayada.music.utils.AuraLogger.e("MediaDownloadService", "Error posting initial notification", e)
            stopSelf()
            return
        }

        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG)?.apply {
                setReferenceCounted(false)
            }
        } catch (_: Exception) {}

        val engine = universalEngine ?: return
        val appContext = applicationContext

        serviceScope.launch {
            engine.downloadsState.collect { stateMap ->
                val active = stateMap.values.filter { engine.isActiveStatus(it.status) }
                if (active.isNotEmpty()) {
                    hasObservedActiveDownload = true
                    acquireWakeLockIfNeeded()
                    val current = active.firstOrNull {
                        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PROCESSING
                    } ?: active.first()
                    val baseTitle = current.title.ifBlank { "Analizando enlace…" }
                    val notifTitle = if (active.size > 1) "[${active.size} en cola] $baseTitle" else baseTitle
                    val progressInt = (current.progress * 100f).toInt().coerceIn(0, 100)
                    val isIndeterminate = current.progress <= 0f ||
                        current.status == DownloadStatus.QUEUED ||
                        current.status == DownloadStatus.FETCHING_METADATA ||
                        current.status == DownloadStatus.PROCESSING

                    val signature = "${active.size}|${current.processId}|${current.status}|$notifTitle|$isIndeterminate"
                    val now = SystemClock.elapsedRealtime()
                    val shouldNotify = !isInForeground ||
                        signature != lastNotifSignature ||
                        progressInt >= 100 ||
                        now - lastProgressNotifMs >= PROGRESS_NOTIFY_THROTTLE_MS

                    if (shouldNotify) {
                        lastNotifSignature = signature
                        lastProgressNotifMs = now
                        val notif = NotificationHelper.buildForegroundProgressNotification(
                            context = this@MediaDownloadService,
                            title = notifTitle,
                            progress = progressInt,
                            speed = current.speedText,
                            indeterminate = isIndeterminate,
                            cancelTaskId = if (active.size == 1) current.processId else null,
                            cancelAll = active.size > 1
                        ).build()
                        promoteToForeground(notif)
                    }
                } else if (hasObservedActiveDownload) {
                    stopForegroundAndSelf()
                }
            }
        }

        if (downloadEventObserverStarted.compareAndSet(false, true)) {
            notificationScope.launch {
                engine.downloadEvents.collect { event ->
                    when (event) {
                        is DownloadEvent.Completed -> {
                            val item = event.state.toDownloadItem()
                            notificationScope.launch {
                                val art = NotificationHelper.loadThumbnailBitmap(item.thumbnailUrl)
                                try {
                                    NotificationHelper.showCompletedNotification(
                                        appContext,
                                        item,
                                        largeIcon = art
                                    )
                                } catch (_: SecurityException) {}
                            }
                        }

                        is DownloadEvent.Failed -> {
                            val state = event.state
                            val item = state.toDownloadItem()
                            notificationScope.launch {
                                try {
                                    NotificationHelper.showErrorNotification(
                                        context = appContext,
                                        item = item,
                                        clipStartSec = state.clipRange?.startSec,
                                        clipEndSec = state.clipRange?.endSec
                                    )
                                } catch (_: SecurityException) {}
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = universalEngine ?: UniversalDownloadEngine.getInstance(this).also { universalEngine = it }

        // Garantizar startForeground() en TODOS los caminos de onStartCommand cuando se invocó startForegroundService
        if (!isInForeground && !failedToStartForeground) {
            val initialNotif = NotificationHelper.buildForegroundServiceNotification(this).build()
            if (!promoteToForeground(initialNotif)) {
                failedToStartForeground = true
            }
        }

        if (failedToStartForeground) {
            // Si falló la promoción a FGS, encolar de respaldo para no perder la descarga pedida
            if (intent?.action == ACTION_START_DOWNLOAD) {
                val url = intent.getStringExtra(EXTRA_URL)
                val format = MediaFormat.fromKey(intent.getStringExtra(EXTRA_FORMAT) ?: MediaFormat.M4A.name)
                val processId = intent.getStringExtra(EXTRA_PROCESS_ID)
                val clipRange = extractClipRange(intent)
                if (!url.isNullOrBlank()) {
                    engine.enqueueDownload(url, format, processId, clipRange)
                }
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (intent == null) {
            if (engine.downloadsState.value.values.none { engine.isActiveStatus(it.status) }) {
                stopForegroundAndSelf(startId)
            }
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_START_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL)
                val formatKey = intent.getStringExtra(EXTRA_FORMAT) ?: MediaFormat.M4A.name
                val format = MediaFormat.fromKey(formatKey)
                val processId = intent.getStringExtra(EXTRA_PROCESS_ID)
                val clipRange = extractClipRange(intent)

                if (!url.isNullOrBlank()) {
                    acquireWakeLockIfNeeded()
                    hasObservedActiveDownload = true
                    engine.enqueueDownload(url, format, processId, clipRange)
                } else if (engine.downloadsState.value.values.none { engine.isActiveStatus(it.status) }) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_CANCEL_DOWNLOAD -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    engine.cancelDownload(taskId)
                }
                if (engine.downloadsState.value.values.none { engine.isActiveStatus(it.status) }) {
                    stopForegroundAndSelf(startId)
                }
            }

            ACTION_CANCEL_ALL -> {
                val activeIds = engine.downloadsState.value.values
                    .filter { engine.isActiveStatus(it.status) }
                    .map { it.processId }
                activeIds.forEach { engine.cancelDownload(it) }
                stopForegroundAndSelf(startId)
            }
        }

        return START_NOT_STICKY
    }

    private fun extractClipRange(intent: Intent): VideoClipRange? {
        return if (intent.hasExtra(EXTRA_CLIP_START_SEC) && intent.hasExtra(EXTRA_CLIP_END_SEC)) {
            VideoClipRange(
                startSec = intent.getLongExtra(EXTRA_CLIP_START_SEC, -1L),
                endSec = intent.getLongExtra(EXTRA_CLIP_END_SEC, -1L)
            ).takeIf { it.isValid() }
        } else {
            null
        }
    }

    private fun promoteToForeground(notification: android.app.Notification): Boolean {
        NotificationHelper.createNotificationChannels(this)
        if (isInForeground) {
            return try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                nm?.notify(FOREGROUND_SERVICE_NOTIF_ID, notification)
                true
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("MediaDownloadService", "notify update error", e)
                false
            }
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FOREGROUND_SERVICE_NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(FOREGROUND_SERVICE_NOTIF_ID, notification)
            }
            isInForeground = true
            true
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("MediaDownloadService", "promoteToForeground error", e)
            false
        }
    }

    private fun acquireWakeLockIfNeeded() {
        try {
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(45 * 60 * 1000L)
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLockSafely() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
    }

    private fun stopForegroundAndSelf(startId: Int? = null) {
        isInForeground = false
        releaseWakeLockSafely()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    private fun UniversalDownloadState.toDownloadItem(): DownloadItem = DownloadItem(
        id = processId,
        url = url,
        format = format,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        progress = (progress * 100f).toInt().coerceIn(0, 100),
        speedText = speedText,
        status = status,
        localFilePath = localFilePath,
        fileSizeBytes = fileSizeBytes,
        fileSizeFormatted = if (fileSizeBytes > 0L) StorageHelper.formatFileSize(fileSizeBytes) else "",
        errorReason = errorReason
    )

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Detener el FGS inmediatamente en el hilo principal (requisito estricto API 35–36)
        serviceScope.cancel()
        stopForegroundAndSelf(null)
        val appContext = applicationContext
        notificationScope.launch {
            try {
                UniversalDownloadEngine
                    .getInstance(appContext)
                    .markActiveDownloadsPaused("Pausado por límite de tiempo en 2º plano (Android)")
            } catch (e: Exception) {
                com.amurayada.music.utils.LocalCrashLogger.logError("MediaDownloadService", "Error pausando descargas en onTimeout", e)
            }
        }
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        releaseWakeLockSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
