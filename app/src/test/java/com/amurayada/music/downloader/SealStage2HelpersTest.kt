package com.amurayada.music.downloader

import com.amurayada.music.data.auth.SiteCookiesManager
import com.amurayada.music.ui.components.parseDurationTextToMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SealStage2HelpersTest {

    @Test
    fun videoClipRange_isValid_checksBoundsProperly() {
        assertTrue(VideoClipRange(0L, 10L).isValid())
        assertTrue(VideoClipRange(5L, 30L).isValid(totalDurationSec = 60L))
        assertTrue(VideoClipRange(0L, 60L).isValid(totalDurationSec = 60L))

        assertFalse(VideoClipRange(-1L, 10L).isValid())
        assertFalse(VideoClipRange(10L, 10L).isValid())
        assertFalse(VideoClipRange(15L, 10L).isValid())
        assertFalse(VideoClipRange(0L, 61L).isValid(totalDurationSec = 60L))
    }

    @Test
    fun videoClipRange_toYtDlpSectionArg_formatsWildcardRange() {
        assertEquals("*0-30", VideoClipRange(0L, 30L).toYtDlpSectionArg())
        assertEquals("*125-3661", VideoClipRange(125L, 3661L).toYtDlpSectionArg())
    }

    @Test
    fun videoClipRange_toFilenameSuffix_formatsSafeBracketedTimestamps() {
        assertEquals("[00-10_01-25]", VideoClipRange(10L, 85L).toFilenameSuffix())
        assertEquals("[01-00_1-02-03]", VideoClipRange(60L, 3723L).toFilenameSuffix())
    }

    @Test
    fun formatClipTimestamp_handlesNegativeSecondsMinutesAndHours() {
        assertEquals("00:00", formatClipTimestamp(-10L))
        assertEquals("00:00", formatClipTimestamp(0L))
        assertEquals("00:09", formatClipTimestamp(9L))
        assertEquals("01:05", formatClipTimestamp(65L))
        assertEquals("59:59", formatClipTimestamp(3599L))
        assertEquals("1:00:00", formatClipTimestamp(3600L))
        assertEquals("2:05:09", formatClipTimestamp(7509L))
    }

    @Test
    fun sanitizeSubtitleLangs_stripsWhitespaceAndControlCharsAndFallsBack() {
        assertEquals(
            "es.*,en.*,.*-orig",
            YtDlpRequestBuilder.sanitizeSubtitleLangs("es.*, en.*, .*-orig")
        )
        assertEquals(
            "es-MX,en",
            YtDlpRequestBuilder.sanitizeSubtitleLangs("es-MX\r\n, \t en,")
        )
        assertEquals(
            "all",
            YtDlpRequestBuilder.sanitizeSubtitleLangs("all, -live_chat")
        )
        assertEquals(
            "es.*",
            YtDlpRequestBuilder.sanitizeSubtitleLangs("es.*,--exec")
        )
        assertEquals(
            YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES,
            YtDlpRequestBuilder.sanitizeSubtitleLangs("")
        )
        assertEquals(
            YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES,
            YtDlpRequestBuilder.sanitizeSubtitleLangs("   \r\n\t , , ")
        )
        assertEquals(
            YtDlpRequestBuilder.DEFAULT_SUBTITLE_LANGUAGES,
            YtDlpRequestBuilder.sanitizeSubtitleLangs("--exec")
        )
    }

    @Test
    fun formatNetscapeCookieLine_formatsNormalizedDomainAndSanitizesControls() {
        val line = SiteCookiesManager.formatNetscapeCookieLine(
            domain = "instagram.com",
            name = "sessionid",
            value = "abc123",
            expiryEpochSec = 1893456000L
        )
        assertEquals(".instagram.com\tTRUE\t/\tTRUE\t1893456000\tsessionid\tabc123", line)

        val sanitized = SiteCookiesManager.formatNetscapeCookieLine(
            domain = ".x.com\r\n",
            name = "auth_token\t",
            value = "tok\nen\r\n",
            expiryEpochSec = 1893456000L
        )
        assertEquals(".x.com\tTRUE\t/\tTRUE\t1893456000\tauth_token\ttoken", sanitized)

        assertEquals(
            "",
            SiteCookiesManager.formatNetscapeCookieLine(
                domain = "",
                name = "sessionid",
                value = "abc",
                expiryEpochSec = 1893456000L
            )
        )
        assertEquals(
            "",
            SiteCookiesManager.formatNetscapeCookieLine(
                domain = "tiktok.com",
                name = "   \t\n",
                value = "abc",
                expiryEpochSec = 1893456000L
            )
        )
    }

    @Test
    fun parseDurationTextToMs_parsesMmSsAndHhMmSsSafely() {
        assertEquals(0L, parseDurationTextToMs(""))
        assertEquals(0L, parseDurationTextToMs("   "))
        assertEquals(0L, parseDurationTextToMs("invalid"))
        assertEquals(0L, parseDurationTextToMs("-1:20"))
        assertEquals(0L, parseDurationTextToMs("10"))
        assertEquals(185_000L, parseDurationTextToMs("03:05"))
        assertEquals(185_000L, parseDurationTextToMs("3:05"))
        assertEquals(3_723_000L, parseDurationTextToMs("1:02:03"))
    }
}
