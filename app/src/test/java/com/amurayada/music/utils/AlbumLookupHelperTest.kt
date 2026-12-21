package com.amurayada.music.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumLookupHelperTest {

    @Test
    fun `cleanQueryTerm strips noisy video suffixes`() {
        assertEquals("Bohemian Rhapsody", AlbumLookupHelper.cleanQueryTerm("Bohemian Rhapsody (Official Video)"))
        assertEquals("De Musica Ligera", AlbumLookupHelper.cleanQueryTerm("De Musica Ligera [Lyrics]"))
    }

    @Test
    fun `buildQueryUrl returns null for blank title and encodes valid query`() {
        assertNull(AlbumLookupHelper.buildQueryUrl("   ", "Queen"))
        val url = AlbumLookupHelper.buildQueryUrl("Bohemian Rhapsody", "Queen")
        assertNotNull(url)
        assertTrue(url!!.contains("musicbrainz.org/ws/2/recording/"))
        assertTrue(url.contains("Queen"))
    }

    @Test
    fun `buildQueryUrl omits unknown artist`() {
        val url = AlbumLookupHelper.buildQueryUrl("Song Title", "<unknown>")
        assertNotNull(url)
        assertTrue(!url!!.contains("artist"))
    }
}
