package com.amurayada.music.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amurayada.music.BuildConfig
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.repository.DuplicateDeletionResult
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.PreferencesRepository
import com.amurayada.music.data.repository.ReleaseInfo
import com.amurayada.music.data.repository.UpdateRepository
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.amurayada.music.utils.StandardizeCandidate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * ViewModel encargado de la gestión de configuraciones globales de la aplicación,
 * persistencia de preferencias de usuario, limpieza de duplicados y actualizaciones.
 */
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val mediaCleanupRepository: MediaCleanupRepository,
    private val updateRepository: UpdateRepository,
    @Named("appCacheDir") private val appCacheDir: File?,
    @Named("appFilesDir") private val appFilesDir: File?,
    @Named("appVersion") private val currentVersion: String
) : ViewModel() {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(SafeHttpUrlValidator.safeDns)
        .addInterceptor(
            SafeHttpUrlValidator.safeRedirectInterceptor(
                maxRedirects = 6,
                blockHttpsDowngrade = true,
                allowHttp = false
            )
        )
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            if (!isTrustedUpdateDownloadUrl(req.url.toString())) {
                throw java.io.IOException("Host de actualización no confiable bloqueado")
            }
            chain.proceed(req)
        }
        .build()

    private var checkUpdatesJob: Job? = null
    private var apkDownloadJob: Job? = null
    private var lastAutoInstallPromptPath: String? = null

    // Estado persistente durante la recreación de la Activity al pedir permisos de escritura
    var pendingStandardizeChunks: List<List<StandardizeCandidate>> = emptyList()
    var totalStandardizedSoFar: Int = 0
    var isStandardizeUndoMode: Boolean = false
    private val _lastStandardizedUndoBatch = MutableStateFlow<List<StandardizeCandidate>>(emptyList())
    val lastStandardizedUndoBatch: StateFlow<List<StandardizeCandidate>> = _lastStandardizedUndoBatch.asStateFlow()

    fun setLastStandardizedUndoBatch(batch: List<StandardizeCandidate>) {
        _lastStandardizedUndoBatch.value = batch
    }

    fun appendStandardizedUndoBatch(extra: List<StandardizeCandidate>) {
        if (extra.isEmpty()) return
        _lastStandardizedUndoBatch.value = _lastStandardizedUndoBatch.value + extra
    }

    internal fun isTrustedUpdateDownloadUrl(url: String): Boolean =
        SafeHttpUrlValidator.isSafeHttpUrl(url, allowHttp = false) &&
            SafeHttpUrlValidator.hostMatches(url, "github.com", "githubusercontent.com")

    fun consumeAutoInstallPrompt(apkPath: String): Boolean {
        if (apkPath.isBlank() || lastAutoInstallPromptPath == apkPath) return false
        lastAutoInstallPromptPath = apkPath
        return true
    }

    val CURRENT_VERSION: String
        get() = currentVersion

    // --- Estados de Configuración ---

    private val _themeMode = MutableStateFlow(preferencesRepository.getThemeMode())
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _useDynamicColors = MutableStateFlow(preferencesRepository.getDynamicColors())
    val useDynamicColors: StateFlow<Boolean> = _useDynamicColors.asStateFlow()

    private val _sleepTimerMinutes = MutableStateFlow(preferencesRepository.getSleepTimerMinutes())
    val sleepTimerMinutes: StateFlow<Int> = _sleepTimerMinutes.asStateFlow()

    private val _autoResumeDownloads = MutableStateFlow(preferencesRepository.getAutoResumeDownloads())
    val autoResumeDownloads: StateFlow<Boolean> = _autoResumeDownloads.asStateFlow()

    private val _clipboardMonitorEnabled = MutableStateFlow(preferencesRepository.getClipboardMonitorEnabled())
    val clipboardMonitorEnabled: StateFlow<Boolean> = _clipboardMonitorEnabled.asStateFlow()

    private val _allowCellularDownload = MutableStateFlow(preferencesRepository.getAllowCellularDownload())
    val allowCellularDownload: StateFlow<Boolean> = _allowCellularDownload.asStateFlow()

    private val _preferH264VideoCodec = MutableStateFlow(preferencesRepository.getPreferH264VideoCodec())
    val preferH264VideoCodec: StateFlow<Boolean> = _preferH264VideoCodec.asStateFlow()

    private val _sponsorBlockEnabled = MutableStateFlow(preferencesRepository.getSponsorBlockEnabled())
    val sponsorBlockEnabled: StateFlow<Boolean> = _sponsorBlockEnabled.asStateFlow()

    private val _downloadSubtitlesEnabled = MutableStateFlow(preferencesRepository.getDownloadSubtitlesEnabled())
    val downloadSubtitlesEnabled: StateFlow<Boolean> = _downloadSubtitlesEnabled.asStateFlow()

    private val _subtitleLanguages = MutableStateFlow(preferencesRepository.getSubtitleLanguages())
    val subtitleLanguages: StateFlow<String> = _subtitleLanguages.asStateFlow()

    private val _embedSubtitles = MutableStateFlow(preferencesRepository.getEmbedSubtitles())
    val embedSubtitles: StateFlow<Boolean> = _embedSubtitles.asStateFlow()

    // --- Personalización Visual ---

    private val _customPrimaryColor = MutableStateFlow(preferencesRepository.getCustomPrimaryColor())
    val customPrimaryColor: StateFlow<Int?> = _customPrimaryColor.asStateFlow()

    private val _customBackgroundImageUri = MutableStateFlow(preferencesRepository.getCustomBackgroundImageUri())
    val customBackgroundImageUri: StateFlow<String?> = _customBackgroundImageUri.asStateFlow()

    private val _backgroundImageOpacity = MutableStateFlow(preferencesRepository.getBackgroundImageOpacity())
    val backgroundImageOpacity: StateFlow<Float> = _backgroundImageOpacity.asStateFlow()

    private val _backgroundImageBlur = MutableStateFlow(preferencesRepository.getBackgroundImageBlur())
    val backgroundImageBlur: StateFlow<Float> = _backgroundImageBlur.asStateFlow()

    private val _playerBackgroundType = MutableStateFlow(preferencesRepository.getPlayerBackgroundType())
    val playerBackgroundType: StateFlow<String> = _playerBackgroundType.asStateFlow()

    private val _playerBackgroundColor = MutableStateFlow(preferencesRepository.getPlayerBackgroundColor())
    val playerBackgroundColor: StateFlow<Int?> = _playerBackgroundColor.asStateFlow()

    private val _playerAlbumArtScale = MutableStateFlow(preferencesRepository.getPlayerAlbumArtScale())
    val playerAlbumArtScale: StateFlow<Float> = _playerAlbumArtScale.asStateFlow()

    private val _isDarkThemeOverride = MutableStateFlow<Boolean?>(
        when (_themeMode.value) {
            "dark" -> true
            "light" -> false
            else -> null
        }
    )
    val isDarkThemeOverride: StateFlow<Boolean?> = _isDarkThemeOverride.asStateFlow()

    private val _isDarkTheme = MutableStateFlow(_isDarkThemeOverride.value ?: false)
    val isDarkTheme: StateFlow<Boolean> = _isDarkTheme.asStateFlow()

    private val _isAmoledMode = MutableStateFlow(preferencesRepository.getAmoledMode())
    val isAmoledMode: StateFlow<Boolean> = _isAmoledMode.asStateFlow()

    private val _filterShortAudio = MutableStateFlow(preferencesRepository.getFilterShortAudio())
    val filterShortAudio: StateFlow<Boolean> = _filterShortAudio.asStateFlow()

    private val _onlineMode = MutableStateFlow(preferencesRepository.getOnlineMode())
    val onlineMode: StateFlow<Boolean> = _onlineMode.asStateFlow()

    private val _applyBackgroundToPlayer = MutableStateFlow(preferencesRepository.getApplyBackgroundToPlayer())
    val applyBackgroundToPlayer: StateFlow<Boolean> = _applyBackgroundToPlayer.asStateFlow()

    private val _isCanvasEnabled = MutableStateFlow(preferencesRepository.getIsCanvasEnabled())
    val isCanvasEnabled: StateFlow<Boolean> = _isCanvasEnabled.asStateFlow()

    // --- Eventos one-shot de eliminación de duplicados ---
    private val _duplicateDeletionEvents = Channel<DuplicateDeletionResult>(Channel.BUFFERED)
    val duplicateDeletionEvents = _duplicateDeletionEvents.receiveAsFlow()

    // --- Sistema de Actualizaciones ---

    sealed class UpdateStatus {
        object Idle : UpdateStatus()
        object Checking : UpdateStatus()
        data class UpdateAvailable(val release: ReleaseInfo) : UpdateStatus()
        data class Downloading(val progress: Float) : UpdateStatus()
        data class ReadyToInstall(val apkFile: File) : UpdateStatus()
        object UpToDate : UpdateStatus()
        data class Error(val message: String) : UpdateStatus()
    }

    private val _updateStatus = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val updateStatus: StateFlow<UpdateStatus> = _updateStatus.asStateFlow()

    var latestRelease: ReleaseInfo? = null
        private set

    fun checkForUpdates() {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return
        if (checkUpdatesJob?.isActive == true || apkDownloadJob?.isActive == true) return
        checkUpdatesJob = viewModelScope.launch {
            _updateStatus.value = UpdateStatus.Checking
            try {
                val result = updateRepository.getLatestRelease()
                result.onSuccess { release ->
                    latestRelease = release
                    if (isNewerVersion(CURRENT_VERSION, release.versionName)) {
                        _updateStatus.value = UpdateStatus.UpdateAvailable(release)
                    } else {
                        _updateStatus.value = UpdateStatus.UpToDate
                    }
                }.onFailure { error ->
                    _updateStatus.value = UpdateStatus.Error(error.message ?: "Error desconocido")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _updateStatus.value = UpdateStatus.Error(e.message ?: "Error desconocido")
            }
        }
    }

    fun downloadAndInstallApk(downloadUrl: String) {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return
        if (!isTrustedUpdateDownloadUrl(downloadUrl)) {
            _updateStatus.value = UpdateStatus.Error("URL de actualización no válida o no confiable")
            return
        }
        if (apkDownloadJob?.isActive == true) return
        checkUpdatesJob?.cancel()
        val cacheDir = appCacheDir ?: run {
            _updateStatus.value = UpdateStatus.Error("Directorio de caché no disponible")
            return
        }
        lastAutoInstallPromptPath = null
        apkDownloadJob = viewModelScope.launch(Dispatchers.IO) {
            val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "omnivault_update.apk")
            val tmpFile = File(updatesDir, "omnivault_update.apk.tmp")
            try {
                _updateStatus.value = UpdateStatus.Downloading(0f)
                val request = Request.Builder().url(downloadUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        _updateStatus.value = UpdateStatus.Error("Error al descargar APK (${response.code})")
                        return@launch
                    }
                    val body = response.body
                    val totalBytes = body.contentLength()
                    if (totalBytes > MAX_APK_BYTES) {
                        _updateStatus.value = UpdateStatus.Error("El APK excede el tamaño máximo permitido")
                        return@launch
                    }
                    if (tmpFile.exists()) tmpFile.delete()

                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buffer = ByteArray(65_536)
                            var bytesRead: Int
                            var downloaded = 0L
                            var lastReportedPct = -1
                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                ensureActive()
                                downloaded += bytesRead
                                if (downloaded > MAX_APK_BYTES) {
                                    throw java.io.IOException("El APK excede el tamaño máximo permitido")
                                }
                                output.write(buffer, 0, bytesRead)
                                if (totalBytes > 0) {
                                    val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    val pct = (progress * 100).toInt()
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        _updateStatus.value = UpdateStatus.Downloading(progress)
                                    }
                                } else {
                                    val approxPct = ((downloaded / 1_048_576L).toInt() * 3).coerceIn(5, 95)
                                    if (approxPct != lastReportedPct) {
                                        lastReportedPct = approxPct
                                        _updateStatus.value = UpdateStatus.Downloading(approxPct / 100f)
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (!tmpFile.exists() || tmpFile.length() <= 0L) {
                        tmpFile.delete()
                        _updateStatus.value = UpdateStatus.Error("El archivo APK descargado está vacío")
                        return@launch
                    }
                    val moved = tmpFile.renameTo(apkFile) || run {
                        if (apkFile.exists()) apkFile.delete()
                        tmpFile.renameTo(apkFile)
                    }
                    if (!moved) {
                        tmpFile.delete()
                        _updateStatus.value = UpdateStatus.Error("No se pudo guardar el APK descargado")
                        return@launch
                    }
                    _updateStatus.value = UpdateStatus.ReadyToInstall(apkFile)
                }
            } catch (ce: CancellationException) {
                if (tmpFile.exists()) tmpFile.delete()
                throw ce
            } catch (e: Exception) {
                if (tmpFile.exists()) tmpFile.delete()
                _updateStatus.value = UpdateStatus.Error(e.localizedMessage ?: "Error al descargar la actualización")
            }
        }
    }

    fun installApk(context: Context, apkFile: File) {
        com.amurayada.music.utils.UpdateManager.installApk(context, apkFile)
    }

    private fun isNewerVersion(current: String, latest: String): Boolean =
        com.amurayada.music.utils.VersionUtils.isRemoteNewer(latest, current)

    // --- Métodos de Setter con Persistencia ---

    fun setThemeMode(mode: String) {
        val normalized = when (mode.trim().lowercase()) {
            "dark" -> "dark"
            "light" -> "light"
            else -> "system"
        }
        _themeMode.value = normalized
        val override = when (normalized) {
            "dark" -> true
            "light" -> false
            else -> null
        }
        _isDarkThemeOverride.value = override
        _isDarkTheme.value = override ?: false
        preferencesRepository.setThemeMode(normalized)
    }

    fun setDynamicColors(enabled: Boolean) {
        _useDynamicColors.value = enabled
        preferencesRepository.setDynamicColors(enabled)
    }

    fun setFilterShortAudio(enabled: Boolean) {
        _filterShortAudio.value = enabled
        preferencesRepository.setFilterShortAudio(enabled)
    }

    fun setSleepTimer(minutes: Int) {
        val clamped = minutes.coerceIn(0, 480)
        _sleepTimerMinutes.value = clamped
        preferencesRepository.setSleepTimerMinutes(clamped)
    }

    fun setCustomPrimaryColor(color: Int?) {
        _customPrimaryColor.value = color
        preferencesRepository.setCustomPrimaryColor(color)
    }

    fun setCustomBackgroundImage(uri: String?) {
        _customBackgroundImageUri.value = uri
        preferencesRepository.setCustomBackgroundImageUri(uri)
    }

    fun setBackgroundImageOpacity(opacity: Float) {
        val safe = if (opacity.isFinite()) opacity else 0.35f
        val clamped = safe.coerceIn(0.10f, 0.90f)
        _backgroundImageOpacity.value = clamped
        preferencesRepository.setBackgroundImageOpacity(clamped)
    }

    fun setBackgroundImageBlur(blurDp: Float) {
        val safe = if (blurDp.isFinite()) blurDp else 0f
        val clamped = safe.coerceIn(0f, 25f)
        _backgroundImageBlur.value = clamped
        preferencesRepository.setBackgroundImageBlur(clamped)
    }

    fun setPlayerBackgroundType(type: String) {
        val normalized = if (type.trim().equals("custom", ignoreCase = true)) "custom" else "auto"
        _playerBackgroundType.value = normalized
        preferencesRepository.setPlayerBackgroundType(normalized)
    }

    fun setPlayerBackgroundColor(color: Int) {
        _playerBackgroundColor.value = color
        preferencesRepository.setPlayerBackgroundColor(color)
    }

    fun setPlayerAlbumArtScale(scale: Float) {
        val safe = if (scale.isFinite()) scale else 1.0f
        val clamped = safe.coerceIn(0.6f, 1.4f)
        _playerAlbumArtScale.value = clamped
        preferencesRepository.setPlayerAlbumArtScale(clamped)
    }

    fun copyImageToInternalStorage(context: Context, uri: Uri): String? {
        val fileName = "custom_bg_${System.currentTimeMillis()}.jpg"
        val targetFile = File(context.filesDir, fileName)
        return try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            var totalBytes = 0L
            inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_BG_IMAGE_BYTES) {
                            throw java.io.IOException("La imagen excede el límite máximo permitido")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (!targetFile.exists() || targetFile.length() <= 0L) {
                targetFile.delete()
                return null
            }
            context.filesDir.listFiles { _, name ->
                name.startsWith("custom_bg_") && name.endsWith(".jpg") && name != fileName
            }?.forEach { it.delete() }
            targetFile.absolutePath
        } catch (e: Exception) {
            if (targetFile.exists()) targetFile.delete()
            com.amurayada.music.utils.AuraLogger.w("SettingsViewModel", e.message ?: "Error inesperado", e)
            null
        }
    }

    fun setAmoledMode(enabled: Boolean) {
        _isAmoledMode.value = enabled
        preferencesRepository.setAmoledMode(enabled)
    }

    fun setOnlineMode(enabled: Boolean) {
        _onlineMode.value = enabled
        preferencesRepository.setOnlineMode(enabled)
    }

    fun setApplyBackgroundToPlayer(enabled: Boolean) {
        _applyBackgroundToPlayer.value = enabled
        preferencesRepository.setApplyBackgroundToPlayer(enabled)
    }

    fun setCanvasEnabled(enabled: Boolean) {
        _isCanvasEnabled.value = enabled
        preferencesRepository.setIsCanvasEnabled(enabled)
    }

    fun setClipboardMonitorEnabled(enabled: Boolean) {
        _clipboardMonitorEnabled.value = enabled
        preferencesRepository.setClipboardMonitorEnabled(enabled)
    }

    fun setAllowCellularDownload(enabled: Boolean) {
        _allowCellularDownload.value = enabled
        preferencesRepository.setAllowCellularDownload(enabled)
    }

    fun refreshAllowCellularDownload() {
        _allowCellularDownload.value = preferencesRepository.getAllowCellularDownload()
    }

    fun setPreferH264VideoCodec(enabled: Boolean) {
        _preferH264VideoCodec.value = enabled
        preferencesRepository.setPreferH264VideoCodec(enabled)
    }

    fun setSponsorBlockEnabled(enabled: Boolean) {
        _sponsorBlockEnabled.value = enabled
        preferencesRepository.setSponsorBlockEnabled(enabled)
    }

    fun setDownloadSubtitlesEnabled(enabled: Boolean) {
        _downloadSubtitlesEnabled.value = enabled
        preferencesRepository.setDownloadSubtitlesEnabled(enabled)
    }

    fun setSubtitleLanguages(languages: String) {
        val value = languages
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(",")
            .ifBlank { "es.*,en.*,.*-orig" }
        _subtitleLanguages.value = value
        preferencesRepository.setSubtitleLanguages(value)
    }

    fun setEmbedSubtitles(enabled: Boolean) {
        _embedSubtitles.value = enabled
        preferencesRepository.setEmbedSubtitles(enabled)
    }

    fun findDuplicateVideos(onResult: (List<DownloadItem>) -> Unit) {
        viewModelScope.launch {
            val found = try {
                mediaCleanupRepository.findDuplicateVideos()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("SettingsViewModel", e.message ?: "Error buscando videos duplicados", e)
                emptyList()
            }
            onResult(found)
        }
    }

    fun findDuplicateAudios(songs: List<Song>, onResult: (List<Pair<Song, Long>>) -> Unit) {
        viewModelScope.launch {
            val found = try {
                mediaCleanupRepository.findDuplicateAudios(songs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                com.amurayada.music.utils.AuraLogger.w("SettingsViewModel", e.message ?: "Error buscando audios duplicados", e)
                emptyList()
            }
            onResult(found)
        }
    }

    fun deleteDuplicateVideos(items: List<DownloadItem>) {
        viewModelScope.launch {
            val result = try {
                mediaCleanupRepository.deleteDuplicateVideos(items)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DuplicateDeletionResult.Error(e.message ?: "Error al eliminar duplicados")
            }
            _duplicateDeletionEvents.send(result)
        }
    }

    fun deleteDuplicateAudios(songs: List<Song>) {
        viewModelScope.launch {
            val result = try {
                mediaCleanupRepository.deleteDuplicateAudios(songs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                DuplicateDeletionResult.Error(e.message ?: "Error al eliminar duplicados")
            }
            _duplicateDeletionEvents.send(result)
        }
    }

    fun getThemeModeDisplay(): String {
        return when (_themeMode.value) {
            "light" -> "Claro"
            "dark" -> "Oscuro"
            else -> "Sistema"
        }
    }

    fun setAutoResumeDownloads(enabled: Boolean) {
        _autoResumeDownloads.value = enabled
        preferencesRepository.setAutoResumeDownloads(enabled)
    }

    fun resetPersonalization() {
        _customPrimaryColor.value = null
        _customBackgroundImageUri.value = null
        _applyBackgroundToPlayer.value = false
        _backgroundImageOpacity.value = 0.35f
        _backgroundImageBlur.value = 0f
        _playerBackgroundType.value = "auto"
        _playerBackgroundColor.value = null
        _playerAlbumArtScale.value = 1.0f

        val dir = appFilesDir
        if (dir != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val activeName = _customBackgroundImageUri.value?.let { File(it).name }
                    dir.listFiles { _, name ->
                        name.startsWith("custom_bg_") && name.endsWith(".jpg") && name != activeName
                    }?.forEach { it.delete() }
                } catch (_: Exception) {}
            }
        }

        preferencesRepository.setCustomPrimaryColor(null)
        preferencesRepository.setCustomBackgroundImageUri(null)
        preferencesRepository.setApplyBackgroundToPlayer(false)
        preferencesRepository.setBackgroundImageOpacity(0.35f)
        preferencesRepository.setBackgroundImageBlur(0f)
        preferencesRepository.setPlayerBackgroundType("auto")
        preferencesRepository.setPlayerBackgroundColor(null)
        preferencesRepository.setPlayerAlbumArtScale(1.0f)
    }

    private companion object {
        const val MAX_APK_BYTES = 250L * 1024L * 1024L
        const val MAX_BG_IMAGE_BYTES = 20L * 1024L * 1024L
    }
}
