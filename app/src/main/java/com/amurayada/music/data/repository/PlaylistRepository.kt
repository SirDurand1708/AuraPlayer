package com.amurayada.music.data.repository

import android.content.Context
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.utils.PlaylistBackupManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class PlaylistRepository(private val context: Context) : PlaylistStoreRepository {
    private val playlistsFile = File(context.filesDir, "playlists.json")
    private val writeMutex = Mutex()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingSaveJob: Job? = null

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    override val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    override suspend fun loadPlaylists() {
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                var content: String? = if (playlistsFile.exists()) {
                    playlistsFile.readText().takeIf { it.isNotBlank() && it.trim() != "[]" }
                } else null

                if (content == null) {
                    val backup = PlaylistBackupManager.readBackup(context, "playlists.json")
                    if (!backup.isNullOrBlank() && backup.trim() != "[]") {
                        content = backup
                        try { playlistsFile.writeText(backup) } catch (_: Exception) {}
                    }
                } else {
                    // Asegurar respaldo inicial de playlists ya existentes
                    if (PlaylistBackupManager.readBackup(context, "playlists.json").isNullOrBlank()) {
                        PlaylistBackupManager.saveBackup(context, "playlists.json", content)
                    }
                }

                if (content != null) {
                    try {
                        val jsonArray = JSONArray(content)
                        val loadedPlaylists = mutableListOf<Playlist>()

                        for (i in 0 until jsonArray.length()) {
                            val jsonObject = jsonArray.getJSONObject(i)
                            val id = jsonObject.getLong("id")
                            val name = jsonObject.getString("name")
                            val dateCreated = jsonObject.optLong("dateCreated", System.currentTimeMillis())
                            val artworkUri = jsonObject.optString("artworkUri", "").takeIf { it.isNotBlank() }

                            val songIdsJsonArray = jsonObject.optJSONArray("songIds")
                            val songIds = mutableListOf<Long>()
                            if (songIdsJsonArray != null) {
                                for (j in 0 until songIdsJsonArray.length()) {
                                    val sid = songIdsJsonArray.optLong(j, -1L)
                                    if (sid >= 0L) songIds.add(sid)
                                }
                            }

                            val isFolder = jsonObject.optBoolean("isFolder", false)
                            val parentId = if (jsonObject.has("parentId") && !jsonObject.isNull("parentId")) {
                                jsonObject.optLong("parentId", -1L).takeIf { it >= 0L }
                            } else null

                            loadedPlaylists.add(
                                Playlist(
                                    id = id,
                                    name = name,
                                    songIds = if (isFolder) emptyList() else songIds,
                                    dateCreated = dateCreated,
                                    artworkUri = artworkUri,
                                    isFolder = isFolder,
                                    parentId = if (isFolder) null else parentId
                                )
                            )
                        }

                        val loadedIds = loadedPlaylists.mapTo(HashSet()) { it.id }
                        val folderIds = loadedPlaylists.filter { it.isFolder }.mapTo(HashSet()) { it.id }
                        val sanitized = loadedPlaylists.map { pl ->
                            if (!pl.isFolder && pl.parentId != null && pl.parentId !in folderIds) {
                                pl.copy(parentId = null)
                            } else {
                                pl
                            }
                        }
                        if (_playlists.value.isEmpty()) {
                            _playlists.value = sanitized
                        } else {
                            val inMemoryNew = _playlists.value.filter { it.id !in loadedIds }
                            _playlists.value = sanitized + inMemoryNew
                        }
                    } catch (e: Exception) {
                        com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                    }
                }
            }
        }
    }

    private suspend fun savePlaylists() {
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                try {
                    val jsonArray = JSONArray()
                    _playlists.value.forEach { playlist ->
                        val jsonObject = JSONObject()
                        jsonObject.put("id", playlist.id)
                        jsonObject.put("name", playlist.name)
                        jsonObject.put("dateCreated", playlist.dateCreated)
                        if (!playlist.artworkUri.isNullOrBlank()) {
                            jsonObject.put("artworkUri", playlist.artworkUri)
                        }
                        if (playlist.isFolder) {
                            jsonObject.put("isFolder", true)
                        }
                        if (!playlist.isFolder && playlist.parentId != null) {
                            jsonObject.put("parentId", playlist.parentId)
                        }

                        val songIdsJsonArray = JSONArray()
                        playlist.songIds.forEach { songId ->
                            songIdsJsonArray.put(songId)
                        }
                        jsonObject.put("songIds", songIdsJsonArray)

                        jsonArray.put(jsonObject)
                    }

                    val serialized = jsonArray.toString()
                    val tmpFile = File(context.filesDir, "playlists.json.tmp")
                    tmpFile.writeText(serialized)
                    if (!tmpFile.renameTo(playlistsFile)) {
                        playlistsFile.writeText(serialized)
                        tmpFile.delete()
                    }
                    PlaylistBackupManager.saveBackup(context, "playlists.json", serialized)
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                }
            }
        }
    }

    override suspend fun removeSongFromAllPlaylists(songId: Long) {
        val current = _playlists.value
        if (current.none { songId in it.songIds }) return
        _playlists.value = current.map { pl ->
            if (songId in pl.songIds) pl.copy(songIds = pl.songIds.filterNot { it == songId }) else pl
        }
        savePlaylists()
    }

    override suspend fun createPlaylist(
        name: String,
        initialSongIds: List<Long>,
        isFolder: Boolean,
        parentId: Long?
    ) {
        var added = false
        _playlists.update { list ->
            val resolvedParentId = if (isFolder) null else parentId?.takeIf { pid ->
                list.any { it.id == pid && it.isFolder }
            }
            if (!isFolder && parentId != null && resolvedParentId == null) {
                return@update list
            }
            val existing = list.mapTo(HashSet()) { it.id }
            var candidate = System.currentTimeMillis()
            while (candidate in existing) candidate++
            added = true
            list + Playlist(
                id = candidate,
                name = name,
                songIds = if (isFolder) emptyList() else initialSongIds.distinct(),
                isFolder = isFolder,
                parentId = resolvedParentId
            )
        }
        if (added) savePlaylists()
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        _playlists.update { list ->
            list.filter { it.id != playlistId }.map {
                if (it.parentId == playlistId) it.copy(parentId = null) else it
            }
        }
        savePlaylists()
    }

    override suspend fun deleteFolder(folderId: Long, deleteChildren: Boolean) {
        _playlists.update { list ->
            if (deleteChildren) {
                list.filterNot { it.id == folderId || it.parentId == folderId }
            } else {
                list.filterNot { it.id == folderId }.map { pl ->
                    if (pl.parentId == folderId) pl.copy(parentId = null) else pl
                }
            }
        }
        savePlaylists()
    }

    override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        var changed = false
        _playlists.update { list ->
            val validFolder = folderId == null || list.any { it.id == folderId && it.isFolder }
            if (!validFolder) return@update list
            list.map { pl ->
                if (pl.id == playlistId && !pl.isFolder && pl.parentId != folderId) {
                    changed = true
                    pl.copy(parentId = folderId)
                } else {
                    pl
                }
            }
        }
        if (changed) savePlaylists()
    }

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && !playlist.isFolder) {
                    if (!playlist.songIds.contains(songId)) {
                        playlist.copy(songIds = playlist.songIds + songId)
                    } else {
                        playlist
                    }
                } else {
                    playlist
                }
            }
        }
        savePlaylists()
    }

    override suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && !playlist.isFolder) {
                    val existing = playlist.songIds.toSet()
                    val toAdd = songIds.filter { it !in existing }
                    if (toAdd.isNotEmpty()) {
                        playlist.copy(songIds = playlist.songIds + toAdd)
                    } else {
                        playlist
                    }
                } else {
                    playlist
                }
            }
        }
        savePlaylists()
    }

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        _playlists.value = _playlists.value.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(songIds = playlist.songIds - songId)
            } else {
                playlist
            }
        }
        savePlaylists()
    }
    
    override suspend fun renamePlaylist(playlistId: Long, newName: String) {
        _playlists.value = _playlists.value.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(name = newName)
            } else {
                playlist
            }
        }
        savePlaylists()
    }

    private fun scheduleDebouncedSave() {
        pendingSaveJob?.cancel()
        pendingSaveJob = repoScope.launch {
            delay(450)
            savePlaylists()
        }
    }

    override suspend fun moveSongInPlaylistById(playlistId: Long, fromSongId: Long, toSongId: Long) {
        if (fromSongId == toSongId) return
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId) {
                    val fromIdx = playlist.songIds.indexOf(fromSongId)
                    val toIdx = playlist.songIds.indexOf(toSongId)
                    if (fromIdx in playlist.songIds.indices && toIdx in playlist.songIds.indices && fromIdx != toIdx) {
                        val mutable = playlist.songIds.toMutableList()
                        val item = mutable.removeAt(fromIdx)
                        mutable.add(toIdx, item)
                        playlist.copy(songIds = mutable)
                    } else {
                        playlist
                    }
                } else {
                    playlist
                }
            }
        }
        scheduleDebouncedSave()
    }

    override suspend fun moveSongInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        _playlists.value = _playlists.value.map { playlist ->
            if (playlist.id == playlistId &&
                fromIndex in playlist.songIds.indices &&
                toIndex in playlist.songIds.indices &&
                fromIndex != toIndex
            ) {
                val mutable = playlist.songIds.toMutableList()
                val item = mutable.removeAt(fromIndex)
                mutable.add(toIndex, item)
                playlist.copy(songIds = mutable)
            } else {
                playlist
            }
        }
        scheduleDebouncedSave()
    }

    override suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val toRemove = songIds.toSet()
        _playlists.value = _playlists.value.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(songIds = playlist.songIds.filterNot { it in toRemove })
            } else {
                playlist
            }
        }
        savePlaylists()
    }

    override suspend fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean) {
        _playlists.value = _playlists.value.map { playlist ->
            if (playlist.id == playlistId && playlist.songIds.contains(songId)) {
                val mutable = playlist.songIds.toMutableList()
                mutable.remove(songId)
                if (toTop) mutable.add(0, songId) else mutable.add(songId)
                playlist.copy(songIds = mutable)
            } else {
                playlist
            }
        }
        savePlaylists()
    }

    override suspend fun duplicatePlaylist(playlistId: Long) {
        var duplicated = false
        _playlists.update { list ->
            val original = list.find { it.id == playlistId } ?: return@update list
            if (original.isFolder) return@update list
            val existing = list.mapTo(HashSet()) { it.id }
            var newId = System.currentTimeMillis()
            while (newId in existing) newId++
            val validParent = original.parentId?.takeIf { pid -> list.any { it.id == pid && it.isFolder } }
            val copy = Playlist(
                id = newId,
                name = "${original.name} (Copia)",
                songIds = original.songIds.toList(),
                dateCreated = System.currentTimeMillis(),
                artworkUri = original.artworkUri,
                isFolder = false,
                parentId = validParent
            )
            duplicated = true
            list + copy
        }
        if (duplicated) savePlaylists()
    }

    override suspend fun updatePlaylistArtworkUri(playlistId: Long, sourceUriString: String?) {
        val parsed = sourceUriString?.takeIf { it.isNotBlank() }?.let { android.net.Uri.parse(it) }
        updatePlaylistArtwork(playlistId, parsed)
    }

    suspend fun updatePlaylistArtwork(playlistId: Long, sourceUri: android.net.Uri?) {
        if (sourceUri == null) {
            withContext(Dispatchers.IO) {
                val coversDir = File(context.filesDir, "playlist_covers")
                coversDir.listFiles { _, name ->
                    name.startsWith("cover_${playlistId}.") || name.startsWith("cover_${playlistId}_")
                }?.forEach { old -> try { old.delete() } catch (_: Exception) {} }
            }
            _playlists.update { list ->
                list.map { if (it.id == playlistId) it.copy(artworkUri = null) else it }
            }
            savePlaylists()
            return
        }

        val savedPath: String? = withContext(Dispatchers.IO) {
            val coversDir = File(context.filesDir, "playlist_covers").apply { mkdirs() }
            val destFile = File(coversDir, "cover_${playlistId}_${System.currentTimeMillis()}.jpg")
            try {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 65_536)
                    }
                }
                if (destFile.exists() && destFile.length() > 0L) {
                    coversDir.listFiles { _, name ->
                        (name.startsWith("cover_${playlistId}.") || name.startsWith("cover_${playlistId}_")) &&
                            name != destFile.name
                    }?.forEach { old -> try { old.delete() } catch (_: Exception) {} }
                    android.net.Uri.fromFile(destFile).toString()
                } else {
                    try { destFile.delete() } catch (_: Exception) {}
                    null
                }
            } catch (e: Exception) {
                try { destFile.delete() } catch (_: Exception) {}
                com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                null
            }
        }
        if (savedPath != null) {
            _playlists.update { list ->
                list.map { playlist ->
                    if (playlist.id == playlistId) playlist.copy(artworkUri = savedPath) else playlist
                }
            }
            savePlaylists()
        }
    }

    override fun exportPlaylistsJson(): String {
        val jsonArray = JSONArray()
        _playlists.value.forEach { playlist ->
            val obj = JSONObject()
            obj.put("id", playlist.id)
            obj.put("name", playlist.name)
            obj.put("dateCreated", playlist.dateCreated)
            if (!playlist.artworkUri.isNullOrBlank()) {
                obj.put("artworkUri", playlist.artworkUri)
            }
            if (playlist.isFolder) {
                obj.put("isFolder", true)
            }
            if (!playlist.isFolder && playlist.parentId != null) {
                obj.put("parentId", playlist.parentId)
            }
            val ids = JSONArray()
            playlist.songIds.forEach { ids.put(it) }
            obj.put("songIds", ids)
            jsonArray.put(obj)
        }
        return jsonArray.toString(2)
    }

    override suspend fun importPlaylistsJson(jsonText: String): Int {
        return withContext(Dispatchers.IO) {
            val jsonArray = JSONArray(jsonText)
            data class RawImport(
                val oldId: Long,
                val name: String,
                val dateCreated: Long,
                val artworkUri: String?,
                val songIds: List<Long>,
                val isFolder: Boolean,
                val rawParentId: Long?
            )
            val rawItems = mutableListOf<RawImport>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val oldId = obj.optLong("id", -(i + 1L))
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) continue
                val dateCreated = obj.optLong("dateCreated", System.currentTimeMillis())
                val artworkUri = obj.optString("artworkUri", "").takeIf { it.isNotBlank() && it.startsWith("http") }
                val songIdsArray = obj.optJSONArray("songIds")
                val songIds = mutableListOf<Long>()
                if (songIdsArray != null) {
                    for (j in 0 until songIdsArray.length()) {
                        val sid = songIdsArray.optLong(j, -1L)
                        if (sid >= 0L) songIds.add(sid)
                    }
                }
                val isFolder = obj.optBoolean("isFolder", false)
                val rawParentId = if (obj.has("parentId") && !obj.isNull("parentId")) {
                    obj.optLong("parentId", -1L).takeIf { it >= 0L }
                } else null
                rawItems.add(RawImport(oldId, name, dateCreated, artworkUri, songIds, isFolder, rawParentId))
            }

            var imported = 0
            _playlists.update { current ->
                val existingIds = current.mapTo(HashSet()) { it.id }
                val idMap = mutableMapOf<Long, Long>()
                val assigned = mutableListOf<Pair<RawImport, Long>>()

                // Pass 1: assign collision-free IDs and record oldId -> newId map
                var nextAutoId = System.currentTimeMillis()
                for (item in rawItems) {
                    var newId = item.oldId
                    if (newId <= 0L || newId in existingIds) {
                        while (nextAutoId in existingIds) nextAutoId++
                        newId = nextAutoId++
                    }
                    existingIds.add(newId)
                    if (item.oldId > 0L) {
                        idMap[item.oldId] = newId
                    }
                    assigned.add(item to newId)
                }

                // Pass 2: resolve parentId strictly against imported folders
                val importedFolderIds = assigned
                    .filter { (item, _) -> item.isFolder }
                    .mapTo(HashSet()) { (_, newId) -> newId }

                val toAdd = assigned.map { (item, newId) ->
                    val resolvedParentId = if (item.isFolder) {
                        null
                    } else {
                        item.rawParentId?.let { idMap[it] }?.takeIf { it in importedFolderIds }
                    }
                    Playlist(
                        id = newId,
                        name = item.name,
                        songIds = if (item.isFolder) emptyList() else item.songIds,
                        dateCreated = item.dateCreated,
                        artworkUri = item.artworkUri,
                        isFolder = item.isFolder,
                        parentId = resolvedParentId
                    )
                }
                imported = toAdd.size
                if (imported > 0) current + toAdd else current
            }
            if (imported > 0) {
                savePlaylists()
            }
            imported
        }
    }

    override suspend fun pruneMissingSongs(validSongIds: Set<Long>) {
        if (validSongIds.isEmpty()) return
        val current = _playlists.value
        if (current.isEmpty()) return
        var changed = false
        val updated = current.map { pl ->
            val filtered = pl.songIds.filter { it in validSongIds }
            if (filtered.size != pl.songIds.size) {
                changed = true
                pl.copy(songIds = filtered)
            } else {
                pl
            }
        }
        if (changed) {
            _playlists.value = updated
            savePlaylists()
        }
    }
}
