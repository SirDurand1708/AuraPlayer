package com.amurayada.music.ui.screens.videos

import com.amurayada.music.data.formatMediaDuration
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.SortOption
import com.amurayada.music.ui.viewmodel.deduplicateVideos
import com.amurayada.music.ui.viewmodel.filterAndSortVideos
import com.amurayada.music.ui.viewmodel.parseVideoDurationSeconds
import com.amurayada.music.utils.FilenameStandardizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VideosScreenValidationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun video(
        id: String,
        title: String = "Video $id",
        localFilePath: String? = "/storage/emulated/0/Download/$id.mp4",
        url: String = localFilePath ?: "https://youtu.be/$id",
        format: MediaFormat = MediaFormat.MP4_1080,
        durationFormatted: String = "01:30",
        fileSizeBytes: Long = 5_000_000L,
        timestamp: Long = 1_700_000_000_000L,
        speedText: String = "Local"
    ): DownloadItem = DownloadItem(
        id = id,
        url = url,
        title = title,
        format = format,
        localFilePath = localFilePath,
        durationFormatted = durationFormatted,
        fileSizeBytes = fileSizeBytes,
        timestamp = timestamp,
        speedText = speedText
    )

    @Test
    fun regression_hideShortClips_keepsRealVideosWithResolutionFallbackDuration() {
        val items = listOf(
            video(
                id = "omnivault_video_1",
                title = "Concierto Completo",
                localFilePath = "/storage/emulated/0/Movies/OmniVault/concierto.mp4",
                durationFormatted = "1080p"
            ),
            video(
                id = "local_video_2",
                title = "Tutorial Largo",
                localFilePath = "/storage/emulated/0/Download/tutorial.mp4",
                durationFormatted = "720p"
            ),
            video(
                id = "local_video_3",
                title = "Clip Muy Corto",
                localFilePath = "/storage/emulated/0/Download/short.mp4",
                durationFormatted = "00:03"
            )
        )

        val result = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = true,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("omnivault_video_1", "local_video_2"), result.map { it.id })
    }

    @Test
    fun regression_searchQuery_isAccentInsensitiveInSpanish() {
        val items = listOf(
            video(id = "v1", title = "Música de Águila en Español")
        )

        val byMusica = filterAndSortVideos(
            list = items,
            query = "musica",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )
        val byAguila = filterAndSortVideos(
            list = items,
            query = "aguila",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("v1"), byMusica.map { it.id })
        assertEquals(listOf("v1"), byAguila.map { it.id })
    }

    @Test
    fun regression_sortNameAsc_andDesc_areAccentInsensitiveInSpanish() {
        val items = listOf(
            video(id = "1", title = "Zorro"),
            video(id = "2", title = "Águila"),
            video(id = "3", title = "Ñandú"),
            video(id = "4", title = "Burro")
        )

        val asc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.NAME_ASC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )
        val desc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.NAME_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("Águila", "Burro", "Ñandú", "Zorro"), asc.map { it.title })
        assertEquals(listOf("Zorro", "Ñandú", "Burro", "Águila"), desc.map { it.title })
    }

    @Test
    fun regression_onlyDownloaded_and_originLabel_includePrivateAppDirOmniVaultVideos() {
        val item = video(
            id = "omnivault_video_12345",
            title = "Clip Privado",
            localFilePath = "/storage/emulated/0/Android/data/com.amurayada.music/files/Movies/clip.mp4",
            speedText = "OmniVault"
        )

        val filtered = filterAndSortVideos(
            list = listOf(item),
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = true,
            onlyCam = false
        )

        assertEquals(listOf("omnivault_video_12345"), filtered.map { it.id })
        assertEquals("Descargado", videoOriginLabel(item))
    }

    @Test
    fun regression_onlyCamera_and_originLabel_agreeOnDcimSubfolder() {
        val screenRec = video(
            id = "local_video_10",
            title = "Screen Recording",
            localFilePath = "/storage/emulated/0/DCIM/ScreenRecorder/screen.mp4"
        )
        val camVideo = video(
            id = "local_video_12",
            title = "Camera Clip",
            localFilePath = "/storage/emulated/0/DCIM/Camera/cam.mp4"
        )

        val filtered = filterAndSortVideos(
            list = listOf(screenRec, camVideo),
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = true
        )

        assertEquals(listOf("local_video_12"), filtered.map { it.id })
        assertEquals("Local", videoOriginLabel(screenRec))
        assertEquals("Cámara", videoOriginLabel(camVideo))
    }

    @Test
    fun regression_hideWhatsApp_and_originLabel_agreeOnWaFilenameOutsideWaFolder() {
        val item = video(
            id = "local_video_11",
            title = "VID-20260101-WA0001",
            localFilePath = "/storage/emulated/0/Download/VID-20260101-WA0001.mp4"
        )

        val filtered = filterAndSortVideos(
            list = listOf(item),
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = true,
            onlyDl = false,
            onlyCam = false
        )

        assertTrue(filtered.isEmpty())
        assertEquals("WhatsApp", videoOriginLabel(item))
    }

    @Test
    fun regression_standardizeTitle_stripsIllegalFilenameChars() {
        val result = FilenameStandardizer.standardizeTitle("Show: Part 1? [Official Video]")
        assertEquals("Show Part 1", result)
    }

    @Test
    fun regression_standardizeFileOnDisk_rejectsContentUri_renamesSafelyWithoutMutatingItem_andSupportsCaseOnly() {
        assertNull(FilenameStandardizer.standardizeFileOnDisk("content://media/external/video/media/42"))

        val originalVideo = tempFolder.newFile("Test Song [Official Video].mp4")
        originalVideo.writeText("video")
        val sidecarLrc = tempFolder.newFile("Test Song [Official Video].lrc")
        sidecarLrc.writeText("[00:00.00] line")
        val sidecarSrt = tempFolder.newFile("Test Song [Official Video].srt")
        sidecarSrt.writeText("1\n00:00:00,000 --> 00:00:02,000\nhello")

        val fileItem = video(
            id = "file_video_1",
            title = "Test Song [Official Video]",
            localFilePath = originalVideo.absolutePath
        )

        val result = FilenameStandardizer.standardizeFileOnDisk(fileItem.localFilePath)
        val expectedVideo = File(tempFolder.root, "Test Song.mp4")
        val expectedLrc = File(tempFolder.root, "Test Song.lrc")
        val expectedSrt = File(tempFolder.root, "Test Song.srt")

        assertNotNull(result)
        assertEquals("Test Song", result?.newTitle)
        assertEquals(expectedVideo.absolutePath, result?.newPath)
        assertTrue(expectedVideo.exists())
        assertTrue(expectedLrc.exists())
        assertTrue(expectedSrt.exists())
        // DownloadItem must remain unmutated
        assertEquals("Test Song [Official Video]", fileItem.title)
        assertEquals(originalVideo.absolutePath, fileItem.localFilePath)

        // Ensure trailing separator junk is cleaned properly
        val dashFile = tempFolder.newFile("CleanDemo - [HD].mp4")
        dashFile.writeText("data")
        val dashResult = FilenameStandardizer.standardizeFileOnDisk(dashFile.absolutePath)
        assertNotNull(dashResult)
        assertEquals("CleanDemo", dashResult?.newTitle)
        assertTrue(File(tempFolder.root, "CleanDemo.mp4").exists())
    }

    @Test
    fun regression_parseVideoDurationSeconds_rejectsInvalidBoundsAndOverflow() {
        assertNull(parseVideoDurationSeconds("00:99"))
        assertNull(parseVideoDurationSeconds("1:75:00"))
        assertNull(parseVideoDurationSeconds("9999999999999999:00"))
        assertNull(parseVideoDurationSeconds("1080p"))
        assertNull(parseVideoDurationSeconds(""))
        assertEquals(3900L, parseVideoDurationSeconds("1:05:00"))
        assertEquals(90L, parseVideoDurationSeconds("01:30"))
    }

    @Test
    fun regression_deduplicateVideos_guardsDuplicateIdsAndBlankPaths() {
        val scanned = listOf(
            video(
                id = "omnivault_video_1",
                title = "Same File",
                localFilePath = "/storage/emulated/0/Movies/OmniVault/clip.mp4",
                fileSizeBytes = 10_000_000L
            ),
            video(
                id = "omnivault_video_1",
                title = "Collision Copy",
                localFilePath = "/storage/emulated/0/Download/OmniVault/clip.mp4",
                fileSizeBytes = 12_000_000L
            ),
            video(
                id = "blank_1",
                title = "Blank Path One",
                localFilePath = "",
                fileSizeBytes = 2_000_000L
            ),
            video(
                id = "blank_2",
                title = "Blank Path Two",
                localFilePath = "",
                fileSizeBytes = 3_000_000L
            )
        )
        val merged = deduplicateVideos(dbVideos = emptyList(), scanned = scanned)
        assertEquals(listOf("omnivault_video_1", "blank_1", "blank_2"), merged.map { it.id })
    }

    @Test
    fun regression_dateSort_normalizesEpochSecondsAndMilliseconds() {
        val recentInSeconds = video(
            id = "recent_sec",
            title = "Recent 2025",
            timestamp = 1_750_000_000L
        )
        val oldInMillis = video(
            id = "old_ms",
            title = "Old 2020",
            timestamp = 1_600_000_000_000L
        )

        val sorted = filterAndSortVideos(
            list = listOf(recentInSeconds, oldInMillis),
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("recent_sec", "old_ms"), sorted.map { it.id })
    }

    @Test
    fun regression_formatMediaDuration_formatsHoursMinutesSecondsCorrectly() {
        assertEquals("1:05:00", formatMediaDuration(3_900_000L))
        assertEquals("2:30:00", formatMediaDuration(9_000_000L))
        assertEquals("01:30", formatMediaDuration(90_000L))
        assertEquals("", formatMediaDuration(0L))
    }

    @Test
    fun regression_deduplicateVideos_handlesSpanishAccents_keepsDistinctScannedVideos_andExcludesGifs() {
        val dbVideos = listOf(
            video(
                id = "db_video_1",
                title = "Canción Única",
                localFilePath = "content://media/external/video/media/99",
                fileSizeBytes = 10_000_000L
            )
        )
        val scanned = listOf(
            // Duplicate of db_video_1 with different path representation and no accents
            video(
                id = "local_video_99",
                title = "Cancion Unica",
                localFilePath = "/storage/emulated/0/Movies/OmniVault/cancion_unica.mp4",
                fileSizeBytes = 10_000_000L
            ),
            // Two distinct scanned videos in different folders with similar size (within old 4KB bucket)
            video(
                id = "local_video_101",
                title = "Clip A",
                localFilePath = "/storage/emulated/0/Movies/A/clip.mp4",
                fileSizeBytes = 5_000_100L
            ),
            video(
                id = "local_video_102",
                title = "Clip A",
                localFilePath = "/storage/emulated/0/Download/B/clip.mp4",
                fileSizeBytes = 5_000_200L
            ),
            // GIF must be excluded
            video(
                id = "local_gif_1",
                title = "Reaction",
                localFilePath = "/storage/emulated/0/Download/reaction.gif",
                fileSizeBytes = 400_000L
            )
        )

        val merged = deduplicateVideos(dbVideos = dbVideos, scanned = scanned)
        assertEquals(
            listOf("db_video_1", "local_video_101", "local_video_102"),
            merged.map { it.id }
        )
    }

    @Test
    fun contract_hideShortClips_boundaryAtFiveSeconds_blankAndLongDurationKept() {
        val items = listOf(
            video(id = "v_4s", durationFormatted = "00:04"),
            video(id = "v_5s", durationFormatted = "00:05"),
            video(id = "v_90s", durationFormatted = "01:30"),
            video(id = "v_1h", durationFormatted = "1:05:00"),
            video(id = "v_blank", durationFormatted = "")
        )

        val result = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = true,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(
            setOf("v_5s", "v_90s", "v_1h", "v_blank"),
            result.map { it.id }.toSet()
        )
    }

    @Test
    fun contract_sortBySizeAscAndDesc_ordersCorrectly() {
        val items = listOf(
            video(id = "medium", fileSizeBytes = 5_000_000L),
            video(id = "large", fileSizeBytes = 25_000_000L),
            video(id = "small", fileSizeBytes = 500_000L)
        )

        val desc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.SIZE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )
        val asc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.SIZE_ASC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("large", "medium", "small"), desc.map { it.id })
        assertEquals(listOf("small", "medium", "large"), asc.map { it.id })
    }

    @Test
    fun contract_sortByDateAscAndDesc_ordersCorrectly() {
        val items = listOf(
            video(id = "mid", timestamp = 1_700_000_000_000L),
            video(id = "newest", timestamp = 1_750_000_000_000L),
            video(id = "oldest", timestamp = 1_650_000_000_000L)
        )

        val desc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )
        val asc = filterAndSortVideos(
            list = items,
            query = "",
            sort = SortOption.DATE_ASC,
            hideShort = false,
            hideWa = false,
            onlyDl = false,
            onlyCam = false
        )

        assertEquals(listOf("newest", "mid", "oldest"), desc.map { it.id })
        assertEquals(listOf("oldest", "mid", "newest"), asc.map { it.id })
    }

    @Test
    fun contract_videoOriginLabel_baselineCategories() {
        assertEquals(
            "Descargado",
            videoOriginLabel(video(id = "db_video_1", localFilePath = "/storage/emulated/0/Download/a.mp4"))
        )
        assertEquals(
            "Descargado",
            videoOriginLabel(video(id = "local_1", localFilePath = "/storage/emulated/0/Movies/OmniVault/b.mp4"))
        )
        assertEquals(
            "Cámara",
            videoOriginLabel(video(id = "local_2", localFilePath = "/storage/emulated/0/DCIM/Camera/c.mp4"))
        )
        assertEquals(
            "WhatsApp",
            videoOriginLabel(video(id = "local_3", localFilePath = "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/d.mp4"))
        )
        assertEquals(
            "Local",
            videoOriginLabel(video(id = "local_4", localFilePath = "/storage/emulated/0/Download/e.mp4"))
        )
    }

    @Test
    fun contract_combinedFilters_downloadedAndNoWhatsAppAndQuery() {
        val items = listOf(
            video(
                id = "db_video_1",
                title = "Rock Live Set",
                localFilePath = "/storage/emulated/0/Movies/OmniVault/rock.mp4"
            ),
            video(
                id = "db_video_2",
                title = "Jazz Live Set",
                localFilePath = "/storage/emulated/0/Movies/OmniVault/jazz.mp4"
            ),
            video(
                id = "db_video_3",
                title = "Rock Clip",
                localFilePath = "/storage/emulated/0/WhatsApp/Media/WhatsApp Video/rock_wa.mp4"
            ),
            video(
                id = "local_video_4",
                title = "Rock Camera",
                localFilePath = "/storage/emulated/0/DCIM/Camera/rock_cam.mp4"
            )
        )

        val result = filterAndSortVideos(
            list = items,
            query = "rock",
            sort = SortOption.DATE_DESC,
            hideShort = false,
            hideWa = true,
            onlyDl = true,
            onlyCam = false
        )

        assertEquals(listOf("db_video_1"), result.map { it.id })
    }
}
