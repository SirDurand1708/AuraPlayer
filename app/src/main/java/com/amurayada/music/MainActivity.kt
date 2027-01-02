package com.amurayada.music

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.amurayada.music.ui.dialogs.ConfirmDownloadLocationDialog
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import coil3.compose.AsyncImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavType
import com.amurayada.music.utils.findMainActivity
import com.amurayada.music.data.model.Song
import com.amurayada.music.service.HeadphoneUsageMonitor
import com.amurayada.music.service.MusicPlaybackService
import com.amurayada.music.ui.components.MiniPlayer
import com.amurayada.music.ui.navigation.Screen
import com.amurayada.music.ui.screens.album.AlbumDetailScreen
import com.amurayada.music.ui.screens.artist.ArtistDetailScreen
import com.amurayada.music.ui.screens.favorites.FavoritesScreen
import com.amurayada.music.ui.screens.history.HistoryScreen
import com.amurayada.music.ui.screens.home.HomeScreen
import com.amurayada.music.ui.screens.library.LibraryScreen
import com.amurayada.music.ui.screens.nowplaying.NowPlayingScreen
import com.amurayada.music.ui.screens.search.SearchScreen
import com.amurayada.music.ui.screens.settings.SettingsScreen
import com.amurayada.music.ui.theme.MusicTheme
import com.amurayada.music.ui.viewmodel.LibraryViewModel
import com.amurayada.music.ui.viewmodel.PlaybackViewModel
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import com.amurayada.music.ui.viewmodel.HandsFreeViewModel
import com.amurayada.music.ui.viewmodel.SearchViewModel
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.amurayada.music.ui.screens.handsfree.HandsFreeScreen
import com.amurayada.music.ui.viewmodel.VideosViewModel
import com.amurayada.music.ui.screens.videos.VideosScreen
import com.amurayada.music.ui.screens.videos.VideoPlayerScreen
import com.amurayada.music.ui.screens.downloads.OmniVaultDownloaderScreen
import androidx.compose.ui.zIndex
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState

import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val ACTION_PLAY_DOWNLOADED = "com.omnivault.media.ACTION_PLAY_DOWNLOADED"
        const val EXTRA_MEDIA_PATH = "extra_media_path"
        const val EXTRA_MEDIA_URI = "extra_media_uri"
        const val EXTRA_MEDIA_TITLE = "extra_media_title"
        const val EXTRA_MEDIA_IS_VIDEO = "extra_media_is_video"
    }
    
    private val libraryViewModel: LibraryViewModel by viewModels()
    private val playbackViewModel: PlaybackViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val playlistViewModel: com.amurayada.music.ui.viewmodel.PlaylistViewModel by viewModels()
    private val handsFreeViewModel: HandsFreeViewModel by viewModels()
    private val searchViewModel: SearchViewModel by viewModels()
    val downloadViewModel: DownloadViewModel by viewModels()
    val videosViewModel: VideosViewModel by viewModels()
    private var pendingSharedDownloadsNav by mutableStateOf(false)
    private var pendingVideoToPlay by mutableStateOf<Pair<String, String>?>(null)
    
    private var pendingAlbumUpdate: Triple<Long, String, String>? = null
    private var pendingAlbumArt: android.net.Uri? = null

    private val albumPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        com.amurayada.music.utils.AuraLogger.d(
            "MainActivity",
            "albumPermissionLauncher: resultCode=${result.resultCode}"
        )
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            pendingAlbumUpdate?.let { (albumId, title, artist) ->
                lifecycleScope.launch {
                    try {
                        val updateResult = libraryViewModel.performUpdateAlbum(albumId, title, artist, "", pendingAlbumArt)
                        if (updateResult.isSuccess) {
                            android.widget.Toast.makeText(this@MainActivity, "Álbum actualizado", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            val exception = updateResult.exceptionOrNull()
                            android.widget.Toast.makeText(this@MainActivity, "No se pudo actualizar: ${exception?.message}", android.widget.Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        com.amurayada.music.utils.AuraLogger.e("MainActivity", "Error retrying album update", e)
                        android.widget.Toast.makeText(this@MainActivity, "Error al reintentar: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                    } finally {
                        pendingAlbumUpdate = null
                        pendingAlbumArt = null
                    }
                }
            }
        } else {
            pendingAlbumUpdate = null
            pendingAlbumArt = null
        }
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        com.amurayada.music.utils.AuraLogger.d(
            "MainActivity",
            "mediaPermissionLauncher: resultCode=${result.resultCode}"
        )
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val retriedTagEdit = libraryViewModel.retryPendingTagEdit(this)
            val startedAsyncDelete = libraryViewModel.completePendingDeleteIfAny()
            if (!retriedTagEdit && !startedAsyncDelete) {
                libraryViewModel.loadLibrary()
            }
        } else {
            libraryViewModel.clearPendingPermissionActions()
        }
    }

    private val volumeHudVisible = mutableStateOf(false)
    private val volumeHudPercent = mutableIntStateOf(100)
    private val volumeHudTick = mutableLongStateOf(0L)

    private fun readTotalVolumePercent(): Int {
        val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return 100
        val currentVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val systemPct = ((currentVol * 100f) / maxVol).let { kotlin.math.round(it).toInt() }.coerceIn(0, 100)
        val boost = com.amurayada.music.utils.AudioEffectsManager.volumeBoost.value
        return if (currentVol >= maxVol && boost > 100) boost else systemPct
    }

    private fun applyTotalVolumePercent(targetPct: Int) {
        val clamped = targetPct.coerceIn(0, 300)
        val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        val activePlayer = com.amurayada.music.service.MusicPlaybackService.instance?.getPlayer()
        if (am != null) {
            val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            if (clamped <= 100) {
                val targetStream = kotlin.math.round((clamped / 100f) * maxVol).toInt().coerceIn(0, maxVol)
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, targetStream, 0)
                com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(100, this, activePlayer)
            } else {
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, maxVol, 0)
                com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(clamped, this, activePlayer)
            }
        }
        volumeHudPercent.intValue = clamped
        volumeHudVisible.value = true
        volumeHudTick.longValue = System.currentTimeMillis()
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            if (am != null && am.mode == android.media.AudioManager.MODE_NORMAL) {
                val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val currentVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                val boost = com.amurayada.music.utils.AudioEffectsManager.volumeBoost.value
                val activePlayer = com.amurayada.music.service.MusicPlaybackService.instance?.getPlayer()

                if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                    if (currentVol < maxVol) {
                        am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, 0)
                        if (boost != 100) {
                            com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(100, this, activePlayer)
                        }
                    } else {
                        val nextBoost = when {
                            boost < 200 -> 200
                            boost < 300 -> 300
                            else -> 300
                        }
                        com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(nextBoost, this, activePlayer)
                    }
                } else {
                    when {
                        boost > 200 -> com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(200, this, activePlayer)
                        boost > 100 -> com.amurayada.music.utils.AudioEffectsManager.setVolumeBoost(100, this, activePlayer)
                        else -> am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_LOWER, 0)
                    }
                }
                volumeHudPercent.intValue = readTotalVolumePercent()
                volumeHudVisible.value = true
                volumeHudTick.longValue = System.currentTimeMillis()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    @OptIn(ExperimentalPermissionsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Aplicar modo inmersivo de pantalla completa
        try {
            com.amurayada.music.utils.NotificationHelper.createNotificationChannels(this)
        } catch (_: Exception) {}
        setupFullScreen()
        if (savedInstanceState != null) {
            pendingSharedDownloadsNav = savedInstanceState.getBoolean("pending_shared_downloads_nav", false)
            val savedVideoPath = savedInstanceState.getString("pending_video_path")
            if (!savedVideoPath.isNullOrBlank()) {
                val savedVideoTitle = savedInstanceState.getString("pending_video_title").orEmpty()
                pendingVideoToPlay = savedVideoPath to savedVideoTitle
            }
            val hasAlbumId = savedInstanceState.containsKey("pending_album_id")
            if (hasAlbumId) {
                val aid = savedInstanceState.getLong("pending_album_id")
                val atitle = savedInstanceState.getString("pending_album_title") ?: ""
                val aartist = savedInstanceState.getString("pending_album_artist") ?: ""
                pendingAlbumUpdate = Triple(aid, atitle, aartist)
                pendingAlbumArt = savedInstanceState.getString("pending_album_art")?.let { android.net.Uri.parse(it) }
            }
        } else {
            handleSharedIntent(intent)
        }

        libraryViewModel.permissionEvent.observe(this) { request ->
            if (request != null) {
                try {
                    mediaPermissionLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                } catch (e: Exception) {
                    com.amurayada.music.utils.AuraLogger.e("MainActivity", "Error launching permission IntentSender", e)
                    libraryViewModel.clearPendingPermissionActions()
                } finally {
                    libraryViewModel.clearPermissionEvent()
                }
            }
        }
        
        setContent {
            val themeOverride by settingsViewModel.isDarkThemeOverride.collectAsState()
            val useDynamicColors by settingsViewModel.useDynamicColors.collectAsState()
            val isAmoledMode by settingsViewModel.isAmoledMode.collectAsState()
            val customPrimaryColor by settingsViewModel.customPrimaryColor.collectAsState()
            val customBgUri by settingsViewModel.customBackgroundImageUri.collectAsState()
            val context = androidx.compose.ui.platform.LocalContext.current
            
            // Si themeOverride es null, usar el tema del sistema
            val isDarkTheme = themeOverride ?: isSystemInDarkTheme()

            // Observar Eventos de UI del ViewModel (Toasts, etc.)
            LaunchedEffect(playbackViewModel) {
                playbackViewModel.uiEvents.collect { event ->
                    when (event) {
                        is PlaybackViewModel.UiEvent.ShowToast -> {
                            android.widget.Toast.makeText(context, event.message, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            
            MusicTheme(
                darkTheme = isDarkTheme,
                dynamicColor = useDynamicColors,
                amoledMode = isAmoledMode,
                customPrimaryColor = customPrimaryColor,
                isCustomBackground = customBgUri != null
            ) {
                val coreAudioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                val permissionsToRequest = remember {
                    buildList {
                        add(coreAudioPermission)
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.READ_MEDIA_VIDEO)
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            add(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    }
                }
                
                val permissionsState = rememberMultiplePermissionsState(permissionsToRequest)
                val coreAudioGranted = permissionsState.permissions
                    .firstOrNull { it.permission == coreAudioPermission }
                    ?.status?.isGranted == true
                
                if (coreAudioGranted) {
                    LaunchedEffect(coreAudioGranted) {
                        val intent = Intent(this@MainActivity, MusicPlaybackService::class.java)

                        try {
                            startService(intent)
                        } catch (_: Exception) {
                            // En Android 12+ si la Activity aún está transicionando a background, MediaController vinculará el servicio al reproducir
                        }
                        if (libraryViewModel.songs.isEmpty()) {
                            libraryViewModel.loadLibrary()
                        }
                    }
                    
                    MusicPlayerApp(
                        libraryViewModel = libraryViewModel,
                        playbackViewModel = playbackViewModel,
                        settingsViewModel = settingsViewModel,
                        playlistViewModel = playlistViewModel,
                        handsFreeViewModel = handsFreeViewModel,
                        searchViewModel = searchViewModel,
                        downloadViewModel = downloadViewModel,
                        videosViewModel = videosViewModel,
                        pendingNavigateToDownloads = pendingSharedDownloadsNav,
                        onConsumedNavigateToDownloads = { pendingSharedDownloadsNav = false },
                        pendingVideoToPlay = pendingVideoToPlay,
                        onConsumedPendingVideo = { pendingVideoToPlay = null },
                        onRequestPermission = { albumId, title, artist, imageUri, intentSender ->
                            com.amurayada.music.utils.AuraLogger.d("MainActivity", "onRequestPermission: saving pending update for album $albumId")
                            pendingAlbumUpdate = Triple(albumId, title, artist)
                            pendingAlbumArt = imageUri
                            try {
                                albumPermissionLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                            } catch (e: Exception) {
                                com.amurayada.music.utils.AuraLogger.e("MainActivity", "Error launching IntentSender for album permission", e)
                            }
                        }
                    )
                } else {
                    PermissionRequestScreen(
                        onRequestPermissions = { permissionsState.launchMultiplePermissionRequest() },
                        onOpenSettings = {
                            try {
                                val settingsIntent = Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", packageName, null)
                                )
                                startActivity(settingsIntent)
                            } catch (_: Exception) {}
                        }
                    )
                }

                LaunchedEffect(volumeHudTick.longValue, volumeHudVisible.value) {
                    if (volumeHudVisible.value) {
                        kotlinx.coroutines.delay(2600L)
                        volumeHudVisible.value = false
                    }
                }

                com.amurayada.music.ui.components.VolumeBoostHud(
                    visible = volumeHudVisible.value,
                    percent = volumeHudPercent.intValue,
                    onPercentChange = { newPct -> applyTotalVolumePercent(newPct) },
                    onDismiss = { volumeHudVisible.value = false }
                )
            }
        }
    }
    
    private fun setupFullScreen() {
        // Habilitar Edge-to-Edge (Bordes Inmersivos)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    
    private var hasResumedOnce = false

    private fun hasCoreAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return androidx.core.content.ContextCompat.checkSelfPermission(
            this,
            permission
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun hasCoreVideoPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasVideo = androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_VIDEO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val hasPartial = if (Build.VERSION.SDK_INT >= 34) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else false
            hasVideo || hasPartial
        } else {
            androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    override fun onResume() {
        super.onResume()
        restoreFullScreenUI()
        if (hasResumedOnce) {
            if (hasCoreAudioPermission() && libraryViewModel.songs.isEmpty() && !libraryViewModel.isLoading) {
                libraryViewModel.loadLibrary()
            }
            if (hasCoreVideoPermission() && videosViewModel.videos.value.isEmpty() && !videosViewModel.isLoading.value) {
                videosViewModel.loadVideos()
            }
        } else {
            hasResumedOnce = true
        }
    }
    
    private fun restoreFullScreenUI() {
        // No-op: Edge-to-edge es persistente
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("pending_shared_downloads_nav", pendingSharedDownloadsNav)
        pendingVideoToPlay?.let { (vPath, vTitle) ->
            outState.putString("pending_video_path", vPath)
            outState.putString("pending_video_title", vTitle)
        }
        pendingAlbumUpdate?.let { (aid, atitle, aartist) ->
            outState.putLong("pending_album_id", aid)
            outState.putString("pending_album_title", atitle)
            outState.putString("pending_album_artist", aartist)
        }
        pendingAlbumArt?.let { outState.putString("pending_album_art", it.toString()) }
    }

    private fun handleSharedIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val forceOpen = intent.getBooleanExtra(QuickDownloadActivity.EXTRA_FORCE_OPEN_MAIN_DOWNLOADER, false)
                if (intent.type == "text/plain" || forceOpen) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                    val extracted = com.amurayada.music.utils.UrlUtils.extractUrlFromText(text)?.trim()
                    if (!extracted.isNullOrBlank()) {
                        if (com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(extracted)) {
                            downloadViewModel.abortAnalysis()
                            downloadViewModel.mediaPreview.value = null
                            downloadViewModel.clipRange.value = null
                            downloadViewModel.analyzeTimeoutMessage.value = null
                            downloadViewModel.batchUrls.value = emptyList()
                            downloadViewModel.urlInput.value = extracted
                            downloadViewModel.pendingSwitchToNewTab.value = true
                            downloadViewModel.analyzeUrl(extracted)
                            pendingSharedDownloadsNav = true
                        } else {
                            android.widget.Toast.makeText(this, "Enlace compartido no permitido o inválido", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    intent.action = null
                    intent.removeExtra(QuickDownloadActivity.EXTRA_FORCE_OPEN_MAIN_DOWNLOADER)
                }
            }
            ACTION_PLAY_DOWNLOADED -> {
                val rawPath = intent.getStringExtra(EXTRA_MEDIA_PATH).orEmpty()
                val rawUri = intent.getStringExtra(EXTRA_MEDIA_URI).orEmpty()
                val title = intent.getStringExtra(EXTRA_MEDIA_TITLE).orEmpty().ifBlank { "Archivo descargado" }
                val isVideo = intent.getBooleanExtra(EXTRA_MEDIA_IS_VIDEO, false)
                val resolvedPath = rawPath.ifBlank { rawUri }
                if (resolvedPath.isNotBlank()) {
                    if (!isVideo) {
                        val existing = libraryViewModel.songs.firstOrNull {
                            it.path == resolvedPath || it.title.equals(title, ignoreCase = true)
                        }
                        val songToPlay = existing ?: com.amurayada.music.data.model.Song(
                            id = resolvedPath.hashCode().toLong(),
                            title = title,
                            artist = "Aura Player",
                            album = "Descargas",
                            duration = 0L,
                            albumArtUri = null,
                            path = resolvedPath,
                            dateAdded = System.currentTimeMillis() / 1000L
                        )
                        playbackViewModel.playSong(songToPlay)
                    } else {
                        pendingVideoToPlay = resolvedPath to title
                    }
                }
                intent.action = null
            }
        }
    }
}

