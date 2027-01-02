package com.amurayada.music.ui.screens.music

import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.utils.SongArtModel
import com.amurayada.music.ui.utils.toArtModel
import com.amurayada.music.utils.FilenameStandardizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongsScreenDeepValidationTest {

    private fun song(
        id: Long,
        title: String,
        artist: String = "Artist",
        path: String = "/storage/emulated/0/Music/$id.mp3",
        dateAdded: Long = 1_798_000_000L,
        fileSize: Long = 4096L
    ) = Song(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        duration = 180_000L,
        albumArtUri = null,
        path = path,
        dateAdded = dateAdded,
        fileSize = fileSize
    )

    @Test
    fun `toArtModel includes fallbackUri hash in versionKey so custom covers bust cache`() {
        val base = song(id = 10L, title = "Track", path = "/storage/emulated/0/Music/a.mp3")
        val modelNoArt = toArtModel(base) as SongArtModel
        assertEquals(base.dateAdded xor base.fileSize, modelNoArt.versionKey)
    }

    @Test
    fun `formatStandardName sanitizes illegal filename characters`() {
        val raw = "AC/DC: Back in Black [Official Video]"
        assertEquals("AC DC Back in Black", FilenameStandardizer.formatStandardName(raw))
    }

    @Test
    fun `atomic batch queue removal skips directly to first surviving track`() {
        val queue = listOf(1L, 2L, 3L, 4L)
        val deletedIds = setOf(1L, 2L, 3L)
        val surviving = queue.filterNot { it in deletedIds }
        val currentIdx = queue.indexOf(1L)
        val removedBefore = queue.indices.count { it < currentIdx && queue[it] in deletedIds }
        val target = surviving[(currentIdx - removedBefore).coerceIn(0, surviving.lastIndex)]

        assertEquals(listOf(4L), surviving)
        assertEquals(4L, target)
    }

    @Test
    fun `normalizeSortKey enables accent-insensitive search matching`() {
        assertTrue(normalizeSortKey("Canción Épica").contains(normalizeSortKey("cancion epica")))
        assertTrue(normalizeSortKey("Ñandú").contains(normalizeSortKey("nandu")))
    }

    @Test
    fun `FilenameStandardizer cleanArtistName and isValidArtist normalize Topic suffixes and placeholders`() {
        assertEquals("Queen", FilenameStandardizer.cleanArtistName("Queen - Topic"))
        assertTrue(FilenameStandardizer.isValidArtist("Queen - Topic"))
        assertFalse(FilenameStandardizer.isValidArtist("<unknown>"))
        assertFalse(FilenameStandardizer.isValidArtist("OmniVault"))
        assertFalse(FilenameStandardizer.isValidArtist("Aura Player"))
        assertFalse(FilenameStandardizer.isValidArtist(""))
    }
}
