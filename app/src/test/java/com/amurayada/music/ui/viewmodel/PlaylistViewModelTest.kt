package com.amurayada.music.ui.viewmodel

import com.amurayada.music.MainDispatcherRule
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.domain.usecase.ManagePlaylistsUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakePlaylistStoreRepository : PlaylistStoreRepository {
        private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
        override val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
        override val restoredFromBackupCount: StateFlow<Int?> = MutableStateFlow(null)
        private var nextId = 1L

        override fun consumeRestoredFromBackupNotice() {}
        override suspend fun loadPlaylists() {}
        override suspend fun createPlaylist(
            name: String,
            initialSongIds: List<Long>,
            isFolder: Boolean,
            parentId: Long?
        ) {
            _playlists.update {
                it + Playlist(
                    nextId++,
                    name,
                    if (isFolder) emptyList() else initialSongIds,
                    0L,
                    isFolder = isFolder,
                    parentId = if (isFolder) null else parentId
                )
            }
        }
        override suspend fun deletePlaylist(playlistId: Long) {
            _playlists.update { list -> list.filterNot { it.id == playlistId } }
        }
        override suspend fun deleteFolder(folderId: Long, deleteChildren: Boolean) {
            _playlists.update { list ->
                if (deleteChildren) list.filterNot { it.id == folderId || it.parentId == folderId }
                else list.filterNot { it.id == folderId }.map {
                    if (it.parentId == folderId) it.copy(parentId = null) else it
                }
            }
        }
        override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
            _playlists.update { list ->
                list.map { if (it.id == playlistId && !it.isFolder) it.copy(parentId = folderId) else it }
            }
        }
        override suspend fun renamePlaylist(playlistId: Long, newName: String) {
            _playlists.update { list -> list.map { if (it.id == playlistId) it.copy(name = newName) else it } }
        }
        override suspend fun duplicatePlaylist(playlistId: Long) {
            val orig = _playlists.value.firstOrNull { it.id == playlistId } ?: return
            _playlists.update { it + orig.copy(id = nextId++, name = "${orig.name} (copia)") }
        }
        override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
            _playlists.update { list ->
                list.map { if (it.id == playlistId && songId !in it.songIds) it.copy(songIds = it.songIds + songId) else it }
            }
        }
        override suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
            songIds.forEach { addSongToPlaylist(playlistId, it) }
        }
        override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
            _playlists.update { list ->
                list.map { if (it.id == playlistId) it.copy(songIds = it.songIds - songId) else it }
            }
        }
        override suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
            songIds.forEach { removeSongFromPlaylist(playlistId, it) }
        }
        override suspend fun removeSongFromAllPlaylists(songId: Long) {
            _playlists.update { list -> list.map { it.copy(songIds = it.songIds - songId) } }
        }
        override suspend fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean) {}
        override suspend fun moveSongInPlaylistById(playlistId: Long, fromSongId: Long, toSongId: Long) {}
        override suspend fun moveSongInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {}
        override suspend fun reorderPlaylists(orderedIds: List<Long>) {
            val orderById = orderedIds.withIndex().associate { it.value to it.index.toLong() }
            _playlists.update { list ->
                list.map { pl ->
                    val order = orderById[pl.id]
                    if (order != null) pl.copy(manualOrder = order) else pl
                }
            }
        }
        override suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
            _playlists.update { list ->
                list.map { pl ->
                    if (pl.id == playlistId && !pl.isFolder) {
                        val valid = pl.songIds.toSet()
                        val ordered = orderedSongIds.distinct().filter { it in valid }
                        val missing = pl.songIds.filterNot { it in ordered }
                        pl.copy(songIds = ordered + missing)
                    } else pl
                }
            }
        }
        override suspend fun updatePlaylistArtworkUri(playlistId: Long, sourceUriString: String?) {}
        override fun exportPlaylistsJson(): String = "[]"
        override suspend fun importPlaylistsJson(jsonText: String): Int = 0
        override suspend fun pruneMissingSongs(validSongIds: Set<Long>) {}
        override suspend fun syncSongCatalog(catalog: List<PlaylistSongRef>, pruneMissing: Boolean) {}
        override suspend fun backupNow(): Boolean = false
        override suspend fun restoreFromBackup(): Int = 0
    }

    @Test
    fun `create rename add remove and delete playlist work end to end`() = runTest {
        val repo = FakePlaylistStoreRepository()
        val vm = PlaylistViewModel(ManagePlaylistsUseCase(repo))

        vm.createPlaylist("Favoritas", listOf(10L))
        assertEquals(1, vm.playlists.value.size)
        val id = vm.playlists.value.first().id

        vm.renamePlaylist(id, "Top Mix")
        assertEquals("Top Mix", vm.playlists.value.first().name)

        vm.addSongToPlaylist(id, 20L)
        assertEquals(listOf(10L, 20L), vm.playlists.value.first().songIds)

        vm.removeSongFromPlaylist(id, 10L)
        assertEquals(listOf(20L), vm.playlists.value.first().songIds)

        vm.deletePlaylist(id)
        assertTrue(vm.playlists.value.isEmpty())
    }

    @Test
    fun `reorderPlaylists and reorderPlaylistSongs update order via view model`() = runTest {
        val repo = FakePlaylistStoreRepository()
        val vm = PlaylistViewModel(ManagePlaylistsUseCase(repo))

        vm.createPlaylist("Carpeta", isFolder = true)
        vm.createPlaylist("Mix", listOf(1L, 2L, 3L))
        val folderId = vm.playlists.value.first { it.isFolder }.id
        val mixId = vm.playlists.value.first { !it.isFolder }.id

        vm.reorderPlaylists(listOf(mixId, folderId))
        assertEquals(0L, vm.playlists.value.first { it.id == mixId }.manualOrder)
        assertEquals(1L, vm.playlists.value.first { it.id == folderId }.manualOrder)

        vm.reorderPlaylistSongs(mixId, listOf(3L, 1L, 2L))
        assertEquals(listOf(3L, 1L, 2L), vm.playlists.value.first { it.id == mixId }.songIds)
    }
}
