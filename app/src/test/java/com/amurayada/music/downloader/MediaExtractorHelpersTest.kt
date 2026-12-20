package com.amurayada.music.downloader

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaExtractorHelpersTest {

    @Test
    fun `cleanStreamUrl unescapes slashes ampersands and unicode escapes`() {
        val raw = """  https:\/\/cdn.example.com\/video.mp4?a=1&amp;b=2\u0026c=3  """
        assertEquals(
            "https://cdn.example.com/video.mp4?a=1&b=2&c=3",
            MediaExtractorHelpers.cleanStreamUrl(raw)
        )
    }

    @Test
    fun `cleanStreamUrl preserves normal urls`() {
        val url = "https://example.com/audio.m4a?token=abc123"
        assertEquals(url, MediaExtractorHelpers.cleanStreamUrl(url))
    }
}
