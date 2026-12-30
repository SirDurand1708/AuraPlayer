package com.amurayada.music.data.repository

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Pure JVM codec for AuraPlayer playlist backups.
 * Supports v2 envelope (`{ "version": 2, "updatedAt": ..., "playlists": [...] }`)
 * and retrocompatibly reads v1 flat JSON arrays (`[...]`).
 */
object PlaylistBackupCodec {
    const val CURRENT_VERSION = 2

    private val compactGson = GsonBuilder().create()
    private val prettyGson = GsonBuilder().setPrettyPrinting().create()

    data class ParsedBackup(
        val version: Int,
        val updatedAt: Long,
        val playlists: List<Playlist>
    )

    data class ReconcileResult(
        val playlists: List<Playlist>,
        val changed: Boolean,
        val remappedCount: Int,
        val prunedCount: Int,
        val refsUpdated: Boolean
    )

    fun encodeV2(
        playlists: List<Playlist>,
        updatedAt: Long = System.currentTimeMillis(),
        pretty: Boolean = false
    ): String {
        val root = JsonObject().apply {
            addProperty("version", CURRENT_VERSION)
            addProperty("updatedAt", updatedAt)
            add("playlists", encodePlaylistsArray(playlists))
        }
        return if (pretty) prettyGson.toJson(root) else compactGson.toJson(root)
    }

    fun encodePlaylistsArray(playlists: List<Playlist>): JsonArray {
        val jsonArray = JsonArray()
        playlists.forEach { playlist ->
            val obj = JsonObject()
            obj.addProperty("id", playlist.id)
            obj.addProperty("name", playlist.name)
            obj.addProperty("dateCreated", playlist.dateCreated)
            if (!playlist.artworkUri.isNullOrBlank()) {
                obj.addProperty("artworkUri", playlist.artworkUri)
            }
            if (playlist.isFolder) {
                obj.addProperty("isFolder", true)
            }
            if (!playlist.isFolder && playlist.parentId != null) {
                obj.addProperty("parentId", playlist.parentId)
            }
            if (playlist.manualOrder >= 0L) {
                obj.addProperty("manualOrder", playlist.manualOrder)
            }

            val songIdsArray = JsonArray()
            playlist.songIds.forEach { songIdsArray.add(it) }
            obj.add("songIds", songIdsArray)

            if (!playlist.isFolder && playlist.songRefs.isNotEmpty()) {
                val refsArray = JsonArray()
                playlist.songRefs.forEach { ref ->
                    val refObj = JsonObject()
                    refObj.addProperty("id", ref.id)
                    if (ref.path.isNotBlank()) refObj.addProperty("path", ref.path)
                    if (ref.title.isNotBlank()) refObj.addProperty("title", ref.title)
                    if (ref.artist.isNotBlank()) refObj.addProperty("artist", ref.artist)
                    refsArray.add(refObj)
                }
                obj.add("songRefs", refsArray)
            }

            if (!playlist.isFolder && playlist.songAddedAt.isNotEmpty()) {
                val addedAtObj = JsonObject()
                playlist.songAddedAt.forEach { (sid, ts) ->
                    addedAtObj.addProperty(sid.toString(), ts)
                }
                obj.add("songAddedAt", addedAtObj)
            }

            jsonArray.add(obj)
        }
        return jsonArray
    }

    fun decode(jsonText: String): ParsedBackup {
        val trimmed = jsonText.trim()
        require(trimmed.isNotEmpty()) { "JSON de respaldo vacío" }
        val element: JsonElement = JsonParser.parseString(trimmed)

        val version: Int
        val updatedAt: Long
        val array: JsonArray

        when {
            element.isJsonObject -> {
                val obj = element.asJsonObject
                val plElem = obj.get("playlists")
                require(plElem != null && plElem.isJsonArray) {
                    "Objeto JSON sin array 'playlists' válido"
                }
                version = obj.optInt("version", CURRENT_VERSION)
                updatedAt = obj.optLong("updatedAt", 0L)
                array = plElem.asJsonArray
            }
            element.isJsonArray -> {
                version = 1
                updatedAt = 0L
                array = element.asJsonArray
            }
            else -> throw IllegalArgumentException("Formato JSON de respaldo no soportado")
        }

        val loaded = mutableListOf<Playlist>()
        for (i in 0 until array.size()) {
            val itemElem = array.get(i)
            if (!itemElem.isJsonObject) continue
            val obj = itemElem.asJsonObject
            val id = obj.optLong("id", -(i + 1L))
            val name = obj.optString("name", "")
            if (name.isBlank()) continue
            val dateCreated = obj.optLong("dateCreated", System.currentTimeMillis())
            val artworkUri = obj.optString("artworkUri", "").takeIf { it.isNotBlank() }
            val isFolder = obj.optBoolean("isFolder", false)
            val parentId = if (obj.has("parentId") && !obj.get("parentId").isJsonNull) {
                obj.optLong("parentId", -1L).takeIf { it >= 0L }
            } else null
            val manualOrder = obj.optLong("manualOrder", -1L).let { if (it >= 0L) it else -1L }

            val songIds = mutableListOf<Long>()
            val songIdsElem = obj.get("songIds")
            if (songIdsElem != null && songIdsElem.isJsonArray) {
                for (j in 0 until songIdsElem.asJsonArray.size()) {
                    val sid = runCatching { songIdsElem.asJsonArray.get(j).asLong }.getOrDefault(-1L)
                    if (sid >= 0L) songIds.add(sid)
                }
            }

            val songRefs = mutableListOf<PlaylistSongRef>()
            val songRefsElem = obj.get("songRefs")
            if (!isFolder && songRefsElem != null && songRefsElem.isJsonArray) {
                for (j in 0 until songRefsElem.asJsonArray.size()) {
                    val refElem = songRefsElem.asJsonArray.get(j)
                    if (!refElem.isJsonObject) continue
                    val refObj = refElem.asJsonObject
                    val refId = refObj.optLong("id", -1L)
                    if (refId < 0L) continue
                    songRefs.add(
                        PlaylistSongRef(
                            id = refId,
                            path = refObj.optString("path", ""),
                            title = refObj.optString("title", ""),
                            artist = refObj.optString("artist", "")
                        )
                    )
                }
            }

            val songAddedAt = mutableMapOf<Long, Long>()
            val songAddedAtElem = obj.get("songAddedAt")
            if (!isFolder && songAddedAtElem != null && songAddedAtElem.isJsonObject) {
                for ((key, value) in songAddedAtElem.asJsonObject.entrySet()) {
                    val sid = key.toLongOrNull() ?: continue
                    val ts = if (!value.isJsonNull) runCatching { value.asLong }.getOrNull() else null
                    if (sid >= 0L && ts != null && ts > 0L) {
                        songAddedAt[sid] = ts
                    }
                }
            }

            loaded.add(
                Playlist(
                    id = id,
                    name = name,
                    songIds = if (isFolder) emptyList() else songIds,
                    dateCreated = dateCreated,
                    artworkUri = artworkUri,
                    isFolder = isFolder,
                    parentId = if (isFolder) null else parentId,
                    songRefs = if (isFolder) emptyList() else songRefs,
                    songAddedAt = if (isFolder) emptyMap() else songAddedAt,
                    manualOrder = manualOrder
                )
            )
        }

        return ParsedBackup(version = version, updatedAt = updatedAt, playlists = loaded)
    }

    /**
     * Returns true only when [jsonText] is valid v1/v2 backup JSON containing at least 1 playlist.
     * Note: Also handles plain JSON arrays used by legacy video_playlists.json backups.
     */
    fun isNonEmptyBackupJson(jsonText: String?): Boolean {
        if (jsonText.isNullOrBlank()) return false
        return try {
            val element = JsonParser.parseString(jsonText.trim())
            when {
                element.isJsonObject -> {
                    val pl = element.asJsonObject.get("playlists")
                    pl != null && pl.isJsonArray && pl.asJsonArray.size() > 0
                }
                element.isJsonArray -> element.asJsonArray.size() > 0
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Score tuple (playlistCount, totalSongIds) used to break ties between valid backups.
     */
    fun backupScore(jsonText: String?): Pair<Int, Int> {
        if (jsonText.isNullOrBlank()) return 0 to 0
        return try {
            val parsed = decode(jsonText)
            val totalSongs = parsed.playlists.sumOf { it.songIds.size }
            parsed.playlists.size to totalSongs
        } catch (_: Exception) {
            0 to 0
        }
    }

    fun normalizePath(path: String): String {
        return path.trim()
            .replace('\\', '/')
            .replace(Regex("/+"), "/")
            .trimEnd('/')
            .lowercase()
    }

    fun normalizeTitleArtistKey(title: String, artist: String): String? {
        val cleanTitle = title.trim().lowercase()
        if (cleanTitle.isEmpty()) return null
        val cleanArtist = artist.trim().lowercase().let {
            if (it == "<unknown>" || it == "unknown" || it == "artista desconocido") "" else it
        }
        return "$cleanTitle|$cleanArtist"
    }

    /**
     * Enriches `songRefs` and attempts to re-match missing `songIds` using:
     * 1) Exact normalized file path match
     * 2) Normalized `title|artist` match
     * Only songs that still cannot be matched are pruned.
     */
    fun reconcileSongIds(
        playlists: List<Playlist>,
        catalog: List<PlaylistSongRef>,
        pruneUnmatched: Boolean = true
    ): ReconcileResult {
        if (catalog.isEmpty() || playlists.isEmpty()) {
            return ReconcileResult(
                playlists = playlists,
                changed = false,
                remappedCount = 0,
                prunedCount = 0,
                refsUpdated = false
            )
        }

        val byId = HashMap<Long, PlaylistSongRef>(catalog.size)
        val byPath = HashMap<String, Long>(catalog.size)
        val byTitleArtist = HashMap<String, Long>(catalog.size)

        catalog.forEach { ref ->
            byId[ref.id] = ref
            val normPath = normalizePath(ref.path)
            if (normPath.isNotEmpty() && !byPath.containsKey(normPath)) {
                byPath[normPath] = ref.id
            }
            val key = normalizeTitleArtistKey(ref.title, ref.artist)
            if (key != null && !byTitleArtist.containsKey(key)) {
                byTitleArtist[key] = ref.id
            }
        }

        var remappedTotal = 0
        var prunedTotal = 0
        var idsChangedAny = false
        var refsUpdatedAny = false

        val updatedPlaylists = playlists.map { pl ->
            if (pl.isFolder) return@map pl

            val existingRefsById = pl.songRefs.associateBy { it.id }
            val newSongIds = mutableListOf<Long>()
            val seenIds = HashSet<Long>(pl.songIds.size)
            val newSongRefs = mutableListOf<PlaylistSongRef>()
            val newSongAddedAt = LinkedHashMap<Long, Long>(pl.songAddedAt.size)

            for (sid in pl.songIds) {
                val direct = byId[sid]
                if (direct != null) {
                    if (seenIds.add(sid)) {
                        newSongIds.add(sid)
                        newSongRefs.add(direct)
                        pl.songAddedAt[sid]?.let { newSongAddedAt[sid] = it }
                    }
                    continue
                }

                // Try re-matching via stored songRef
                val oldRef = existingRefsById[sid]
                val matchedId: Long? = if (oldRef != null) {
                    val normPath = normalizePath(oldRef.path)
                    val pathMatch = if (normPath.isNotEmpty()) byPath[normPath] else null
                    pathMatch ?: normalizeTitleArtistKey(oldRef.title, oldRef.artist)?.let { byTitleArtist[it] }
                } else {
                    null
                }

                if (matchedId != null) {
                    if (seenIds.add(matchedId)) {
                        remappedTotal++
                        newSongIds.add(matchedId)
                        byId[matchedId]?.let { newSongRefs.add(it) }
                        pl.songAddedAt[sid]?.let { ts ->
                            newSongAddedAt[matchedId] = maxOf(newSongAddedAt[matchedId] ?: 0L, ts)
                        }
                    }
                } else if (!pruneUnmatched) {
                    if (seenIds.add(sid)) {
                        newSongIds.add(sid)
                        if (oldRef != null) newSongRefs.add(oldRef)
                        pl.songAddedAt[sid]?.let { newSongAddedAt[sid] = it }
                    }
                } else {
                    prunedTotal++
                }
            }

            val idsChanged = newSongIds != pl.songIds
            val refsChanged = newSongRefs != pl.songRefs
            val addedAtChanged = newSongAddedAt != pl.songAddedAt
            if (idsChanged) idsChangedAny = true
            if (refsChanged || addedAtChanged) refsUpdatedAny = true

            if (idsChanged || refsChanged || addedAtChanged) {
                pl.copy(songIds = newSongIds, songRefs = newSongRefs, songAddedAt = newSongAddedAt)
            } else {
                pl
            }
        }

        return ReconcileResult(
            playlists = updatedPlaylists,
            changed = idsChangedAny || refsUpdatedAny,
            remappedCount = remappedTotal,
            prunedCount = prunedTotal,
            refsUpdated = refsUpdatedAny
        )
    }

    private fun JsonObject.optLong(key: String, default: Long): Long {
        val elem = get(key) ?: return default
        return if (elem.isJsonNull) default else runCatching { elem.asLong }.getOrDefault(default)
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val elem = get(key) ?: return default
        return if (elem.isJsonNull) default else runCatching { elem.asInt }.getOrDefault(default)
    }

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean {
        val elem = get(key) ?: return default
        return if (elem.isJsonNull) default else runCatching { elem.asBoolean }.getOrDefault(default)
    }

    private fun JsonObject.optString(key: String, default: String): String {
        val elem = get(key) ?: return default
        return if (elem.isJsonNull) default else runCatching { elem.asString }.getOrDefault(default)
    }
}
