package com.amurayada.music.ui.screens.downloads

import com.amurayada.music.data.model.Song
import com.amurayada.music.domain.usecase.FilterMissingPlaylistUrlsUseCase
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.amurayada.music.utils.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsScreenDeepValidationTest {

    @Test
    fun `normalizeMediaUrl canonicalizes all youtube host and path variants for duplicate detection`() {
        val variants = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ",
            "https://www.youtube.com/embed/dQw4w9WgXcQ",
            "https://www.youtube.com/live/dQw4w9WgXcQ"
        )
        val normalized = variants.map { UrlUtils.normalizeMediaUrl(it) }.toSet()
        assertEquals(setOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), normalized)

        val useCase = FilterMissingPlaylistUrlsUseCase(normalizeUrl = UrlUtils::normalizeMediaUrl)
        val result = useCase(
            candidateUrls = listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            alreadyDownloadedNormalized = setOf(UrlUtils.normalizeMediaUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ")),
            currentlyActiveNormalized = emptySet(),
            skipDuplicates = true
        )
        assertTrue(result.urlsToEnqueue.isEmpty())
        assertEquals(1, result.skippedCount)
    }

    @Test
    fun `extractAllUrlsFromText preserves multi-url clipboard batches`() {
        val clipboardBatch = "https://youtu.be/aaa11111111\nhttps://youtu.be/bbb22222222\nhttps://youtu.be/ccc33333333"
        assertEquals(
            listOf(
                "https://youtu.be/aaa11111111",
                "https://youtu.be/bbb22222222",
                "https://youtu.be/ccc33333333"
            ),
            UrlUtils.extractAllUrlsFromText(clipboardBatch)
        )
    }

    @Test
    fun `isDownloadedVideoSong keeps album Video Games as audio and flags mkv webm mov avi`() {
        // Verifica la fuente única usada por DownloadViewModel, Pantalla de Descargas y MainNavGraph
        val videoGamesAlbum = Song(
            id = 10L,
            title = "Main Theme",
            artist = "Composer",
            album = "Video Games",
            duration = 120_000L,
            albumArtUri = null,
            path = "/storage/emulated/0/Music/theme.m4a",
            dateAdded = 0L
        )
        assertFalse(isDownloadedVideoSong(videoGamesAlbum))
        assertTrue(videoGamesAlbum.album.contains("Video", ignoreCase = true))

        val mkv = videoGamesAlbum.copy(id = 11L, album = "OmniVault", path = "/storage/emulated/0/Movies/clip.mkv")
        val webm = videoGamesAlbum.copy(id = 12L, album = "OmniVault", path = "/storage/emulated/0/Movies/clip.webm")
        val mov = videoGamesAlbum.copy(id = 13L, album = "OmniVault", path = "/storage/emulated/0/Movies/clip.mov")
        val avi = videoGamesAlbum.copy(id = 14L, album = "OmniVault", path = "/storage/emulated/0/Movies/clip.avi")
        val mimeVideo = videoGamesAlbum.copy(
            id = 15L,
            album = "OmniVault",
            path = "content://media/external/file/42",
            mimeType = "video/mp4"
        )

        assertTrue(isDownloadedVideoSong(mkv))
        assertTrue(isDownloadedVideoSong(webm))
        assertTrue(isDownloadedVideoSong(mov))
        assertTrue(isDownloadedVideoSong(avi))
        assertTrue(isDownloadedVideoSong(mimeVideo))
    }

    @Test
    fun `SafeHttpUrlValidator rejects extracted loopback url`() {
        val extracted = UrlUtils.extractUrlFromText("http://127.0.0.1:8080/internal")
        assertEquals("http://127.0.0.1:8080/internal", extracted)
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl(extracted))
    }

    @Test
    fun `cleanUrl strips modern instagram igsh and any utm_ tracking params`() {
        val cleaned = UrlUtils.cleanUrl(
            "https://www.instagram.com/reel/abc/?igsh=xyz123&utm_content=share&utm_term=clip&utm_source_platform=ig&utm_creative_format=reel&keep=1"
        )
        assertFalse(cleaned.contains("igsh="))
        assertFalse(cleaned.contains("utm_content="))
        assertFalse(cleaned.contains("utm_term="))
        assertFalse(cleaned.contains("utm_source_platform="))
        assertFalse(cleaned.contains("utm_creative_format="))
        assertTrue(cleaned.contains("keep=1"))
    }

    @Test
    fun `normalizeMediaUrl preserves clip fragment across all youtube variants`() {
        val full = UrlUtils.normalizeMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        val clipWatch = UrlUtils.normalizeMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123#10-40")
        val clipMusic = UrlUtils.normalizeMediaUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ#10-40")
        val clipShort = UrlUtils.normalizeMediaUrl("https://youtu.be/dQw4w9WgXcQ?si=abc#10-40")
        val clipShorts = UrlUtils.normalizeMediaUrl("https://www.youtube.com/shorts/dQw4w9WgXcQ#10-40")
        val otherClip = UrlUtils.normalizeMediaUrl("https://youtu.be/dQw4w9WgXcQ#50-90")

        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", full)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ#10-40", clipWatch)
        assertEquals(clipWatch, clipMusic)
        assertEquals(clipWatch, clipShort)
        assertEquals(clipWatch, clipShorts)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ#50-90", otherClip)
    }

    @Test
    fun `DuplicateDownloadWarning preserves explicit clipRange immutably`() {
        val clip = VideoClipRange(10L, 40L)
        val warning = DownloadViewModel.DuplicateDownloadWarning(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            format = MediaFormat.MP4_1080,
            clipRange = clip
        )
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", warning.url)
        assertEquals(MediaFormat.MP4_1080, warning.format)
        assertEquals(VideoClipRange(10L, 40L), warning.clipRange)
    }
}
