package com.amurayada.music.domain.repository

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import kotlinx.coroutines.flow.StateFlow

/**
 * Pure domain contract for local playlist storage and management.
 * Decouples Presentation/Domain from JSON/SharedPreferences/Android Uri details.
 */
interface PlaylistStoreRepository {
    val playlists: StateFlow<List<Playlist>>
    val restoredFromBackupCount: StateFlow<Int?>

    fun consumeRestoredFromBackupNotice()
    suspend fun loadPlaylists()
    suspend fun createPlaylist(
        name: String,
        initialSongIds: List<Long> = emptyList(),
        isFolder: Boolean = false,
        parentId: Long? = null
    )
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun deleteFolder(folderId: Long, deleteChildren: Boolean)
    suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?)
    suspend fun renamePlaylist(playlistId: Long, newName: String)
    suspend fun duplicatePlaylist(playlistId: Long)
    suspend fun addSongToPlaylist(playlistId: Long, songId: Long)
    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>)
    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long)
    suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>)
    suspend fun removeSongFromAllPlaylists(songId: Long)
    suspend fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean)
    suspend fun moveSongInPlaylistById(playlistId: Long, fromSongId: Long, toSongId: Long)
    suspend fun moveSongInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int)
    suspend fun reorderPlaylists(orderedIds: List<Long>)
    suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>)
    suspend fun updatePlaylistArtworkUri(playlistId: Long, sourceUriString: String?)
    fun exportPlaylistsJson(): String
    suspend fun importPlaylistsJson(jsonText: String): Int
    suspend fun pruneMissingSongs(validSongIds: Set<Long>)
    suspend fun syncSongCatalog(catalog: List<PlaylistSongRef>, pruneMissing: Boolean = false)
    suspend fun backupNow(): Boolean
    suspend fun restoreFromBackup(): Int
}
