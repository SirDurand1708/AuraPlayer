package com.amurayada.music.ui.viewmodel

import androidx.media3.common.C
import androidx.media3.common.Tracks
import com.amurayada.music.data.model.Song

/**
 * Reglas de elegibilidad y verificación de pistas de video/canvas
 * extraídas de [PlaybackViewModel].
 */
internal object PlaybackVideoCoordinator {

    fun isVideoSupported(song: Song?): Boolean {
        if (song == null) return false
        val isOnline = song.path.startsWith("http")
        if (!isOnline) return false
        return song.path.contains("youtube.com") ||
            song.path.contains("youtu.be") ||
            song.album == "YouTube Music"
    }

    fun hasRenderableVideoTrack(tracks: Tracks): Boolean {
        return tracks.groups.any { group ->
            group.type == C.TRACK_TYPE_VIDEO && group.isSelected
        }
    }
}
