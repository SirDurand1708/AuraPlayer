package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterVisibleSongsUseCaseTest {

    private val useCase = FilterVisibleSongsUseCase()

    private fun song(id: Long, title: String, artist: String = "Artist", album: String = "Album", path: String = "/music/$id.m4a") =
        Song(
            id = id,
            title = title,
            artist = artist,
            album = album,
            duration = 180_000L,
            albumArtUri = null,
            path = path,
            dateAdded = 1000L
        )

    @Test
    fun `excludes hidden ids and deleted paths case-insensitively`() {
        val list = listOf(
            song(1, "Keep Me", path = "/Music/keep.m4a"),
            song(2, "Hidden", path = "/Music/hidden.m4a"),
            song(3, "Deleted", path = "/Music/DELETED.m4a")
        )

        val result = useCase(
            songs = list,
            hiddenSongIds = setOf(2L),
            deletedSongPaths = setOf("/music/deleted.m4a"),
            searchQuery = ""
        )

        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun `matches title, artist, and album ignoring case`() {
        val list = listOf(
            song(1, "Midnight City", artist = "M83", album = "Hurry Up"),
            song(2, "Other", artist = "Someone", album = "Else")
        )

        assertEquals(listOf(1L), useCase(list, emptySet(), emptySet(), "midnight").map { it.id })
        assertEquals(listOf(1L), useCase(list, emptySet(), emptySet(), "m83").map { it.id })
        assertEquals(listOf(1L), useCase(list, emptySet(), emptySet(), "hurry").map { it.id })
    }
}
