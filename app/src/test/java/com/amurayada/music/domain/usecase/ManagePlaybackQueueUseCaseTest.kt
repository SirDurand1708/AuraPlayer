package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class ManagePlaybackQueueUseCaseTest {

    private val useCase = ManagePlaybackQueueUseCase()

    private fun song(id: Long) = Song(
        id = id,
        title = "Song $id",
        artist = "Artist $id",
        album = "Album $id",
        duration = 180_000L,
        albumArtUri = null,
        path = "/music/$id.m4a",
        dateAdded = 1000L
    )

    @Test
    fun `playNext moves existing song right after current without duplicating`() {
        val queue = listOf(song(1), song(2), song(3), song(4))
        val updated = useCase.playNext(queue, currentIndex = 1, song = song(4))
        assertEquals(listOf(1L, 2L, 4L, 3L), updated.map { it.id })
    }

    @Test
    fun `addToQueue prevents duplicates`() {
        val queue = listOf(song(1), song(2))
        assertEquals(listOf(1L, 2L), useCase.addToQueue(queue, song(2)).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), useCase.addToQueue(queue, song(3)).map { it.id })
    }

    @Test
    fun `move and removeAt handle bounds safely`() {
        val queue = listOf(song(1), song(2), song(3))
        assertEquals(listOf(2L, 3L, 1L), useCase.move(queue, 0, 2).map { it.id })
        assertEquals(listOf(1L, 3L), useCase.removeAt(queue, 1).map { it.id })
        assertEquals(queue, useCase.removeAt(queue, 99))
    }
}
