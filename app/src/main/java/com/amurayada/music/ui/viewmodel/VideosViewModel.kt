package com.amurayada.music.ui.viewmodel

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

import android.app.Application
import android.net.Uri
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amurayada.music.data.formatMediaDuration
import com.amurayada.music.data.repository.BatchVideoDeleteResult
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.PreferencesRepository
import com.amurayada.music.data.repository.SingleVideoDeleteResult
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.SortOption
import com.amurayada.music.ui.screens.music.normalizeSortKey
import com.amurayada.music.utils.FilenameStandardizer
import com.amurayada.music.utils.PlaylistBackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

data class VideoPlaylist(
    val id: String,
    val name: String,
    val videoIds: List<String>,
    val createdAt: Long = System.currentTimeMillis()
)

private val VIDEO_DURATION_REGEX = Regex("^\\d+(:\\d{1,2}){1,2}$")
private val VIDEO_NORM_CONTENT_REGEX = Regex("[^\\p{L}\\p{Nd}]")

internal fun isDownloadedVideoItem(item: DownloadItem): Boolean =
    item.id.startsWith("db_video_") ||
        item.id.startsWith("omnivault_video_") ||
        (item.localFilePath?.contains("OmniVault", ignoreCase = true) == true) ||
        item.speedText.equals("OmniVault", ignoreCase = true)

internal fun isCameraVideoItem(item: DownloadItem): Boolean {
    val p = item.localFilePath ?: ""
    return p.contains("/DCIM/Camera", ignoreCase = true) ||
        p.contains("/Camera/", ignoreCase = true) ||
        p.contains("\\DCIM\\Camera", ignoreCase = true) ||
        p.contains("\\Camera\\", ignoreCase = true)
}

internal fun isWhatsAppVideoItem(item: DownloadItem): Boolean {
    val p = item.localFilePath ?: ""
    return p.contains("WhatsApp", ignoreCase = true) ||
        (item.title.startsWith("VID-", ignoreCase = true) && item.title.contains("-WA", ignoreCase = true))
}

internal fun isGifVideoItem(item: DownloadItem): Boolean {
    val path = item.localFilePath ?: ""
    return path.endsWith(".gif", ignoreCase = true) ||
        item.url.endsWith(".gif", ignoreCase = true) ||
        item.title.endsWith(".gif", ignoreCase = true) ||
        path.contains("WhatsApp Animated Gifs", ignoreCase = true) ||
        path.contains("Animated Gifs", ignoreCase = true)
}

internal fun normalizeVideoTimestampToMs(raw: Long): Long =
    if (raw in 1L..10_000_000_000L) raw * 1000L else raw

internal fun parseVideoDurationSeconds(dur: String): Long? {
    val trimmed = dur.trim()
    if (trimmed.isEmpty() || !VIDEO_DURATION_REGEX.matches(trimmed)) return null
    val parts = trimmed.split(":").map { it.toLongOrNull() ?: return null }
    if (parts.any { it < 0L || it > 999_999L }) return null
    return when (parts.size) {
        2 -> if (parts[1] < 60L) parts[0] * 60L + parts[1] else null
        3 -> if (parts[1] < 60L && parts[2] < 60L) parts[0] * 3600L + parts[1] * 60L + parts[2] else null
        else -> null
    }
}

internal fun deduplicateVideos(
    dbVideos: List<DownloadItem>,
    scanned: List<DownloadItem>
): List<DownloadItem> {
    val seenIds = HashSet<String>()
    val seenPaths = HashSet<String>()
    val dbContentKeys = HashSet<String>()
    val merged = ArrayList<DownloadItem>(dbVideos.size + scanned.size)

    fun pathKeyOf(item: DownloadItem): String =
        (item.localFilePath?.takeIf { it.isNotBlank() } ?: item.id).lowercase(Locale.ROOT)

    fun contentKeyOf(item: DownloadItem): String {
        if (item.fileSizeBytes <= 0L) return ""
        val normTitle = normalizeSortKey(item.title).replace(VIDEO_NORM_CONTENT_REGEX, "")
        return if (normTitle.isNotBlank()) "${normTitle}_${item.fileSizeBytes}" else ""
    }

    for (item in dbVideos) {
        if (isGifVideoItem(item)) continue
        val pathKey = pathKeyOf(item)
        if (item.id in seenIds || pathKey in seenPaths) continue
        seenIds.add(item.id)
        seenPaths.add(pathKey)
        val ck = contentKeyOf(item)
        if (ck.isNotEmpty()) dbContentKeys.add(ck)
        merged.add(item)
    }

    for (item in scanned) {
        if (isGifVideoItem(item)) continue
        val pathKey = pathKeyOf(item)
        if (item.id in seenIds || pathKey in seenPaths) continue
        val ck = contentKeyOf(item)
        if (ck.isNotEmpty() && ck in dbContentKeys) continue
        seenIds.add(item.id)
        seenPaths.add(pathKey)
        merged.add(item)
    }

    return merged
}

internal fun filterAndSortVideos(
    list: List<DownloadItem>,
    query: String,
    sort: SortOption,
    hideShort: Boolean,
    hideWa: Boolean,
    onlyDl: Boolean,
    onlyCam: Boolean
): List<DownloadItem> {
    var filtered = if (query.isBlank()) {
        list
    } else {
        val q = normalizeSortKey(query)
        list.filter { normalizeSortKey(it.title).contains(q) }
    }

    if (onlyDl) {
        filtered = filtered.filter(::isDownloadedVideoItem)
    }

    if (onlyCam) {
        filtered = filtered.filter(::isCameraVideoItem)
    }

    if (hideShort) {
        filtered = filtered.filter {
            val sec = parseVideoDurationSeconds(it.durationFormatted)
            sec == null || sec >= 5L
        }
    }

    if (hideWa) {
        filtered = filtered.filterNot(::isWhatsAppVideoItem)
    }

    return when (sort) {
        SortOption.DATE_DESC -> filtered.sortedByDescending { normalizeVideoTimestampToMs(it.timestamp) }
        SortOption.DATE_ASC -> filtered.sortedBy { normalizeVideoTimestampToMs(it.timestamp) }
        SortOption.NAME_ASC -> filtered.sortedWith(
            compareBy<DownloadItem> { normalizeSortKey(it.title) }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
        SortOption.NAME_DESC -> filtered.sortedWith(
            compareByDescending<DownloadItem> { normalizeSortKey(it.title) }
                .thenByDescending { it.title.lowercase(Locale.ROOT) }
        )
        SortOption.SIZE_DESC -> filtered.sortedByDescending { it.fileSizeBytes }
        SortOption.SIZE_ASC -> filtered.sortedBy { it.fileSizeBytes }
        SortOption.MOST_PLAYED -> filtered.sortedByDescending { normalizeVideoTimestampToMs(it.timestamp) }
    }
}

@HiltViewModel
class VideosViewModel @Inject constructor(
    application: Application,
    private val preferencesRepository: PreferencesRepository,
    private val mediaCleanupRepository: MediaCleanupRepository
) : AndroidViewModel(application) {

    private val _rawVideos = MutableStateFlow<List<DownloadItem>>(emptyList())
    val rawVideos: StateFlow<List<DownloadItem>> = _rawVideos.asStateFlow()
    private val _videoPlaylists = MutableStateFlow<List<VideoPlaylist>>(emptyList())
    val videoPlaylists: StateFlow<List<VideoPlaylist>> = _videoPlaylists.asStateFlow()
    private val _playbackQueue = MutableStateFlow<List<DownloadItem>>(emptyList())
    val playbackQueue: StateFlow<List<DownloadItem>> = _playbackQueue.asStateFlow()
    private val _isLoading = MutableStateFlow(false)
    private val _hasLoadedOnce = MutableStateFlow(false)
    val hasLoadedOnce: StateFlow<Boolean> = _hasLoadedOnce.asStateFlow()

    // Persisted across Activity recreation / permission sheets
    var pendingDeleteVideo: DownloadItem? = null
    var pendingBatchDeleteVideos: List<DownloadItem> = emptyList()
    var pendingBatchDirectDeletedCount: Int = 0

    fun setPlaybackQueue(items: List<DownloadItem>) {
        _playbackQueue.value = items
    }
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val searchQuery = MutableStateFlow("")
    val sortOption = MutableStateFlow<SortOption>(
        SortOption.fromKey(preferencesRepository.getVideoSortOrder(SortOption.DATE_DESC.name))
    )
    val hideShortClips = MutableStateFlow(preferencesRepository.getHideShortVideos())
    val hideWhatsAppClips = MutableStateFlow(preferencesRepository.getHideWhatsAppVideos())
    val onlyDownloaded = MutableStateFlow(false)
    val onlyCamera = MutableStateFlow(false)

    fun setSortOption(sort: SortOption) {
        sortOption.value = sort
        preferencesRepository.setVideoSortOrder(sort.name)
    }

    fun setHideShortClips(enabled: Boolean) {
        hideShortClips.value = enabled
        preferencesRepository.setHideShortVideos(enabled)
    }

    fun setHideWhatsAppClips(enabled: Boolean) {
        hideWhatsAppClips.value = enabled
        preferencesRepository.setHideWhatsAppVideos(enabled)
    }

    fun setOnlyDownloaded(enabled: Boolean) {
        onlyDownloaded.value = enabled
        if (enabled) onlyCamera.value = false
    }

    fun setOnlyCamera(enabled: Boolean) {
        onlyCamera.value = enabled
        if (enabled) onlyDownloaded.value = false
    }

    val videos: StateFlow<List<DownloadItem>> = combine(
        _rawVideos,
        searchQuery,
        sortOption,
        hideShortClips,
        hideWhatsAppClips,
        onlyDownloaded,
        onlyCamera
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        filterAndSortVideos(
            list = args[0] as List<DownloadItem>,
            query = args[1] as String,
            sort = args[2] as SortOption,
            hideShort = args[3] as Boolean,
            hideWa = args[4] as Boolean,
            onlyDl = args[5] as Boolean,
            onlyCam = args[6] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var videoRefreshDebounceJob: Job? = null

    private fun scheduleVideoRefresh() {
        videoRefreshDebounceJob?.cancel()
        videoRefreshDebounceJob = viewModelScope.launch {
            delay(450)
            loadVideos()
        }
    }

    init {
        loadVideoPlaylists()
        loadVideos()
        viewModelScope.launch {
            mediaCleanupRepository.observeVideoStoreChanges().collect {
                scheduleVideoRefresh()
            }
        }

        viewModelScope.launch {
            try {
                val dao = com.amurayada.music.data.database.DownloadDatabase
                    .getDatabase(application)
                    .downloadDao()
                dao.getAllDownloads()
                    .map { list ->
                        val videoEntities = list.filter { entity ->
                            val path = entity.localPath ?: ""
                            val lower = path.lowercase(Locale.ROOT)
                            entity.isVideo ||
                                entity.mimeType?.startsWith("video/", ignoreCase = true) == true ||
                                path.contains("/video/", ignoreCase = true) ||
                                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm")
                        }
                        videoEntities.size to videoEntities.map { "${it.songId}:${it.localPath}:${it.title}" }
                    }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect {
                        scheduleVideoRefresh()
                    }
            } catch (_: Exception) {}
        }
    }

    private var loadVideosJob: Job? = null
    @Volatile
    private var loadVideosToken: Long = 0L
    private val playlistLock = Any()

    fun loadVideos() {
        loadVideosJob?.cancel()
        val myToken = ++loadVideosToken
        loadVideosJob = viewModelScope.launch {
            _isLoading.value = true
            try {
                val app = getApplication<Application>()
                val scanned = mediaCleanupRepository.scanAllDeviceVideos()
                val dbVideos = withContext(Dispatchers.IO) {
                    val dao = com.amurayada.music.data.database.DownloadDatabase.getDatabase(app).downloadDao()
                    dao.getAllDownloads().first()
                        .filter { entity ->
                            val path = entity.localPath ?: ""
                            val lower = path.lowercase()
                            val mime = entity.mimeType ?: if (path.startsWith("content://", ignoreCase = true)) {
                                mediaCleanupRepository.getMimeTypeForUri(path)
                            } else null
                            entity.isVideo ||
                                mime?.startsWith("video/", ignoreCase = true) == true ||
                                path.contains("/video/", ignoreCase = true) ||
                                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm")
                        }
                        .mapNotNull { entity ->
                            val path = entity.localPath ?: return@mapNotNull null
                            val durFormatted = formatMediaDuration(entity.duration)
                            DownloadItem(
                                id = "db_video_${entity.songId}",
                                url = entity.youtubeUrl,
                                title = entity.title,
                                format = com.amurayada.music.model.MediaFormat.MP4_1080,
                                platform = com.amurayada.music.model.PlatformType.fromUrl(entity.youtubeUrl),
                                progress = 100,
                                speedText = "Descargado",
                                status = com.amurayada.music.model.DownloadStatus.COMPLETED,
                                localFilePath = path,
                                fileSizeFormatted = com.amurayada.music.utils.StorageHelper.formatFileSize(entity.fileSize),
                                fileSizeBytes = entity.fileSize,
                                durationFormatted = durFormatted,
                                thumbnailUrl = entity.thumbnailUrl ?: path,
                                artist = entity.artist,
                                timestamp = entity.downloadedAt
                            )
                        }
                }
                val merged = deduplicateVideos(dbVideos = dbVideos, scanned = scanned)
                _rawVideos.value = merged
                _hasLoadedOnce.value = true
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("VideosViewModel", e.message ?: "Error inesperado", e)
            } finally {
                if (loadVideosToken == myToken) {
                    _isLoading.value = false
                }
            }
        }
    }

    fun standardizeVideo(item: DownloadItem, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val oldPath = item.localFilePath
            val result = FilenameStandardizer.standardizeFileOnDisk(oldPath)
            if (result != null && oldPath != null) {
                try {
                    com.amurayada.music.data.database.DownloadDatabase
                        .getDatabase(getApplication())
                        .downloadDao()
                        .updateDownloadPathAndTitle(oldPath, result.newPath, result.newTitle)
                } catch (_: Exception) {}
                if (item.id.startsWith("omnivault_video_")) {
                    val newId = "omnivault_video_${File(result.newPath).absolutePath.lowercase(Locale.ROOT).hashCode()}"
                    if (newId != item.id) {
                        val updated = synchronized(playlistLock) {
                            val current = _videoPlaylists.value
                            if (current.any { item.id in it.videoIds }) {
                                val next = current.map { pl ->
                                    if (item.id in pl.videoIds) {
                                        pl.copy(
                                            videoIds = pl.videoIds.map { if (it == item.id) newId else it }.distinct()
                                        )
                                    } else pl
                                }
                                _videoPlaylists.value = next
                                next
                            } else null
                        }
                        if (updated != null) {
                            persistVideoPlaylists(updated)
                        }
                    }
                    _playbackQueue.update { queue ->
                        queue.map { q ->
                            if (q.id == item.id) q.copy(id = newId, title = result.newTitle, localFilePath = result.newPath) else q
                        }
                    }
                } else {
                    _playbackQueue.update { queue ->
                        queue.map { q ->
                            if (q.id == item.id) q.copy(title = result.newTitle, localFilePath = result.newPath) else q
                        }
                    }
                }
                android.media.MediaScannerConnection.scanFile(
                    getApplication(),
                    arrayOf(oldPath, result.newPath),
                    null
                ) { _, _ -> }
                loadVideos()
                withContext(Dispatchers.Main) { onComplete(true) }
            } else {
                withContext(Dispatchers.Main) { onComplete(false) }
            }
        }
    }

    private suspend fun removeVideoFromDb(item: DownloadItem) {
        val ctx = getApplication<Application>()
        val dao = com.amurayada.music.data.database.DownloadDatabase.getDatabase(ctx).downloadDao()
        val path = item.localFilePath
        if (item.id.startsWith("db_video_")) {
            val songId = item.id.removePrefix("db_video_").toLongOrNull()
            if (songId != null) {
                dao.deleteDownloadById(songId)
            }
        } else {
            if (!path.isNullOrBlank()) {
                dao.deleteDownloadByPath(path)
            }
        }
        _playbackQueue.update { queue -> queue.filterNot { it.id == item.id } }
        purgeVideoFromPlaylists(item.id)
    }

    private fun purgeVideoFromPlaylists(videoId: String) {
        val updated = synchronized(playlistLock) {
            val current = _videoPlaylists.value
            if (current.none { videoId in it.videoIds }) return
            val next = current.map { pl ->
                if (videoId in pl.videoIds) pl.copy(videoIds = pl.videoIds.filterNot { it == videoId }) else pl
            }
            _videoPlaylists.value = next
            next
        }
        persistVideoPlaylists(updated)
    }

    fun confirmVideoDeleted(item: DownloadItem) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                removeVideoFromDb(item)
            } catch (_: Exception) {}
            loadVideos()
        }
    }

    fun confirmVideosBatchDeleted(items: List<DownloadItem>) {
        viewModelScope.launch(Dispatchers.IO) {
            items.forEach { item ->
                try { removeVideoFromDb(item) } catch (_: Exception) {}
            }
            loadVideos()
        }
    }

    fun deleteVideosBatch(
        items: List<DownloadItem>,
        onRequirePermission: (IntentSenderRequest, Int, List<DownloadItem>) -> Unit,
        onComplete: (Int) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val res = mediaCleanupRepository.deleteBatchVideos(items)) {
                    is BatchVideoDeleteResult.RequiresPermission -> {
                        res.deletedItems.forEach {
                            try { removeVideoFromDb(it) } catch (_: Exception) {}
                        }
                        if (res.deletedItems.isNotEmpty()) {
                            loadVideos()
                        }
                        withContext(Dispatchers.Main) {
                            onRequirePermission(
                                IntentSenderRequest.Builder(res.intentSender).build(),
                                res.deletedItems.size,
                                res.pendingItems
                            )
                        }
                    }
                    is BatchVideoDeleteResult.Completed -> {
                        res.deletedItems.forEach {
                            try { removeVideoFromDb(it) } catch (_: Exception) {}
                        }
                        loadVideos()
                        withContext(Dispatchers.Main) { onComplete(res.deletedItems.size) }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("VideosViewModel", "deleteVideosBatch failed: ${e.message}", e)
                withContext(Dispatchers.Main) { onComplete(0) }
            }
        }
    }

    fun deleteVideo(
        item: DownloadItem,
        onRequirePermission: (IntentSenderRequest) -> Unit,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val res = mediaCleanupRepository.deleteSingleVideo(item)) {
                    is SingleVideoDeleteResult.Deleted -> {
                        removeVideoFromDb(item)
                        loadVideos()
                        withContext(Dispatchers.Main) { onComplete(true) }
                    }
                    is SingleVideoDeleteResult.RequiresPermission -> {
                        withContext(Dispatchers.Main) {
                            onRequirePermission(IntentSenderRequest.Builder(res.intentSender).build())
                        }
                    }
                    is SingleVideoDeleteResult.Failed -> {
                        withContext(Dispatchers.Main) { onComplete(false) }
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { onComplete(false) }
            }
        }
    }

    private fun playlistsFile(): File =
        File(getApplication<Application>().filesDir, "video_playlists.json")

    private fun loadVideoPlaylists() {
        viewModelScope.launch(playlistWriteDispatcher) {
            try {
                val ctx = getApplication<Application>()
                val file = playlistsFile()
                var content: String? = if (file.exists()) {
                    file.readText().takeIf { it.isNotBlank() && it.trim() != "[]" }
                } else null

                if (content == null) {
                    val backup = PlaylistBackupManager.readBackup(ctx, "video_playlists.json")
                    if (!backup.isNullOrBlank() && backup.trim() != "[]") {
                        content = backup
                        try { file.writeText(backup) } catch (_: Exception) {}
                    }
                } else {
                    if (PlaylistBackupManager.readBackup(ctx, "video_playlists.json").isNullOrBlank()) {
                        PlaylistBackupManager.saveBackup(ctx, "video_playlists.json", content)
                    }
                }

                if (content == null) return@launch
                val arr = JSONArray(content)
                val parsed = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                        val idsArr = obj.optJSONArray("videoIds") ?: JSONArray()
                        val ids = buildList {
                            for (j in 0 until idsArr.length()) {
                                val vid = idsArr.optString(j)
                                if (vid.isNotBlank()) add(vid)
                            }
                        }
                        add(
                            VideoPlaylist(
                                id = id,
                                name = name,
                                videoIds = ids,
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
                var mergedToPersist: List<VideoPlaylist>? = null
                synchronized(playlistLock) {
                    val existing = _videoPlaylists.value
                    _videoPlaylists.value = if (existing.isEmpty()) {
                        parsed
                    } else {
                        val existingIds = existing.mapTo(HashSet()) { it.id }
                        val merged = existing + parsed.filterNot { it.id in existingIds }
                        mergedToPersist = merged
                        merged
                    }
                }
                mergedToPersist?.let { writeVideoPlaylistsToDisk(it, allowEmpty = false) }
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("VideosViewModel", e.message ?: "Error inesperado", e)
            }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val playlistWriteDispatcher = Dispatchers.IO.limitedParallelism(1)

    private fun writeVideoPlaylistsToDisk(list: List<VideoPlaylist>, allowEmpty: Boolean) {
        val arr = JSONArray()
        list.forEach { pl ->
            val obj = JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("createdAt", pl.createdAt)
                put("videoIds", JSONArray(pl.videoIds))
            }
            arr.put(obj)
        }
        val serialized = arr.toString()
        val dest = playlistsFile()
        val tmp = File(dest.parentFile, "video_playlists.json.tmp")
        try {
            tmp.writeText(serialized)
            if (!tmp.renameTo(dest)) {
                dest.writeText(serialized)
                tmp.delete()
            }
        } catch (e: Exception) {
            try { tmp.delete() } catch (_: Exception) {}
            throw e
        }
        PlaylistBackupManager.saveBackup(
            context = getApplication(),
            fileName = "video_playlists.json",
            jsonContent = serialized,
            allowEmpty = allowEmpty
        )
    }

    private fun persistVideoPlaylists(list: List<VideoPlaylist>, allowEmpty: Boolean = false) {
        viewModelScope.launch(playlistWriteDispatcher) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                try {
                    writeVideoPlaylistsToDisk(list, allowEmpty = allowEmpty)
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.w("VideosViewModel", e.message ?: "Error inesperado", e)
                }
            }
        }
    }

    private inline fun mutateVideoPlaylists(
        allowEmptyBackup: Boolean = false,
        transform: (List<VideoPlaylist>) -> List<VideoPlaylist>
    ): List<VideoPlaylist> {
        val updated = synchronized(playlistLock) {
            val next = transform(_videoPlaylists.value)
            _videoPlaylists.value = next
            next
        }
        persistVideoPlaylists(updated, allowEmpty = allowEmptyBackup)
        return updated
    }

    fun createVideoPlaylist(name: String, initialVideoIds: List<String> = emptyList()): VideoPlaylist? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val created = VideoPlaylist(
            id = UUID.randomUUID().toString(),
            name = clean,
            videoIds = initialVideoIds.distinct()
        )
        mutateVideoPlaylists { listOf(created) + it }
        return created
    }

    fun renameVideoPlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        mutateVideoPlaylists { list ->
            list.map { if (it.id == playlistId) it.copy(name = clean) else it }
        }
    }

    fun deleteVideoPlaylist(playlistId: String) {
        mutateVideoPlaylists(allowEmptyBackup = true) { list -> list.filterNot { it.id == playlistId } }
    }

    fun addVideosToPlaylist(playlistId: String, videoIds: List<String>) {
        if (videoIds.isEmpty()) return
        mutateVideoPlaylists { list ->
            list.map { pl ->
                if (pl.id == playlistId) pl.copy(videoIds = (pl.videoIds + videoIds).distinct()) else pl
            }
        }
    }

    fun removeVideoFromPlaylist(playlistId: String, videoId: String) {
        mutateVideoPlaylists { list ->
            list.map { pl ->
                if (pl.id == playlistId) pl.copy(videoIds = pl.videoIds.filterNot { it == videoId }) else pl
            }
        }
    }
}
