package com.amurayada.music.ui.screens.music

import com.amurayada.music.data.model.Song
import com.amurayada.music.data.model.SongSort
import com.amurayada.music.domain.usecase.FilterVisibleSongsUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongsScreenValidationTest {

    private fun song(
        id: Long,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        path: String = "/music/$id.m4a",
        mimeType: String? = null,
        dateAdded: Long = 0L,
        duration: Long = 180_000L
    ) = Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        duration = duration,
        albumArtUri = null,
        path = path,
        dateAdded = dateAdded,
        mimeType = mimeType
    )

    @Test
    fun `SongSort fromKey parses all entries and falls back safely to RECENT`() {
        assertEquals(5, SongSort.entries.size)
        SongSort.entries.forEach { entry ->
            assertEquals(entry, SongSort.fromKey(entry.name))
        }
        assertEquals(SongSort.RECENT, SongSort.fromKey(null))
        assertEquals(SongSort.RECENT, SongSort.fromKey("INVALID"))
    }

    @Test
    fun `resolveAudioFormatLabel identifies standard mime types and file extensions`() {
        assertEquals("FLAC", resolveAudioFormatLabel(song(1, "A", mimeType = "audio/flac")))
        assertEquals("MP3", resolveAudioFormatLabel(song(2, "B", mimeType = "audio/mpeg")))
        assertEquals("M4A", resolveAudioFormatLabel(song(3, "C", mimeType = "audio/mp4")))
        assertEquals("OGG", resolveAudioFormatLabel(song(4, "D", mimeType = "audio/ogg")))
        assertEquals("OPUS", resolveAudioFormatLabel(song(5, "E", mimeType = "audio/opus")))
        assertEquals("WAV", resolveAudioFormatLabel(song(6, "F", mimeType = "audio/wav")))
        assertEquals("FLAC", resolveAudioFormatLabel(song(7, "G", path = "/music/a.flac", mimeType = null)))
        assertEquals("AUDIO", resolveAudioFormatLabel(song(8, "H", path = "content://media/external/audio/1", mimeType = null)))
    }

    @Test
    fun `normalizeDateAddedToSeconds ranks today MediaStore song above older ms download`() {
        val todayMediaStore = song(id = 1L, title = "Added Today", dateAdded = 1_798_000_000L)
        val oldDownloadMs = song(id = 2L, title = "Downloaded 2y Ago", dateAdded = 1_700_000_000_000L)

        val sorted = listOf(todayMediaStore, oldDownloadMs).sortedByDescending {
            normalizeDateAddedToSeconds(it.dateAdded)
        }
        assertEquals(listOf(1L, 2L), sorted.map { it.id })
        assertEquals(1_798_000_000L, normalizeDateAddedToSeconds(1_798_000_000L))
        assertEquals(1_700_000_000L, normalizeDateAddedToSeconds(1_700_000_000_000L))
    }

    @Test
    fun `normalizeSortKey and normalizeSortInitial handle Spanish accents cleanly`() {
        val sorted = listOf("Ángel", "Zebra", "Amor", "Épico", "Ñoño").sortedBy { normalizeSortKey(it) }
        assertEquals(listOf("Amor", "Ángel", "Épico", "Ñoño", "Zebra"), sorted)
        assertEquals("A", normalizeSortInitial("Ángel"))
        assertEquals("E", normalizeSortInitial("Épico"))
        assertEquals("N", normalizeSortInitial("Ñoño"))
        assertEquals("#", normalizeSortInitial("123 Track"))
    }

    @Test
    fun `resolveAudioFormatLabel distinguishes audio_aac and audio_webm`() {
        val aacSong = song(1L, "AAC Track", path = "content://media/external/audio/10", mimeType = "audio/aac")
        val webmSong = song(2L, "WebM Track", path = "content://media/external/audio/11", mimeType = "audio/webm")

        assertEquals("AAC", resolveAudioFormatLabel(aacSong))
        assertEquals("WEBM", resolveAudioFormatLabel(webmSong))
    }

    @Test
    fun `FilterVisibleSongsUseCase excludes hidden and deleted songs and matches query across fields`() {
        val useCase = FilterVisibleSongsUseCase()
        val songs = listOf(
            song(1L, "Bohemian Rhapsody", artist = "Queen", album = "A Night at the Opera", path = "/Music/queen.mp3"),
            song(2L, "Hidden Track", path = "/Music/hidden.mp3"),
            song(3L, "Deleted Track", path = "/Music/Deleted.MP3"),
            song(4L, "Other", artist = "Artist X", album = "Album Y", path = "/Music/other.m4a")
        )

        val visible = useCase(songs, hiddenSongIds = setOf(2L), deletedSongPaths = setOf("/music/deleted.mp3"), searchQuery = "")
        assertEquals(listOf(1L, 4L), visible.map { it.id })

        assertEquals(listOf(1L), useCase(songs, setOf(2L), setOf("/music/deleted.mp3"), "  bohemian ").map { it.id })
        assertEquals(listOf(1L), useCase(songs, setOf(2L), setOf("/music/deleted.mp3"), "queen").map { it.id })
        assertEquals(listOf(1L), useCase(songs, setOf(2L), setOf("/music/deleted.mp3"), "opera").map { it.id })
        assertTrue(useCase(songs, setOf(2L), setOf("/music/deleted.mp3"), "sin-coincidencia").isEmpty())
    }
}
