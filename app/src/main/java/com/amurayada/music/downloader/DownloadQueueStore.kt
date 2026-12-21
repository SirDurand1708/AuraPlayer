package com.amurayada.music.downloader

import android.content.Context
import android.util.LruCache
import com.amurayada.music.data.database.DownloadDao
import com.amurayada.music.data.database.DownloadQueueDao
import com.amurayada.music.data.database.DownloadQueueEntity
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Almacén persistente de cola de descargas (Room), detección de duplicados
 * y caché LRU en memoria de metadatos extraído de [UniversalDownloadEngine].
 */
internal class DownloadQueueStore(
    private val appContext: Context,
    private val downloadDao: DownloadDao,
    private val downloadQueueDao: DownloadQueueDao
) {
    private val metadataCache = LruCache<String, UniversalMediaMetadata>(40)

    fun computeStableSongId(url: String, isVideo: Boolean): Long {
        val norm = UrlUtils.normalizeMediaUrl(url)
        val key = "$norm|${if (isVideo) "video" else "audio"}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val rawLong = ByteBuffer.wrap(digest, 0, 8).long
        return if (rawLong == Long.MIN_VALUE) 1L else kotlin.math.abs(rawLong)
    }

    suspend fun getDownloadedNormalizedUrls(isVideo: Boolean): Set<String> {
        return downloadDao.getDownloadsByType(isVideo)
            .mapNotNull { UrlUtils.normalizeMediaUrl(it.youtubeUrl).takeIf { u -> u.isNotBlank() } }
            .toHashSet()
    }

    suspend fun isAlreadyDownloaded(url: String, isVideo: Boolean): Boolean {
        val norm = UrlUtils.normalizeMediaUrl(url)
        val stableId = computeStableSongId(url, isVideo)
        if (downloadDao.isDownloaded(stableId)) return true
        return downloadDao.getDownloadsByType(isVideo).any {
            UrlUtils.normalizeMediaUrl(it.youtubeUrl) == norm
        }
    }

    suspend fun persistQueuedItem(
        processId: String,
        url: String,
        format: MediaFormat,
        title: String = "En cola…"
    ) {
        downloadQueueDao.upsert(
            DownloadQueueEntity(
                processId = processId,
                url = url,
                normalizedUrl = UrlUtils.normalizeMediaUrl(url),
                formatName = format.name,
                title = title,
                status = "QUEUED"
            )
        )
    }

    suspend fun restorePersistedQueueOnStartup(
        downloadsState: MutableStateFlow<Map<String, UniversalDownloadState>>
    ): List<DownloadQueueEntity> {
        val pending = downloadQueueDao.getAll()
        if (pending.isEmpty()) return emptyList()
        val settingsPrefs = appContext.getSharedPreferences("music_settings", Context.MODE_PRIVATE)
        val autoResume = settingsPrefs.getBoolean("auto_resume_downloads", false)
        val updatedStates = mutableMapOf<String, UniversalDownloadState>()
        for (entity in pending) {
            val fmt = MediaFormat.entries.firstOrNull { it.name == entity.formatName } ?: MediaFormat.MP3_320
            val targetStatus = if (autoResume) DownloadStatus.QUEUED else DownloadStatus.PAUSED
            if (!autoResume && entity.status != "ERROR") {
                downloadQueueDao.updateStatus(entity.processId, "PAUSED", entity.errorReason)
            }
            updatedStates[entity.processId] = UniversalDownloadState(
                processId = entity.processId,
                url = entity.url,
                title = entity.title,
                format = fmt,
                status = if (entity.status == "ERROR") DownloadStatus.ERROR else targetStatus,
                speedText = if (entity.status == "ERROR") "Error" else if (autoResume) "Reanudando…" else "En pausa",
                errorReason = entity.errorReason
            )
        }
        downloadsState.update { it + updatedStates }
        return if (autoResume) pending.filter { it.status != "ERROR" } else emptyList()
    }

    suspend fun markActiveDownloadsPaused(
        downloadsState: MutableStateFlow<Map<String, UniversalDownloadState>>,
        reason: String,
        onCancelProcess: (String) -> Unit
    ) {
        val current = downloadsState.value.values.filter {
            it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.FETCHING_METADATA ||
                it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.PROCESSING
        }
        for (item in current) {
            onCancelProcess(item.processId)
            downloadQueueDao.updateStatus(item.processId, "PAUSED", reason)
            downloadsState.update { map ->
                map + (item.processId to item.copy(status = DownloadStatus.PAUSED, speedText = "En pausa", errorReason = reason))
            }
        }
    }

    suspend fun removePersistedQueueItem(
        processId: String,
        downloadsState: MutableStateFlow<Map<String, UniversalDownloadState>>
    ) {
        downloadQueueDao.deleteById(processId)
        downloadsState.update { it - processId }
    }

    suspend fun getResumableQueueItems(): List<DownloadQueueEntity> = downloadQueueDao.getAll()

    suspend fun deleteQueueItem(processId: String) {
        downloadQueueDao.deleteById(processId)
    }

    suspend fun updateQueueStatus(processId: String, status: String, errorReason: String?) {
        downloadQueueDao.updateStatus(processId, status, errorReason)
    }

    private fun normalizeCacheKey(url: String): String =
        (UrlUtils.extractUrlFromText(url) ?: url).trim()

    fun cacheMetadata(url: String, metadata: UniversalMediaMetadata) {
        val key = normalizeCacheKey(url)
        if (key.isNotBlank()) {
            synchronized(metadataCache) {
                metadataCache.put(key, metadata)
            }
        }
    }

    fun getCachedMetadata(url: String): UniversalMediaMetadata? {
        val key = normalizeCacheKey(url)
        if (key.isBlank()) return null
        return synchronized(metadataCache) {
            metadataCache.get(key)
        }
    }
}
