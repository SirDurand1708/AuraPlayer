package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagePlaylistsUseCaseTest {

    private class FakePlaylistStore : PlaylistStoreRepository {
        private val flow = MutableStateFlow<List<Playlist>>(emptyList())
        override val playlists: StateFlow<List<Playlist>> = flow

        override suspend fun loadPlaylists() {}
        override suspend fun createPlaylist(name: String, initialSongIds: List<Long>) {
            flow.value = flow.value + Playlist(id = (flow.value.size + 1).toLong(), name = name, songIds = initialSongIds)
        }
        override suspend fun deletePlaylist(playlistId: Long) {
            flow.value = flow.value.filterNot { it.id == playlistId }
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
        override suspend fun updatePlaylistArtworkUri(playlistId: Long, sourceUriString: String?) {}
        override fun exportPlaylistsJson(): String = "[]"
        override suspend fun importPlaylistsJson(jsonText: String): Int = 0
        override suspend fun pruneMissingSongs(validSongIds: Set<Long>) {}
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
}
