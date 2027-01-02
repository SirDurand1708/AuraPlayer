package com.amurayada.music.ui.screens.settings

import com.amurayada.music.MainDispatcherRule
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.repository.BatchAudioDeleteResult
import com.amurayada.music.data.repository.BatchVideoDeleteResult
import com.amurayada.music.data.repository.DuplicateDeletionResult
import com.amurayada.music.data.repository.FakePreferencesRepository
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.ReleaseInfo
import com.amurayada.music.data.repository.SingleVideoDeleteResult
import com.amurayada.music.data.repository.UpdateRepository
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import com.amurayada.music.utils.VersionUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsScreenValidationTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeMediaCleanupRepository(
        private val duplicateVideos: List<DownloadItem> = emptyList(),
        private val duplicateAudios: List<Pair<Song, Long>> = emptyList(),
        private val throwOnFind: Boolean = false
    ) : MediaCleanupRepository {
        override fun observeVideoStoreChanges() = emptyFlow<Unit>()
        override fun observeAudioStoreChanges() = emptyFlow<Unit>()
        override suspend fun scanAllDeviceVideos(): List<DownloadItem> = emptyList()
        override fun getMimeTypeForUri(uriString: String): String? = null
        override fun resolveAudioUriAndName(rawPath: String): Pair<String?, String?> = null to null
        override suspend fun resolveAudioMediaStoreUri(song: Song): android.net.Uri = android.net.Uri.EMPTY
        override suspend fun deleteSingleVideo(item: DownloadItem) = SingleVideoDeleteResult.Deleted
        override suspend fun deleteBatchVideos(items: List<DownloadItem>) = BatchVideoDeleteResult.Completed(items)
        override suspend fun deleteAudioSong(song: Song) = com.amurayada.music.data.repository.AudioDeleteResult.Deleted
        override suspend fun deleteBatchAudioSongs(songs: List<Song>) = BatchAudioDeleteResult.Completed(songs)
        override suspend fun findDuplicateAudios(songs: List<Song>): List<Pair<Song, Long>> {
            if (throwOnFind) throw RuntimeException("disk error")
            return duplicateAudios
        }
        override suspend fun findDuplicateVideos(): List<DownloadItem> {
            if (throwOnFind) throw RuntimeException("disk error")
            return duplicateVideos
        }
        override suspend fun deleteDuplicateVideos(items: List<DownloadItem>) =
            DuplicateDeletionResult.DeletedDirectly(items.size, isVideo = true)
        override suspend fun deleteDuplicateAudios(songs: List<Song>) =
            DuplicateDeletionResult.DeletedDirectly(songs.size, isVideo = false)
    }

    private class FakeUpdateRepository(
        var result: Result<ReleaseInfo> = Result.failure(RuntimeException("unused"))
    ) : UpdateRepository {
        override suspend fun getLatestRelease(): Result<ReleaseInfo> = result
    }

    private fun buildVm(
        prefs: FakePreferencesRepository = FakePreferencesRepository(),
        cleanup: MediaCleanupRepository = FakeMediaCleanupRepository(),
        updates: UpdateRepository = FakeUpdateRepository(),
        cacheDir: File? = null,
        filesDir: File? = null,
        version: String = "3.8.0"
    ): SettingsViewModel = SettingsViewModel(
        preferencesRepository = prefs,
        mediaCleanupRepository = cleanup,
        updateRepository = updates,
        appCacheDir = cacheDir,
        appFilesDir = filesDir,
        currentVersion = version
    )

    @Test
    fun regression_resetPersonalization_clearsApplyBackgroundToPlayer() {
        val prefs = FakePreferencesRepository().apply {
            storedApplyBgToPlayer = true
            storedCustomBgUri = "/tmp/bg.jpg"
        }
        val vm = buildVm(prefs = prefs)

        vm.resetPersonalization()

        assertFalse(vm.applyBackgroundToPlayer.value)
        assertFalse(prefs.storedApplyBgToPlayer)
        assertNull(vm.customBackgroundImageUri.value)
    }

    @Test
    fun regression_isDarkTheme_staysSyncedWithSetThemeMode() {
        val vm = buildVm()

        vm.setThemeMode("dark")
        assertEquals(true, vm.isDarkThemeOverride.value)
        assertTrue(vm.isDarkTheme.value)

        vm.setThemeMode("light")
        assertEquals(false, vm.isDarkThemeOverride.value)
        assertFalse(vm.isDarkTheme.value)

        vm.setThemeMode("system")
        assertNull(vm.isDarkThemeOverride.value)
        assertFalse(vm.isDarkTheme.value)
    }

    @Test
    fun regression_setSleepTimer_clampsNegativeAndExcessiveValues() {
        val prefs = FakePreferencesRepository()
        val vm = buildVm(prefs = prefs)

        vm.setSleepTimer(-30)
        assertEquals(0, vm.sleepTimerMinutes.value)
        assertEquals(0, prefs.storedSleepTimerMinutes)

        vm.setSleepTimer(999)
        assertEquals(480, vm.sleepTimerMinutes.value)
        assertEquals(480, prefs.storedSleepTimerMinutes)
    }

    @Test
    fun regression_setPlayerAlbumArtScale_clampsToValidRange() {
        val vm = buildVm()

        vm.setPlayerAlbumArtScale(5.0f)
        assertEquals(1.4f, vm.playerAlbumArtScale.value, 0.001f)

        vm.setPlayerAlbumArtScale(-1.0f)
        assertEquals(0.6f, vm.playerAlbumArtScale.value, 0.001f)
    }

    @Test
    fun regression_setThemeMode_and_setPlayerBackgroundType_rejectInvalidValues() {
        val vm = buildVm()

        vm.setThemeMode("neon_invalid")
        vm.setPlayerBackgroundType("invalid_bg")

        assertEquals("system", vm.themeMode.value)
        assertEquals("auto", vm.playerBackgroundType.value)
    }

    @Test
    fun regression_setSubtitleLanguages_trimsSpacesAndSanitizesTokens() {
        val vm = buildVm()

        vm.setSubtitleLanguages("  es.*, , en.*  ")
        assertEquals("es.*,en.*", vm.subtitleLanguages.value)

        vm.setSubtitleLanguages(" , , ")
        assertEquals("es.*,en.*,.*-orig", vm.subtitleLanguages.value)
    }

    @Test
    fun regression_downloadAndInstallApk_rejectsUntrustedOrHttpUrlsBeforeCacheCheck() {
        val vm = buildVm(cacheDir = null)

        vm.downloadAndInstallApk("http://127.0.0.1/evil.apk")

        assertEquals(
            SettingsViewModel.UpdateStatus.Error("URL de actualización no válida o no confiable"),
            vm.updateStatus.value
        )
    }

    @Test
    fun regression_isTrustedUpdateDownloadUrl_enforcesHttpsAndGitHubHosts() {
        val vm = buildVm()

        assertTrue(vm.isTrustedUpdateDownloadUrl("https://github.com/SirDurand1708/AuraPlayer/releases/download/v3.8.0/app.apk"))
        assertTrue(vm.isTrustedUpdateDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/app.apk"))
        assertFalse(vm.isTrustedUpdateDownloadUrl("http://github.com/SirDurand1708/AuraPlayer/app.apk"))
        assertFalse(vm.isTrustedUpdateDownloadUrl("https://evil.com/app.apk"))
        assertFalse(vm.isTrustedUpdateDownloadUrl("https://github.com.evil.com/app.apk"))
        assertFalse(vm.isTrustedUpdateDownloadUrl("https://127.0.0.1/app.apk"))
    }

    @Test
    fun regression_consumeAutoInstallPrompt_firesOncePerApkPath() {
        val vm = buildVm()

        assertFalse(vm.consumeAutoInstallPrompt(""))
        assertTrue(vm.consumeAutoInstallPrompt("/cache/updates/v1.apk"))
        assertFalse(vm.consumeAutoInstallPrompt("/cache/updates/v1.apk"))
        assertTrue(vm.consumeAutoInstallPrompt("/cache/updates/v2.apk"))
    }

    @Test
    fun regression_findDuplicateVideos_andAudios_invokeCallbackWithEmptyOnException() = runTest {
        val vm = buildVm(cleanup = FakeMediaCleanupRepository(throwOnFind = true))

        var videoResult: List<DownloadItem>? = null
        vm.findDuplicateVideos { videoResult = it }
        assertEquals(emptyList<DownloadItem>(), videoResult)

        var audioResult: List<Pair<Song, Long>>? = null
        vm.findDuplicateAudios(emptyList()) { audioResult = it }
        assertEquals(emptyList<Pair<Song, Long>>(), audioResult)
    }

    @Test
    fun regression_nanInputs_fallbackToSafeDefaults() {
        val vm = buildVm()

        vm.setBackgroundImageOpacity(Float.NaN)
        vm.setBackgroundImageBlur(Float.NaN)
        vm.setPlayerAlbumArtScale(Float.NaN)

        assertEquals(0.35f, vm.backgroundImageOpacity.value, 0.001f)
        assertEquals(0f, vm.backgroundImageBlur.value, 0.001f)
        assertEquals(1.0f, vm.playerAlbumArtScale.value, 0.001f)
    }

    @Test
    fun contract_opacityAndBlur_areClampedWithinValidRanges() {
        val vm = buildVm()

        vm.setBackgroundImageOpacity(0.0f)
        assertEquals(0.10f, vm.backgroundImageOpacity.value, 0.001f)
        vm.setBackgroundImageOpacity(2.0f)
        assertEquals(0.90f, vm.backgroundImageOpacity.value, 0.001f)

        vm.setBackgroundImageBlur(-5f)
        assertEquals(0f, vm.backgroundImageBlur.value, 0.001f)
        vm.setBackgroundImageBlur(99f)
        assertEquals(25f, vm.backgroundImageBlur.value, 0.001f)
    }

    @Test
    fun contract_downloadPreferences_persistAndRefreshCorrectly() {
        val prefs = FakePreferencesRepository()
        val vm = buildVm(prefs = prefs)

        vm.setAutoResumeDownloads(true)
        assertTrue(vm.autoResumeDownloads.value)
        assertTrue(prefs.storedAutoResumeDownloads)

        vm.setAllowCellularDownload(true)
        assertTrue(vm.allowCellularDownload.value)
        assertTrue(prefs.storedAllowCellularDownload)

        prefs.storedAllowCellularDownload = false
        vm.refreshAllowCellularDownload()
        assertFalse(vm.allowCellularDownload.value)

        vm.setPreferH264VideoCodec(true)
        assertTrue(vm.preferH264VideoCodec.value)
        assertTrue(prefs.storedPreferH264VideoCodec)

        vm.setSponsorBlockEnabled(true)
        assertTrue(vm.sponsorBlockEnabled.value)
        assertTrue(prefs.storedSponsorBlockEnabled)

        vm.setDownloadSubtitlesEnabled(true)
        assertTrue(vm.downloadSubtitlesEnabled.value)
        assertTrue(prefs.storedDownloadSubtitlesEnabled)

        vm.setEmbedSubtitles(false)
        assertFalse(vm.embedSubtitles.value)
        assertFalse(prefs.storedEmbedSubtitles)

        vm.setSubtitleLanguages("   ")
        assertEquals("es.*,en.*,.*-orig", vm.subtitleLanguages.value)
        assertEquals("es.*,en.*,.*-orig", prefs.storedSubtitleLanguages)
    }

    @Test
    fun contract_contentAndAppearancePreferences_persistCorrectly() {
        val prefs = FakePreferencesRepository()
        val vm = buildVm(prefs = prefs)

        vm.setDynamicColors(false)
        assertFalse(vm.useDynamicColors.value)
        assertFalse(prefs.storedDynamicColors)

        vm.setAmoledMode(true)
        assertTrue(vm.isAmoledMode.value)
        assertTrue(prefs.storedAmoledMode)

        vm.setOnlineMode(true)
        assertTrue(vm.onlineMode.value)
        assertTrue(prefs.storedOnlineMode)

        vm.setApplyBackgroundToPlayer(true)
        assertTrue(vm.applyBackgroundToPlayer.value)
        assertTrue(prefs.storedApplyBgToPlayer)

        vm.setCanvasEnabled(true)
        assertTrue(vm.isCanvasEnabled.value)
        assertTrue(prefs.storedIsCanvasEnabled)

        vm.setCustomPrimaryColor(0x123456)
        assertEquals(0x123456, vm.customPrimaryColor.value)
        assertEquals(0x123456, prefs.storedCustomPrimaryColor)

        vm.setCustomBackgroundImage("/files/custom_bg_1.jpg")
        assertEquals("/files/custom_bg_1.jpg", vm.customBackgroundImageUri.value)
        assertEquals("/files/custom_bg_1.jpg", prefs.storedCustomBgUri)

        vm.setPlayerBackgroundColor(0x654321)
        assertEquals(0x654321, vm.playerBackgroundColor.value)
        assertEquals(0x654321, prefs.storedPlayerBgColor)
    }

    @Test
    fun contract_resetPersonalization_deletesCustomBgFilesOnly() {
        val bgFile = tempFolder.newFile("custom_bg_123.jpg")
        bgFile.writeText("img")
        val otherFile = tempFolder.newFile("other_file.jpg")
        otherFile.writeText("keep")

        val vm = buildVm(filesDir = tempFolder.root)
        vm.resetPersonalization()

        val deadline = System.currentTimeMillis() + 2_000L
        while (bgFile.exists() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L)
        }

        assertFalse(bgFile.exists())
        assertTrue(otherFile.exists())
        assertNull(vm.customBackgroundImageUri.value)
    }

    @Test
    fun contract_checkForUpdates_handlesFailureErrorState() = runTest {
        val updates = FakeUpdateRepository(Result.failure(RuntimeException("Sin conexión")))
        val vm = buildVm(updates = updates)

        vm.checkForUpdates()

        assertEquals(SettingsViewModel.UpdateStatus.Error("Sin conexión"), vm.updateStatus.value)
    }

    @Test
    fun contract_findDuplicateVideos_and_findDuplicateAudios_deliverResults() = runTest {
        val dupVideo = DownloadItem(
            id = "local_video_1",
            url = "/storage/a.mp4",
            title = "Dup Video",
            format = MediaFormat.MP4_1080
        )
        val dupSong = Song(1L, "Dup Song", "Artist", "Album", 120_000L, null, "/music/a.mp3", 0L, 1L)
        val cleanup = FakeMediaCleanupRepository(
            duplicateVideos = listOf(dupVideo),
            duplicateAudios = listOf(dupSong to 1_024L)
        )
        val vm = buildVm(cleanup = cleanup)

        var videoResult: List<DownloadItem>? = null
        vm.findDuplicateVideos { videoResult = it }
        assertEquals(listOf(dupVideo), videoResult)

        var audioResult: List<Pair<Song, Long>>? = null
        vm.findDuplicateAudios(listOf(dupSong)) { audioResult = it }
        assertEquals(listOf(dupSong to 1_024L), audioResult)
    }

    @Test
    fun contract_versionUtils_isRemoteNewer_handlesVPrefixAndEquality() {
        assertTrue(VersionUtils.isRemoteNewer("v3.8.0", "3.7.1"))
        assertFalse(VersionUtils.isRemoteNewer("3.8.0", "3.8.0"))
        assertFalse(VersionUtils.isRemoteNewer("3.7.1", "3.8.0"))
    }
}
