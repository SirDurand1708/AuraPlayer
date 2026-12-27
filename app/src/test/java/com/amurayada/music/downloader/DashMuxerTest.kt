package com.amurayada.music.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashMuxerTest {

    @Test
    fun `parseFfmpegProgressFraction computes midpoint for 2_5h video`() {
        val totalMs = 9_000_000L // 2.5 hours
        val midUs = 4_500_000_000L
        assertEquals(0.5f, DashMuxer.parseFfmpegProgressFraction("out_time_us=$midUs", totalMs))
    }

    @Test
    fun `parseFfmpegProgressFraction clamps out_time_ms at 1_0`() {
        val totalMs = 9_000_000L
        assertEquals(1.0f, DashMuxer.parseFfmpegProgressFraction("out_time_ms=9500000000", totalMs))
    }

    @Test
    fun `parseFfmpegProgressFraction returns 1_0 on progress end`() {
        assertEquals(1.0f, DashMuxer.parseFfmpegProgressFraction("progress=end", 0L))
        assertEquals(1.0f, DashMuxer.parseFfmpegProgressFraction("  progress=end  ", 120_000L))
    }

    @Test
    fun `parseFfmpegProgressFraction returns null for invalid or non-progress lines`() {
        assertNull(DashMuxer.parseFfmpegProgressFraction("out_time_us=N/A", 9_000_000L))
        assertNull(DashMuxer.parseFfmpegProgressFraction("out_time_us=-500", 9_000_000L))
        assertNull(DashMuxer.parseFfmpegProgressFraction("out_time_us=1000000", 0L))
        assertNull(DashMuxer.parseFfmpegProgressFraction("out_time_us=1000000", -10L))
        assertNull(DashMuxer.parseFfmpegProgressFraction("frame=1200", 9_000_000L))
        assertNull(DashMuxer.parseFfmpegProgressFraction("progress=continue", 9_000_000L))
    }
}
