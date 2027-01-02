package com.amurayada.music.downloader

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.amurayada.music.data.auth.SiteCookiesManager
import com.amurayada.music.data.database.DownloadDatabase
import com.amurayada.music.data.database.DownloadEntity
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.CoverArtHelper
import com.amurayada.music.utils.FilenameStandardizer
import com.amurayada.music.utils.LyricsHelper
import com.amurayada.music.utils.StorageHelper
import com.amurayada.music.utils.UrlUtils
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.io.File
import com.amurayada.music.data.database.DownloadQueueEntity

/**
 * Motor Universal de Descargas basado en `youtubedl-android` (`yt-dlp` + `FFmpeg` + `Aria2c`).
 * Soporta cualquier URL (YouTube, YouTube Music, TikTok, Instagram Reels, X/Twitter, Facebook, etc.)
 * y exporta de forma segura a `Music/OmniVault` o `Movies/OmniVault` vía `MediaStore` / `DocumentFile`
 * registrando la descarga en `DownloadDatabase` (Room).
 */
class UniversalDownloadEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val db = DownloadDatabase.getDatabase(appContext)
    private val downloadDao = db.downloadDao()
    private val queueStore = DownloadQueueStore(appContext, downloadDao, db.downloadQueueDao())
    private val downloadSemaphore = Semaphore(2)
    private val engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val extractedInfoCache = android.util.LruCache<String, ExtractedMediaInfo>(40)
    private val extractedInfoCacheTimestamps = ConcurrentHashMap<String, Long>()
    private val enqueueLock = Any()

    private val _downloadsState = MutableStateFlow<Map<String, UniversalDownloadState>>(emptyMap())
    val downloadsState: StateFlow<Map<String, UniversalDownloadState>> = _downloadsState.asStateFlow()

    private val _downloadEvents = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 64)
    val downloadEvents: SharedFlow<DownloadEvent> = _downloadEvents.asSharedFlow()

    private val activeProcesses = ConcurrentHashMap.newKeySet<String>()
    private val pausedProcessIds = ConcurrentHashMap.newKeySet<String>()
    private val restoredOnStartup = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun sanitizeProcessIdForPath(processId: String): String {
        val cleaned = processId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return if (cleaned.isBlank() || cleaned.length > 96) {
            UUID.nameUUIDFromBytes(processId.toByteArray(Charsets.UTF_8)).toString()
        } else {
            cleaned
        }
    }

    private fun truncateUtf8Filename(name: String, maxBytes: Int = 180): String {
        val trimmed = name.trim().trimStart('.')
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return "media"
        val bytes = trimmed.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return trimmed
        val sb = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            val charBytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (currentBytes + charBytes > maxBytes) break
            sb.appendCodePoint(cp)
            currentBytes += charBytes
            i += Character.charCount(cp)
        }
        return sb.toString().trim().trimEnd('.').ifBlank { "media" }
    }

    private fun cacheExtractedInfo(normalizedUrl: String, info: ExtractedMediaInfo) {
        extractedInfoCache.put(normalizedUrl, info)
        extractedInfoCacheTimestamps[normalizedUrl] = System.currentTimeMillis()
    }

    private fun getFreshExtractedInfo(normalizedUrl: String, format: MediaFormat): ExtractedMediaInfo? {
        val info = extractedInfoCache[normalizedUrl] ?: return null
        val cachedAt = extractedInfoCacheTimestamps[normalizedUrl] ?: 0L
        if (System.currentTimeMillis() - cachedAt > 20L * 60L * 1000L) {
            extractedInfoCache.remove(normalizedUrl)
            extractedInfoCacheTimestamps.remove(normalizedUrl)
            return null
        }
        return info.takeIf {
            if (format.isAudio) it.format.isAudio else !it.format.isAudio && it.format == format
        }
    }

    fun isActiveStatus(status: DownloadStatus): Boolean =
        status == DownloadStatus.QUEUED ||
            status == DownloadStatus.FETCHING_METADATA ||
            status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.PROCESSING

    fun computeStableSongId(url: String, isVideo: Boolean): Long =
        queueStore.computeStableSongId(url, isVideo)

    suspend fun getDownloadedNormalizedUrls(isVideo: Boolean): Set<String> =
        queueStore.getDownloadedNormalizedUrls(isVideo)

    suspend fun isAlreadyDownloaded(
        url: String,
        isVideo: Boolean,
        clipRange: VideoClipRange? = null
    ): Boolean {
        val validClip = clipRange?.takeIf { it.isValid() }
        val effectiveUrl = if (validClip != null) {
            "${url.substringBefore('#')}#${validClip.startSec}-${validClip.endSec}"
        } else {
            url
        }
        return queueStore.isAlreadyDownloaded(effectiveUrl, isVideo)
    }

    suspend fun persistQueuedItem(
        processId: String,
        url: String,
        format: MediaFormat,
        title: String = "En cola…",
        clipRange: VideoClipRange? = null
    ) = queueStore.persistQueuedItem(processId, url, format, title, clipRange)

    suspend fun restorePersistedQueueOnStartup(): List<DownloadQueueEntity> {
        if (!restoredOnStartup.compareAndSet(false, true)) {
            return emptyList()
        }
        return queueStore.restorePersistedQueueOnStartup(_downloadsState)
    }

    suspend fun markActiveDownloadsPaused(reason: String = "Pausado por límite de sistema") =
        queueStore.markActiveDownloadsPaused(_downloadsState, reason) { processId ->
            pausedProcessIds.add(processId)
            activeJobs.remove(processId)?.cancel()
            cancelAnalysisProcess(processId)
        }

    suspend fun removePersistedQueueItem(processId: String) =
        queueStore.removePersistedQueueItem(processId, _downloadsState)

    suspend fun getResumableQueueItems(): List<DownloadQueueEntity> =
        queueStore.getResumableQueueItems()

    suspend fun extractPlaylistEntries(playlistUrl: String): List<PlaylistEntryPreview> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val cleanUrl = UrlUtils.extractUrlFromText(playlistUrl)?.trim() ?: playlistUrl.trim()
        if (!com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(cleanUrl, allowHttp = true)) {
            return@withContext emptyList()
        }
        val processId = "pl_extract_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val request = YoutubeDLRequest(cleanUrl).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
            addOption("--socket-timeout", 15)
        }
        val tempCookieDir = File(appContext.cacheDir, "ytdl_pl_cookie_$processId").apply { mkdirs() }
        activeProcesses.add(processId)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelAnalysisProcess(processId)
        }
        try {
            val siteCookieFile = if (!isYouTubeUrl(cleanUrl)) {
                SiteCookiesManager.exportNetscapeCookiesForUrl(appContext, cleanUrl, tempCookieDir)
            } else {
                null
            }
            if (siteCookieFile != null) {
                request.addOption("--cookies", siteCookieFile.absolutePath)
                SiteCookiesManager.getSavedUserAgent(appContext)
                    ?.let { com.amurayada.music.utils.SafeHttpUrlValidator.sanitizeHeaderValue(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?.let { request.addOption("--add-header", "User-Agent:$it") }
            } else if (isYouTubeUrl(cleanUrl)) {
                writeAuthCookiesIfAvailable(tempCookieDir)?.let { cookieFile ->
                    request.addOption("--cookies", cookieFile.absolutePath)
                }
            }
            val response = YoutubeDL.getInstance().execute(request, processId, null)
            coroutineContext.ensureActive()
            val jsonText = response.out.trim()
            if (jsonText.isNotBlank()) {
                val root = org.json.JSONObject(jsonText)
                val entries = root.optJSONArray("entries")
                if (entries != null && entries.length() > 0) {
                    val result = mutableListOf<PlaylistEntryPreview>()
                    for (i in 0 until entries.length()) {
                        val obj = entries.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "")
                        val rawEntryUrl = obj.optString("url", "")
                        val resolvedUrl = when {
                            rawEntryUrl.startsWith("http") -> rawEntryUrl
                            id.isNotBlank() -> "https://www.youtube.com/watch?v=$id"
                            else -> ""
                        }
                        if (resolvedUrl.isBlank()) continue
                        val title = obj.optString("title", "Elemento ${i + 1}").ifBlank { "Elemento ${i + 1}" }
                        val durSec = obj.optLong("duration", 0L)
                        val durText = if (durSec > 0) com.amurayada.music.ui.screens.nowplaying.formatDuration(durSec * 1000L) else ""
                        result.add(PlaylistEntryPreview(title = title, url = resolvedUrl, durationText = durText))
                    }
                    if (result.isNotEmpty()) return@withContext result
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            com.amurayada.music.utils.AuraLogger.w("UniversalDownloadEngine", "extractPlaylistEntries yt-dlp fallback: ${e.message}")
        } finally {
            cancelHandle?.dispose()
            activeProcesses.remove(processId)
            try { tempCookieDir.deleteRecursively() } catch (_: Exception) {}
        }

        coroutineContext.ensureActive()
        // Fallback via MediaExtractor
        val fallbackUrls = MediaExtractor.extractPlaylistVideoUrls(cleanUrl)
        return@withContext fallbackUrls.mapIndexed { idx, u ->
            PlaylistEntryPreview(title = "Pista / Video ${idx + 1}", url = u)
        }
    }

    fun cacheMetadata(url: String, metadata: UniversalMediaMetadata) =
        queueStore.cacheMetadata(url, metadata)

    fun getCachedMetadata(url: String): UniversalMediaMetadata? =
        queueStore.getCachedMetadata(url)

    fun cancelAnalysisProcess(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {}
    }

    companion object {
        private const val PUBLIC_FOLDER_NAME = "OmniVault"
        val EXCLUSION_PREFS_LOCK = Any()

        @Volatile
        private var INSTANCE: UniversalDownloadEngine? = null

        fun getInstance(context: Context): UniversalDownloadEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: UniversalDownloadEngine(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    @Synchronized
    fun ensureInitialized() {
        try {
            YoutubeDL.getInstance().init(appContext)
            FFmpeg.getInstance().init(appContext)
            Aria2c.getInstance().init(appContext)
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("UniversalDownloadEngine", "Init check warning: ${e.message}")
        }
    }

    private fun resolvePhysicalPathFromUri(uriString: String?): String? {
        if (uriString.isNullOrBlank() || !uriString.startsWith("content://")) return null
        return try {
            appContext.contentResolver.query(
                Uri.parse(uriString),
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx != -1) cursor.getString(idx)?.trim()?.takeIf { it.isNotBlank() } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveMediaStoreIdFromPath(physicalPath: String?): Long? {
        if (physicalPath.isNullOrBlank() || physicalPath.startsWith("content://")) return null
        return try {
            appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.DATA} = ?",
                arrayOf(physicalPath),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    if (idx != -1) cursor.getLong(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Limpia rutas e IDs previamente marcados como eliminados cuando la misma canción vuelve a descargarse.
     */
    fun unmarkDeletedFromPrefs(songId: Long, savedPath: String?, physicalPath: String? = null) {
        try {
            val resolvedPhysical = physicalPath?.takeIf { it.isNotBlank() } ?: resolvePhysicalPathFromUri(savedPath)
            val contentMediaId = savedPath?.takeIf { it.startsWith("content://") }?.substringAfterLast("/")?.toLongOrNull()
            val mediaStoreId = contentMediaId ?: resolveMediaStoreIdFromPath(resolvedPhysical)

            val candidates = listOfNotNull(
                savedPath?.trim()?.takeIf { it.isNotBlank() },
                resolvedPhysical?.trim()?.takeIf { it.isNotBlank() }
            )

            synchronized(EXCLUSION_PREFS_LOCK) {
                val prefs = appContext.getSharedPreferences("omnivault_prefs", Context.MODE_PRIVATE)
                val hiddenIds = prefs.getStringSet("hidden_song_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
                val deletedPaths = prefs.getStringSet("deleted_song_paths", emptySet())?.toMutableSet() ?: mutableSetOf()

                var changed = hiddenIds.remove(songId.toString())
                if (mediaStoreId != null && hiddenIds.remove(mediaStoreId.toString())) {
                    changed = true
                }
                if (candidates.isNotEmpty()) {
                    val removedPath = deletedPaths.removeAll { existing ->
                        candidates.any { candidate -> existing.equals(candidate, ignoreCase = true) }
                    }
                    if (removedPath) changed = true
                }

                if (changed) {
                    prefs.edit()
                        .putStringSet("hidden_song_ids", HashSet(hiddenIds))
                        .putStringSet("deleted_song_paths", HashSet(deletedPaths))
                        .commit()
                }
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.LocalCrashLogger.logError("DownloadEngine", "Error en unmarkDeletedFromPrefs", e)
        }
    }

    fun enqueueDownload(
        url: String,
        format: MediaFormat,
        processId: String? = null,
        clipRange: VideoClipRange? = null
    ): String {
        val cleanUrl = UrlUtils.extractUrlFromText(url)?.trim() ?: url.trim()
        val normalizedUrl = UrlUtils.normalizeMediaUrl(cleanUrl)
        val validClipRange = clipRange?.takeIf { it.isValid() }

        return synchronized(enqueueLock) {
            val existing = _downloadsState.value.values.firstOrNull { state ->
                isActiveStatus(state.status) &&
                    activeJobs.containsKey(state.processId) &&
                    ((processId != null && state.processId == processId) ||
                        (UrlUtils.normalizeMediaUrl(state.url) == normalizedUrl &&
                            state.format == format &&
                            state.clipRange == validClipRange))
            }
            if (existing != null) {
                return@synchronized existing.processId
            }

            val targetProcessId = processId ?: "dl_${UUID.randomUUID()}"
            pausedProcessIds.remove(targetProcessId)
            val cachedTitle = getCachedMetadata(cleanUrl)?.title ?: "Analizando enlace…"
            val initialState = UniversalDownloadState(
                processId = targetProcessId,
                url = cleanUrl,
                format = format,
                title = cachedTitle,
                status = DownloadStatus.QUEUED,
                speedText = "En cola…",
                clipRange = validClipRange
            )
            _downloadsState.update { it + (targetProcessId to initialState) }

            val job = engineScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    executeDownload(
                        url = cleanUrl,
                        format = format,
                        processId = targetProcessId,
                        clipRange = validClipRange
                    )
                } catch (_: CancellationException) {
                    // Cancelación o pausa gestionada por cancelDownload / markActiveDownloadsPaused / executeDownload
                } catch (_: Exception) {
                    // executeDownload ya actualiza _downloadsState, downloadQueueDao y _downloadEvents
                } finally {
                    activeJobs.remove(targetProcessId)
                }
            }
            activeJobs[targetProcessId] = job
            job.start()
            targetProcessId
        }
    }

    fun cancelDownload(processId: String) {
        pausedProcessIds.remove(processId)
        activeJobs.remove(processId)?.cancel()
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {}
        engineScope.launch {
            try {
                queueStore.deleteQueueItem(processId)
            } catch (_: Exception) {}
        }
        _downloadsState.update { current ->
            val existing = current[processId]
            if (existing != null) {
                current + (processId to existing.copy(status = DownloadStatus.CANCELLED, speedText = "Cancelado"))
            } else {
                current
            }
        }
    }

    suspend fun cancelDownloadAndAwait(processId: String) {
        pausedProcessIds.remove(processId)
        activeJobs.remove(processId)?.cancel()
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {}
        try {
            queueStore.deleteQueueItem(processId)
        } catch (_: Exception) {}
        _downloadsState.update { current ->
            val existing = current[processId]
            if (existing != null) {
                current + (processId to existing.copy(status = DownloadStatus.CANCELLED, speedText = "Cancelado"))
            } else {
                current
            }
        }
    }

    /**
     * Paso A: Extracción universal de metadatos reales (`title`, `uploader`/`artist`, `duration`, `thumbnail`)
     * mediante `YoutubeDL.getInstance().getInfo(request)` con respaldo automático en `MediaExtractor`.
     */
    suspend fun extractMetadata(
        url: String,
        preferredFormat: MediaFormat = MediaFormat.M4A,
        processId: String = "info_${System.currentTimeMillis()}"
    ): UniversalMediaMetadata = withContext(Dispatchers.IO) {
        val cleanUrl = UrlUtils.extractUrlFromText(url)?.trim() ?: url.trim()
        if (!com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(cleanUrl, allowHttp = true)) {
            throw IllegalArgumentException("URL no válida o insegura")
        }
        getCachedMetadata(cleanUrl)?.let { return@withContext it }

        ensureInitialized()
        val infoDirId = "info_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val tempCookieDir = File(appContext.cacheDir, "ytdl_info_$infoDirId")
        activeProcesses.add(infoDirId)

        try {
            val infoRequest = YoutubeDLRequest(cleanUrl).apply {
                addOption("--no-playlist")
                addOption("--flat-playlist")
                addOption("--skip-download")
                addOption("--no-update")
                addOption("--socket-timeout", 6)
                addOption("--retries", 0)
                addOption("--extractor-args", "youtube:player_client=android_vr,ios,mweb,default;skip=dash,hls")
            }
            if (!isYouTubeUrl(cleanUrl) && SiteCookiesManager.hasCookiesForUrl(appContext, cleanUrl)) {
                SiteCookiesManager.exportNetscapeCookiesForUrl(appContext, cleanUrl, tempCookieDir)?.let { cookieFile ->
                    infoRequest.addOption("--cookies", cookieFile.absolutePath)
                    SiteCookiesManager.getSavedUserAgent(appContext)
                        ?.let { com.amurayada.music.utils.SafeHttpUrlValidator.sanitizeHeaderValue(it) }
                        ?.takeIf { it.isNotBlank() }
                        ?.let { infoRequest.addOption("--add-header", "User-Agent:$it") }
                }
            }

            val videoInfo = try {
                YoutubeDL.getInstance().getInfo(infoRequest)
            } catch (firstInfoErr: Exception) {
                val msg = firstInfoErr.message ?: ""
                val needsAuth = msg.contains("Sign in", ignoreCase = true) ||
                    msg.contains("confirm your age", ignoreCase = true) ||
                    msg.contains("age-restricted", ignoreCase = true) ||
                    msg.contains("not a bot", ignoreCase = true) ||
                    msg.contains("members-only", ignoreCase = true) ||
                    msg.contains("Private video", ignoreCase = true)
                val cookieFile = if (needsAuth) writeAuthCookiesIfAvailable(tempCookieDir) else null
                if (cookieFile != null) {
                    val authInfoRequest = YoutubeDLRequest(cleanUrl).apply {
                        addOption("--no-playlist")
                        addOption("--flat-playlist")
                        addOption("--skip-download")
                        addOption("--no-update")
                        addOption("--socket-timeout", 8)
                        addOption("--retries", 0)
                        addOption("--extractor-args", "youtube:player_client=tv,web,default;skip=dash,hls")
                        addOption("--cookies", cookieFile.absolutePath)
                    }
                    YoutubeDL.getInstance().getInfo(authInfoRequest)
                } else {
                    throw firstInfoErr
                }
            }
            val rawTitle: String = videoInfo.title?.takeIf { it.isNotBlank() } ?: "OmniVault Media"
            val standardizedTitle = FilenameStandardizer.standardizeTitle(rawTitle)
            val uploader: String = videoInfo.uploader?.takeIf { it.isNotBlank() } ?: "OmniVault"
            val durationMs: Long = (videoInfo.duration.toLong().coerceAtLeast(0L)) * 1000L
            val thumbnail: String = videoInfo.thumbnail?.takeIf { it.isNotBlank() } ?: ""

            val result = UniversalMediaMetadata(
                title = standardizedTitle,
                artist = uploader,
                album = uploader,
                durationMs = durationMs,
                thumbnailUrl = thumbnail,
                sourceUrl = cleanUrl
            )
            cacheMetadata(cleanUrl, result)
            return@withContext result
        } catch (ce: CancellationException) {
            cancelAnalysisProcess(processId)
            throw ce
        } catch (e: Exception) {
            if (!coroutineContext.isActive) {
                cancelAnalysisProcess(processId)
                throw CancellationException("Metadata extraction cancelled")
            }
            com.amurayada.music.utils.AuraLogger.w(
                "UniversalDownloadEngine",
                "YoutubeDL.getInfo fallback to MediaExtractor for $cleanUrl: ${e.message}"
            )
            val fallback = MediaExtractor.extract(cleanUrl, preferredFormat)
            cacheExtractedInfo(UrlUtils.normalizeMediaUrl(cleanUrl), fallback)
            val result = UniversalMediaMetadata(
                title = FilenameStandardizer.standardizeTitle(fallback.title),
                artist = fallback.author.ifBlank { "OmniVault" },
                album = fallback.author.ifBlank { "OmniVault" },
                durationMs = fallback.durationSeconds.coerceAtLeast(0L) * 1000L,
                thumbnailUrl = fallback.thumbnailUrl,
                sourceUrl = cleanUrl
            )
            cacheMetadata(cleanUrl, result)
            return@withContext result
        } finally {
            activeProcesses.remove(infoDirId)
            if (!coroutineContext.isActive) {
                cancelAnalysisProcess(processId)
            }
            try {
                if (tempCookieDir.exists()) tempCookieDir.deleteRecursively()
            } catch (_: Exception) {}
        }
    }

    /**
     * Ejecuta el flujo completo de descarga universal (Paso A -> Paso B -> Paso C + Room DB).
     */
    suspend fun executeDownload(
        url: String,
        format: MediaFormat,
        processId: String = "dl_${System.currentTimeMillis()}",
        preloadedSongId: Long? = null,
        clipRange: VideoClipRange? = null,
        onStateChanged: ((UniversalDownloadState) -> Unit)? = null
    ): UniversalDownloadResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val cleanUrl = UrlUtils.extractUrlFromText(url)?.trim() ?: url.trim()
        if (!com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(cleanUrl, allowHttp = true)) {
            throw IllegalArgumentException("URL no válida o insegura")
        }
        val safeProcessId = sanitizeProcessIdForPath(processId)
        val validClipRange = clipRange?.takeIf { it.isValid() }
        val effectiveDedupeUrl = if (validClipRange != null) {
            "${cleanUrl.substringBefore('#')}#${validClipRange.startSec}-${validClipRange.endSec}"
        } else {
            cleanUrl
        }
        val clipSuffix = validClipRange?.toFilenameSuffix()
        val tempCacheDir = File(appContext.cacheDir, "ytdl_cache_$safeProcessId")

        var currentState = UniversalDownloadState(
            processId = processId,
            url = cleanUrl,
            format = format,
            status = DownloadStatus.QUEUED,
            speedText = "En cola…",
            clipRange = validClipRange
        )

        fun publishState(state: UniversalDownloadState) {
            _downloadsState.update { it + (processId to state) }
            onStateChanged?.invoke(state)
        }

        coroutineContext.ensureActive()
        if (processId in pausedProcessIds || _downloadsState.value[processId]?.status == DownloadStatus.CANCELLED) {
            throw CancellationException("Download aborted before enqueue")
        }
        publishState(currentState)
        persistQueuedItem(processId, cleanUrl, format, currentState.title, validClipRange)

        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelAnalysisProcess(processId)
        }
        try {
        downloadSemaphore.withPermit {
        coroutineContext.ensureActive()
        val preStatus = _downloadsState.value[processId]?.status
        if (processId in pausedProcessIds || preStatus == DownloadStatus.PAUSED || preStatus == DownloadStatus.CANCELLED) {
            throw CancellationException("Download paused or cancelled while queued")
        }
        try {
            if (!StorageHelper.hasEnoughFreeSpace(appContext)) {
                throw IllegalStateException("Espacio insuficiente en el dispositivo (mínimo 250 MB libres)")
            }

            activeProcesses.add(safeProcessId)
            activeProcesses.add(processId)
            cleanupOrphanCacheDirs()
            if (tempCacheDir.exists()) tempCacheDir.deleteRecursively()
            tempCacheDir.mkdirs()

            // =========================================================================
            // PASO A: Reutilizar Metadatos Cacheados (Prohibido re-analizar con getInfo)
            // =========================================================================
            val cachedMeta = getCachedMetadata(cleanUrl)
            var metadata = cachedMeta ?: UniversalMediaMetadata(
                title = "OmniVault Media",
                artist = "OmniVault",
                album = "OmniVault",
                durationMs = 0L,
                thumbnailUrl = "",
                sourceUrl = cleanUrl
            )
            currentState = currentState.copy(
                title = metadata.title,
                artist = metadata.artist,
                thumbnailUrl = metadata.thumbnailUrl,
                status = DownloadStatus.FETCHING_METADATA,
                progress = 0f,
                etaInSeconds = 0L,
                speedText = "Arrancando motor…"
            )
            publishState(currentState)

            // =========================================================================
            // PASO B: Descarga en Caché con YoutubeDLRequest + FFmpeg
            // =========================================================================
            var safeBaseName = if (cachedMeta != null) {
                val base = truncateUtf8Filename(
                    StorageHelper.sanitizeFilename(metadata.title).ifBlank { "media_$safeProcessId" }
                )
                if (clipSuffix != null) truncateUtf8Filename("$base $clipSuffix") else base
            } else {
                ""
            }
            // Usar nombre fijo en caché cuando ya conocemos el título para evitar inyección '%' y ENAMETOOLONG
            val outTemplate = if (safeBaseName.isNotBlank()) {
                File(tempCacheDir, "media.%(ext)s").absolutePath
            } else if (clipSuffix != null) {
                File(tempCacheDir, "%(title).100B ${clipSuffix.replace("%", "%%")}.%(ext)s").absolutePath
            } else {
                File(tempCacheDir, "%(title).120B.%(ext)s").absolutePath
            }

            val prepStartMs = System.currentTimeMillis()
            val hasStartedBytes = java.util.concurrent.atomic.AtomicBoolean(false)
            val lastPrepStageRef = java.util.concurrent.atomic.AtomicReference("Arrancando motor…")
            val stateLock = Any()
            val speedRegex = Regex("""(\d+(?:\.\d+)?\s*[KMGT]?i?B/s)""")

            val omniPrefs = appContext.getSharedPreferences("omnivault_prefs", Context.MODE_PRIVATE)
            val preferH264 = omniPrefs.getBoolean("prefer_h264_codec", false)
            val sponsorBlockEnabled = omniPrefs.getBoolean("sponsorblock_enabled", false)
            val downloadSubtitlesEnabled = omniPrefs.getBoolean("download_subtitles_enabled", false)
            val subtitleLanguages = omniPrefs.getString(
                "subtitle_languages",
                YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES
            ) ?: YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES
            val embedSubtitles = omniPrefs.getBoolean("embed_subtitles", true)
            val isYouTube = isYouTubeUrl(cleanUrl)
            val effectiveSponsorBlock = sponsorBlockEnabled && isYouTube
            val shouldDownloadSubtitles = !format.isAudio && downloadSubtitlesEnabled
            val hasSiteCookies = !isYouTube && SiteCookiesManager.hasCookiesForUrl(appContext, cleanUrl)
            val forceYtDlp = validClipRange != null || shouldDownloadSubtitles || hasSiteCookies

            val runDownloadAttempt: (Boolean, String, Boolean, File?, String?) -> Unit =
                { useCookies, playerClient, useSponsorBlock, siteCookiesFile, siteUserAgent ->
                    val request = buildDownloadRequest(
                        cleanUrl = cleanUrl,
                        format = format,
                        tempCacheDir = tempCacheDir,
                        outTemplate = outTemplate,
                        useCookies = useCookies,
                        playerClient = playerClient,
                        preferH264 = preferH264,
                        sponsorBlockEnabled = useSponsorBlock,
                        clipRange = validClipRange,
                        downloadSubtitles = shouldDownloadSubtitles,
                        subtitleLanguages = subtitleLanguages,
                        embedSubtitles = embedSubtitles,
                        multiSiteCookiesFile = siteCookiesFile,
                        webViewUserAgent = siteUserAgent
                    )
                var lastCallbackMs = 0L
                YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                    val now = System.currentTimeMillis()
                    if (now - lastCallbackMs >= 200L || progress >= 100f) {
                        lastCallbackMs = now
                        val speedParsed = speedRegex.find(line)?.groupValues?.get(1)
                        val isPostProcessing = line.contains("[Merger]", ignoreCase = true) ||
                            line.contains("[ExtractAudio]", ignoreCase = true) ||
                            line.contains("[Metadata]", ignoreCase = true) ||
                            line.contains("[EmbedThumbnail]", ignoreCase = true) ||
                            line.contains("[EmbedSubtitle]", ignoreCase = true)

                        val isRealBytes = progress > 0f || speedParsed != null
                        if (isRealBytes || isPostProcessing) {
                            hasStartedBytes.set(true)
                        }

                        synchronized(stateLock) {
                            if (!hasStartedBytes.get()) {
                                val stage = describePreparingStage(line)
                                lastPrepStageRef.set(stage)
                                val elapsedSec = ((now - prepStartMs) / 1000L).coerceAtLeast(0L)
                                val stageLabel = if (elapsedSec >= 3L) "$stage (${elapsedSec}s)" else stage
                                currentState = currentState.copy(
                                    progress = 0f,
                                    etaInSeconds = 0L,
                                    speedText = stageLabel,
                                    status = DownloadStatus.FETCHING_METADATA
                                )
                            } else if (isPostProcessing) {
                                currentState = currentState.copy(
                                    progress = currentState.progress.coerceAtLeast(0.95f),
                                    etaInSeconds = 0L,
                                    speedText = "Procesando con FFmpeg…",
                                    status = DownloadStatus.PROCESSING
                                )
                            } else {
                                val normalizedProgress = if (progress > 0f) {
                                    (progress / 100f).coerceIn(0.01f, 0.95f)
                                } else {
                                    currentState.progress
                                }
                                val speedLabel = when {
                                    speedParsed != null -> "yt-dlp · $speedParsed"
                                    etaInSeconds > 0 -> "yt-dlp · ETA ${etaInSeconds}s"
                                    else -> "yt-dlp · Descargando…"
                                }
                                currentState = currentState.copy(
                                    progress = normalizedProgress,
                                    etaInSeconds = etaInSeconds,
                                    speedText = speedLabel,
                                    status = DownloadStatus.DOWNLOADING
                                )
                            }
                            publishState(currentState)
                        }
                    }
                }
            }

            val runWithSponsorBlockFallback: (Boolean, String, File?, String?) -> Unit =
                { useCookies, playerClient, siteCookiesFile, siteUserAgent ->
                    try {
                        runDownloadAttempt(useCookies, playerClient, effectiveSponsorBlock, siteCookiesFile, siteUserAgent)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (sbErr: Exception) {
                        if (effectiveSponsorBlock && YtDlpRequestBuilder.isSponsorBlockError(sbErr.message ?: sbErr.localizedMessage)) {
                            com.amurayada.music.utils.AuraLogger.w(
                                "UniversalDownloadEngine",
                                "SponsorBlock falló, reintentando sin SponsorBlock: ${sbErr.message}"
                            )
                            synchronized(stateLock) {
                                hasStartedBytes.set(false)
                                lastPrepStageRef.set("SponsorBlock no disponible, descargando…")
                                currentState = currentState.copy(
                                    status = DownloadStatus.FETCHING_METADATA,
                                    progress = 0f,
                                    etaInSeconds = 0L,
                                    speedText = "SponsorBlock no disponible, descargando…"
                                )
                                publishState(currentState)
                            }
                            runDownloadAttempt(useCookies, playerClient, false, siteCookiesFile, siteUserAgent)
                        } else {
                            throw sbErr
                        }
                    }
                }

            val fastResult = if (forceYtDlp) {
                null
            } else {
                tryFastDirectDownload(
                    cleanUrl = cleanUrl,
                    format = format,
                    tempCacheDir = tempCacheDir,
                    safeBaseName = safeBaseName.ifBlank { "media_$safeProcessId" },
                    fallbackDurationMs = metadata.durationMs,
                    preferH264 = preferH264,
                    sponsorBlockEnabled = sponsorBlockEnabled,
                    onStateUpdate = { updateBlock ->
                        synchronized(stateLock) {
                            currentState = updateBlock(currentState)
                            publishState(currentState)
                        }
                    }
                )
            }

            val downloadedCacheFile: File = fastResult?.file ?: run {
                synchronized(stateLock) {
                    currentState = currentState.copy(
                        status = DownloadStatus.FETCHING_METADATA,
                        progress = 0f,
                        etaInSeconds = 0L,
                        speedText = "Iniciando yt-dlp…"
                    )
                    publishState(currentState)
                }
                val initialSiteCookies: File? = if (hasSiteCookies) {
                    SiteCookiesManager.exportNetscapeCookiesForUrl(appContext, cleanUrl, tempCacheDir)
                } else {
                    null
                }
                val initialSiteUserAgent: String? = if (initialSiteCookies != null) {
                    SiteCookiesManager.getSavedUserAgent(appContext)
                } else {
                    null
                }
                kotlinx.coroutines.coroutineScope {
                    val prepTickerJob = launch(Dispatchers.IO) {
                        while (isActive && !hasStartedBytes.get()) {
                            delay(1000L)
                            synchronized(stateLock) {
                                if (hasStartedBytes.get()) return@synchronized
                                val elapsedSec = ((System.currentTimeMillis() - prepStartMs) / 1000L).coerceAtLeast(1L)
                                if (elapsedSec >= 3L && currentState.status == DownloadStatus.FETCHING_METADATA) {
                                    currentState = currentState.copy(
                                        speedText = "${lastPrepStageRef.get()} (${elapsedSec}s)"
                                    )
                                    publishState(currentState)
                                }
                            }
                        }
                    }
                    try {
                        try {
                            // Intento 1: para YouTube sin cookies (android_vr/ios directo); en sitios externos usa cookies exportadas si existen
                            runWithSponsorBlockFallback(false, "android_vr,ios,mweb,default", initialSiteCookies, initialSiteUserAgent)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (firstErr: Exception) {
                            coroutineContext.ensureActive()
                            if (processId in pausedProcessIds) {
                                throw CancellationException("Download paused")
                            }
                            var lastErr: Exception = firstErr
                            var retrySucceeded = false
                            val firstMsg = firstErr.message ?: firstErr.localizedMessage ?: ""
                            val isJsChallengeOrOldEngine = firstMsg.contains("[jsc]", ignoreCase = true) ||
                                firstMsg.contains("quickjs", ignoreCase = true) ||
                                firstMsg.contains("TypeError:", ignoreCase = true) ||
                                firstMsg.contains("older than 90 days", ignoreCase = true) ||
                                firstMsg.contains("Signature extraction failed", ignoreCase = true) ||
                                firstMsg.contains("nsig", ignoreCase = true)

                            if (isJsChallengeOrOldEngine) {
                                synchronized(stateLock) {
                                    hasStartedBytes.set(false)
                                    lastPrepStageRef.set("Actualizando motor yt-dlp…")
                                    currentState = currentState.copy(
                                        status = DownloadStatus.FETCHING_METADATA,
                                        progress = 0f,
                                        etaInSeconds = 0L,
                                        speedText = "Actualizando motor yt-dlp…"
                                    )
                                    publishState(currentState)
                                }
                                val updated = com.amurayada.music.MusicApplication.getInstance()?.updateYoutubeDLIfNeeded(force = true)
                                coroutineContext.ensureActive()
                                if (updated == com.yausername.youtubedl_android.YoutubeDL.UpdateStatus.DONE) {
                                    try {
                                        hasStartedBytes.set(false)
                                        runWithSponsorBlockFallback(false, "android_vr,ios,mweb,default", initialSiteCookies, initialSiteUserAgent)
                                        retrySucceeded = true
                                    } catch (ce: CancellationException) {
                                        throw ce
                                    } catch (retryErr: Exception) {
                                        coroutineContext.ensureActive()
                                        lastErr = retryErr
                                    }
                                }
                            }

                            // Si sigue fallando (o no actualizó), comprobar si el error real requiere cookies de sesión
                            if (!retrySucceeded) {
                                val errText = lastErr.message ?: lastErr.localizedMessage ?: ""
                                val needsYtAuthCookies = errText.contains("Sign in", ignoreCase = true) ||
                                    errText.contains("confirm your age", ignoreCase = true) ||
                                    errText.contains("age-restricted", ignoreCase = true) ||
                                    errText.contains("not a bot", ignoreCase = true) ||
                                    errText.contains("members-only", ignoreCase = true) ||
                                    errText.contains("Private video", ignoreCase = true)
                                val needsSiteAuthCookies = needsYtAuthCookies ||
                                    errText.contains("log in", ignoreCase = true) ||
                                    errText.contains("login", ignoreCase = true) ||
                                    errText.contains("private", ignoreCase = true) ||
                                    errText.contains("cookies", ignoreCase = true) ||
                                    errText.contains("authentication", ignoreCase = true) ||
                                    errText.contains("unauthorized", ignoreCase = true) ||
                                    errText.contains("401", ignoreCase = true) ||
                                    errText.contains("403", ignoreCase = true)

                                if (!isYouTube && initialSiteCookies == null && needsSiteAuthCookies &&
                                    SiteCookiesManager.hasCookiesForUrl(appContext, cleanUrl)
                                ) {
                                    val exportedCookies = SiteCookiesManager.exportNetscapeCookiesForUrl(
                                        appContext,
                                        cleanUrl,
                                        tempCacheDir
                                    )
                                    if (exportedCookies != null) {
                                        val savedUa = SiteCookiesManager.getSavedUserAgent(appContext)
                                        synchronized(stateLock) {
                                            hasStartedBytes.set(false)
                                            lastPrepStageRef.set("Reintentando con sesión del sitio…")
                                            currentState = currentState.copy(
                                                status = DownloadStatus.FETCHING_METADATA,
                                                progress = 0f,
                                                etaInSeconds = 0L,
                                                speedText = "Reintentando con sesión del sitio…"
                                            )
                                            publishState(currentState)
                                        }
                                        runWithSponsorBlockFallback(false, "android_vr,ios,mweb,default", exportedCookies, savedUa)
                                    } else {
                                        throw lastErr
                                    }
                                } else if (isYouTube && needsYtAuthCookies && com.amurayada.music.data.auth.YouTubeAuthManager.getInstance(appContext).isLoggedIn()) {
                                    synchronized(stateLock) {
                                        hasStartedBytes.set(false)
                                        lastPrepStageRef.set("Reintentando con sesión YT…")
                                        currentState = currentState.copy(
                                            status = DownloadStatus.FETCHING_METADATA,
                                            progress = 0f,
                                            etaInSeconds = 0L,
                                            speedText = "Reintentando con sesión YT…"
                                        )
                                        publishState(currentState)
                                    }
                                    runWithSponsorBlockFallback(true, "tv,web,default", null, null)
                                } else {
                                    throw lastErr
                                }
                            }
                        }
                    } finally {
                        prepTickerJob.cancel()
                    }
                }

                findDownloadedFile(tempCacheDir)
                    ?: throw IllegalStateException("yt-dlp no generó un archivo de salida válido en caché")
            }

            if (cachedMeta == null) {
                val rawResolvedTitle = fastResult?.resolvedTitle?.takeIf { it.isNotBlank() }
                    ?: downloadedCacheFile.nameWithoutExtension.ifBlank { "OmniVault Media" }
                val resolvedTitle = FilenameStandardizer.standardizeTitle(rawResolvedTitle)
                metadata = metadata.copy(
                    title = resolvedTitle,
                    artist = fastResult?.resolvedAuthor?.takeIf { it.isNotBlank() } ?: metadata.artist,
                    durationMs = fastResult?.resolvedDurationMs?.takeIf { it > 0L } ?: metadata.durationMs,
                    thumbnailUrl = fastResult?.resolvedThumbUrl?.takeIf { it.isNotBlank() } ?: metadata.thumbnailUrl
                )
                val base = truncateUtf8Filename(
                    StorageHelper.sanitizeFilename(resolvedTitle).ifBlank { "media_$safeProcessId" }
                )
                safeBaseName = if (clipSuffix != null && !base.contains(clipSuffix)) truncateUtf8Filename("$base $clipSuffix") else base
            }

            // =========================================================================
            // PASO C: Exportación Segura a Almacenamiento (MediaStore / DocumentFile) + Room DB
            // =========================================================================
            currentState = currentState.copy(
                progress = 0.97f,
                status = DownloadStatus.PROCESSING,
                speedText = "Guardando en dispositivo…"
            )
            publishState(currentState)

            val sourceExtLower = downloadedCacheFile.extension.lowercase()
            val finalExt = when (format) {
                MediaFormat.MP3_320 -> "mp3"
                MediaFormat.M4A -> when (sourceExtLower) {
                    "mp3", "ogg", "flac", "wav", "aac", "opus" -> sourceExtLower
                    else -> "m4a"
                }
                MediaFormat.MP4_MAX, MediaFormat.MP4_1080, MediaFormat.MP4_720, MediaFormat.MP4_480 -> when (sourceExtLower) {
                    "mkv", "webm", "mov" -> sourceExtLower
                    else -> "mp4"
                }
            }
            val finalMimeType = when (finalExt) {
                "mp3" -> "audio/mpeg"
                "m4a", "aac" -> "audio/mp4"
                "ogg", "opus" -> "audio/ogg"
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                else -> "video/mp4"
            }
            val displayName = "$safeBaseName.$finalExt"

            // Si es audio, asegurar carátula local y archivo de letras sincronizadas (.lrc)
            var localCoverPath: String? = null
            var effectiveThumbUrl = metadata.thumbnailUrl
            if (effectiveThumbUrl.isNullOrBlank()) {
                val ytId = Regex("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})")
                    .find(cleanUrl)?.groupValues?.getOrNull(1)
                if (!ytId.isNullOrBlank()) {
                    effectiveThumbUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg"
                }
            }
            val coverBytes = CoverArtHelper.downloadCoverBytes(effectiveThumbUrl, cropToSquare = format.isAudio)
            if (coverBytes != null && coverBytes.isNotEmpty()) {
                val cachedCover = CoverArtHelper.cacheCoverLocally(appContext, processId, coverBytes)
                if (cachedCover != null) {
                    localCoverPath = cachedCover.absolutePath
                }
            }

            if (format.isAudio) {
                if (coverBytes != null && coverBytes.isNotEmpty()) {
                    if (finalExt == "mp3") {
                        CoverArtHelper.embedCoverInMp3(downloadedCacheFile, coverBytes, metadata.title, metadata.artist, null)
                    } else if (finalExt == "m4a" || finalExt == "mp4") {
                        CoverArtHelper.embedCoverInM4a(downloadedCacheFile, coverBytes, metadata.title, metadata.artist, null)
                    }
                }
            }

            val exported = exportToStorage(
                sourceFile = downloadedCacheFile,
                displayName = displayName,
                mimeType = finalMimeType,
                isAudio = format.isAudio,
                isCancelled = { !coroutineContext.isActive || processId in pausedProcessIds }
            )

            if (shouldDownloadSubtitles && !embedSubtitles) {
                val subExts = setOf("vtt", "srt", "ass", "ttml")
                tempCacheDir.listFiles()
                    ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase() in subExts }
                    ?.forEach { subFile ->
                        val extLower = subFile.extension.lowercase()
                        val subMime = when (extLower) {
                            "vtt" -> "text/vtt"
                            "srt" -> "application/x-subrip"
                            else -> "text/plain"
                        }
                        val subLangPart = subFile.nameWithoutExtension.substringAfterLast(".", "").takeIf { it.isNotBlank() && it.length <= 16 }
                        val subDisplayName = if (subLangPart != null) "$safeBaseName.$subLangPart.$extLower" else "$safeBaseName.$extLower"
                        try {
                            exportToStorage(
                                sourceFile = subFile,
                                displayName = subDisplayName,
                                mimeType = subMime,
                                isAudio = false,
                                isSubtitle = true,
                                isCancelled = { !coroutineContext.isActive || processId in pausedProcessIds }
                            )
                        } catch (subErr: Exception) {
                            com.amurayada.music.utils.AuraLogger.w(
                                "UniversalDownloadEngine",
                                "No se pudo exportar subtítulo externo ${subFile.name}: ${subErr.message}"
                            )
                        }
                    }
            }

            val entitySongId = preloadedSongId ?: computeStableSongId(effectiveDedupeUrl, !format.isAudio)
            val savedDurationMs = if (validClipRange != null) {
                (validClipRange.endSec - validClipRange.startSec).coerceAtLeast(0L) * 1000L
            } else {
                metadata.durationMs
            }
            // Registrar en DownloadDatabase (Room SQLite) sin revertir el éxito si el archivo ya fue exportado
            try {
                val entity = DownloadEntity(
                    songId = entitySongId,
                    title = metadata.title,
                    artist = metadata.artist,
                    album = if (format.isAudio) metadata.album else "Video",
                    duration = savedDurationMs,
                    youtubeUrl = effectiveDedupeUrl,
                    localPath = exported.first,
                    thumbnailUrl = localCoverPath ?: metadata.thumbnailUrl,
                    fileSize = exported.third,
                    isVideo = !format.isAudio,
                    mimeType = finalMimeType
                )
                if (format.isAudio) {
                    unmarkDeletedFromPrefs(entitySongId, exported.first, exported.second?.absolutePath)
                }
                downloadDao.insertDownload(entity)
            } catch (dbErr: Exception) {
                com.amurayada.music.utils.LocalCrashLogger.logError(
                    "DownloadEngine",
                    "Archivo exportado pero error registrando en BD ($displayName)",
                    dbErr
                )
            } finally {
                try { queueStore.deleteQueueItem(processId) } catch (_: Exception) {}
            }

            currentState = currentState.copy(
                progress = 1f,
                etaInSeconds = 0L,
                speedText = "Completado",
                status = DownloadStatus.COMPLETED,
                localFilePath = exported.first,
                fileSizeBytes = exported.third,
                thumbnailUrl = localCoverPath ?: metadata.thumbnailUrl
            )
            // Emitir evento ANTES de publicar estado terminal para evitar que el servicio se destruya sin notificar
            _downloadEvents.tryEmit(DownloadEvent.Completed(currentState))
            publishState(currentState)

            if (format.isAudio) {
                val lyricsTitle = metadata.title
                val lyricsArtist = metadata.artist
                val lyricsBaseName = safeBaseName
                val lyricsSongId = entitySongId
                val exportedPhysicalFile = exported.second
                engineScope.launch(Dispatchers.IO) {
                    try {
                        val lyricsContent = LyricsHelper.fetchLyrics(lyricsTitle, lyricsArtist)
                        if (!lyricsContent.isNullOrBlank()) {
                            val stillInDb = try {
                                downloadDao.isDownloaded(lyricsSongId)
                            } catch (_: Exception) {
                                false
                            }
                            val physicalExists = exportedPhysicalFile == null || exportedPhysicalFile.exists()
                            if (stillInDb && physicalExists) {
                                val outDir = StorageHelper.getOutputDirectory(true, appContext)
                                val lrcFile = LyricsHelper.saveLrcFile(outDir, lyricsBaseName, lyricsContent)
                                if (lrcFile != null) {
                                    StorageHelper.scanMediaFile(appContext, lrcFile, "text/plain")
                                }
                            }
                        }
                    } catch (e: Exception) {
                        com.amurayada.music.utils.AuraLogger.w(
                            "UniversalDownloadEngine",
                            "Background lyrics fetch skipped for $lyricsTitle: ${e.message}"
                        )
                    }
                }
            }

            return@withContext UniversalDownloadResult(
                processId = processId,
                metadata = metadata,
                format = format,
                savedPath = exported.first,
                physicalFile = exported.second,
                fileSizeBytes = exported.third,
                localThumbnailPath = localCoverPath
            )
        } catch (e: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                if (pausedProcessIds.remove(processId)) {
                    try {
                        queueStore.updateQueueStatus(processId, "PAUSED", currentState.errorReason ?: "En pausa")
                    } catch (_: Exception) {}
                    _downloadsState.update { current ->
                        val existing = current[processId]
                        if (existing != null && existing.status != DownloadStatus.PAUSED) {
                            current + (processId to existing.copy(status = DownloadStatus.PAUSED, speedText = "En pausa"))
                        } else {
                            current
                        }
                    }
                } else {
                    try { queueStore.deleteQueueItem(processId) } catch (_: Exception) {}
                    cancelDownload(processId)
                }
            }
            throw e
        } catch (e: Exception) {
            if (!coroutineContext.isActive || processId in pausedProcessIds) {
                withContext(kotlinx.coroutines.NonCancellable) {
                    if (pausedProcessIds.remove(processId)) {
                        try { queueStore.updateQueueStatus(processId, "PAUSED", "En pausa") } catch (_: Exception) {}
                    } else {
                        try { queueStore.deleteQueueItem(processId) } catch (_: Exception) {}
                    }
                }
                throw CancellationException("Download interrupted", e)
            }
            val errMsg = extractCleanYtDlpError(e)
            com.amurayada.music.utils.LocalCrashLogger.logError(
                "DownloadEngine",
                "Error descargando (${format.name}) [$cleanUrl]: $errMsg",
                e
            )
            try {
                queueStore.updateQueueStatus(processId, "ERROR", errMsg)
            } catch (_: Exception) {}
            val failedState = currentState.copy(
                status = DownloadStatus.ERROR,
                speedText = "Error",
                errorReason = errMsg
            )
            // Emitir evento ANTES de publicar estado terminal para evitar que el servicio se destruya sin notificar
            _downloadEvents.tryEmit(DownloadEvent.Failed(failedState))
            publishState(failedState)
            throw e
        } finally {
            activeProcesses.remove(safeProcessId)
            activeProcesses.remove(processId)
            try {
                if (tempCacheDir.exists()) tempCacheDir.deleteRecursively()
            } catch (_: Exception) {}
        }
        }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private data class FastDownloadResult(
        val file: File,
        val resolvedTitle: String? = null,
        val resolvedAuthor: String? = null,
        val resolvedDurationMs: Long = 0L,
        val resolvedThumbUrl: String? = null
    )

    private suspend fun tryFastDirectDownload(
        cleanUrl: String,
        format: MediaFormat,
        tempCacheDir: File,
        safeBaseName: String,
        fallbackDurationMs: Long,
        preferH264: Boolean = false,
        sponsorBlockEnabled: Boolean = false,
        onStateUpdate: ((UniversalDownloadState) -> UniversalDownloadState) -> Unit
    ): FastDownloadResult? {
        if (format == MediaFormat.MP3_320) return null

        val isYouTube = isYouTubeUrl(cleanUrl)
        if (sponsorBlockEnabled && isYouTube) return null

        val normalizedUrl = UrlUtils.normalizeMediaUrl(cleanUrl)
        val cachedInfo = getFreshExtractedInfo(normalizedUrl, format)

        val info = cachedInfo ?: try {
            onStateUpdate {
                it.copy(
                    status = DownloadStatus.FETCHING_METADATA,
                    progress = 0f,
                    etaInSeconds = 0L,
                    speedText = "Conectando directo…"
                )
            }
            withTimeoutOrNull(10_000L) {
                MediaExtractor.extract(cleanUrl, format)
            }?.also { cacheExtractedInfo(normalizedUrl, it) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w(
                "UniversalDownloadEngine",
                "Fast lane resolve skipped for $cleanUrl: ${e.message}"
            )
            null
        } ?: return null

        // Carril rápido DASH paralelo (video + audio en paralelo + muxing libffmpeg.so en cacheDir)
        if (!format.isAudio && !info.audioStreamUrl.isNullOrBlank()) {
            val videoUrl = info.directStreamUrl
            val audioUrl = info.audioStreamUrl
            if (preferH264 && !isLikelyH264StreamUrl(videoUrl, isYouTube)) {
                return null
            }
            if (isDirectHttpStreamUrl(videoUrl) && isDirectHttpStreamUrl(audioUrl)) {
                return tryFastDashDownload(
                    cleanUrl = cleanUrl,
                    normalizedUrl = normalizedUrl,
                    format = format,
                    isYouTube = isYouTube,
                    videoUrl = videoUrl,
                    audioUrl = audioUrl,
                    headers = info.requestHeaders,
                    tempCacheDir = tempCacheDir,
                    safeBaseName = safeBaseName,
                    infoTitle = info.title,
                    durationMs = (info.durationSeconds.coerceAtLeast(0L) * 1000L)
                        .takeIf { it > 0L } ?: fallbackDurationMs,
                    onStateUpdate = onStateUpdate
                )
            }
            return null
        }

        val targetUrl = selectFastLaneStreamUrl(info, format, isYouTube) ?: return null
        if (preferH264 && !format.isAudio && !isLikelyH264StreamUrl(targetUrl, isYouTube)) {
            return null
        }
        val ext = if (format == MediaFormat.M4A) "m4a" else "mp4"
        val destFile = File(tempCacheDir, "${safeBaseName}_fast.$ext")
        val maxConnections = if (activeProcesses.size > 1) 4 else 8
        val targetItag = if (isYouTube) extractItagFromUrl(targetUrl) else null

        return try {
            onStateUpdate {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    progress = 0f,
                    etaInSeconds = -1L,
                    speedText = "Conectando directo…"
                )
            }
            FastParallelDownloader.download(
                url = targetUrl,
                destinationFile = destFile,
                maxConnections = maxConnections,
                headers = info.requestHeaders,
                onUrlExpired = if (isYouTube) {
                    { _ ->
                        MediaExtractor.refreshYouTubeStreamUrl(
                            url = cleanUrl,
                            requestedFormat = format,
                            isAudioStream = format.isAudio,
                            preferVisionOs = true,
                            targetItag = targetItag
                        )
                    }
                } else {
                    null
                },
                onProgress = { downloadedBytes, totalBytes, speedBytesPerSec ->
                    val normalizedProgress = if (totalBytes > 0L) {
                        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.01f, 0.95f)
                    } else {
                        0f
                    }
                    val etaSec = if (totalBytes > 0L && speedBytesPerSec > 0L) {
                        ((totalBytes - downloadedBytes).coerceAtLeast(0L) / speedBytesPerSec)
                    } else {
                        -1L
                    }
                    val rawSpeedLabel = FastParallelDownloader.formatSpeedText(speedBytesPerSec)
                    val speedLabel = if (speedBytesPerSec > 0L) "⚡ $rawSpeedLabel" else rawSpeedLabel
                    onStateUpdate { prev ->
                        prev.copy(
                            progress = if (normalizedProgress > 0f) normalizedProgress else prev.progress,
                            etaInSeconds = etaSec,
                            speedText = speedLabel,
                            status = DownloadStatus.DOWNLOADING
                        )
                    }
                }
            )
            FastDownloadResult(
                file = destFile,
                resolvedTitle = info.title,
                resolvedAuthor = info.author,
                resolvedDurationMs = info.durationSeconds.coerceAtLeast(0L) * 1000L,
                resolvedThumbUrl = info.thumbnailUrl
            )
        } catch (ce: CancellationException) {
            FastParallelDownloader.safeDelete(destFile)
            throw ce
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w(
                "UniversalDownloadEngine",
                "FastParallelDownloader fallback to yt-dlp (${format.name}) [$cleanUrl]: ${e.message}"
            )
            FastParallelDownloader.safeDelete(destFile)
            extractedInfoCache.remove(normalizedUrl)
            null
        }
    }

    private suspend fun tryFastDashDownload(
        cleanUrl: String,
        normalizedUrl: String,
        format: MediaFormat,
        isYouTube: Boolean,
        videoUrl: String,
        audioUrl: String,
        headers: Map<String, String>,
        tempCacheDir: File,
        safeBaseName: String,
        infoTitle: String,
        durationMs: Long,
        onStateUpdate: ((UniversalDownloadState) -> UniversalDownloadState) -> Unit
    ): FastDownloadResult? {
        // Nombres fijos dentro del tempCacheDir aislado para evitar ENAMETOOLONG en títulos largos.
        val videoFile = File(tempCacheDir, "dash_v.mp4")
        val audioFile = File(tempCacheDir, "dash_a.m4a")
        val muxedFile = File(tempCacheDir, "dash_muxed.mp4")

        val audioConns = 2
        val videoItag = if (isYouTube) extractItagFromUrl(videoUrl) else null
        val audioItag = if (isYouTube) extractItagFromUrl(audioUrl) else null

        val videoDownloaded = AtomicLong(0L)
        val audioDownloaded = AtomicLong(0L)
        val videoTotal = AtomicLong(0L)
        val audioTotal = AtomicLong(0L)
        val speedTracker = FastParallelDownloader.RollingSpeedTracker()
        speedTracker.update(0L, System.currentTimeMillis())
        val lastReportMs = AtomicLong(0L)

        fun reportDashProgress(force: Boolean = false) {
            val now = System.currentTimeMillis()
            val prev = lastReportMs.get()
            if (!force && now - prev < 200L) return
            if (!force && !lastReportMs.compareAndSet(prev, now)) return
            if (force) lastReportMs.set(now)

            val vDone = videoDownloaded.get()
            val aDone = audioDownloaded.get()
            val vTot = videoTotal.get()
            val aTot = audioTotal.get()
            val combinedDone = vDone + aDone
            val combinedTotal = vTot + aTot
            val speed = speedTracker.update(combinedDone, now)
            val progress = combineDashProgress(vDone, aDone, vTot, aTot)
            val etaSec = if (vTot > 0L && aTot > 0L && speed > 0L) {
                ((combinedTotal - combinedDone).coerceAtLeast(0L) / speed)
            } else {
                -1L
            }
            val rawSpeedLabel = FastParallelDownloader.formatSpeedText(speed)
            val speedLabel = if (speed > 0L) "⚡ DASH · $rawSpeedLabel" else rawSpeedLabel
            onStateUpdate { state ->
                state.copy(
                    progress = if (progress > 0f) progress else state.progress,
                    etaInSeconds = etaSec,
                    speedText = speedLabel,
                    status = DownloadStatus.DOWNLOADING
                )
            }
        }

        return try {
            onStateUpdate {
                it.copy(
                    status = DownloadStatus.FETCHING_METADATA,
                    progress = 0f,
                    etaInSeconds = 0L,
                    speedText = "Verificando video y audio…"
                )
            }

            val (videoResult, audioResult) = coroutineScope {
                val vp = async {
                    try {
                        Triple(videoUrl, headers, FastParallelDownloader.probe(videoUrl, headers))
                    } catch (hse: FastParallelDownloader.HttpStatusException) {
                        if (isYouTube && (hse.statusCode == 403 || hse.statusCode == 410)) {
                            val refreshed = MediaExtractor.refreshYouTubeStreamUrl(cleanUrl, format, false, true, videoItag)
                            if (refreshed != null) {
                                Triple(refreshed.first, refreshed.second, FastParallelDownloader.probe(refreshed.first, refreshed.second))
                            } else throw hse
                        } else throw hse
                    }
                }
                val ap = async {
                    try {
                        Triple(audioUrl, headers, FastParallelDownloader.probe(audioUrl, headers))
                    } catch (hse: FastParallelDownloader.HttpStatusException) {
                        if (isYouTube && (hse.statusCode == 403 || hse.statusCode == 410)) {
                            val refreshed = MediaExtractor.refreshYouTubeStreamUrl(cleanUrl, format, true, true, audioItag)
                            if (refreshed != null) {
                                Triple(refreshed.first, refreshed.second, FastParallelDownloader.probe(refreshed.first, refreshed.second))
                            } else throw hse
                        } else throw hse
                    }
                }
                vp.await() to ap.await()
            }
            val (effectiveVideoUrl, effectiveVideoHeaders, videoProbe) = videoResult
            val (effectiveAudioUrl, effectiveAudioHeaders, audioProbe) = audioResult

            if (videoProbe.contentLength > 0L) videoTotal.set(videoProbe.contentLength)
            if (audioProbe.contentLength > 0L) audioTotal.set(audioProbe.contentLength)

            val videoConns = FastParallelDownloader.computeRecommendedVideoConnections(
                videoBytes = videoProbe.contentLength,
                activeDownloads = activeProcesses.size
            )

            val requiredBytes = estimateRequiredDashSpaceBytes(
                videoBytes = videoProbe.contentLength,
                audioBytes = audioProbe.contentLength
            )
            if (!StorageHelper.hasEnoughFreeSpace(appContext, requiredBytes)) {
                val neededLabel = StorageHelper.formatFileSize(requiredBytes)
                val freeLabel = StorageHelper.formatFileSize(StorageHelper.getAvailableSpaceBytes(appContext))
                throw InsufficientStorageException(
                    "Espacio insuficiente para video en alta calidad (requiere ~$neededLabel, libre: $freeLabel)"
                )
            }

            onStateUpdate {
                it.copy(
                    status = DownloadStatus.DOWNLOADING,
                    progress = 0.01f,
                    etaInSeconds = -1L,
                    speedText = "Descargando directo…"
                )
            }

            coroutineScope {
                val videoJob = async(Dispatchers.IO) {
                    FastParallelDownloader.download(
                        url = effectiveVideoUrl,
                        destinationFile = videoFile,
                        maxConnections = videoConns,
                        headers = effectiveVideoHeaders,
                        knownProbe = videoProbe,
                        onUrlExpired = if (isYouTube) {
                            { _ ->
                                MediaExtractor.refreshYouTubeStreamUrl(
                                    url = cleanUrl,
                                    requestedFormat = format,
                                    isAudioStream = false,
                                    preferVisionOs = true,
                                    targetItag = videoItag
                                )
                            }
                        } else {
                            null
                        },
                        onProgress = { done, total, _ ->
                            videoDownloaded.set(done)
                            if (total > 0L) videoTotal.set(total)
                            reportDashProgress()
                        }
                    )
                }
                val audioJob = async(Dispatchers.IO) {
                    FastParallelDownloader.download(
                        url = effectiveAudioUrl,
                        destinationFile = audioFile,
                        maxConnections = audioConns,
                        headers = effectiveAudioHeaders,
                        knownProbe = audioProbe,
                        onUrlExpired = if (isYouTube) {
                            { _ ->
                                MediaExtractor.refreshYouTubeStreamUrl(
                                    url = cleanUrl,
                                    requestedFormat = format,
                                    isAudioStream = true,
                                    preferVisionOs = true,
                                    targetItag = audioItag
                                )
                            }
                        } else {
                            null
                        },
                        onProgress = { done, total, _ ->
                            audioDownloaded.set(done)
                            if (total > 0L) audioTotal.set(total)
                            reportDashProgress()
                        }
                    )
                }
                videoJob.await()
                audioJob.await()
            }

            reportDashProgress(force = true)
            onStateUpdate {
                it.copy(
                    status = DownloadStatus.PROCESSING,
                    progress = it.progress.coerceAtLeast(0.92f),
                    etaInSeconds = 0L,
                    speedText = "Uniendo video y audio…"
                )
            }

            // Muxing ultrarrápido en cacheDir (ext4/f2fs): libffmpeg.so -c copy con progreso en vivo
            // (evita la penalización de ~960k llamadas JNI + FUSE de MediaStore) y respaldo MediaMuxer.
            val muxed = DashMuxer.mux(
                appContext = appContext,
                videoFile = videoFile,
                audioFile = audioFile,
                outputFile = muxedFile,
                totalDurationMs = durationMs,
                onProgress = { muxFraction ->
                    val pct = (muxFraction * 100f).toInt().coerceIn(0, 100)
                    val label = if (pct in 1..99) {
                        "Uniendo video y audio… $pct%"
                    } else {
                        "Uniendo video y audio…"
                    }
                    val mappedProgress = 0.92f + (muxFraction.coerceIn(0f, 1f) * 0.04f)
                    onStateUpdate { state ->
                        state.copy(
                            status = DownloadStatus.PROCESSING,
                            progress = maxOf(state.progress, mappedProgress),
                            etaInSeconds = 0L,
                            speedText = label
                        )
                    }
                }
            )
            // Liberar pistas temporales inmediatamente para reducir el pico de almacenamiento.
            FastParallelDownloader.safeDelete(videoFile)
            FastParallelDownloader.safeDelete(audioFile)

            if (!muxed || !muxedFile.exists() || muxedFile.length() <= 0L) {
                FastParallelDownloader.safeDelete(muxedFile)
                extractedInfoCache.remove(normalizedUrl)
                com.amurayada.music.utils.AuraLogger.w(
                    "UniversalDownloadEngine",
                    "DashMuxer returned false, falling back to yt-dlp (${format.name}) [$cleanUrl]"
                )
                return null
            }

            FastDownloadResult(muxedFile, resolvedTitle = infoTitle)
        } catch (ce: CancellationException) {
            FastParallelDownloader.safeDelete(videoFile)
            FastParallelDownloader.safeDelete(audioFile)
            FastParallelDownloader.safeDelete(muxedFile)
            throw ce
        } catch (ise: InsufficientStorageException) {
            FastParallelDownloader.safeDelete(videoFile)
            FastParallelDownloader.safeDelete(audioFile)
            FastParallelDownloader.safeDelete(muxedFile)
            throw ise
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w(
                "UniversalDownloadEngine",
                "Fast DASH lane fallback to yt-dlp (${format.name}) [$cleanUrl]: ${e.message}"
            )
            FastParallelDownloader.safeDelete(videoFile)
            FastParallelDownloader.safeDelete(audioFile)
            FastParallelDownloader.safeDelete(muxedFile)
            extractedInfoCache.remove(normalizedUrl)
            null
        }
    }

    private class InsufficientStorageException(message: String) : IllegalStateException(message)

    internal fun isYouTubeUrl(url: String): Boolean =
        com.amurayada.music.utils.SafeHttpUrlValidator.hostMatches(
            url, "youtube.com", "youtu.be", "youtube-nocookie.com"
        )

    internal fun isLikelyH264StreamUrl(url: String, isYouTube: Boolean): Boolean {
        val lower = url.lowercase()
        if (lower.contains("avc1") || lower.contains("h264")) return true
        if (isYouTube) {
            val itag = extractItagFromUrl(url) ?: return false
            val h264Itags = setOf(18, 22, 37, 38, 133, 134, 135, 136, 137, 160, 264, 266, 298, 299)
            return itag in h264Itags
        }
        return false
    }

    internal fun isDirectHttpStreamUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val lower = url.lowercase()
        return (lower.startsWith("http://") || lower.startsWith("https://")) &&
            !lower.contains(".m3u8") &&
            !lower.contains(".mpd")
    }

    internal fun extractItagFromUrl(url: String): Int? =
        Regex("""[?&]itag=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()

    internal fun combineDashProgress(
        videoDownloaded: Long,
        audioDownloaded: Long,
        videoTotal: Long,
        audioTotal: Long
    ): Float {
        val total = videoTotal.coerceAtLeast(0L) + audioTotal.coerceAtLeast(0L)
        if (total <= 0L) return 0f
        val done = (videoDownloaded.coerceAtLeast(0L) + audioDownloaded.coerceAtLeast(0L)).coerceAtMost(total)
        return (done.toFloat() / total.toFloat()).coerceIn(0.01f, 0.90f)
    }

    internal fun estimateRequiredDashSpaceBytes(
        videoBytes: Long,
        audioBytes: Long
    ): Long {
        val mediaTotal = videoBytes.coerceAtLeast(0L) + audioBytes.coerceAtLeast(0L)
        val minBase = 250L * 1024L * 1024L
        if (mediaTotal <= 0L) return minBase
        // En caché conviven temporalmente pistas DASH + archivo unido antes de borrar pistas y exportar.
        val overhead = 128L * 1024L * 1024L
        return maxOf(minBase, mediaTotal * 2L + overhead)
    }

    private fun selectFastLaneStreamUrl(
        info: ExtractedMediaInfo,
        format: MediaFormat,
        isYouTube: Boolean
    ): String? {
        if (format == MediaFormat.M4A) {
            val candidates = (listOf(info.directStreamUrl) + info.backupStreamUrls).filter(::isDirectHttpStreamUrl)
            val mp4AudioItags = setOf(139, 140, 141, 256, 258)
            val webmAudioItags = setOf(171, 172, 249, 250, 251, 252, 600)
            return if (isYouTube) {
                candidates.firstOrNull { url ->
                    val lower = url.lowercase()
                    val itag = extractItagFromUrl(url)
                    val isWebmOrOpus = lower.contains("audio/webm") ||
                        lower.contains("audio%2fwebm") ||
                        lower.contains("opus") ||
                        (itag != null && itag in webmAudioItags)
                    if (isWebmOrOpus) return@firstOrNull false
                    val isMp4Audio = (itag != null && itag in mp4AudioItags) ||
                        lower.contains("mime=audio/mp4") ||
                        lower.contains("mime=audio%2fmp4")
                    isMp4Audio
                }
            } else {
                candidates.firstOrNull { url ->
                    val lower = url.lowercase()
                    val isWebmOrOpus = lower.contains("audio/webm") ||
                        lower.contains("audio%2fwebm") ||
                        lower.contains("opus") ||
                        lower.contains(".webm")
                    if (lower.contains("googlevideo.com")) {
                        val itag = extractItagFromUrl(url)
                        !isWebmOrOpus && (
                            (itag != null && itag in mp4AudioItags) ||
                                lower.contains("mime=audio/mp4") ||
                                lower.contains("mime=audio%2fmp4")
                            )
                    } else {
                        !isWebmOrOpus
                    }
                }
            }
        }

        val primary = info.directStreamUrl
        if (!isDirectHttpStreamUrl(primary)) return null

        if (isYouTube) {
            val itag = extractItagFromUrl(primary) ?: return null
            return when (format) {
                MediaFormat.MP4_MAX -> null
                MediaFormat.MP4_1080 -> if (itag == 37) primary else null
                MediaFormat.MP4_720 -> if (itag == 22) primary else null
                MediaFormat.MP4_480 -> null
                else -> null
            }
        }

        return primary
    }

    private fun buildDownloadRequest(
        cleanUrl: String,
        format: MediaFormat,
        tempCacheDir: File,
        outTemplate: String,
        useCookies: Boolean,
        playerClient: String,
        preferH264: Boolean = false,
        sponsorBlockEnabled: Boolean = false,
        clipRange: VideoClipRange? = null,
        downloadSubtitles: Boolean = false,
        subtitleLanguages: String = YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES,
        embedSubtitles: Boolean = true,
        multiSiteCookiesFile: File? = null,
        webViewUserAgent: String? = null
    ): YoutubeDLRequest = YtDlpRequestBuilder.buildDownloadRequest(
        appContext = appContext,
        cleanUrl = cleanUrl,
        format = format,
        tempCacheDir = tempCacheDir,
        outTemplate = outTemplate,
        useCookies = useCookies,
        playerClient = playerClient,
        activeProcessCount = activeProcesses.size,
        preferH264 = preferH264,
        sponsorBlockEnabled = sponsorBlockEnabled,
        clipRange = clipRange,
        downloadSubtitles = downloadSubtitles,
        subtitleLanguages = subtitleLanguages,
        embedSubtitles = embedSubtitles,
        multiSiteCookiesFile = multiSiteCookiesFile,
        webViewUserAgent = webViewUserAgent
    )

    private fun describePreparingStage(line: String): String =
        UniversalDownloadFormatters.describePreparingStage(line)

    private fun extractCleanYtDlpError(e: Throwable): String =
        UniversalDownloadFormatters.extractCleanYtDlpError(e)

    private fun cleanupOrphanCacheDirs() {
        YtDlpRequestBuilder.cleanupOrphanCacheDirs(appContext.cacheDir, activeProcesses)
    }

    private fun exportToStorage(
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isAudio: Boolean,
        isSubtitle: Boolean = false,
        isCancelled: () -> Boolean = { false }
    ): Triple<String, File?, Long> = MediaExportHelper.exportToStorage(
        appContext = appContext,
        publicFolderName = PUBLIC_FOLDER_NAME,
        sourceFile = sourceFile,
        displayName = displayName,
        mimeType = mimeType,
        isAudio = isAudio,
        isSubtitle = isSubtitle,
        isCancelled = isCancelled
    )

    private fun findDownloadedFile(dir: File): File? =
        YtDlpRequestBuilder.findDownloadedFile(dir)

    private fun writeAuthCookiesIfAvailable(targetDir: File): File? =
        YtDlpRequestBuilder.writeAuthCookiesIfAvailable(appContext, targetDir)
}
