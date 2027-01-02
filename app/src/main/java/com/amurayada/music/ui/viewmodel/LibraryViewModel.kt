package com.amurayada.music.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amurayada.music.data.model.Album
import com.amurayada.music.data.model.Artist
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.model.SongSort
import com.amurayada.music.data.repository.AndroidMediaCleanupRepository
import com.amurayada.music.data.repository.AudioDeleteResult
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.MediaRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    application: Application,
    private val preferencesRepository: com.amurayada.music.data.repository.PreferencesRepository,
    private val repository: MediaRepository,
    private val searchRepository: com.amurayada.music.data.repository.SearchRepository,
    private val mediaCleanupRepository: MediaCleanupRepository,
    private val filterVisibleSongsUseCase: com.amurayada.music.domain.usecase.FilterVisibleSongsUseCase
) : AndroidViewModel(application) {
    
    // Download Repository for integrating downloaded songs
    private val downloadDatabase = com.amurayada.music.data.database.DownloadDatabase.getDatabase(application)
    private val downloadRepository = com.amurayada.music.data.repository.DownloadRepositoryImpl(
        application,
        downloadDatabase.downloadDao()
    )
    
    private var debounceJob: kotlinx.coroutines.Job? = null
    
    private val _permissionEvent = androidx.lifecycle.MutableLiveData<androidx.activity.result.IntentSenderRequest?>()
    val permissionEvent: androidx.lifecycle.LiveData<androidx.activity.result.IntentSenderRequest?> = _permissionEvent

    private fun hasAudioPermission(): Boolean {
        val ctx = getApplication<Application>()
        val permission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return androidx.core.content.ContextCompat.checkSelfPermission(
            ctx,
            permission
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun triggerLibraryUpdate() {
        if (!hasAudioPermission()) return
        com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "triggerLibraryUpdate called, debouncing...")
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            // Debounce corto de 500ms para agrupar operaciones rápidas sin perder respuesta en tiempo real
            kotlinx.coroutines.delay(500)
            loadLibrary()
        }
    }

    @Volatile
    private var hasFreshLibrary = false
    private val snapshotWriteLock = Any()

    private fun snapshotFile(): java.io.File =
        java.io.File(getApplication<Application>().filesDir, "library_snapshot_v1.json")

    private fun loadSnapshotAsync() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = snapshotFile()
                if (!file.exists() || file.length() == 0L) return@launch
                val arr = org.json.JSONArray(file.readText())
                val cached = ArrayList<Song>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val artStr = obj.optString("albumArtUri", "")
                    cached.add(
                        Song(
                            id = obj.optLong("id", 0L),
                            title = obj.optString("title", "Unknown"),
                            artist = obj.optString("artist", "Unknown Artist"),
                            album = obj.optString("album", "Unknown Album"),
                            duration = obj.optLong("duration", 0L),
                            albumArtUri = if (artStr.isNotBlank()) Uri.parse(artStr) else null,
                            path = obj.optString("path", ""),
                            dateAdded = obj.optLong("dateAdded", 0L),
                            albumId = obj.optLong("albumId", 0L),
                            mimeType = obj.optString("mimeType", "").ifBlank { null },
                            fileSize = obj.optLong("fileSize", 0L)
                        )
                    )
                }
                if (cached.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        if (!hasFreshLibrary && songs.isEmpty()) {
                            songs = cached
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun saveSnapshotAsync(list: List<Song>) {
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(snapshotWriteLock) {
                try {
                    val arr = org.json.JSONArray()
                    list.forEach { s ->
                        arr.put(
                            org.json.JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("artist", s.artist)
                                put("album", s.album)
                                put("duration", s.duration)
                                put("albumArtUri", s.albumArtUri?.toString() ?: "")
                                put("path", s.path)
                                put("dateAdded", s.dateAdded)
                                put("albumId", s.albumId)
                                put("mimeType", s.mimeType ?: "")
                                put("fileSize", s.fileSize)
                            }
                        )
                    }
                    val tmp = java.io.File(getApplication<Application>().filesDir, "library_snapshot_v1.json.tmp")
                    tmp.writeText(arr.toString())
                    tmp.renameTo(snapshotFile())
                } catch (_: Exception) {}
            }
        }
    }

    private fun mergeSongsDeduplicated(
        localSongs: List<Song>,
        downloadedSongs: List<Song>
    ): List<Song> {
        return com.amurayada.music.utils.LibraryExclusionHelper.mergeSongsDeduplicated(
            localSongs = localSongs,
            downloadedSongs = downloadedSongs,
            keySelector = { s -> com.amurayada.music.utils.SongKey(s.id, s.title, s.path, s.fileSize) },
            contentUriResolver = { rawPath -> mediaCleanupRepository.resolveAudioUriAndName(rawPath) }
        )
    }
    
    var songs by mutableStateOf<List<Song>>(emptyList())
        private set
    
    var albums by mutableStateOf<List<Album>>(emptyList())
        private set
    
    var artists by mutableStateOf<List<Artist>>(emptyList())
        private set
    
    var genres by mutableStateOf<List<com.amurayada.music.data.model.Genre>>(emptyList())
        private set
        
    var userPlaylists by mutableStateOf<List<com.amurayada.music.data.model.Playlist>>(emptyList())
        private set

    var songSortOrder by mutableStateOf(
        SongSort.fromKey(preferencesRepository.getSongSortOrder(SongSort.RECENT.name))
    )
        private set

    fun setSongSort(sort: SongSort) {
        songSortOrder = sort
        preferencesRepository.setSongSortOrder(sort.name)
    }

    var hiddenSongIds by mutableStateOf<Set<Long>>(preferencesRepository.getHiddenSongIds())
        private set

    var deletedSongPaths by mutableStateOf<Set<String>>(preferencesRepository.getDeletedSongPaths())
        private set

    fun hideSong(songId: Long) {
        hideSongs(listOf(songId))
    }

    fun hideSongs(songIds: Collection<Long>) {
        if (songIds.isEmpty()) return
        synchronized(com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK) {
            val fresh = preferencesRepository.getHiddenSongIds()
            val updated = fresh + songIds
            hiddenSongIds = updated
            preferencesRepository.setHiddenSongIds(updated)
        }
        loadLibrary()
    }

    var hiddenSongs by mutableStateOf<List<Song>>(emptyList())
        private set

    var lrcKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    private var _filterShortAudio by mutableStateOf(preferencesRepository.getFilterShortAudio())
    val filterShortAudio: Boolean get() = _filterShortAudio

    fun setFilterShortAudio(enabled: Boolean) {
        _filterShortAudio = enabled
        preferencesRepository.setFilterShortAudio(enabled)
        loadLibrary()
    }

    private var _filterCallRecordings by mutableStateOf(
        preferencesRepository.getFilterCallRecordings(defaultValue = true)
    )
    val filterCallRecordings: Boolean get() = _filterCallRecordings

    fun setFilterCallRecordings(enabled: Boolean) {
        _filterCallRecordings = enabled
        preferencesRepository.setFilterCallRecordings(enabled)
        loadLibrary()
    }

    private var loadJob: kotlinx.coroutines.Job? = null
    private val customCoversPrefs by lazy {
        getApplication<Application>().getSharedPreferences("song_custom_covers", android.content.Context.MODE_PRIVATE)
    }

    private fun applyCustomCovers(list: List<Song>): List<Song> {
        val all = customCoversPrefs.all
        if (all.isEmpty()) return list
        return list.map { song ->
            val saved = all[song.id.toString()] as? String
            if (!saved.isNullOrBlank()) {
                val uri = android.net.Uri.parse(saved)
                val path = uri.path
                if (path != null && java.io.File(path).exists()) {
                    song.copy(albumArtUri = uri)
                } else {
                    customCoversPrefs.edit().remove(song.id.toString()).apply()
                    song
                }
            } else song
        }
    }

    private data class PendingTagEdit(
        val song: Song,
        val title: String,
        val artist: String,
        val album: String,
        val savedArtworkUri: android.net.Uri? = null,
        val onResult: (Boolean, String) -> Unit
    )
    private var pendingTagEdit: PendingTagEdit? = null

    fun unhideSong(songId: Long) {
        unhideSongs(listOf(songId))
    }

    fun unhideSongs(songIds: Collection<Long>) {
        if (songIds.isEmpty()) return
        synchronized(com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK) {
            val fresh = preferencesRepository.getHiddenSongIds()
            val updated = fresh - songIds.toSet()
            hiddenSongIds = updated
            preferencesRepository.setHiddenSongIds(updated)
        }
        loadLibrary()
    }

    suspend fun updateDownloadedPathAndTitle(oldPath: String, newPath: String, newTitle: String) {
        withContext(Dispatchers.IO) {
            try {
                downloadDatabase.downloadDao().updateDownloadPathAndTitle(oldPath, newPath, newTitle)
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("LibraryViewModel", "Error actualizando ruta descargada: ${e.message}")
            }
        }
    }

    fun unhideAllSongs() {
        synchronized(com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK) {
            val keepDeletedIds = deletedSongPaths.let { delPaths ->
                val normDel = delPaths.mapTo(HashSet()) { it.lowercase() }
                hiddenSongs.filter { normDel.contains(it.path.lowercase()) }.map { it.id }.toSet()
            }
            hiddenSongIds = keepDeletedIds
            preferencesRepository.setHiddenSongIds(keepDeletedIds)
        }
        loadLibrary()
    }

    fun updateSongMetadata(
        context: android.content.Context,
        song: Song,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        newArtworkUri: android.net.Uri? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        val appContext = getApplication<Application>()
        val cleanTitle = newTitle.trim().ifBlank { song.title }
        val cleanArtist = newArtist.trim().ifBlank { song.artist }
        val cleanAlbum = newAlbum.trim().ifBlank { song.album }

        viewModelScope.launch {
            try {
                val savedArtworkUri: android.net.Uri? = if (newArtworkUri != null) {
                    if (newArtworkUri.scheme == "file" && newArtworkUri.path?.contains("/song_covers/") == true) {
                        newArtworkUri
                    } else {
                        withContext(Dispatchers.IO) {
                            val coversDir = java.io.File(appContext.filesDir, "song_covers").apply { mkdirs() }
                            val destFile = java.io.File(coversDir, "song_${song.id}_${System.currentTimeMillis()}.jpg")
                            try {
                                appContext.contentResolver.openInputStream(newArtworkUri)?.use { input ->
                                    destFile.outputStream().use { output ->
                                        input.copyTo(output, bufferSize = 65_536)
                                    }
                                }
                                if (destFile.exists() && destFile.length() > 0L) {
                                    coversDir.listFiles { _, name ->
                                        name.startsWith("song_${song.id}_") && name != destFile.name
                                    }?.forEach { old -> try { old.delete() } catch (_: Exception) {} }
                                    android.net.Uri.fromFile(destFile)
                                } else {
                                    try { destFile.delete() } catch (_: Exception) {}
                                    null
                                }
                            } catch (e: Exception) {
                                try { destFile.delete() } catch (_: Exception) {}
                                com.amurayada.music.utils.AuraLogger.w("LibraryViewModel", "Error guardando portada personalizada", e)
                                null
                            }
                        }
                    }
                } else null

                if (savedArtworkUri != null) {
                    customCoversPrefs.edit().putString(song.id.toString(), savedArtworkUri.toString()).apply()
                    songs = songs.map { if (it.id == song.id) it.copy(title = cleanTitle, artist = cleanArtist, album = cleanAlbum, albumArtUri = savedArtworkUri) else it }
                }

                val resolvedUri = withContext(Dispatchers.IO) {
                    mediaCleanupRepository.resolveAudioMediaStoreUri(song)
                }

                val repoResult = repository.updateSongTags(song, resolvedUri, cleanTitle, cleanArtist, cleanAlbum)
                withContext(Dispatchers.IO) {
                    val dao = com.amurayada.music.data.database.DownloadDatabase.getDatabase(appContext).downloadDao()
                    dao.updateDownloadMetadata(song.id, cleanTitle, cleanArtist, cleanAlbum)
                    if (song.path.isNotBlank()) {
                        dao.updateDownloadMetadataByPath(song.path, cleanTitle, cleanArtist, cleanAlbum)
                    }
                }
                pendingTagEdit = null
                loadLibrary()
                if (repoResult.isSuccess) {
                    onResult(true, if (savedArtworkUri != null) "Etiquetas e imagen actualizadas" else "Etiquetas actualizadas")
                } else {
                    onResult(true, if (savedArtworkUri != null) "Etiquetas e imagen guardadas en biblioteca" else "Etiquetas actualizadas en biblioteca")
                }
            } catch (req: MediaRepository.RequiresPermissionException) {
                val persistedArt = customCoversPrefs.getString(song.id.toString(), null)?.let { android.net.Uri.parse(it) }
                pendingDeleteSong = null
                pendingDeleteCallback = null
                pendingDeleteSongs = emptyList()
                pendingDeleteBatchCallback = null
                pendingTagEdit = PendingTagEdit(song, cleanTitle, cleanArtist, cleanAlbum, persistedArt, onResult)
                _permissionEvent.value = androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build()
            } catch (e: Exception) {
                onResult(false, e.localizedMessage ?: "No se pudieron editar las etiquetas")
            }
        }
    }

    fun retryPendingTagEdit(context: android.content.Context): Boolean {
        val pending = pendingTagEdit ?: return false
        pendingTagEdit = null
        updateSongMetadata(
            context = context,
            song = pending.song,
            newTitle = pending.title,
            newArtist = pending.artist,
            newAlbum = pending.album,
            newArtworkUri = pending.savedArtworkUri,
            onResult = pending.onResult
        )
        return true
    }

    private fun markSongDeleted(song: Song) {
        synchronized(com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK) {
            val updatedIds = hiddenSongIds + song.id
            hiddenSongIds = updatedIds
            val updatedPaths = if (song.path.isNotBlank()) deletedSongPaths + song.path else deletedSongPaths
            deletedSongPaths = updatedPaths
            preferencesRepository.setHiddenSongIds(updatedIds)
            preferencesRepository.setDeletedSongPaths(updatedPaths)
        }
    }

    fun clearPermissionEvent() {
        _permissionEvent.value = null
    }

    fun clearPendingPermissionActions() {
        pendingTagEdit = null
        pendingDeleteSong = null
        pendingDeleteCallback = null
        pendingDeleteSongs = emptyList()
        pendingDeleteBatchCallback = null
    }

    @Volatile private var pendingDeleteSong: Song? = null
    @Volatile private var pendingDeleteCallback: (() -> Unit)? = null
    @Volatile private var pendingDeleteSongs: List<Song> = emptyList()
    @Volatile private var pendingDeleteBatchCallback: ((List<Song>) -> Unit)? = null

    fun completePendingDeleteIfAny(): Boolean {
        val batch = pendingDeleteSongs
        val batchCb = pendingDeleteBatchCallback
        if (batch.isNotEmpty()) {
            pendingDeleteSongs = emptyList()
            pendingDeleteBatchCallback = null
            viewModelScope.launch(Dispatchers.IO) {
                finalizeSongsBatchDeletion(batch, getApplication(), batchCb)
            }
            return true
        }
        val song = pendingDeleteSong ?: return false
        val callback = pendingDeleteCallback
        pendingDeleteSong = null
        pendingDeleteCallback = null
        viewModelScope.launch(Dispatchers.IO) {
            finalizeSongDeletion(song, getApplication(), callback)
        }
        return true
    }

    fun deleteSongsBatch(
        songsToDelete: List<Song>,
        context: android.content.Context,
        onComplete: (List<Song>) -> Unit = {}
    ) {
        if (songsToDelete.isEmpty()) {
            onComplete(emptyList())
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val outcome = mediaCleanupRepository.deleteBatchAudioSongs(songsToDelete)) {
                    is com.amurayada.music.data.repository.BatchAudioDeleteResult.Completed -> {
                        finalizeSongsBatchDeletion(outcome.deletedSongs, context, onComplete)
                    }
                    is com.amurayada.music.data.repository.BatchAudioDeleteResult.RequiresPermission -> {
                        pendingTagEdit = null
                        pendingDeleteSong = null
                        pendingDeleteCallback = null
                        if (outcome.deletedSongs.isNotEmpty()) {
                            // Limpiar de inmediato los archivos ya borrados aunque el usuario cancele el diálogo del resto
                            finalizeSongsBatchDeletion(outcome.deletedSongs, context, onComplete)
                        }
                        pendingDeleteSongs = outcome.pendingSongs
                        pendingDeleteBatchCallback = { newlyDeleted ->
                            if (newlyDeleted.isNotEmpty()) onComplete(newlyDeleted)
                        }
                        _permissionEvent.postValue(
                            androidx.activity.result.IntentSenderRequest.Builder(outcome.intentSender).build()
                        )
                    }
                }
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.e("LibraryViewModel", "Error en eliminación múltiple", e)
            }
        }
    }

    private suspend fun finalizeSongsBatchDeletion(
        deletedSongs: List<Song>,
        context: android.content.Context,
        onComplete: ((List<Song>) -> Unit)?
    ) {
        if (deletedSongs.isEmpty()) {
            withContext(Dispatchers.Main) { onComplete?.invoke(emptyList()) }
            return
        }
        try {
            val deletedIds = deletedSongs.map { it.id }.toSet()
            val deletedPaths = deletedSongs.mapNotNull { it.path.takeIf(String::isNotBlank) }.toSet()
            synchronized(com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK) {
                val updatedIds = hiddenSongIds + deletedIds
                hiddenSongIds = updatedIds
                val updatedPaths = deletedSongPaths + deletedPaths
                deletedSongPaths = updatedPaths
                preferencesRepository.setHiddenSongIds(updatedIds)
                preferencesRepository.setDeletedSongPaths(updatedPaths)
            }
            withContext(Dispatchers.Main) {
                songs = songs.filter { it.id !in deletedIds && (it.path.isBlank() || it.path !in deletedPaths) }
            }
            val scanPaths = mutableListOf<String>()
            val dao = downloadDatabase.downloadDao()
            try {
                downloadDatabase.runInTransaction {
                    for (song in deletedSongs) {
                        kotlinx.coroutines.runBlocking {
                            dao.deleteDownloadById(song.id)
                            if (song.path.isNotBlank()) dao.deleteDownloadByPath(song.path)
                        }
                    }
                }
            } catch (_: Exception) {
                for (song in deletedSongs) {
                    try {
                        dao.deleteDownloadById(song.id)
                        if (song.path.isNotBlank()) dao.deleteDownloadByPath(song.path)
                    } catch (_: Exception) {}
                }
            }
            for (song in deletedSongs) {
                if (song.path.isNotBlank() && !song.path.startsWith("content://")) {
                    try {
                        val audioFile = java.io.File(song.path)
                        val parentDir = audioFile.parentFile
                        if (parentDir != null && parentDir.exists()) {
                            val baseName = audioFile.nameWithoutExtension
                            java.io.File(parentDir, "$baseName.lrc").takeIf { it.exists() }?.delete()
                            java.io.File(parentDir, "$baseName.jpg").takeIf { it.exists() }?.delete()
                        }
                    } catch (_: Exception) {}
                    scanPaths.add(song.path)
                }
            }
            if (scanPaths.isNotEmpty()) {
                android.media.MediaScannerConnection.scanFile(context, scanPaths.toTypedArray(), null, null)
            }
            loadLibrary()
            withContext(Dispatchers.Main) { onComplete?.invoke(deletedSongs) }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("LibraryViewModel", "Error finalizando borrado múltiple: ${e.message}")
            withContext(Dispatchers.Main) { onComplete?.invoke(deletedSongs) }
        }
    }

    fun deleteSong(song: Song, context: android.content.Context, onComplete: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val outcome = mediaCleanupRepository.deleteAudioSong(song)) {
                    is AudioDeleteResult.RequiresPermission -> {
                        pendingTagEdit = null
                        pendingDeleteSongs = emptyList()
                        pendingDeleteBatchCallback = null
                        pendingDeleteSong = song
                        pendingDeleteCallback = onComplete
                        _permissionEvent.postValue(
                            androidx.activity.result.IntentSenderRequest.Builder(outcome.intentSender).build()
                        )
                        return@launch
                    }
                    is AudioDeleteResult.Deleted -> Unit
                }
                finalizeSongDeletion(song, context, onComplete)
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.e("LibraryViewModel", "Error eliminando canción", e)
            }
        }
    }

    private suspend fun finalizeSongDeletion(
        song: Song,
        context: android.content.Context,
        onComplete: (() -> Unit)?
    ) {
        try {

                // 2. Solo tras confirmar eliminación física (o inexistencia real), limpiar BD, caché y estado UI
                markSongDeleted(song)
                withContext(Dispatchers.Main) {
                    songs = songs.filter { it.id != song.id && (song.path.isBlank() || it.path != song.path) }
                }

                try {
                    downloadDatabase.downloadDao().deleteDownloadById(song.id)
                    if (song.path.isNotBlank()) {
                        downloadDatabase.downloadDao().deleteDownloadByPath(song.path)
                    }
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.w("LibraryViewModel", "Error eliminando de DownloadDatabase: ${e.message}")
                }

                if (song.path.isNotBlank()) {
                    val isContentUri = song.path.startsWith("content://")
                    if (!isContentUri) {
                        try {
                            val audioFile = java.io.File(song.path)
                            val parentDir = audioFile.parentFile
                            if (parentDir != null && parentDir.exists()) {
                                val baseName = audioFile.nameWithoutExtension
                                java.io.File(parentDir, "$baseName.lrc").takeIf { it.exists() }?.delete()
                                java.io.File(parentDir, "$baseName.jpg").takeIf { it.exists() }?.delete()
                            }
                        } catch (_: Exception) {}
                        android.media.MediaScannerConnection.scanFile(context, arrayOf(song.path), null, null)
                    }
                }

                // 5. Recargar biblioteca local y notificar término
                loadLibrary()
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.e("LibraryViewModel", "Error eliminando canción: ${e.message}")
                com.amurayada.music.utils.LocalCrashLogger.logError("LibraryVM", "Error eliminando canción ${song.title}", e)
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
    }

    var isLoading by mutableStateOf(false)
        private set
    
    var searchQuery by mutableStateOf("")
        private set
    
    val filteredSongs: List<Song> by derivedStateOf {
        filterVisibleSongsUseCase(
            songs = songs,
            hiddenSongIds = hiddenSongIds,
            deletedSongPaths = deletedSongPaths,
            searchQuery = searchQuery
        )
    }
    
    val filteredAlbums: List<Album> by derivedStateOf {
        if (searchQuery.isEmpty()) {
            albums
        } else {
            albums.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true)
            }
        }
    }
    
    val filteredArtists: List<Artist> by derivedStateOf {
        if (searchQuery.isEmpty()) {
            artists
        } else {
            artists.filter {
                it.name.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val filteredGenres: List<com.amurayada.music.data.model.Genre> by derivedStateOf {
        if (searchQuery.isEmpty()) {
            genres
        } else {
            genres.filter {
                it.name.contains(searchQuery, ignoreCase = true)
            }
        }
    }
        
    val recentlyAddedSongs: List<Song> by derivedStateOf {
        songs.sortedByDescending {
            com.amurayada.music.ui.screens.music.normalizeDateAddedToSeconds(it.dateAdded)
        }.take(20)
    }

    val timeCapsuleSongs: List<Song> by derivedStateOf {
        // Songs added more than 1 year ago (approx 365 days)
        // Normalizar a segundos (MediaStore usa s; descargas usan ms)
        val validSongs = songs.filter {
            com.amurayada.music.ui.screens.music.normalizeDateAddedToSeconds(it.dateAdded) > 1000000L
        }

        val oneYearAgo = System.currentTimeMillis() / 1000 - (365 * 24 * 60 * 60)
        val oldSongs = validSongs.filter {
            com.amurayada.music.ui.screens.music.normalizeDateAddedToSeconds(it.dateAdded) < oneYearAgo
        }

        val daySeed = System.currentTimeMillis() / (24L * 60L * 60L * 1000L)
        if (oldSongs.size >= 10) {
            oldSongs.shuffled(java.util.Random(daySeed)).take(20)
        } else {
            // Fallback to just the oldest 20 songs if we don't have enough "old" songs
            validSongs.sortedBy {
                com.amurayada.music.ui.screens.music.normalizeDateAddedToSeconds(it.dateAdded)
            }.take(20).shuffled(java.util.Random(daySeed))
        }
    }
    
    var libraryVersion by mutableStateOf(System.currentTimeMillis())
        private set

    fun loadLibrary() {
        if (!hasAudioPermission()) {
            com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "loadLibrary() skipped: audio permission not granted yet")
            return
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            isLoading = true
            try {
                com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "loadLibrary() starting...")
                
                // Move heavy calculation to IO dispatcher
                val result = withContext(Dispatchers.IO) {
                    // Clean up "ghost" downloads (files deleted externally)
                    downloadRepository.validateDownloads()
                    
                    val localSongs = repository.getAllSongs()
                    
                    // Get downloaded songs and combine with local
                    val downloadedSongs = downloadRepository.getDownloadedSongs()
                    com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "Found ${downloadedSongs.size} downloaded songs")
                    
                    // Refrescar listas de exclusión desde SharedPreferences y desbloquear descargas re-descargadas
                    val (freshHiddenIds, freshDeletedPaths) = synchronized(
                        com.amurayada.music.downloader.UniversalDownloadEngine.EXCLUSION_PREFS_LOCK
                    ) {
                        val hIds = preferencesRepository.getHiddenSongIds()
                        val dPaths = preferencesRepository.getDeletedSongPaths()

                        val mergedPreview = mergeSongsDeduplicated(localSongs, downloadedSongs)
                        val reconciled = com.amurayada.music.utils.LibraryExclusionHelper.reconcileRedownloadedExclusions(
                            mergedSongs = mergedPreview.map { com.amurayada.music.utils.SongKey(it.id, it.title, it.path, it.fileSize) },
                            downloadedSongs = downloadedSongs.map { com.amurayada.music.utils.SongKey(it.id, it.title, it.path, it.fileSize) },
                            deletedPaths = dPaths,
                            hiddenIds = hIds
                        )
                        if (reconciled.changed) {
                            preferencesRepository.setHiddenSongIds(reconciled.cleanedHiddenIds)
                            preferencesRepository.setDeletedSongPaths(reconciled.cleanedDeletedPaths)
                        }
                        reconciled.cleanedHiddenIds to reconciled.cleanedDeletedPaths
                    }
                    withContext(Dispatchers.Main) {
                        hiddenSongIds = freshHiddenIds
                        deletedSongPaths = freshDeletedPaths
                    }
                    val excludedIds = freshHiddenIds
                    val excludedPathsNorm = freshDeletedPaths.mapTo(HashSet()) { it.lowercase() }
                    val mergedAll = mergeSongsDeduplicated(localSongs, downloadedSongs)
                    val hiddenFound = mergedAll.filter {
                        excludedIds.contains(it.id) && (it.path.isBlank() || !excludedPathsNorm.contains(it.path.lowercase()))
                    }
                    val allSongs = mergedAll.filter {
                        !excludedIds.contains(it.id) &&
                            (it.path.isBlank() || !excludedPathsNorm.contains(it.path.lowercase())) &&
                            (!_filterCallRecordings || !com.amurayada.music.utils.LibraryExclusionHelper.isCallOrVoiceRecording(
                                path = it.path,
                                title = it.title,
                                album = it.album,
                                artist = it.artist
                            ))
                    }
                    val sortedSongs = allSongs.sortedBy { it.title }

                    // Pre-indexar archivos .lrc en IO (O(1) para UI Thread y compatible con content://)
                    val lrcFound = HashSet<String>()
                    try {
                        val dirsToScan = linkedSetOf<java.io.File>()
                        dirsToScan.add(com.amurayada.music.utils.StorageHelper.getOutputDirectory(true, getApplication()))
                        allSongs.forEach { s ->
                            if (s.path.startsWith("/")) {
                                java.io.File(s.path).parentFile?.let { dirsToScan.add(it) }
                            }
                        }
                        dirsToScan.forEach { dir ->
                            if (dir.isDirectory) {
                                dir.listFiles { f -> f.isFile && f.extension.equals("lrc", ignoreCase = true) && f.length() > 0L }
                                    ?.forEach { lrcFile ->
                                        lrcFound.add(lrcFile.absolutePath.substringBeforeLast("."))
                                        lrcFound.add(lrcFile.nameWithoutExtension.lowercase())
                                    }
                            }
                        }
                    } catch (_: Exception) {}

                    // Merge Albums: Start with MediaStore albums, add downloaded albums
                    val mediaStoreAlbums = repository.getAllAlbums()
                    val downloadedAlbums = downloadedSongs.map { song ->
                        Album(
                            id = song.albumId,
                            name = song.album ?: "Unknown Album",
                            artist = song.artist,
                            artworkUri = song.albumArtUri,
                            songCount = 1, // Will be corrected by grouping
                            year = 0 // Metadata might be missing
                        )
                    }.distinctBy { it.id }
                    
                    // Combine albums, favoring MediaStore versions, filtering out 1-song singles and generic placeholders
                    val genericAlbumNames = setOf(
                        "<unknown>", "unknown", "unknown album", "álbum desconocido",
                        "omnivault", "descargas", "download", "downloads",
                        "music", "música", "musica", "whatsapp audio", "snaptube audio", "sencillos"
                    )
                    val allAlbums = (mediaStoreAlbums + downloadedAlbums).distinctBy { it.id }
                    // Recalculate song counts correctly based on FULL song list in O(N) linear time
                    val songCountByAlbum = sortedSongs.groupingBy { it.albumId }.eachCount()
                    val finalAlbums = allAlbums.mapNotNull { album ->
                        val count = songCountByAlbum[album.id] ?: 0
                        val normName = album.name.trim().lowercase()
                        if (count >= 2 && normName.isNotEmpty() && !genericAlbumNames.contains(normName)) {
                            val cleanArtist = if (album.artist.trim().lowercase() in setOf("<unknown>", "unknown", "unknown artist", "")) {
                                "Varios artistas"
                            } else album.artist
                            album.copy(songCount = count, artist = cleanArtist)
                        } else null
                    }.sortedBy { it.name.lowercase() }

                    // Merge Artists: normalize <unknown> and keep artists with >= 2 songs (avoids 1-track uploader clutter)
                    val mediaStoreArtists = repository.getAllArtists()
                    val normalizeArtistName: (String) -> String = { raw ->
                        val trimmed = raw.trim()
                        val lower = trimmed.lowercase()
                        if (trimmed.isEmpty() || lower == "<unknown>" || lower == "unknown" || lower == "unknown artist") {
                            "Artista desconocido"
                        } else trimmed
                    }
                    val knownArtistNames = mediaStoreArtists.associate { normalizeArtistName(it.name).lowercase() to it.id }

                    val downloadedArtists = downloadedSongs.map { song ->
                        val cleanName = normalizeArtistName(song.artist)
                        val existingId = knownArtistNames[cleanName.lowercase()]
                        Artist(
                            id = existingId ?: cleanName.lowercase().hashCode().toLong(),
                            name = cleanName,
                            albumCount = 0,
                            songCount = 0
                        )
                    }.distinctBy { it.id }

                    val allArtists = (mediaStoreArtists.map { it.copy(name = normalizeArtistName(it.name)) } + downloadedArtists)
                        .distinctBy { it.name.lowercase() }
                    val songCountByArtist = sortedSongs.groupingBy { normalizeArtistName(it.artist).lowercase() }.eachCount()
                    val albumCountByArtist = finalAlbums.groupingBy { normalizeArtistName(it.artist).lowercase() }.eachCount()

                    val finalArtists = allArtists.mapNotNull { artist ->
                        val key = artist.name.lowercase().trim()
                        val tracksCount = songCountByArtist[key] ?: 0
                        if (tracksCount >= 2 && key != "artista desconocido" && key != "omnivault") {
                            val albumsCount = albumCountByArtist[key] ?: 0
                            artist.copy(songCount = tracksCount, albumCount = albumsCount)
                        } else null
                    }.sortedBy { it.name.lowercase() }

                    val finalGenres = repository.getAllGenres()
                    
                    // Return result as a data class
                    LibraryData(
                        songs = sortedSongs,
                        albums = finalAlbums,
                        artists = finalArtists,
                        genres = finalGenres,
                        playlists = emptyList(), // Don't block for playlists
                        hiddenSongs = hiddenFound,
                        lrcKeys = lrcFound
                    )
                }
                
                // Update State on Main Thread
                hasFreshLibrary = true
                val songsWithCustomArt = applyCustomCovers(result.songs)
                songs = songsWithCustomArt
                albums = result.albums
                artists = result.artists
                genres = result.genres
                hiddenSongs = result.hiddenSongs
                lrcKeys = result.lrcKeys
                saveSnapshotAsync(songsWithCustomArt)
                
                // Update version to force UI refresh (especially images)
                libraryVersion = System.currentTimeMillis()
                
                com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "loadLibrary() completed: ${songs.size} songs, ${albums.size} albums")
                
                // NOW fetch online playlists asynchronously
                fetchOnlinePlaylists()

            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.amurayada.music.utils.LocalCrashLogger.logError("LibraryVM", "Error cargando biblioteca", e)
            } finally {
                isLoading = false
            }
        }
    }
    
    private fun fetchOnlinePlaylists() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                 if (com.amurayada.music.data.auth.YouTubeAuthManager.getInstance(getApplication()).isLoggedIn()) {
                     val result = searchRepository.getUserPlaylists()
                     if (result.isNotEmpty()) {
                         com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "Loaded ${result.size} online playlists")
                         withContext(Dispatchers.Main) {
                             userPlaylists = result
                         }
                     }
                 }
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("LibraryViewModel", e.message ?: "Error inesperado", e)
            }
        }
    }

    
    fun updateSearchQuery(query: String) {
        searchQuery = query
    }
    
    fun getSongsByAlbum(albumId: Long): List<Song> {
        return songs.filter { it.albumId == albumId }
    }
    
    fun getSongsByArtist(artistName: String): List<Song> {
        val target = artistName.trim()
        return songs.filter { it.artist.trim().equals(target, ignoreCase = true) }
    }

    suspend fun getSongsByGenre(genreId: Long): List<Song> {
        return repository.getSongsByGenre(genreId)
    }

    // Simplified version for now that assumes permission is granted or handles it via standard flow
    // In a real app, we'd use a channel to send the IntentSenderRequest to the UI
    suspend fun performDeleteSong(songId: Long) {
        repository.deleteSong(songId)
    }

    suspend fun getAlbumGenre(albumId: Long): String? {
        // Find a song from this album to get the audio ID
        val song = songs.find { it.albumId == albumId }
        return if (song != null) {
            repository.getGenreForAudio(song.id)
        } else {
            null
        }
    }

    suspend fun performUpdateAlbum(albumId: Long, newTitle: String, newArtist: String, newGenre: String, imageUri: android.net.Uri?): Result<Long> {
        return try {
            val result = repository.updateAlbum(albumId, newTitle, newArtist, newGenre, imageUri)
            if (result.isSuccess) {
                // Clear Coil's image cache so album art reloads with new data
                com.amurayada.music.MusicApplication.getInstance()?.clearImageCache()
                loadLibrary() // Reload to reflect changes
            }
            result
        } catch (e: Exception) {
            // Handle error
            if (e is com.amurayada.music.data.repository.MediaRepository.RequiresPermissionException) {
                _permissionEvent.value = androidx.activity.result.IntentSenderRequest.Builder(e.intentSender).build()
                Result.failure(e)
            } else if (e is android.app.RecoverableSecurityException) {
                _permissionEvent.value = androidx.activity.result.IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                Result.failure(e)
            } else {
                Result.failure(e)
            }
        }
    }

    // Hoisted state for LibraryScreen tabs
    var selectedLibraryTab by mutableStateOf(0) // 0: Songs, 1: Albums, 2: Artists, 3: Genres

    // Search History
    var searchHistory by mutableStateOf<List<String>>(emptyList())
        private set

    private fun loadSearchHistory() {
        val historyString = preferencesRepository.getOnlineSearchHistory()
        if (historyString.isNotEmpty()) {
            searchHistory = historyString.split("|").filter { it.isNotEmpty() }
        }
    }

    private fun saveSearchHistory() {
        preferencesRepository.setOnlineSearchHistory(searchHistory.joinToString("|"))
    }

    fun addToSearchHistory(query: String) {
        if (query.isBlank()) return
        val currentHistory = searchHistory.toMutableList()
        currentHistory.remove(query) // Remove if exists to move to top
        currentHistory.add(0, query)
        if (currentHistory.size > 5) {
            currentHistory.removeAt(currentHistory.lastIndex)
        }
        searchHistory = currentHistory
        saveSearchHistory()
    }

    fun removeFromSearchHistory(query: String) {
        val currentHistory = searchHistory.toMutableList()
        currentHistory.remove(query)
        searchHistory = currentHistory
        saveSearchHistory()
    }

    fun clearSearchHistory() {
        searchHistory = emptyList()
        saveSearchHistory()
    }

    init {
        loadSnapshotAsync()
        loadSearchHistory()
        if (hasAudioPermission()) {
            loadLibrary()
        }
        // Observe downloads database changes to auto-refresh library
        viewModelScope.launch {
            downloadRepository.observeDownloadedSongs()
                .drop(1)
                .collect { songs ->
                    com.amurayada.music.utils.AuraLogger.d("LibraryViewModel", "Downloads changed (size: ${songs.size}), refreshing library...")
                    if (hasAudioPermission()) {
                        loadLibrary()
                    }
                }
        }
        viewModelScope.launch {
            mediaCleanupRepository.observeAudioStoreChanges().collect {
                triggerLibraryUpdate()
            }
        }
    }

    private data class LibraryData(
        val songs: List<Song>,
        val albums: List<Album>,
        val artists: List<Artist>,
        val genres: List<com.amurayada.music.data.model.Genre>,
        val playlists: List<com.amurayada.music.data.model.Playlist>,
        val hiddenSongs: List<Song> = emptyList(),
        val lrcKeys: Set<String> = emptySet()
    )
}
