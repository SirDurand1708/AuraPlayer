package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import kotlinx.coroutines.flow.StateFlow

/**
 * Use case encapsulating validation and orchestration for user playlists.
 */
class ManagePlaylistsUseCase(
    private val playlistStore: PlaylistStoreRepository
) {
    val playlists: StateFlow<List<Playlist>>
        get() = playlistStore.playlists

    suspend fun load() = playlistStore.loadPlaylists()

    suspend fun create(name: String, initialSongIds: List<Long> = emptyList()): Result<Unit> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "El nombre de la playlist no puede estar vacío" }
        playlistStore.createPlaylist(cleanName, initialSongIds.distinct())
    }

    suspend fun rename(playlistId: Long, newName: String): Result<Unit> = runCatching {
        val cleanName = newName.trim()
        require(cleanName.isNotEmpty()) { "El nuevo nombre no puede estar vacío" }
        playlistStore.renamePlaylist(playlistId, cleanName)
    }

    suspend fun delete(playlistId: Long) = playlistStore.deletePlaylist(playlistId)
    suspend fun duplicate(playlistId: Long) = playlistStore.duplicatePlaylist(playlistId)
    suspend fun addSong(playlistId: Long, songId: Long) = playlistStore.addSongToPlaylist(playlistId, songId)
    suspend fun addSongs(playlistId: Long, songIds: List<Long>) =
        playlistStore.addSongsToPlaylist(playlistId, songIds.distinct())
    suspend fun removeSong(playlistId: Long, songId: Long) = playlistStore.removeSongFromPlaylist(playlistId, songId)
    suspend fun removeSongs(playlistId: Long, songIds: List<Long>) =
        playlistStore.removeSongsFromPlaylist(playlistId, songIds)
    suspend fun removeSongFromAll(songId: Long) = playlistStore.removeSongFromAllPlaylists(songId)
    suspend fun moveToBoundary(playlistId: Long, songId: Long, toTop: Boolean) =
        playlistStore.moveSongToBoundary(playlistId, songId, toTop)
    suspend fun moveById(playlistId: Long, fromSongId: Long, toSongId: Long) =
        playlistStore.moveSongInPlaylistById(playlistId, fromSongId, toSongId)
    suspend fun moveByIndex(playlistId: Long, fromIndex: Int, toIndex: Int) =
        playlistStore.moveSongInPlaylist(playlistId, fromIndex, toIndex)
    suspend fun updateArtworkUri(playlistId: Long, sourceUriString: String?) =
        playlistStore.updatePlaylistArtworkUri(playlistId, sourceUriString)
    fun exportJson(): String = playlistStore.exportPlaylistsJson()
    suspend fun importJson(jsonText: String): Result<Int> = runCatching {
        playlistStore.importPlaylistsJson(jsonText)
    }
    suspend fun pruneMissing(validSongIds: Set<Long>) = playlistStore.pruneMissingSongs(validSongIds)
}
