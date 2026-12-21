package com.amurayada.music.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class YtDlpRequestBuilderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `cleanupOrphanCacheDirs removes inactive ytdl dirs and keeps active ones`() {
        val cacheDir = tempFolder.newFolder("cache")
        val orphanCache = File(cacheDir, "ytdl_cache_dead1").apply { mkdirs() }
        val orphanInfo = File(cacheDir, "ytdl_info_dead2").apply { mkdirs() }
        val orphanCookie = File(cacheDir, "ytdl_pl_cookie_dead3").apply { mkdirs() }
        val activeCache = File(cacheDir, "ytdl_cache_live1").apply { mkdirs() }
        val unrelatedDir = File(cacheDir, "image_cache").apply { mkdirs() }

        YtDlpRequestBuilder.cleanupOrphanCacheDirs(cacheDir, setOf("live1"))

        assertFalse(orphanCache.exists())
        assertFalse(orphanInfo.exists())
        assertFalse(orphanCookie.exists())
        assertTrue(activeCache.exists())
        assertTrue(unrelatedDir.exists())
    }

    @Test
    fun `findDownloadedFile ignores temp metadata and image files and picks largest media file`() {
        val dir = tempFolder.newFolder("dl")
        File(dir, "cookies.txt").writeText("cookie=value")
        File(dir, "song.part").writeBytes(ByteArray(5000))
        File(dir, "song.ytdl").writeBytes(ByteArray(4000))
        File(dir, "cover.jpg").writeBytes(ByteArray(3000))
        File(dir, "cover.webp").writeBytes(ByteArray(3000))
        File(dir, "empty.mp3").writeBytes(ByteArray(0))
        val smallMp3 = File(dir, "clip.mp3").apply { writeBytes(ByteArray(512)) }
        val realMp3 = File(dir, "song.mp3").apply { writeBytes(ByteArray(2048)) }

        val found = YtDlpRequestBuilder.findDownloadedFile(dir)
        assertEquals(realMp3.name, found?.name)
        assertTrue(smallMp3.exists())
    }

    @Test
    fun `findDownloadedFile returns null when directory has no valid media files`() {
        val dir = tempFolder.newFolder("empty_dl")
        File(dir, "cookies.txt").writeText("cookie=value")
        File(dir, "temp.part").writeBytes(ByteArray(1024))
        assertNull(YtDlpRequestBuilder.findDownloadedFile(dir))
    }
}
