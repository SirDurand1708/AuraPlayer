package com.amurayada.music.data.repository

import android.content.Context
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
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
import java.io.File

class PlaylistRepository(private val context: Context) : PlaylistStoreRepository {
    private val playlistsFile = File(context.filesDir, "playlists.json")
    private val writeMutex = Mutex()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingSaveJob: Job? = null

    @Volatile
    private var cachedCatalog: List<PlaylistSongRef> = emptyList()
    @Volatile
    private var cachedCatalogById: Map<Long, PlaylistSongRef> = emptyMap()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    override val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _restoredFromBackupCount = MutableStateFlow<Int?>(null)
    override val restoredFromBackupCount: StateFlow<Int?> = _restoredFromBackupCount.asStateFlow()

    override fun consumeRestoredFromBackupNotice() {
        _restoredFromBackupCount.value = null
    }

    override suspend fun loadPlaylists() {
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                var restoredFromExternal = false
                var localIsExplicitEmpty = false
                var content: String? = null

                if (playlistsFile.exists()) {
                    val rawLocal = runCatching { playlistsFile.readText() }.getOrNull()
                    if (!rawLocal.isNullOrBlank()) {
                        if (PlaylistBackupCodec.isNonEmptyBackupJson(rawLocal)) {
                            content = rawLocal
                        } else {
                            val parsedEmpty = runCatching { PlaylistBackupCodec.decode(rawLocal) }.getOrNull()
                            if (parsedEmpty != null && parsedEmpty.playlists.isEmpty()) {
                                // El usuario borró explícitamente todas las playlists; no resucitar desde backup
                                localIsExplicitEmpty = true
                            }
                        }
                    }
                }

                if (content == null && !localIsExplicitEmpty) {
                    val backup = PlaylistBackupManager.readBackup(context, PlaylistBackupManager.AUDIO_PLAYLISTS_FILE)
                    if (PlaylistBackupCodec.isNonEmptyBackupJson(backup)) {
                        content = backup
                        restoredFromExternal = true
                        try {
                            playlistsFile.writeText(backup!!)
                        } catch (_: Exception) {
                        }
                    }
                } else if (content != null) {
                    // Asegurar respaldo inicial de playlists ya existentes
                    val existingBackup = PlaylistBackupManager.readBackup(context, PlaylistBackupManager.AUDIO_PLAYLISTS_FILE)
                    if (!PlaylistBackupCodec.isNonEmptyBackupJson(existingBackup)) {
                        PlaylistBackupManager.saveBackup(context, PlaylistBackupManager.AUDIO_PLAYLISTS_FILE, content)
                    }
                }

                if (content != null) {
                    try {
                        val parsed = PlaylistBackupCodec.decode(content)
                        val loadedPlaylists = parsed.playlists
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
                        if (restoredFromExternal && sanitized.isNotEmpty()) {
                            _restoredFromBackupCount.value = sanitized.size
                        }
                    } catch (e: Exception) {
                        com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                    }
                }
            }
        }
    }

    private suspend fun savePlaylists(allowEmpty: Boolean = false): Boolean {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
        return withContext(Dispatchers.IO) {
            writeMutex.withLock {
                try {
                    val serialized = PlaylistBackupCodec.encodeV2(_playlists.value, pretty = false)
                    val tmpFile = File(context.filesDir, "playlists.json.tmp")
                    tmpFile.writeText(serialized)
                    if (!tmpFile.renameTo(playlistsFile)) {
                        playlistsFile.writeText(serialized)
                        tmpFile.delete()
                    }
                    PlaylistBackupManager.saveBackup(
                        context = context,
                        fileName = PlaylistBackupManager.AUDIO_PLAYLISTS_FILE,
                        jsonContent = serialized,
                        allowEmpty = allowEmpty
                    )
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                    false
                }
            }
        }
    }

    companion object {
        /**
         * Assigns strictly monotonic timestamps for newly added songs so that:
         * - Within a batch `[A, B, C]` (ordered newest-to-oldest from Songs), `A > B > C`.
         * - Every song in the new batch has a timestamp strictly greater than any previously
         *   recorded entry in [existingAddedAt].
         */
        internal fun assignAddedTimestamps(
            existingAddedAt: Map<Long, Long>,
            newSongIds: List<Long>,
            now: Long = System.currentTimeMillis()
        ): Map<Long, Long> {
            if (newSongIds.isEmpty()) return existingAddedAt
            val prevMax = existingAddedAt.values.maxOrNull() ?: 0L
            val base = maxOf(now, prevMax + 1L)
            val updated = LinkedHashMap<Long, Long>(existingAddedAt.size + newSongIds.size)
            updated.putAll(existingAddedAt)
            val size = newSongIds.size
            newSongIds.forEachIndexed { idx, sid ->
                updated[sid] = base + (size - 1 - idx)
            }
            return updated
        }

        /**
         * Normalizes any legacy (`manualOrder < 0L`) siblings within [targetParentId]'s scope
         * (preserving their `manualOrder`, then `dateCreated` ascending order) and returns
         * the updated list together with the next `manualOrder` value to append strictly at the end.
         */
        internal fun normalizeScopeForAppend(
            list: List<Playlist>,
            targetParentId: Long?,
            excludeId: Long? = null
        ): Pair<List<Playlist>, Long> {
            val inScope = list.filter { pl ->
                pl.id != excludeId && if (targetParentId == null) {
                    pl.isFolder || pl.parentId == null
                } else {
                    !pl.isFolder && pl.parentId == targetParentId
                }
            }
            if (inScope.isEmpty()) return list to 0L
            val hasLegacy = inScope.any { it.manualOrder < 0L }
            if (!hasLegacy) {
                val maxOrder = inScope.maxOf { it.manualOrder }
                return list to (maxOrder + 1L)
            }
            val sortedSiblings = inScope.sortedWith(
                compareBy<Playlist> { if (it.manualOrder >= 0L) it.manualOrder else Long.MAX_VALUE }
                    .thenBy { it.dateCreated }
                    .thenBy { it.id }
            )
            val assigned = HashMap<Long, Long>(sortedSiblings.size)
            sortedSiblings.forEachIndexed { idx, pl ->
                assigned[pl.id] = idx.toLong()
            }
            val updatedList = list.map { pl ->
                val newOrder = assigned[pl.id]
                if (newOrder != null && pl.manualOrder != newOrder) pl.copy(manualOrder = newOrder) else pl
            }
            return updatedList to sortedSiblings.size.toLong()
        }

        /**
         * Applies a confirmed manual song order: deduplicates [orderedSongIds], keeps only IDs
         * currently in [currentSongIds], and safely appends any IDs missing from [orderedSongIds].
         */
        internal fun applyManualSongOrder(
            currentSongIds: List<Long>,
            orderedSongIds: List<Long>
        ): List<Long> {
            val currentSet = currentSongIds.toHashSet()
            val result = ArrayList<Long>(currentSongIds.size)
            val seen = HashSet<Long>(currentSongIds.size)
            for (sid in orderedSongIds) {
                if (sid in currentSet && seen.add(sid)) {
                    result.add(sid)
                }
            }
            for (sid in currentSongIds) {
                if (seen.add(sid)) {
                    result.add(sid)
                }
            }
            return result
        }

        /**
         * Removes [folderId] and moves its direct subplaylists to root, placing them
         * strictly at the end of the root scope while preserving their relative order.
         */
        internal fun releaseFolderChildrenToRootEnd(
            list: List<Playlist>,
            folderId: Long
        ): List<Playlist> {
            val released = list
                .filter { !it.isFolder && it.parentId == folderId }
                .sortedWith(
                    compareBy<Playlist> { if (it.manualOrder >= 0L) it.manualOrder else Long.MAX_VALUE }
                        .thenBy { it.dateCreated }
                        .thenBy { it.id }
                )
            val remaining = list.filterNot { it.id == folderId || (!it.isFolder && it.parentId == folderId) }
            if (released.isEmpty()) return remaining
            val (normalizedRemaining, nextRootOrder) = normalizeScopeForAppend(remaining, targetParentId = null)
            val updatedChildren = released.mapIndexed { idx, pl ->
                pl.copy(parentId = null, manualOrder = nextRootOrder + idx.toLong())
            }
            return normalizedRemaining + updatedChildren
        }

        /**
         * Appends [imported] playlists to [existing], reassigning `manualOrder` for imported
         * root items strictly after the current root scope while preserving their relative order.
         */
        internal fun appendImportedPlaylistsToRootEnd(
            existing: List<Playlist>,
            imported: List<Playlist>
        ): List<Playlist> {
            if (imported.isEmpty()) return existing
            val (normalizedExisting, nextRootOrder) = normalizeScopeForAppend(existing, targetParentId = null)
            val importedRootOrdered = imported
                .filter { it.isFolder || it.parentId == null }
                .sortedWith(
                    compareBy<Playlist> { if (it.manualOrder >= 0L) it.manualOrder else Long.MAX_VALUE }
                        .thenBy { it.dateCreated }
                        .thenBy { it.id }
                )
            val assignedRootOrders = HashMap<Long, Long>(importedRootOrdered.size)
            importedRootOrdered.forEachIndexed { idx, pl ->
                assignedRootOrders[pl.id] = nextRootOrder + idx.toLong()
            }
            val updatedImported = imported.map { pl ->
                val newOrder = assignedRootOrders[pl.id]
                if (newOrder != null) pl.copy(manualOrder = newOrder) else pl
            }
            return normalizedExisting + updatedImported
        }
    }

    private fun mergeSongRefs(existing: List<PlaylistSongRef>, addedIds: List<Long>): List<PlaylistSongRef> {
        if (cachedCatalogById.isEmpty() || addedIds.isEmpty()) return existing
        val byId = existing.associateByTo(LinkedHashMap()) { it.id }
        addedIds.forEach { sid ->
            val ref = cachedCatalogById[sid]
            if (ref != null) byId[sid] = ref
        }
        return byId.values.toList()
    }

    override suspend fun removeSongFromAllPlaylists(songId: Long) {
        var changed = false
        _playlists.update { current ->
            if (current.none { songId in it.songIds }) return@update current
            changed = true
            current.map { pl ->
                if (songId in pl.songIds) {
                    pl.copy(
                        songIds = pl.songIds.filterNot { it == songId },
                        songRefs = pl.songRefs.filterNot { it.id == songId },
                        songAddedAt = pl.songAddedAt - songId
                    )
                } else pl
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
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
            val distinctSongs = if (isFolder) emptyList() else initialSongIds.distinct()
            val refs = if (isFolder) emptyList() else mergeSongRefs(emptyList(), distinctSongs)
            val addedAt = if (isFolder) emptyMap() else assignAddedTimestamps(emptyMap(), distinctSongs)
            val (normalizedList, nextOrder) = normalizeScopeForAppend(list, resolvedParentId)
            added = true
            normalizedList + Playlist(
                id = candidate,
                name = name,
                songIds = distinctSongs,
                isFolder = isFolder,
                parentId = resolvedParentId,
                songRefs = refs,
                songAddedAt = addedAt,
                manualOrder = nextOrder
            )
        }
        if (added) savePlaylists(allowEmpty = false)
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        _playlists.update { list ->
            list.filter { it.id != playlistId }.map {
                if (it.parentId == playlistId) it.copy(parentId = null) else it
            }
        }
        savePlaylists(allowEmpty = true)
    }

    override suspend fun deleteFolder(folderId: Long, deleteChildren: Boolean) {
        _playlists.update { list ->
            if (deleteChildren) {
                list.filterNot { it.id == folderId || it.parentId == folderId }
            } else {
                releaseFolderChildrenToRootEnd(list, folderId)
            }
        }
        savePlaylists(allowEmpty = true)
    }

    override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        var changed = false
        _playlists.update { list ->
            val validFolder = folderId == null || list.any { it.id == folderId && it.isFolder }
            if (!validFolder) return@update list
            val target = list.find { it.id == playlistId } ?: return@update list
            if (target.isFolder || target.parentId == folderId) return@update list
            val (normalizedList, nextOrder) = normalizeScopeForAppend(
                list = list,
                targetParentId = folderId,
                excludeId = playlistId
            )
            changed = true
            normalizedList.map { pl ->
                if (pl.id == playlistId && !pl.isFolder) {
                    pl.copy(parentId = folderId, manualOrder = nextOrder)
                } else {
                    pl
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && !playlist.isFolder) {
                    if (!playlist.songIds.contains(songId)) {
                        changed = true
                        playlist.copy(
                            songIds = playlist.songIds + songId,
                            songRefs = mergeSongRefs(playlist.songRefs, listOf(songId)),
                            songAddedAt = assignAddedTimestamps(playlist.songAddedAt, listOf(songId))
                        )
                    } else {
                        playlist
                    }
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && !playlist.isFolder) {
                    val existing = playlist.songIds.toSet()
                    val toAdd = songIds.distinct().filter { it !in existing }
                    if (toAdd.isNotEmpty()) {
                        changed = true
                        playlist.copy(
                            songIds = playlist.songIds + toAdd,
                            songRefs = mergeSongRefs(playlist.songRefs, toAdd),
                            songAddedAt = assignAddedTimestamps(playlist.songAddedAt, toAdd)
                        )
                    } else {
                        playlist
                    }
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && songId in playlist.songIds) {
                    changed = true
                    playlist.copy(
                        songIds = playlist.songIds - songId,
                        songRefs = playlist.songRefs.filterNot { it.id == songId },
                        songAddedAt = playlist.songAddedAt - songId
                    )
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun renamePlaylist(playlistId: Long, newName: String) {
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && playlist.name != newName) {
                    changed = true
                    playlist.copy(name = newName)
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    private fun scheduleDebouncedSave() {
        pendingSaveJob?.cancel()
        pendingSaveJob = repoScope.launch {
            delay(450)
            savePlaylists(allowEmpty = false)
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
        _playlists.update { list ->
            list.map { playlist ->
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
        }
        scheduleDebouncedSave()
    }

    override suspend fun reorderPlaylists(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        val orderById = HashMap<Long, Long>(orderedIds.size)
        var next = 0L
        orderedIds.forEach { id ->
            if (!orderById.containsKey(id)) {
                orderById[id] = next++
            }
        }
        var changed = false
        _playlists.update { list ->
            list.map { pl ->
                val targetOrder = orderById[pl.id]
                if (targetOrder != null && pl.manualOrder != targetOrder) {
                    changed = true
                    pl.copy(manualOrder = targetOrder)
                } else {
                    pl
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
        if (orderedSongIds.isEmpty()) return
        var changed = false
        _playlists.update { list ->
            list.map { pl ->
                if (pl.id == playlistId && !pl.isFolder) {
                    val newOrder = applyManualSongOrder(pl.songIds, orderedSongIds)
                    if (newOrder != pl.songIds) {
                        changed = true
                        pl.copy(songIds = newOrder)
                    } else {
                        pl
                    }
                } else {
                    pl
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val toRemove = songIds.toSet()
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && playlist.songIds.any { it in toRemove }) {
                    changed = true
                    playlist.copy(
                        songIds = playlist.songIds.filterNot { it in toRemove },
                        songRefs = playlist.songRefs.filterNot { it.id in toRemove },
                        songAddedAt = playlist.songAddedAt - toRemove
                    )
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
    }

    override suspend fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean) {
        var changed = false
        _playlists.update { list ->
            list.map { playlist ->
                if (playlist.id == playlistId && playlist.songIds.contains(songId)) {
                    val mutable = playlist.songIds.toMutableList()
                    mutable.remove(songId)
                    if (toTop) mutable.add(0, songId) else mutable.add(songId)
                    if (mutable != playlist.songIds) {
                        changed = true
                        playlist.copy(songIds = mutable)
                    } else playlist
                } else {
                    playlist
                }
            }
        }
        if (changed) savePlaylists(allowEmpty = false)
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
            val (normalizedList, nextOrder) = normalizeScopeForAppend(list, validParent)
            val copy = Playlist(
                id = newId,
                name = "${original.name} (Copia)",
                songIds = original.songIds.toList(),
                dateCreated = System.currentTimeMillis(),
                artworkUri = original.artworkUri,
                isFolder = false,
                parentId = validParent,
                songRefs = original.songRefs.toList(),
                songAddedAt = original.songAddedAt.toMap(),
                manualOrder = nextOrder
            )
            duplicated = true
            normalizedList + copy
        }
        if (duplicated) savePlaylists(allowEmpty = false)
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
            savePlaylists(allowEmpty = false)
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
            savePlaylists(allowEmpty = false)
        }
    }

    override fun exportPlaylistsJson(): String {
        val current = _playlists.value
        val enriched = if (cachedCatalog.isNotEmpty() && current.isNotEmpty()) {
            PlaylistBackupCodec.reconcileSongIds(current, cachedCatalog, pruneUnmatched = false).playlists
        } else {
            current
        }
        return PlaylistBackupCodec.encodeV2(enriched, pretty = true)
    }

    override suspend fun importPlaylistsJson(jsonText: String): Int {
        return withContext(Dispatchers.IO) {
            val parsed = PlaylistBackupCodec.decode(jsonText)
            val rawItems = parsed.playlists.map { pl ->
                pl.copy(
                    artworkUri = pl.artworkUri?.takeIf { it.startsWith("http") }
                )
            }

            var imported = 0
            _playlists.update { current ->
                val existingIds = current.mapTo(HashSet()) { it.id }
                val idMap = mutableMapOf<Long, Long>()
                val assigned = mutableListOf<Pair<Playlist, Long>>()

                // Pass 1: assign collision-free IDs and record oldId -> newId map
                var nextAutoId = System.currentTimeMillis()
                for (item in rawItems) {
                    var newId = item.id
                    if (newId <= 0L || newId in existingIds) {
                        while (nextAutoId in existingIds) nextAutoId++
                        newId = nextAutoId++
                    }
                    existingIds.add(newId)
                    if (item.id > 0L) {
                        idMap[item.id] = newId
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
                        item.parentId?.let { idMap[it] }?.takeIf { it in importedFolderIds }
                    }
                    item.copy(
                        id = newId,
                        songIds = if (item.isFolder) emptyList() else item.songIds,
                        parentId = resolvedParentId,
                        songRefs = if (item.isFolder) emptyList() else item.songRefs,
                        songAddedAt = if (item.isFolder) emptyMap() else item.songAddedAt
                    )
                }
                imported = toAdd.size
                if (imported > 0) appendImportedPlaylistsToRootEnd(current, toAdd) else current
            }
            if (imported > 0) {
                if (cachedCatalog.isNotEmpty()) {
                    _playlists.update { current ->
                        val result = PlaylistBackupCodec.reconcileSongIds(
                            current,
                            cachedCatalog,
                            pruneUnmatched = false
                        )
                        if (result.changed) result.playlists else current
                    }
                }
                savePlaylists(allowEmpty = false)
            }
            imported
        }
    }

    override suspend fun syncSongCatalog(catalog: List<PlaylistSongRef>, pruneMissing: Boolean) {
        if (catalog.isEmpty()) return
        cachedCatalog = catalog
        cachedCatalogById = catalog.associateBy { it.id }

        var changed = false
        _playlists.update { current ->
            if (current.isEmpty()) return@update current
            val result = PlaylistBackupCodec.reconcileSongIds(
                playlists = current,
                catalog = catalog,
                pruneUnmatched = pruneMissing
            )
            if (result.changed) {
                changed = true
                result.playlists
            } else {
                current
            }
        }
        if (changed) {
            savePlaylists(allowEmpty = false)
        }
    }

    override suspend fun pruneMissingSongs(validSongIds: Set<Long>) {
        if (validSongIds.isEmpty()) return
        val catalogSnapshot = cachedCatalog
        var changed = false
        _playlists.update { current ->
            if (current.isEmpty()) return@update current
            if (catalogSnapshot.isNotEmpty()) {
                val result = PlaylistBackupCodec.reconcileSongIds(
                    playlists = current,
                    catalog = catalogSnapshot,
                    pruneUnmatched = true
                )
                if (result.changed) {
                    changed = true
                    result.playlists
                } else {
                    current
                }
            } else {
                var localChanged = false
                val updated = current.map { pl ->
                    val filtered = pl.songIds.filter { it in validSongIds }
                    if (filtered.size != pl.songIds.size) {
                        localChanged = true
                        pl.copy(
                            songIds = filtered,
                            songRefs = pl.songRefs.filter { it.id in validSongIds },
                            songAddedAt = pl.songAddedAt.filterKeys { it in validSongIds }
                        )
                    } else {
                        pl
                    }
                }
                if (localChanged) {
                    changed = true
                    updated
                } else {
                    current
                }
            }
        }
        if (changed) {
            savePlaylists(allowEmpty = false)
        }
    }

    override suspend fun backupNow(): Boolean {
        val catalogSnapshot = cachedCatalog
        var hasPlaylists = false
        _playlists.update { current ->
            if (current.isEmpty()) return@update current
            hasPlaylists = true
            if (catalogSnapshot.isNotEmpty()) {
                val reconciled = PlaylistBackupCodec.reconcileSongIds(
                    playlists = current,
                    catalog = catalogSnapshot,
                    pruneUnmatched = false
                )
                if (reconciled.changed) reconciled.playlists else current
            } else {
                current
            }
        }
        if (!hasPlaylists) return false
        return savePlaylists(allowEmpty = false)
    }

    override suspend fun restoreFromBackup(): Int {
        return withContext(Dispatchers.IO) {
            val backupJson = PlaylistBackupManager.readBackup(context, PlaylistBackupManager.AUDIO_PLAYLISTS_FILE)
            if (!PlaylistBackupCodec.isNonEmptyBackupJson(backupJson)) return@withContext 0

            val parsed = try {
                PlaylistBackupCodec.decode(backupJson!!)
            } catch (_: Exception) {
                return@withContext 0
            }

            if (parsed.playlists.isEmpty()) return@withContext 0

            val folderIds = parsed.playlists.filter { it.isFolder }.mapTo(HashSet()) { it.id }
            val sanitized = parsed.playlists.map { pl ->
                if (!pl.isFolder && pl.parentId != null && pl.parentId !in folderIds) {
                    pl.copy(parentId = null)
                } else {
                    pl
                }
            }

            val catalogSnapshot = cachedCatalog
            val reconciled = if (catalogSnapshot.isNotEmpty()) {
                PlaylistBackupCodec.reconcileSongIds(sanitized, catalogSnapshot, pruneUnmatched = false).playlists
            } else {
                sanitized
            }

            _playlists.update { reconciled }
            writeMutex.withLock {
                try {
                    val serialized = PlaylistBackupCodec.encodeV2(reconciled, pretty = false)
                    val tmpFile = File(context.filesDir, "playlists.json.tmp")
                    tmpFile.writeText(serialized)
                    if (!tmpFile.renameTo(playlistsFile)) {
                        playlistsFile.writeText(serialized)
                        tmpFile.delete()
                    }
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.w("PlaylistRepository", e.message ?: "Error inesperado", e)
                }
            }
            reconciled.size
        }
    }
}
