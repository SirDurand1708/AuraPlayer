package com.amurayada.music.ui.viewmodel

import com.amurayada.music.data.model.Song
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackVideoCoordinatorTest {

    private fun song(path: String, album: String = "Album"): Song = Song(
        id = 1L,
        title = "Track",
        artist = "Artist",
        album = album,
        duration = 180_000L,
        albumArtUri = null,
        path = path,
        dateAdded = 0L,
        albumId = 0L
    )

    @Test
    fun `isVideoSupported returns true for youtube http urls`() {
        assertTrue(PlaybackVideoCoordinator.isVideoSupported(song("https://music.youtube.com/watch?v=abc")))
        assertTrue(PlaybackVideoCoordinator.isVideoSupported(song("https://youtu.be/xyz")))
    }

    @Test
    fun `isVideoSupported returns true for resolved googlevideo http url when album is YouTube Music`() {
        assertTrue(
            PlaybackVideoCoordinator.isVideoSupported(
                song("https://rr1---sn.googlevideo.com/videoplayback?id=1", album = "YouTube Music")
            )
        )
    }

    @Test
    fun `isVideoSupported returns false for local downloaded songs even with YouTube Music album`() {
        assertFalse(
            PlaybackVideoCoordinator.isVideoSupported(
                song("content://media/external/audio/media/42", album = "YouTube Music")
            )
        )
        assertFalse(
            PlaybackVideoCoordinator.isVideoSupported(
                song("/storage/emulated/0/Music/OmniVault/track.mp3", album = "YouTube Music")
            )
        )
    }

    @Test
    fun `isVideoSupported returns false for null or non-youtube http url`() {
        assertFalse(PlaybackVideoCoordinator.isVideoSupported(null))
        assertFalse(PlaybackVideoCoordinator.isVideoSupported(song("https://example.com/audio.mp3", album = "Other")))
    }
}
