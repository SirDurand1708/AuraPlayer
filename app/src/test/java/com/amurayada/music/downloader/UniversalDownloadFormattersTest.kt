package com.amurayada.music.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalDownloadFormattersTest {

    @Test
    fun `describePreparingStage maps known yt-dlp stages to Spanish labels`() {
        assertEquals("Obteniendo información…", UniversalDownloadFormatters.describePreparingStage("[youtube] Extracting URL: https://youtu.be/abc"))
        assertEquals("Buscando mejor calidad…", UniversalDownloadFormatters.describePreparingStage("[youtube] Downloading API JSON"))
        assertEquals("Verificando enlace…", UniversalDownloadFormatters.describePreparingStage("[jsc] Solving signature challenge"))
        assertEquals("Conectando con el servidor…", UniversalDownloadFormatters.describePreparingStage("[download] Destination: song.mp3"))
        assertEquals("Reanudando descarga…", UniversalDownloadFormatters.describePreparingStage("[download] Resuming download at byte 1024"))
        assertEquals("Preparando descarga…", UniversalDownloadFormatters.describePreparingStage("Starting worker..."))
    }

    @Test
    fun `extractCleanYtDlpError strips prefixes and noisy warnings`() {
        val raw = """
            WARNING: [youtube] Your yt-dlp version is older than 90 days
            ERROR: [youtube] abc123: Video unavailable in your country
        """.trimIndent()

        val cleaned = UniversalDownloadFormatters.extractCleanYtDlpError(RuntimeException(raw))
        assertEquals("abc123: Video unavailable in your country", cleaned)
        assertFalse(cleaned.contains("WARNING"))
    }

    @Test
    fun `extractCleanYtDlpError handles blank messages`() {
        val cleaned = UniversalDownloadFormatters.extractCleanYtDlpError(RuntimeException("   "))
        assertTrue(cleaned.contains("Error en descarga"))
    }
}
