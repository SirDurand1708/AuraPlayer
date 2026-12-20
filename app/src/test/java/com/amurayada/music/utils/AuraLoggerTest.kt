package com.amurayada.music.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuraLoggerTest {

    @Test
    fun `sanitize redacts cookies bearer tokens and api keys`() {
        val raw = "Failed request: Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc SAPISID=secret123 api_key=AIzaFakeKey123"
        val sanitized = AuraLogger.sanitize(raw)

        assertFalse(sanitized.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(sanitized.contains("secret123"))
        assertFalse(sanitized.contains("AIzaFakeKey123"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun `sanitize preserves normal diagnostic text`() {
        val raw = "Download failed with HTTP 404 after 3 retries"
        val sanitized = AuraLogger.sanitize(raw)
        assertTrue(sanitized == raw)
    }
}
