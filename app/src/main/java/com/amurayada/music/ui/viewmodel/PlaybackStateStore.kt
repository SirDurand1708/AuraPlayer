package com.amurayada.music.ui.viewmodel

import com.amurayada.music.data.model.Song
import com.amurayada.music.data.repository.PreferencesRepository
import com.amurayada.music.utils.AuraLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Almacén dedicado de persistencia para [PlaybackViewModel]
 * (favoritos, historial, conteo de reproducciones y cola de reproducción).
 */
internal class PlaybackStateStore(
    private val preferencesRepository: PreferencesRepository
) {
    data class LoadedState(
        val favorites: List<Song>,
        val history: List<Song>,
        val playCounts: Map<Long, Int>
    )

    suspend fun loadPersistedData(): LoadedState = withContext(Dispatchers.IO) {
        val loadedFavorites = mutableListOf<Song>()
        preferencesRepository.getFavoritesJson()?.let { json ->
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    loadedFavorites.add(PlaybackJsonCodec.songFromJson(arr.getJSONObject(i)))
                }
            } catch (_: Exception) {}
        }

        val loadedHistory = mutableListOf<Song>()
        preferencesRepository.getHistoryJson()?.let { json ->
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    loadedHistory.add(PlaybackJsonCodec.songFromJson(arr.getJSONObject(i)))
                }
            } catch (_: Exception) {}
        }

        val loadedCounts = mutableMapOf<Long, Int>()
        preferencesRepository.getPlayCountsJson()?.let { json ->
            try {
                val obj = JSONObject(json)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    key.toLongOrNull()?.let { loadedCounts[it] = obj.getInt(key) }
                }
            } catch (_: Exception) {}
        }

        LoadedState(loadedFavorites, loadedHistory, loadedCounts)
    }

    suspend fun saveFavorites(favorites: List<Song>) {
        val snapshot = favorites.take(100)
        try {
            val json = withContext(Dispatchers.IO) {
                JSONArray().apply { snapshot.forEach { put(PlaybackJsonCodec.songToJson(it)) } }.toString()
            }
            preferencesRepository.setFavoritesJson(json)
        } catch (_: Exception) {}
    }

    suspend fun saveHistory(history: List<Song>) {
        val snapshot = history.take(50)
        try {
            val json = withContext(Dispatchers.IO) {
                JSONArray().apply { snapshot.forEach { put(PlaybackJsonCodec.songToJson(it)) } }.toString()
            }
            preferencesRepository.setHistoryJson(json)
        } catch (_: Exception) {}
    }

    suspend fun savePlayCounts(counts: Map<Long, Int>) {
        val snapshot = counts.entries.take(100).map { it.key to it.value }
        try {
            val json = withContext(Dispatchers.IO) {
                JSONObject().apply { snapshot.forEach { (id, count) -> put(id.toString(), count) } }.toString()
            }
            preferencesRepository.setPlayCountsJson(json)
        } catch (_: Exception) {}
    }

    suspend fun saveQueue(queueSnapshot: List<Song>, currentIdx: Int, positionMs: Long) {
        try {
            val (windowedQueue, relativeIndex) = if (queueSnapshot.size > 150) {
                val fromIdx = (currentIdx - 50).coerceAtLeast(0)
                val toIdx = (fromIdx + 150).coerceAtMost(queueSnapshot.size)
                Pair(queueSnapshot.subList(fromIdx, toIdx), (currentIdx - fromIdx).coerceIn(0, 149))
            } else {
                Pair(queueSnapshot, currentIdx)
            }

            val json = withContext(Dispatchers.IO) {
                JSONArray().apply { windowedQueue.forEach { put(PlaybackJsonCodec.songToJson(it)) } }.toString()
            }
            preferencesRepository.savePlaybackQueue(
                queueJson = json,
                index = relativeIndex,
                positionMs = positionMs
            )
            AuraLogger.d("PlaybackStateStore", "Queue saved: ${windowedQueue.size} items (total: ${queueSnapshot.size})")
        } catch (e: Exception) {
            AuraLogger.e("PlaybackStateStore", "Error saving queue", e)
        }
    }

    fun savePlaybackPosition(index: Int, positionMs: Long) {
        preferencesRepository.savePlaybackPosition(index = index, positionMs = positionMs)
    }
}
