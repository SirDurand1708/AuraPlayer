package com.amurayada.music.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchJsonHelpersTest {

    @Test
    fun `forceHighResThumbnail upgrades youtube default thumbnails`() {
        assertEquals(
            "https://i.ytimg.com/vi/abc123/maxresdefault.jpg",
            SearchJsonHelpers.forceHighResThumbnail("https://i.ytimg.com/vi/abc123/hqdefault.jpg")
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc123/maxresdefault.jpg",
            SearchJsonHelpers.forceHighResThumbnail("https://i.ytimg.com/vi/abc123/mqdefault.jpg")
        )
    }

    @Test
    fun `forceHighResThumbnail upgrades googleusercontent size parameters`() {
        assertEquals(
            "https://lh3.googleusercontent.com/img=w540-h540",
            SearchJsonHelpers.forceHighResThumbnail("https://lh3.googleusercontent.com/img=w120-h120")
        )
        assertEquals(
            "https://lh3.googleusercontent.com/s540/cover.jpg",
            SearchJsonHelpers.forceHighResThumbnail("https://lh3.googleusercontent.com/s120/cover.jpg")
        )
    }

    @Test
    fun `forceHighResThumbnail handles null gracefully`() {
        assertEquals("", SearchJsonHelpers.forceHighResThumbnail(null))
    }

    @Test
    fun `parseDuration parses mm_ss hh_mm_ss and invalid strings`() {
        assertEquals(215_000L, SearchJsonHelpers.parseDuration("3:35"))
        assertEquals(3_661_000L, SearchJsonHelpers.parseDuration("1:01:01"))
        assertEquals(0L, SearchJsonHelpers.parseDuration("invalid"))
        assertEquals(0L, SearchJsonHelpers.parseDuration("42"))
    }
}
