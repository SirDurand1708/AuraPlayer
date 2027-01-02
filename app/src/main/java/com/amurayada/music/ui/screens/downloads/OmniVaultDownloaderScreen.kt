package com.amurayada.music.ui.screens.downloads

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.amurayada.music.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.components.auraPressFeedback
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.downloader.UniversalDownloadState
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat

@Composable
fun OmniVaultDownloaderScreen(
    downloadViewModel: DownloadViewModel,
    onPlayMedia: (DownloadItem) -> Unit = {},
    onOpenYouTubeLogin: (clearExistingCookies: Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Elevados fuera de LazyColumn para sobrevivir al reciclaje durante scroll
    val authManager = remember { com.amurayada.music.data.auth.YouTubeAuthManager.getInstance(context) }
    val isYtLoggedIn by authManager.isLoggedInFlow.collectAsState()
    val omniPrefs = remember { context.getSharedPreferences("omnivault_prefs", Context.MODE_PRIVATE) }
    var allowCellularDownload by remember {
        mutableStateOf(omniPrefs.getBoolean("allow_cellular_download", false))
    }
    var pendingMeteredAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var errorReportTarget by remember { mutableStateOf<UniversalDownloadState?>(null) }
    var showYtSessionDialog by rememberSaveable { mutableStateOf(false) }
    var showYtPlaylistsSheet by rememberSaveable { mutableStateOf(false) }
    var showClearHistoryConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showCancelAllConfirmDialog by rememberSaveable { mutableStateOf(false) }
    val ytPlaylistsState by downloadViewModel.ytPlaylistsState.collectAsState()
    val ytPlaylistTracksState by downloadViewModel.ytPlaylistTracksState.collectAsState()
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
            } else true
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowCellularDownload = omniPrefs.getBoolean("allow_cellular_download", false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    isIgnoringBatteryOptimizations = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runWithNetworkGuard: (() -> Unit) -> Unit = { action ->
        val allowed = omniPrefs.getBoolean("allow_cellular_download", allowCellularDownload)
        if (!allowed && com.amurayada.music.ui.components.isActiveNetworkMetered(context)) {
            pendingMeteredAction = action
        } else {
            action()
        }
    }
    val urlInput by downloadViewModel.urlInput.collectAsState()
    val selectedFormat by downloadViewModel.selectedFormat.collectAsState()
    val mediaPreview by downloadViewModel.mediaPreview.collectAsState()
    val clipRange by downloadViewModel.clipRange.collectAsState()
    val isAnalyzing by downloadViewModel.isAnalyzing.collectAsState()
    val analyzeTimeoutMessage by downloadViewModel.analyzeTimeoutMessage.collectAsState()
    val universalDownloadStates by downloadViewModel.universalDownloadStates.collectAsState()
    val downloadedSongs by downloadViewModel.downloadedSongs.collectAsState()
    val batchUrls by downloadViewModel.batchUrls.collectAsState()
    val hybridPlaylistPromptUrl by downloadViewModel.hybridPlaylistPromptUrl.collectAsState()
    val playlistEntries by downloadViewModel.playlistEntries.collectAsState()
    val isExtractingPlaylist by downloadViewModel.isExtractingPlaylist.collectAsState()
    val duplicateWarning by downloadViewModel.duplicateWarning.collectAsState()
    val lastQueuedUrl by downloadViewModel.lastQueuedUrl.collectAsState()
    val batchFeedbackMessage by downloadViewModel.batchFeedbackMessage.collectAsState()
    val pendingSwitchToNewTab by downloadViewModel.pendingSwitchToNewTab.collectAsState()

    LaunchedEffect(batchFeedbackMessage) {
        batchFeedbackMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            downloadViewModel.batchFeedbackMessage.value = null
        }
    }

    val activeDownloadList = remember(universalDownloadStates) {
        universalDownloadStates.values.filter { state ->
            state.status == DownloadStatus.QUEUED ||
                state.status == DownloadStatus.FETCHING_METADATA ||
                state.status == DownloadStatus.DOWNLOADING ||
                state.status == DownloadStatus.PROCESSING
        }
    }
    val pausedDownloadList = remember(universalDownloadStates) {
        universalDownloadStates.values.filter { it.status == DownloadStatus.PAUSED }
    }
    val failedDownloadList = remember(universalDownloadStates) {
        universalDownloadStates.values.filter { it.status == DownloadStatus.ERROR }
    }

    var completedFilter by rememberSaveable { mutableIntStateOf(0) } // 0 = Todos, 1 = Audios, 2 = Videos
    var completedSearchQuery by rememberSaveable { mutableStateOf("") }

    val filteredCompletedSongs = remember(downloadedSongs, completedFilter, completedSearchQuery) {
        val query = completedSearchQuery.trim()
        downloadedSongs.filter { song ->
            val isVideo = isDownloadedVideoSong(song)

            val matchesTab = when (completedFilter) {
                1 -> !isVideo
                2 -> isVideo
                else -> true
            }
            val matchesQuery = query.isEmpty() ||
                song.title.contains(query, ignoreCase = true) ||
                song.artist.contains(query, ignoreCase = true)

            matchesTab && matchesQuery
        }
    }

    val palette = com.amurayada.music.ui.theme.LocalAuraPalette.current
    val accentColor = palette.accent
    val darkOnAccent = palette.onAccent
    val cardBg = palette.cardBg
    val borderCol = palette.border
    var selectedDownloadTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Nuevo, 1 = Completadas
    val listState = rememberLazyListState()
    LaunchedEffect(selectedDownloadTab) {
        listState.scrollToItem(0)
    }
    LaunchedEffect(pendingSwitchToNewTab) {
        if (pendingSwitchToNewTab) {
            selectedDownloadTab = 0
            downloadViewModel.pendingSwitchToNewTab.value = false
        }
    }
    var isAudioFormatTab by remember(selectedFormat) { mutableStateOf(selectedFormat.isAudio) }

    var detectedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var lastDismissedClipboardUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var clipboardTick by remember { mutableIntStateOf(0) }

    fun readClipboardUrl(): String {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                ?.coerceToText(context)?.toString()?.trim() ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    DisposableEffect(lifecycleOwner) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
            clipboardTick++
        }
        try {
            clipboard?.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {}

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                clipboardTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            try {
                clipboard?.removePrimaryClipChangedListener(clipListener)
            } catch (_: Exception) {}
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    LaunchedEffect(urlInput, lastQueuedUrl, lastDismissedClipboardUrl, clipboardTick) {
        if (urlInput.isBlank()) {
            val rawClip = readClipboardUrl()
            val extractedClip = com.amurayada.music.utils.UrlUtils.extractUrlFromText(rawClip)
            if (extractedClip != null &&
                com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(extractedClip) &&
                extractedClip != lastQueuedUrl &&
                extractedClip != lastDismissedClipboardUrl
            ) {
                detectedClipboardUrl = extractedClip
            } else {
                detectedClipboardUrl = null
            }
        } else {
            detectedClipboardUrl = null
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Cabecera sobria Estudio Compacto + Selector de pestañas plano
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.nav_downloads),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )

                    // Botón compacto Playlists YT
                    Surface(
                        color = if (isYtLoggedIn) accentColor.copy(alpha = if (palette.isDark) 0.14f else 0.12f) else cardBg,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            1.dp,
                            if (isYtLoggedIn) accentColor.copy(alpha = 0.5f) else borderCol.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .auraPressFeedback(pressedScale = 0.95f)
                            .clickable {
                                if (isYtLoggedIn) {
                                    downloadViewModel.clearYtPlaylistTracks()
                                    downloadViewModel.loadUserPlaylists()
                                    showYtPlaylistsSheet = true
                                } else {
                                    showYtSessionDialog = true
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = stringResource(R.string.downloads_yt_playlists),
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.downloads_yt_playlists),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isYtLoggedIn) accentColor else palette.textPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Selector segmentado plano: Nuevo | Completadas (N)
                val activeTabSurface = if (palette.isDark) Color(0xFF1F2735) else MaterialTheme.colorScheme.surface
                val tabTrackSurface = if (palette.isDark) cardBg else palette.chipUnselectedBg
                Surface(
                    color = tabTrackSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, borderCol.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val isNewTab = selectedDownloadTab == 0
                        val newBg by androidx.compose.animation.animateColorAsState(
                            if (isNewTab) activeTabSurface else Color.Transparent,
                            androidx.compose.animation.core.tween(160),
                            label = "new_tab_bg"
                        )
                        Surface(
                            onClick = { selectedDownloadTab = 0 },
                            shape = RoundedCornerShape(10.dp),
                            color = newBg,
                            shadowElevation = if (isNewTab && !palette.isDark) 1.dp else 0.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.downloads_tab_new),
                                fontSize = 13.5.sp,
                                fontWeight = if (isNewTab) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isNewTab) palette.textPrimary else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
                            )
                        }

                        val isCompletedTab = selectedDownloadTab == 1
                        val compBg by androidx.compose.animation.animateColorAsState(
                            if (isCompletedTab) activeTabSurface else Color.Transparent,
                            androidx.compose.animation.core.tween(160),
                            label = "comp_tab_bg"
                        )
                        Surface(
                            onClick = { selectedDownloadTab = 1 },
                            shape = RoundedCornerShape(10.dp),
                            color = compBg,
                            shadowElevation = if (isCompletedTab && !palette.isDark) 1.dp else 0.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.downloads_tab_completed, downloadedSongs.size),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.5.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                fontWeight = if (isCompletedTab) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isCompletedTab) palette.textPrimary else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        if (selectedDownloadTab == 0) {

        // Escudo Anti-Doze (Optimización de batería) — solo en flavor GitHub donde el permiso está declarado
        if (!isIgnoringBatteryOptimizations && com.amurayada.music.BuildConfig.ENABLE_SELF_UPDATER) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (palette.isDark) Color(0xFF2D2212).copy(alpha = 0.9f) else Color(0xFFFFF8E1)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFFB300).copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.BatteryAlert,
                                contentDescription = null,
                                tint = Color(0xFFFFB300),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.downloads_battery_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (palette.isDark) Color(0xFFFFE082) else Color(0xFF92400E)
                            )
                        }
                        Text(
                            text = stringResource(R.string.downloads_battery_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary.copy(alpha = 0.85f)
                        )
                        OutlinedButton(
                            onClick = {
                                try {
                                    val intent = Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, context.getString(R.string.downloads_battery_toast_hint), Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (palette.isDark) Color(0xFFFFD54F) else Color(0xFF92400E)
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (palette.isDark) Color(0xFFFFB300).copy(alpha = 0.6f) else Color(0xFFB45309).copy(alpha = 0.7f)
                            )
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.downloads_battery_allow_bg),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 2. Consola compacta: Origen del enlace + Portapapeles + Analizar
        item {
            val inputContainerBg = if (palette.isDark) {
                MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
            } else {
                palette.chipUnselectedBg
            }
            val secondaryBtnBg = if (palette.isDark) {
                Color(0xFF1F2735)
            } else {
                MaterialTheme.colorScheme.surface
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = cardBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, borderCol.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Origen del enlace",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "HTTPS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = palette.textSecondary,
                                fontSize = 10.5.sp
                            )
                        }

                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = {
                                if (downloadViewModel.urlInput.value != it) {
                                    // Invalidar preview/análisis/recorte previo para evitar descargar el enlace anterior
                                    downloadViewModel.abortAnalysis()
                                    downloadViewModel.mediaPreview.value = null
                                    downloadViewModel.analyzeTimeoutMessage.value = null
                                    downloadViewModel.clipRange.value = null
                                }
                                downloadViewModel.urlInput.value = it
                                val multi = com.amurayada.music.utils.UrlUtils.extractAllUrlsFromText(it)
                                if (multi.size > 1) {
                                    val safeMulti = multi.filter { u ->
                                        com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(u)
                                    }
                                    downloadViewModel.batchUrls.value = if (safeMulti.size > 1) safeMulti else emptyList()
                                } else if (downloadViewModel.batchUrls.value.isNotEmpty()) {
                                    downloadViewModel.batchUrls.value = emptyList()
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            placeholder = {
                                Text(
                                    stringResource(R.string.downloads_url_placeholder),
                                    fontSize = 13.5.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingIcon = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 4.dp)
                                ) {
                                    if (urlInput.isNotEmpty()) {
                                        IconButton(
                                            onClick = {
                                                downloadViewModel.abortAnalysis()
                                                downloadViewModel.urlInput.value = ""
                                                downloadViewModel.mediaPreview.value = null
                                                downloadViewModel.clipRange.value = null
                                                downloadViewModel.batchUrls.value = emptyList()
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Clear,
                                                contentDescription = stringResource(R.string.action_clear),
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            val clipText = readClipboardUrl()
                                            if (clipText.isNotBlank()) {
                                                val allUrls = com.amurayada.music.utils.UrlUtils.extractAllUrlsFromText(clipText)
                                                downloadViewModel.abortAnalysis()
                                                downloadViewModel.analyzeTimeoutMessage.value = null
                                                downloadViewModel.mediaPreview.value = null
                                                downloadViewModel.clipRange.value = null
                                                if (allUrls.size > 1) {
                                                    val safeBatch = allUrls.filter { com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(it) }
                                                    when {
                                                        safeBatch.size > 1 -> {
                                                            downloadViewModel.urlInput.value = clipText
                                                            downloadViewModel.batchUrls.value = safeBatch
                                                            detectedClipboardUrl = null
                                                        }
                                                        safeBatch.size == 1 -> {
                                                            val onlySafe = safeBatch.first()
                                                            downloadViewModel.batchUrls.value = emptyList()
                                                            downloadViewModel.urlInput.value = onlySafe
                                                            downloadViewModel.analyzeUrl(onlySafe)
                                                            detectedClipboardUrl = null
                                                        }
                                                        else -> {
                                                            downloadViewModel.batchUrls.value = emptyList()
                                                            Toast.makeText(context, "Los enlaces pegados no son URLs públicas válidas", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                } else {
                                                    val extracted = allUrls.firstOrNull() ?: com.amurayada.music.utils.UrlUtils.extractUrlFromText(clipText) ?: clipText
                                                    downloadViewModel.batchUrls.value = emptyList()
                                                    downloadViewModel.urlInput.value = extracted
                                                    downloadViewModel.analyzeUrl(extracted)
                                                    detectedClipboardUrl = null
                                                }
                                            } else {
                                                Toast.makeText(context, context.getString(R.string.downloads_clipboard_empty), Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = cardBg,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.ContentPaste,
                                                contentDescription = stringResource(R.string.action_paste),
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            singleLine = batchUrls.isEmpty(),
                            maxLines = if (batchUrls.isEmpty()) 1 else 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accentColor,
                                unfocusedBorderColor = borderCol.copy(alpha = 0.65f),
                                focusedContainerColor = inputContainerBg,
                                unfocusedContainerColor = inputContainerBg,
                                focusedTextColor = palette.textPrimary,
                                unfocusedTextColor = palette.textPrimary,
                                cursorColor = accentColor
                            )
                        )

                        val analyzeEnabled = urlInput.isNotBlank() || isAnalyzing
                        Button(
                            onClick = {
                                if (isAnalyzing) {
                                    downloadViewModel.abortAnalysis()
                                } else {
                                    downloadViewModel.analyzeUrl(urlInput)
                                }
                            },
                            enabled = analyzeEnabled,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                1.dp,
                                if (analyzeEnabled) borderCol else borderCol.copy(alpha = 0.5f)
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .auraPressFeedback(enabled = analyzeEnabled, pressedScale = 0.97f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = secondaryBtnBg,
                                contentColor = palette.textPrimary,
                                disabledContainerColor = secondaryBtnBg.copy(alpha = 0.55f),
                                disabledContentColor = palette.textSecondary.copy(alpha = 0.6f)
                            )
                        ) {
                            androidx.compose.animation.AnimatedContent(
                                targetState = isAnalyzing,
                                label = "analyze_btn_content"
                            ) { analyzing ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (analyzing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            color = accentColor,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.action_stop),
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Search,
                                            contentDescription = null,
                                            tint = if (analyzeEnabled) accentColor else palette.textSecondary.copy(alpha = 0.6f),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            stringResource(R.string.action_analyze),
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = detectedClipboardUrl != null,
                    enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
                ) {
                    detectedClipboardUrl?.let { clipUrl ->
                        val platformLabel = com.amurayada.music.utils.UrlUtils.detectPlatformName(clipUrl)
                        val bannerText = if (platformLabel != null) {
                            stringResource(R.string.downloads_clipboard_detected, platformLabel)
                        } else {
                            stringResource(R.string.downloads_clipboard_link)
                        }
                        Surface(
                            onClick = {
                                val rawFresh = readClipboardUrl()
                                val freshClip = com.amurayada.music.utils.UrlUtils.extractUrlFromText(rawFresh) ?: clipUrl
                                downloadViewModel.abortAnalysis()
                                downloadViewModel.analyzeTimeoutMessage.value = null
                                downloadViewModel.batchUrls.value = emptyList()
                                if (downloadViewModel.urlInput.value != freshClip) {
                                    downloadViewModel.mediaPreview.value = null
                                    downloadViewModel.clipRange.value = null
                                }
                                downloadViewModel.urlInput.value = freshClip
                                downloadViewModel.analyzeUrl(freshClip)
                                detectedClipboardUrl = null
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = accentColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.ContentPaste,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        lastDismissedClipboardUrl = clipUrl
                                        detectedClipboardUrl = null
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Clear,
                                        contentDescription = stringResource(R.string.action_dismiss),
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = isExtractingPlaylist) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = accentColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = accentColor,
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Extrayendo elementos de la playlist…",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = analyzeTimeoutMessage != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (palette.isDark) Color(0xFF2B2214) else Color(0xFFFFF8E1)
                        ),
                        border = BorderStroke(1.dp, Color(0xFFFFB300).copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = analyzeTimeoutMessage ?: "",
                                fontSize = 12.sp,
                                color = if (palette.isDark) Color(0xFFFFE082) else Color(0xFF92400E)
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { downloadViewModel.abortAnalysis() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(stringResource(R.string.action_abort), fontSize = 12.sp, color = palette.textSecondary)
                                }
                                Spacer(Modifier.width(6.dp))
                                TextButton(
                                    onClick = { downloadViewModel.analyzeUrl(urlInput) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(stringResource(R.string.action_retry), fontSize = 12.sp, color = accentColor, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        newDownloadPreviewAndControls(
            context = context,
            palette = palette,
            cardBg = cardBg,
            borderCol = borderCol,
            accentColor = accentColor,
            darkOnAccent = darkOnAccent,
            downloadViewModel = downloadViewModel,
            mediaPreview = mediaPreview,
            clipRange = clipRange,
            onClipRangeChange = { downloadViewModel.clipRange.value = it },
            isAudioFormatTab = isAudioFormatTab,
            onAudioFormatTabChange = { isAudioFormatTab = it },
            selectedFormat = selectedFormat,
            batchUrls = batchUrls,
            urlInput = urlInput,
            activeDownloadList = activeDownloadList,
            pausedDownloadList = pausedDownloadList,
            failedDownloadList = failedDownloadList,
            onBeforeStartDownload = runWithNetworkGuard,
            onNavigateToCompletedTab = { selectedDownloadTab = 1 }
        )
        } else {
        completedDownloadsTab(
            context = context,
            palette = palette,
            cardBg = cardBg,
            borderCol = borderCol,
            accentColor = accentColor,
            downloadViewModel = downloadViewModel,
            activeDownloadList = activeDownloadList,
            pausedDownloadList = pausedDownloadList,
            failedDownloadList = failedDownloadList,
            downloadedSongs = downloadedSongs,
            filteredCompletedSongs = filteredCompletedSongs,
            completedFilter = completedFilter,
            onCompletedFilterChange = { completedFilter = it },
            completedSearchQuery = completedSearchQuery,
            onCompletedSearchQueryChange = { completedSearchQuery = it },
            onBeforeStartDownload = runWithNetworkGuard,
            onShowErrorReport = { errorReportTarget = it },
            onRequestCancelAll = {
                if (activeDownloadList.isNotEmpty() || pausedDownloadList.isNotEmpty() || failedDownloadList.isNotEmpty()) {
                    showCancelAllConfirmDialog = true
                }
            },
            onRequestClearHistory = { showClearHistoryConfirmDialog = true },
            onPlayMedia = onPlayMedia
        )
        }
    }

    if (showYtSessionDialog) {
        com.amurayada.music.ui.components.YouTubeSessionDialog(
            isLoggedIn = isYtLoggedIn,
            onDismiss = { showYtSessionDialog = false },
            onLogin = { clearCookies -> onOpenYouTubeLogin(clearCookies) },
            onLogout = { authManager.logout() }
        )
    }

    if (showYtPlaylistsSheet) {
        YouTubePlaylistsSheet(
            playlistsState = ytPlaylistsState,
            tracksState = ytPlaylistTracksState,
            selectedFormat = selectedFormat,
            onSelectPlaylist = { playlist -> downloadViewModel.loadPlaylistTracks(playlist) },
            onBackToPlaylists = { downloadViewModel.clearYtPlaylistTracks() },
            onRetryPlaylists = { downloadViewModel.loadUserPlaylists() },
            onReconnectSession = {
                showYtPlaylistsSheet = false
                onOpenYouTubeLogin(true)
            },
            onDownloadMissing = { urls ->
                val targetFormat = if (selectedFormat.isAudio) selectedFormat else MediaFormat.M4A
                runWithNetworkGuard {
                    downloadViewModel.enqueueBatch(
                        urls = urls,
                        format = targetFormat,
                        skipDuplicates = true
                    ) {
                        showYtPlaylistsSheet = false
                        downloadViewModel.clearYtPlaylistTracks()
                        selectedDownloadTab = 1
                    }
                }
            },
            onManageSession = {
                showYtPlaylistsSheet = false
                downloadViewModel.clearYtPlaylistTracks()
                showYtSessionDialog = true
            },
            onDismiss = {
                showYtPlaylistsSheet = false
                downloadViewModel.clearYtPlaylistTracks()
            }
        )
    }

    DownloadDialogsHost(
        downloadViewModel = downloadViewModel,
        hybridPlaylistPromptUrl = hybridPlaylistPromptUrl,
        duplicateWarning = duplicateWarning,
        playlistEntries = playlistEntries,
        selectedFormat = selectedFormat,
        accentColor = accentColor,
        onBeforeStartDownload = runWithNetworkGuard,
        onDownloadStarted = { selectedDownloadTab = 1 }
    )

    if (pendingMeteredAction != null) {
        com.amurayada.music.ui.components.MeteredNetworkDialog(
            onAllowOnce = {
                val action = pendingMeteredAction
                pendingMeteredAction = null
                action?.invoke()
            },
            onAllowAlways = {
                omniPrefs.edit().putBoolean("allow_cellular_download", true).apply()
                allowCellularDownload = true
                val action = pendingMeteredAction
                pendingMeteredAction = null
                action?.invoke()
            },
            onDismiss = {
                pendingMeteredAction = null
            }
        )
    }

    errorReportTarget?.let { failedState ->
        DownloadErrorReportDialog(
            state = failedState,
            onRetry = {
                runWithNetworkGuard {
                    downloadViewModel.startUniversalDownload(
                        url = failedState.url,
                        format = failedState.format,
                        forceDuplicate = true,
                        useExplicitClipRange = true,
                        explicitClipRange = failedState.clipRange
                    ) {
                        downloadViewModel.cancelOmniDownload(failedState.processId)
                    }
                }
            },
            onDismiss = { errorReportTarget = null }
        )
    }

    val dangerOnContainer = if (palette.isDark) Color(0xFF1A0505) else Color.White
    if (showClearHistoryConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirmDialog = false },
            containerColor = cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Limpiar historial", fontWeight = FontWeight.Bold) },
            text = {
                Text("Se borrará la lista de descargas completadas de Aura Player. Los archivos guardados en tu dispositivo no se eliminarán.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryConfirmDialog = false
                        downloadViewModel.clearCompletedHistory()
                        Toast.makeText(context, "Historial limpiado (los archivos siguen en tu dispositivo)", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer)
                ) {
                    Text("Limpiar", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirmDialog = false }) {
                    Text("Cancelar", color = palette.textSecondary)
                }
            }
        )
    }

    if (showCancelAllConfirmDialog) {
        val pendingCount = pausedDownloadList.size + failedDownloadList.size
        val cancelMessage = if (activeDownloadList.isNotEmpty()) {
            "Tienes ${activeDownloadList.size} descarga(s) en curso" +
                (if (pendingCount > 0) " y $pendingCount en pausa o con error" else "") +
                ". ¿Deseas cancelarlas todas?"
        } else {
            "Se descartarán $pendingCount descarga(s) en pausa o con error. ¿Deseas continuar?"
        }
        AlertDialog(
            onDismissRequest = { showCancelAllConfirmDialog = false },
            containerColor = cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Cancelar todas las descargas", fontWeight = FontWeight.Bold) },
            text = { Text(cancelMessage) },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelAllConfirmDialog = false
                        downloadViewModel.cancelAllDownloads()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer)
                ) {
                    Text("Cancelar todas", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelAllConfirmDialog = false }) {
                    Text("Volver", color = palette.textSecondary)
                }
            }
        )
    }
}
