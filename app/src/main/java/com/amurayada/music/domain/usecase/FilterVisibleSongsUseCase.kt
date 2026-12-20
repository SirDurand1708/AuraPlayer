package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Song

/**
 * Pure domain rule that excludes hidden/deleted songs and applies search query matching.
 */
class FilterVisibleSongsUseCase {
    operator fun invoke(
        songs: List<Song>,
        hiddenSongIds: Set<Long>,
        deletedSongPaths: Set<String>,
        searchQuery: String
    ): List<Song> {
        val normDeletedPaths = deletedSongPaths.mapTo(HashSet()) { it.lowercase() }
        val visible = songs.filter { song ->
            !hiddenSongIds.contains(song.id) &&
                (song.path.isBlank() || !normDeletedPaths.contains(song.path.lowercase()))
        }
        val query = searchQuery.trim()
        if (query.isEmpty()) return visible

        return visible.filter { song ->
            song.title.contains(query, ignoreCase = true) ||
                song.artist.contains(query, ignoreCase = true) ||
                song.album.contains(query, ignoreCase = true)
        }
    }
}
