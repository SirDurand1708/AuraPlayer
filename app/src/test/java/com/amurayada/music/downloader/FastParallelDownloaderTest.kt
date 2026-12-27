package com.amurayada.music.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FastParallelDownloaderTest {

    @Test
    fun `computeByteRanges returns empty list for non-positive content length`() {
        assertTrue(FastParallelDownloader.computeByteRanges(0L, 8).isEmpty())
        assertTrue(FastParallelDownloader.computeByteRanges(-10L, 8).isEmpty())
    }

    @Test
    fun `computeByteRanges returns single range for files smaller than min chunk size`() {
        val size = 1024L * 1024L // 1 MB < 2 MB
        val ranges = FastParallelDownloader.computeByteRanges(size, maxConnections = 8)
        assertEquals(1, ranges.size)
        assertEquals(0L, ranges[0].start)
        assertEquals(size - 1L, ranges[0].endInclusive)
    }

    @Test
    fun `computeByteRanges returns single range when maxConnections is 1 or less`() {
        val size = 20L * 1024L * 1024L
        assertEquals(1, FastParallelDownloader.computeByteRanges(size, maxConnections = 1).size)
        assertEquals(1, FastParallelDownloader.computeByteRanges(size, maxConnections = 0).size)
        assertEquals(size, FastParallelDownloader.computeByteRanges(size, maxConnections = 1)[0].length)
    }

    @Test
    fun `computeByteRanges splits exact multiple contiguously without gaps or overlaps`() {
        val size = 16L * 1024L * 1024L // 16 MB
        val ranges = FastParallelDownloader.computeByteRanges(size, maxConnections = 8)
        assertEquals(8, ranges.size)
        assertContiguousCoverage(ranges, size)
        ranges.forEach { assertEquals(2L * 1024L * 1024L, it.length) }
    }

    @Test
    fun `computeByteRanges splits large non-divisible file accurately`() {
        val size = 25L * 1024L * 1024L + 137L
        val ranges = FastParallelDownloader.computeByteRanges(size, maxConnections = 8)
        assertEquals(8, ranges.size)
        assertContiguousCoverage(ranges, size)
    }

    @Test
    fun `computeByteRanges limits chunk count based on min chunk size`() {
        val size = 5L * 1024L * 1024L // 5 MB -> max 2 chunks of >= 2 MB
        val ranges = FastParallelDownloader.computeByteRanges(size, maxConnections = 8)
        assertEquals(2, ranges.size)
        assertContiguousCoverage(ranges, size)
    }

    @Test
    fun `formatSpeedText formats bytes kilobytes and megabytes cleanly`() {
        assertEquals("Conectando directo…", FastParallelDownloader.formatSpeedText(0L))
        assertEquals("Conectando directo…", FastParallelDownloader.formatSpeedText(-50L))
        assertEquals("512 B/s", FastParallelDownloader.formatSpeedText(512L))
        assertEquals("450 KB/s", FastParallelDownloader.formatSpeedText(450L * 1024L))
        assertEquals("5.5 MB/s", FastParallelDownloader.formatSpeedText((5.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `parseTotalLengthFromContentRange extracts valid total size`() {
        assertEquals(123456L, FastParallelDownloader.parseTotalLengthFromContentRange("bytes 0-0/123456"))
        assertEquals(-1L, FastParallelDownloader.parseTotalLengthFromContentRange("bytes 0-0/*"))
        assertEquals(-1L, FastParallelDownloader.parseTotalLengthFromContentRange(null))
        assertEquals(-1L, FastParallelDownloader.parseTotalLengthFromContentRange("invalid"))
    }

    @Test
    fun `computeAdaptiveMinChunkSize scales with file size`() {
        val mb = 1024L * 1024L
        assertEquals(2L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(10L * mb))
        assertEquals(4L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(50L * mb))
        assertEquals(4L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(200L * mb))
        assertEquals(8L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(250L * mb))
        assertEquals(8L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(900L * mb))
        assertEquals(16L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(1024L * mb))
        assertEquals(16L * mb, FastParallelDownloader.computeAdaptiveMinChunkSize(4L * 1024L * mb))
    }

    @Test
    fun `computeAdaptiveChunkRanges covers multi-gigabyte file contiguously`() {
        val size = 2L * 1024L * 1024L * 1024L + 777L // > 2 GB
        val ranges = FastParallelDownloader.computeAdaptiveChunkRanges(size, maxConnections = 6)
        assertEquals(6, ranges.size)
        assertContiguousCoverage(ranges, size)
        ranges.forEach { assertTrue(it.length >= 16L * 1024L * 1024L) }
    }

    @Test
    fun `computeAdaptiveChunkRanges limits connections for medium-large files`() {
        val size = 60L * 1024L * 1024L // 60 MB -> 4 MB min chunk
        val ranges = FastParallelDownloader.computeAdaptiveChunkRanges(size, maxConnections = 6)
        assertEquals(6, ranges.size)
        assertContiguousCoverage(ranges, size)
        ranges.forEach { assertTrue(it.length >= 4L * 1024L * 1024L) }
    }

    @Test
    fun `computeRollingChunkRanges caps chunk size at 8MiB for 2_5h video`() {
        val size = 2_400_000_000L // ~2.4 GB
        val maxChunk = FastParallelDownloader.DEFAULT_ROLLING_CHUNK_SIZE_BYTES
        assertEquals(8L * 1024L * 1024L, maxChunk)
        val ranges = FastParallelDownloader.computeRollingChunkRanges(size, maxConnections = 10)
        assertTrue("Expected rolling queue > 250 chunks, got ${ranges.size}", ranges.size > 250)
        assertContiguousCoverage(ranges, size)
        ranges.forEach { assertTrue("Chunk exceeded max size: ${it.length}", it.length <= maxChunk) }
    }

    @Test
    fun `computeRollingChunkRanges keeps balanced split for smaller files`() {
        val size = 24L * 1024L * 1024L // 24 MB <= 6 * 8 MiB
        val ranges = FastParallelDownloader.computeRollingChunkRanges(size, maxConnections = 6)
        assertEquals(6, ranges.size)
        assertContiguousCoverage(ranges, size)
    }

    @Test
    fun `rollingSpeedTracker reflects recent throughput drops`() {
        val tracker = FastParallelDownloader.RollingSpeedTracker(smoothingAlpha = 0.5)
        assertEquals(0L, tracker.update(0L, 1000L))
        // 10 MB/s burst during first second
        val burst = tracker.update(10_000_000L, 2000L)
        assertEquals(10_000_000L, burst)
        // Drop to 1 MB/s during next second
        val dropped = tracker.update(11_000_000L, 3000L)
        assertTrue("Expected EMA drop below 6 MB/s, got $dropped", dropped in 5_000_000L..6_000_000L)
    }

    @Test
    fun `computeRecommendedVideoConnections scales with file size and concurrency`() {
        val mb = 1024L * 1024L
        assertEquals(4, FastParallelDownloader.computeRecommendedVideoConnections(500L * mb, activeDownloads = 2))
        assertEquals(6, FastParallelDownloader.computeRecommendedVideoConnections(20L * mb, activeDownloads = 1))
        assertEquals(8, FastParallelDownloader.computeRecommendedVideoConnections(50L * mb, activeDownloads = 1))
        assertEquals(8, FastParallelDownloader.computeRecommendedVideoConnections(199L * mb, activeDownloads = 1))
        assertEquals(10, FastParallelDownloader.computeRecommendedVideoConnections(200L * mb, activeDownloads = 1))
        assertEquals(10, FastParallelDownloader.computeRecommendedVideoConnections(3L * 1024L * mb, activeDownloads = 1))
    }

    private fun assertContiguousCoverage(ranges: List<FastParallelDownloader.ByteRange>, expectedTotal: Long) {
        assertEquals(0L, ranges.first().start)
        assertEquals(expectedTotal - 1L, ranges.last().endInclusive)
        var total = 0L
        for (i in ranges.indices) {
            val range = ranges[i]
            assertTrue("Range must have start <= endInclusive", range.start <= range.endInclusive)
            if (i > 0) {
                assertEquals(ranges[i - 1].endInclusive + 1L, range.start)
            }
            total += range.length
        }
        assertEquals(expectedTotal, total)
    }
}
