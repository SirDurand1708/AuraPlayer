package com.amurayada.music.ui.screens.downloads

import com.amurayada.music.domain.usecase.FilterMissingPlaylistUrlsUseCase
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.downloader.formatClipTimestamp
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.ui.components.parseDurationTextToMs
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.amurayada.music.utils.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsScreenValidationTest {

    @Test
    fun `parseDurationTextToMs handles empty invalid mm_ss hh_mm_ss and negative inputs`() {
        assertEquals(0L, parseDurationTextToMs(""))
        assertEquals(0L, parseDurationTextToMs("   "))
        assertEquals(0L, parseDurationTextToMs("0:00"))
        assertEquals(225_000L, parseDurationTextToMs("03:45"))
        assertEquals(3_723_000L, parseDurationTextToMs("1:02:03"))
        assertEquals(45_296_000L, parseDurationTextToMs("12:34:56"))
        assertEquals(0L, parseDurationTextToMs("-1:00"))
        assertEquals(0L, parseDurationTextToMs("invalid"))
        assertEquals(0L, parseDurationTextToMs("45"))
    }

    @Test
    fun `VideoClipRange and formatClipTimestamp enforce bounds and format hours`() {
        assertTrue(VideoClipRange(0L, 10L).isValid(totalDurationSec = 60L))
        assertTrue(VideoClipRange(10L, 60L).isValid(totalDurationSec = 60L))
        assertFalse(VideoClipRange(-1L, 10L).isValid())
        assertFalse(VideoClipRange(10L, 10L).isValid())
        assertFalse(VideoClipRange(20L, 10L).isValid())
        assertFalse(VideoClipRange(0L, 61L).isValid(totalDurationSec = 60L))

        assertEquals("*15-125", VideoClipRange(15L, 125L).toYtDlpSectionArg())
        assertEquals("[00-15_02-05]", VideoClipRange(15L, 125L).toFilenameSuffix())
        assertEquals("[1-00-00_2-05-09]", VideoClipRange(3600L, 7509L).toFilenameSuffix())

        assertEquals("00:00", formatClipTimestamp(-5L))
        assertEquals("00:09", formatClipTimestamp(9L))
        assertEquals("59:59", formatClipTimestamp(3599L))
        assertEquals("1:00:00", formatClipTimestamp(3600L))
        assertEquals("12:34:56", formatClipTimestamp(45296L))
    }

    @Test
    fun `FilterMissingPlaylistUrlsUseCase deduplicates tracked urls skips active and respects flag`() {
        val useCase = FilterMissingPlaylistUrlsUseCase(normalizeUrl = UrlUtils::normalizeMediaUrl)

        val candidates = listOf(
            "  ",
            "https://www.youtube.com/watch?v=aaa&list=PL1&index=1&si=track1",
            "https://www.youtube.com/watch?v=aaa&t=42",
            "https://www.youtube.com/watch?v=bbb&list=PL1&index=2",
            "https://www.youtube.com/watch?v=ccc&list=PL1&index=3"
        )
        val alreadyDownloaded = setOf(
            UrlUtils.normalizeMediaUrl("https://www.youtube.com/watch?v=aaa")
        )
        val currentlyActive = setOf(
            UrlUtils.normalizeMediaUrl("https://www.youtube.com/watch?v=bbb&si=abc")
        )

        val filtered = useCase(
            candidateUrls = candidates,
            alreadyDownloadedNormalized = alreadyDownloaded,
            currentlyActiveNormalized = currentlyActive,
            skipDuplicates = true
        )
        assertEquals(listOf("https://www.youtube.com/watch?v=ccc&list=PL1&index=3"), filtered.urlsToEnqueue)
        assertEquals(3, filtered.skippedCount)

        val unfiltered = useCase(
            candidateUrls = candidates,
            alreadyDownloadedNormalized = alreadyDownloaded,
            currentlyActiveNormalized = currentlyActive,
            skipDuplicates = false
        )
        assertEquals(4, unfiltered.urlsToEnqueue.size)
        assertEquals(0, unfiltered.skippedCount)
    }

    @Test
    fun `MediaFormat fromKey and metadata stay consistent across all 6 formats`() {
        assertEquals(6, MediaFormat.entries.size)

        assertEquals(MediaFormat.MP3_320, MediaFormat.fromKey("mp3"))
        assertEquals(MediaFormat.MP3_320, MediaFormat.fromKey("MP3_320"))
        assertEquals(MediaFormat.M4A, MediaFormat.fromKey("m4a"))
        assertEquals(MediaFormat.MP4_MAX, MediaFormat.fromKey("4k"))
        assertEquals(MediaFormat.MP4_MAX, MediaFormat.fromKey("best"))
        assertEquals(MediaFormat.MP4_1080, MediaFormat.fromKey("1080p"))
        assertEquals(MediaFormat.MP4_720, MediaFormat.fromKey("hd"))
        assertEquals(MediaFormat.MP4_480, MediaFormat.fromKey("480p"))
        assertEquals(MediaFormat.M4A, MediaFormat.fromKey("unknown_key"))

        assertTrue(MediaFormat.MP3_320.isAudio)
        assertEquals("mp3", MediaFormat.MP3_320.extension)
        assertEquals("audio/mpeg", MediaFormat.MP3_320.mimeType)

        assertTrue(MediaFormat.M4A.isAudio)
        assertEquals("m4a", MediaFormat.M4A.extension)
        assertEquals("audio/mp4", MediaFormat.M4A.mimeType)

        listOf(MediaFormat.MP4_MAX, MediaFormat.MP4_1080, MediaFormat.MP4_720, MediaFormat.MP4_480).forEach { fmt ->
            assertFalse("${fmt.name} must not be audio", fmt.isAudio)
            assertEquals("mp4", fmt.extension)
            assertEquals("video/mp4", fmt.mimeType)
        }
    }

    @Test
    fun `UrlUtils CTA routing detects playlists normalizes watch urls and extracts batch`() {
        assertTrue(UrlUtils.isDirectPlaylistUrl("https://www.youtube.com/playlist?list=PL999"))
        assertTrue(UrlUtils.isDirectPlaylistUrl("https://music.youtube.com/playlist?list=OLAK5uy"))
        assertFalse(UrlUtils.isDirectPlaylistUrl("https://www.youtube.com/watch?v=xyz&list=PL999"))

        assertTrue(UrlUtils.isHybridPlaylistUrl("https://www.youtube.com/watch?v=xyz&list=PL999"))
        assertTrue(UrlUtils.isHybridPlaylistUrl("https://youtu.be/xyz?list=PL999"))
        assertFalse(UrlUtils.isHybridPlaylistUrl("https://www.youtube.com/watch?v=xyz&list=RDxyz"))
        assertFalse(UrlUtils.isHybridPlaylistUrl("https://www.youtube.com/playlist?list=PL999"))

        assertEquals(
            "https://www.youtube.com/watch?v=xyz",
            UrlUtils.normalizeMediaUrl("https://www.youtube.com/watch?v=xyz&list=PL999&index=4&t=90&pp=abc&start_radio=1")
        )

        val multi = "https://www.youtube.com/watch?v=111, https://youtu.be/222) https://www.youtube.com/watch?v=111;"
        assertEquals(
            listOf("https://www.youtube.com/watch?v=111", "https://youtu.be/222"),
            UrlUtils.extractAllUrlsFromText(multi)
        )
        assertNull(UrlUtils.extractUrlFromText("sin enlace aqui"))
    }

    @Test
    fun `SafeHttpUrlValidator guards clipboard candidates against local and private urls`() {
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://192.168.1.1/video"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://localhost:8080/a"))
        assertTrue(SafeHttpUrlValidator.isSafeHttpUrl("https://youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun `detectPlatformName avoids false positives on domains containing x_com`() {
        assertNull(UrlUtils.detectPlatformName("https://dropbox.com/file"))
        assertNull(UrlUtils.detectPlatformName("https://netflix.com/watch"))
        assertNull(UrlUtils.detectPlatformName("https://max.com/show"))
        assertEquals("X", UrlUtils.detectPlatformName("https://x.com/user/status/123"))
        assertEquals("X", UrlUtils.detectPlatformName("https://mobile.x.com/user/status/123"))
        assertEquals("YT Music", UrlUtils.detectPlatformName("https://music.youtube.com/watch?v=abc"))
        assertEquals("YouTube", UrlUtils.detectPlatformName("https://youtu.be/abc"))
    }

    @Test
    fun `extractUrlFromText trims trailing closing paren and punctuation`() {
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            UrlUtils.extractUrlFromText("Mira este video (https://youtu.be/dQw4w9WgXcQ).")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=abc123",
            UrlUtils.extractUrlFromText("Link: https://www.youtube.com/watch?v=abc123,")
        )
    }

    @Test
    fun `isDownloadedVideoSong classifies mov and avi consistently as video`() {
        val movSong = com.amurayada.music.data.model.Song(
            id = 1L,
            title = "Clip",
            artist = "Test",
            album = "Downloads",
            duration = 10_000L,
            albumArtUri = null,
            path = "/storage/emulated/0/Movies/clip.mov",
            dateAdded = 0L
        )
        val aviSong = movSong.copy(id = 2L, path = "/storage/emulated/0/Movies/clip.avi")
        val m4aSong = movSong.copy(id = 3L, path = "/storage/emulated/0/Music/track.m4a")
        assertTrue(isDownloadedVideoSong(movSong))
        assertTrue(isDownloadedVideoSong(aviSong))
        assertFalse(isDownloadedVideoSong(m4aSong))
    }
}
