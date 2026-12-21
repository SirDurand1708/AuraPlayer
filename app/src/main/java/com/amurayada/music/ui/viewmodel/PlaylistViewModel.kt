package com.amurayada.music.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.domain.usecase.ManagePlaylistsUseCase
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val managePlaylistsUseCase: ManagePlaylistsUseCase
) : ViewModel() {
    constructor(repository: PlaylistStoreRepository) : this(ManagePlaylistsUseCase(repository))

    val playlists: StateFlow<List<Playlist>> = managePlaylistsUseCase.playlists

    init {
        viewModelScope.launch {
            managePlaylistsUseCase.load()
        }
    }

    fun createPlaylist(
        name: String,
        initialSongIds: List<Long> = emptyList(),
        isFolder: Boolean = false,
        parentId: Long? = null
    ) {
        viewModelScope.launch {
            managePlaylistsUseCase.create(name, initialSongIds, isFolder = isFolder, parentId = parentId)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.delete(playlistId)
        }
    }

    fun deleteFolder(folderId: Long, deleteChildren: Boolean) {
        viewModelScope.launch {
            managePlaylistsUseCase.deleteFolder(folderId, deleteChildren)
        }
    }

    fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        viewModelScope.launch {
            managePlaylistsUseCase.moveToFolder(playlistId, folderId)
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.addSong(playlistId, songId)
        }
    }

    fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        viewModelScope.launch {
            managePlaylistsUseCase.addSongs(playlistId, songIds)
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.removeSong(playlistId, songId)
        }
    }

    fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        viewModelScope.launch {
            managePlaylistsUseCase.removeSongs(playlistId, songIds)
        }
    }

    fun removeSongFromAllPlaylists(songId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.removeSongFromAll(songId)
        }
    }

    fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean) {
        viewModelScope.launch {
            managePlaylistsUseCase.moveToBoundary(playlistId, songId, toTop)
        }
    }

    fun duplicatePlaylist(playlistId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.duplicate(playlistId)
        }
    }

    fun updatePlaylistArtwork(playlistId: Long, sourceUri: android.net.Uri?) {
        viewModelScope.launch {
            managePlaylistsUseCase.updateArtworkUri(playlistId, sourceUri?.toString())
        }
    }
    
    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            managePlaylistsUseCase.rename(playlistId, newName)
        }
    }

    fun moveSongInPlaylistById(playlistId: Long, fromSongId: Long, toSongId: Long) {
        viewModelScope.launch {
            managePlaylistsUseCase.moveById(playlistId, fromSongId, toSongId)
        }
    }

    fun moveSongInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            managePlaylistsUseCase.moveByIndex(playlistId, fromIndex, toIndex)
        }
    }

    fun exportPlaylistsJson(): String = managePlaylistsUseCase.exportJson()

    fun importPlaylistsJson(jsonText: String, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val count = managePlaylistsUseCase.importJson(jsonText).getOrDefault(-1)
            onResult(count)
        }
    }

    fun pruneMissingSongs(validSongIds: Set<Long>) {
        viewModelScope.launch {
            managePlaylistsUseCase.pruneMissing(validSongIds)
        }
    }
}
