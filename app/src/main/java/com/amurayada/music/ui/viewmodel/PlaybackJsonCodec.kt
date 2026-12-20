package com.amurayada.music.ui.viewmodel

import android.net.Uri
import com.amurayada.music.data.model.Song
import org.json.JSONObject

/**
 * Serialización JSON de [Song] extraída de [PlaybackViewModel]
 * para aislar la lógica de persistencia del ViewModel.
 */
internal object PlaybackJsonCodec {

    fun songToJson(song: Song): JSONObject {
        return JSONObject().apply {
            put("id", song.id)
            put("title", song.title)
            put("artist", song.artist)
            put("album", song.album)
            put("duration", song.duration)
            put("path", song.path)
            put("albumArtUri", song.albumArtUri?.toString() ?: "")
            put("dateAdded", song.dateAdded)
            put("albumId", song.albumId)
        }
    }

    fun songFromJson(json: JSONObject): Song {
        val albumArtUriString = json.optString("albumArtUri", "")
        return Song(
            id = json.getLong("id"),
            title = json.getString("title"),
            artist = json.getString("artist"),
            album = json.getString("album"),
            duration = json.getLong("duration"),
            albumArtUri = if (albumArtUriString.isNotEmpty()) Uri.parse(albumArtUriString) else null,
            path = json.getString("path"),
            dateAdded = json.optLong("dateAdded", 0L),
            albumId = json.optLong("albumId", 0L)
        )
    }
}
