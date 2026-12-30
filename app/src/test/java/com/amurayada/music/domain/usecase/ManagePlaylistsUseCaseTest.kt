package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagePlaylistsUseCaseTest {

    private class FakePlaylistStore : PlaylistStoreRepository {
        private val flow = MutableStateFlow<List<Playlist>>(emptyList())
        override val playlists: StateFlow<List<Playlist>> = flow
        override val restoredFromBackupCount: StateFlow<Int?> = MutableStateFlow(null)

        override fun consumeRestoredFromBackupNotice() {}
        override suspend fun loadPlaylists() {}
        override suspend fun createPlaylist(
            name: String,
            initialSongIds: List<Long>,
            isFolder: Boolean,
            parentId: Long?
        ) {
            flow.value = flow.value + Playlist(
                id = (flow.value.size + 1).toLong(),
                name = name,
                songIds = if (isFolder) emptyList() else initialSongIds,
                isFolder = isFolder,
                parentId = if (isFolder) null else parentId
            )
        }
        override suspend fun deletePlaylist(playlistId: Long) {
            flow.value = flow.value.filterNot { it.id == playlistId }
        }
        override suspend fun deleteFolder(folderId: Long, deleteChildren: Boolean) {
            flow.value = if (deleteChildren) {
                flow.value.filterNot { it.id == folderId || it.parentId == folderId }
            } else {
                flow.value.filterNot { it.id == folderId }.map {
                    if (it.parentId == folderId) it.copy(parentId = null) else it
                }
            }
        }
        override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
            flow.value = flow.value.map {
                if (it.id == playlistId && !it.isFolder) it.copy(parentId = folderId) else it
            }
        }
        override suspend fun renamePlaylist(playlistId: Long, newName: String) {
            flow.value = flow.value.map { if (it.id == playlistId) it.copy(name = newName) else it }
        }
        override suspend fun duplicatePlaylist(playlistId: Long) {}
        override suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {}
        override suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {}
        override suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {}
        override suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {}
        override suspend fun removeSongFromAllPlaylists(songId: Long) {}
        override suspend fun moveSongToBoundary(playlistId: Long, songId: Long, toTop: Boolean) {}
        override suspend fun moveSongInPlaylistById(playlistId: Long, fromSongId: Long, toSongId: Long) {}
        override suspend fun moveSongInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {}
        override suspend fun reorderPlaylists(orderedIds: List<Long>) {
            val orderById = orderedIds.withIndex().associate { it.value to it.index.toLong() }
            flow.value = flow.value.map { pl ->
                val newOrder = orderById[pl.id]
                if (newOrder != null) pl.copy(manualOrder = newOrder) else pl
            }
        }
        override suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) {
            flow.value = flow.value.map { pl ->
                if (pl.id == playlistId && !pl.isFolder) {
                    val valid = pl.songIds.toSet()
                    val ordered = orderedSongIds.distinct().filter { it in valid }
                    val missing = pl.songIds.filterNot { it in ordered }
                    pl.copy(songIds = ordered + missing)
                } else pl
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
    fun `rejects blank playlist name on create and rename`() = runTest {
        val useCase = ManagePlaylistsUseCase(FakePlaylistStore())

        assertTrue(useCase.create("   ").isFailure)
        assertTrue(useCase.create("Favoritas", listOf(1L, 1L, 2L)).isSuccess)
        assertEquals(listOf(1L, 2L), useCase.playlists.value.first().songIds)
        assertTrue(useCase.rename(1L, " ").isFailure)
        assertTrue(useCase.rename(1L, " Gym ").isSuccess)
        assertEquals("Gym", useCase.playlists.value.first().name)
    }

    @Test
    fun `folder hierarchy rules enforce 1 level and safe move and delete`() = runTest {
        val useCase = ManagePlaylistsUseCase(FakePlaylistStore())

        assertTrue(useCase.create("Rock", initialSongIds = listOf(99L), isFolder = true).isSuccess)
        val rockFolder = useCase.playlists.value.first()
        assertTrue(rockFolder.isFolder)
        assertTrue(rockFolder.songIds.isEmpty())

        assertTrue(useCase.create("Queen", listOf(1L, 2L), parentId = rockFolder.id).isSuccess)
        assertTrue(useCase.create("Soda Stereo", listOf(3L)).isSuccess)
        val queen = useCase.playlists.value.first { it.name == "Queen" }
        val soda = useCase.playlists.value.first { it.name == "Soda Stereo" }

        // Reject moving into a non-folder
        assertTrue(useCase.moveToFolder(soda.id, queen.id).isFailure)
        // Reject moving a folder inside another folder
        assertTrue(useCase.moveToFolder(rockFolder.id, rockFolder.id).isFailure)
        // Move Soda Stereo into Rock
        assertTrue(useCase.moveToFolder(soda.id, rockFolder.id).isSuccess)
        assertEquals(rockFolder.id, useCase.playlists.value.first { it.id == soda.id }.parentId)

        // Delete folder moving children to root
        useCase.deleteFolder(rockFolder.id, deleteChildren = false)
        assertTrue(useCase.playlists.value.none { it.id == rockFolder.id })
        assertNull(useCase.playlists.value.first { it.id == queen.id }.parentId)
        assertNull(useCase.playlists.value.first { it.id == soda.id }.parentId)
    }

    @Test
    fun `deleteFolder with deleteChildren true removes folder and subplaylists`() = runTest {
        val useCase = ManagePlaylistsUseCase(FakePlaylistStore())
        useCase.create("Rock", isFolder = true)
        val rockId = useCase.playlists.value.first().id
        useCase.create("Queen", listOf(1L), parentId = rockId)
        useCase.create("Jazz", listOf(2L))

        useCase.deleteFolder(rockId, deleteChildren = true)
        assertEquals(listOf("Jazz"), useCase.playlists.value.map { it.name })
    }

    @Test
    fun `reorderPlaylists and reorderPlaylistSongs persist manual ordering`() = runTest {
        val useCase = ManagePlaylistsUseCase(FakePlaylistStore())
        useCase.create("Carpeta", isFolder = true)
        useCase.create("Lista", listOf(10L, 20L, 30L))
        val folderId = useCase.playlists.value.first { it.isFolder }.id
        val listId = useCase.playlists.value.first { !it.isFolder }.id

        useCase.reorderPlaylists(listOf(listId, folderId))
        assertEquals(0L, useCase.playlists.value.first { it.id == listId }.manualOrder)
        assertEquals(1L, useCase.playlists.value.first { it.id == folderId }.manualOrder)

        useCase.reorderPlaylistSongs(listId, listOf(30L, 10L, 20L))
        assertEquals(listOf(30L, 10L, 20L), useCase.playlists.value.first { it.id == listId }.songIds)
    }
}
