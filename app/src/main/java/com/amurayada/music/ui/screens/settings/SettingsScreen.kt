package com.amurayada.music.ui.screens.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.amurayada.music.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.amurayada.music.data.auth.SiteCookiesManager
import com.amurayada.music.data.auth.SupportedCookieSite
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.viewmodel.LibraryViewModel
import com.amurayada.music.ui.viewmodel.PlaylistViewModel
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import com.amurayada.music.data.LocalMediaScanner
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.utils.BulkMediaStandardizer
import com.amurayada.music.utils.PlaylistBackupManager
import com.amurayada.music.utils.StandardizeCandidate
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    onBackClick: () -> Unit,
    onRescanLibrary: () -> Unit,
    onLoginClick: (clearExistingCookies: Boolean) -> Unit = {},
    onPersonalizationClick: () -> Unit = {},
    onEqualizerClick: () -> Unit = {},
    onChangeDownloadLocation: () -> Unit = {},
    onRecapClick: () -> Unit = {},
    onTimeCapsuleClick: () -> Unit = {},
    playlistViewModel: PlaylistViewModel? = null,
    libraryViewModel: LibraryViewModel? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCrashLogDialog by remember { mutableStateOf(false) }
    var crashLogText by remember { mutableStateOf("") }
    var crashLogSizeKb by remember { mutableStateOf(0L) }
    

    
    val themeMode by settingsViewModel.themeMode.collectAsState()
    val dynamicColorsEnabled by settingsViewModel.useDynamicColors.collectAsState()
    val sleepTimerMinutes by settingsViewModel.sleepTimerMinutes.collectAsState()
    
    var showThemeDialog by remember { mutableStateOf(false) }
    var showRescanDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showSiteCookiesSheet by remember { mutableStateOf(false) }
    var connectedCookieSites by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dismissedUpdateDialogVersion by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val refreshConnectedCookieSites: () -> Unit = {
        scope.launch {
            connectedCookieSites = withContext(Dispatchers.IO) {
                SiteCookiesManager.getConnectedSiteIds(context)
            }
        }
    }

    LaunchedEffect(Unit) {
        connectedCookieSites = withContext(Dispatchers.IO) {
            SiteCookiesManager.getConnectedSiteIds(context)
        }
    }
    var isScanningStandardize by remember { mutableStateOf(false) }
    var standardizeCandidates by remember { mutableStateOf<List<StandardizeCandidate>?>(null) }
    var pendingWriteChunks by remember { mutableStateOf<List<List<StandardizeCandidate>>>(emptyList()) }
    var isScanningDuplicates by remember { mutableStateOf(false) }
    var duplicateVideosToDelete by remember { mutableStateOf<List<DownloadItem>?>(null) }
    var isScanningAudioDuplicates by remember { mutableStateOf(false) }
    var duplicateSongsToDelete by remember { mutableStateOf<List<Pair<Song, Long>>?>(null) }
    var lastStandardizedUndoBatch by remember { mutableStateOf<List<StandardizeCandidate>>(emptyList()) }
    var backupTreeLabel by remember { mutableStateOf(PlaylistBackupManager.getBackupTreeLabel(context)) }
    var lastBackupTimestamp by remember { mutableLongStateOf(PlaylistBackupManager.getLastBackupTimestamp(context)) }

    val backupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                PlaylistBackupManager.setBackupTreeUri(context, uri)
                backupTreeLabel = PlaylistBackupManager.getBackupTreeLabel(context)
                playlistViewModel?.backupNow { ok ->
                    if (ok) {
                        lastBackupTimestamp = PlaylistBackupManager.getLastBackupTimestamp(context)
                    }
                    Toast.makeText(context, "Carpeta guardada y respaldo actualizado", Toast.LENGTH_SHORT).show()
                } ?: Toast.makeText(context, "Carpeta guardada", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo acceder a esa carpeta", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportPlaylistsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && playlistViewModel != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val rawExport = playlistViewModel.exportPlaylistsJson().trimStart()
                        val rootObj = if (rawExport.startsWith("{")) {
                            org.json.JSONObject(rawExport)
                        } else {
                            org.json.JSONObject().apply {
                                put("version", 2)
                                put("updatedAt", System.currentTimeMillis())
                                put("playlists", org.json.JSONArray(rawExport))
                            }
                        }
                        val hiddenArr = org.json.JSONArray()
                        libraryViewModel?.hiddenSongIds?.forEach { hiddenArr.put(it) }
                        rootObj.put("hiddenSongIds", hiddenArr)
                        val json = rootObj.toString(2)
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        }
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                Toast.makeText(
                    context,
                    if (ok) context.getString(R.string.settings_export_ok) else context.getString(R.string.settings_export_fail),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importPlaylistsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && playlistViewModel != null) {
            scope.launch {
                val jsonText = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (jsonText != null) {
                    val trimmed = jsonText.trimStart()
                    var restoredHidden = 0
                    if (trimmed.startsWith("{")) {
                        try {
                            val rootObj = org.json.JSONObject(trimmed)
                            val hiddenArr = rootObj.optJSONArray("hiddenSongIds")
                            if (hiddenArr != null && libraryViewModel != null) {
                                for (i in 0 until hiddenArr.length()) {
                                    val sid = hiddenArr.optLong(i, -1L)
                                    if (sid > 0L && !libraryViewModel.hiddenSongIds.contains(sid)) {
                                        libraryViewModel.hideSong(sid)
                                        restoredHidden++
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    playlistViewModel.importPlaylistsJson(jsonText) { count ->
                        val msg = when {
                            count < 0 -> context.getString(R.string.settings_import_invalid)
                            count == 0 && restoredHidden == 0 -> context.getString(R.string.settings_import_empty)
                            else -> context.getString(R.string.settings_import_ok, count, restoredHidden)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val deleteDuplicatesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onRescanLibrary()
            Toast.makeText(context, context.getString(R.string.settings_dup_deleted), Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(settingsViewModel) {
        settingsViewModel.duplicateDeletionEvents.collect { outcome ->
            when (outcome) {
                is com.amurayada.music.data.repository.DuplicateDeletionResult.RequiresPermission -> {
                    deleteDuplicatesLauncher.launch(
                        IntentSenderRequest.Builder(outcome.intentSender).build()
                    )
                }
                is com.amurayada.music.data.repository.DuplicateDeletionResult.DeletedDirectly -> {
                    onRescanLibrary()
                    val msg = if (outcome.isVideo) {
                        context.getString(R.string.settings_dup_deleted_videos, outcome.count)
                    } else {
                        context.getString(R.string.settings_dup_deleted_audios, outcome.count)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                is com.amurayada.music.data.repository.DuplicateDeletionResult.Error -> {
                    Toast.makeText(context, context.getString(R.string.settings_dup_error, outcome.message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    var totalRenamedSoFar by remember { mutableIntStateOf(0) }

    var launchNextPermissionChunk: ((List<List<StandardizeCandidate>>) -> Unit)? = null
    val writePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val currentChunk = pendingWriteChunks.firstOrNull()
        val remaining = if (pendingWriteChunks.size > 1) pendingWriteChunks.drop(1) else emptyList()
        if (result.resultCode == Activity.RESULT_OK && currentChunk != null) {
            scope.launch {
                val res = BulkMediaStandardizer.applyBatch(context, currentChunk, collectPermissionChunks = false)
                totalRenamedSoFar += res.renamedCount
                if (remaining.isNotEmpty()) {
                    launchNextPermissionChunk?.invoke(remaining)
                } else {
                    pendingWriteChunks = emptyList()
                    onRescanLibrary()
                    Toast.makeText(
                        context,
                        context.getString(R.string.settings_standardize_count_ok, totalRenamedSoFar),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            pendingWriteChunks = emptyList()
            if (totalRenamedSoFar > 0) {
                onRescanLibrary()
                Toast.makeText(context, context.getString(R.string.settings_standardize_count, totalRenamedSoFar), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, context.getString(R.string.settings_standardize_perm_cancelled), Toast.LENGTH_SHORT).show()
            }
        }
    }

    launchNextPermissionChunk = { chunks ->
        val first = chunks.firstOrNull()
        val sender = if (first != null) BulkMediaStandardizer.createWriteRequestIntentSender(context, first) else null
        if (sender != null) {
            pendingWriteChunks = chunks
            writePermissionLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } else {
            pendingWriteChunks = emptyList()
            if (totalRenamedSoFar > 0) {
                onRescanLibrary()
                Toast.makeText(context, context.getString(R.string.settings_standardize_count, totalRenamedSoFar), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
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
                settingsViewModel.refreshAllowCellularDownload()
                refreshConnectedCookieSites()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    isIgnoringBatteryOptimizations = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    
    // Equalizer launcher
    val equalizerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* Result handled */ }


    
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), fontWeight = FontWeight.Bold) },
                modifier = Modifier.statusBarsPadding(),
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Appearance Section
            item {
                SettingsSection(title = stringResource(R.string.settings_appearance_section), icon = Icons.Rounded.Palette) {
                    SettingsItem(
                        title = stringResource(R.string.settings_theme),
                        subtitle = settingsViewModel.getThemeModeDisplay(),
                        icon = Icons.Rounded.DarkMode,
                        onClick = { showThemeDialog = true }
                    )
                    
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_dynamic_colors),
                        subtitle = stringResource(R.string.settings_dynamic_colors_sub),
                        icon = Icons.Rounded.ColorLens,
                        checked = dynamicColorsEnabled,
                        onCheckedChange = { settingsViewModel.setDynamicColors(it) }
                    )
                    
                    val isAmoledMode by settingsViewModel.isAmoledMode.collectAsState()
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_amoled_mode),
                        subtitle = stringResource(R.string.settings_amoled_mode_sub),
                        icon = Icons.Rounded.Brightness2,
                        checked = isAmoledMode,
                        onCheckedChange = { settingsViewModel.setAmoledMode(it) }
                    )
                }
            }
            // Personalization Section - Link to dedicated screen
            item {
                SettingsSection(title = stringResource(R.string.settings_personalization_section), icon = Icons.Rounded.Brush) {
                    SettingsItem(
                        title = stringResource(R.string.settings_personalization_item),
                        subtitle = stringResource(R.string.settings_personalization_sub),
                        icon = Icons.Rounded.Palette,
                        onClick = onPersonalizationClick
                    )
                }
            }

            // Descargas y Cola
            item {
                val autoResume by settingsViewModel.autoResumeDownloads.collectAsState()
                val allowCellular by settingsViewModel.allowCellularDownload.collectAsState()
                val preferH264 by settingsViewModel.preferH264VideoCodec.collectAsState()
                val sponsorBlockEnabled by settingsViewModel.sponsorBlockEnabled.collectAsState()
                val downloadSubtitles by settingsViewModel.downloadSubtitlesEnabled.collectAsState()
                val subtitleLanguages by settingsViewModel.subtitleLanguages.collectAsState()
                val embedSubtitles by settingsViewModel.embedSubtitles.collectAsState()

                var ytDlpVersion by remember { mutableStateOf("Consultando…") }
                var ytDlpVersionTick by remember { mutableIntStateOf(0) }
                var ytDlpChannel by remember {
                    mutableStateOf(com.amurayada.music.MusicApplication.getInstance()?.getYoutubeDLChannel() ?: "stable")
                }
                var isUpdatingYtDlp by remember { mutableStateOf(false) }

                LaunchedEffect(ytDlpVersionTick) {
                    val ver = withContext(Dispatchers.IO) {
                        try {
                            val ytdl = com.yausername.youtubedl_android.YoutubeDL.getInstance()
                            try { ytdl.init(context.applicationContext) } catch (_: Exception) {}
                            ytdl.version(context.applicationContext)
                        } catch (_: Exception) {
                            null
                        }
                    }
                    ytDlpVersion = ver?.takeIf { it.isNotBlank() } ?: "No disponible"
                }

                SettingsSection(title = stringResource(R.string.settings_downloads_section), icon = Icons.Rounded.CloudDownload) {
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_auto_resume),
                        subtitle = stringResource(if (autoResume) R.string.settings_auto_resume_on else R.string.settings_auto_resume_off),
                        icon = Icons.Rounded.PlayCircleOutline,
                        checked = autoResume,
                        onCheckedChange = { settingsViewModel.setAutoResumeDownloads(it) }
                    )
                    SettingsToggleItem(
                        title = "Descargar con datos móviles",
                        subtitle = if (allowCellular) "Permitido sin preguntar con datos móviles" else "Preguntar antes de usar datos móviles",
                        icon = Icons.Rounded.CellTower,
                        checked = allowCellular,
                        onCheckedChange = { settingsViewModel.setAllowCellularDownload(it) }
                    )
                    SettingsToggleItem(
                        title = "Video compatible (H.264)",
                        subtitle = if (preferH264) "Prioriza H.264/AVC para máxima compatibilidad" else "Automático (AV1 por hardware o VP9)",
                        icon = Icons.Rounded.HighQuality,
                        checked = preferH264,
                        onCheckedChange = { settingsViewModel.setPreferH264VideoCodec(it) }
                    )
                    SettingsToggleItem(
                        title = "SponsorBlock (saltar intros y anuncios)",
                        subtitle = if (sponsorBlockEnabled) "Activo en YouTube (si falla, descarga normal)" else "Desactivado — usa descarga ultrarrápida directa",
                        icon = Icons.Rounded.FastForward,
                        checked = sponsorBlockEnabled,
                        onCheckedChange = { settingsViewModel.setSponsorBlockEnabled(it) }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    // Subtítulos de video
                    val subtitleLangLabel = when (subtitleLanguages) {
                        "es.*,en.*,.*-orig" -> "Esp + Ing"
                        "es.*,.*-orig" -> "Español"
                        ".*-orig" -> "Original"
                        else -> subtitleLanguages.ifBlank { "Personalizado" }
                    }
                    SettingsToggleItem(
                        title = "Descargar subtítulos",
                        subtitle = if (downloadSubtitles) "Idiomas: $subtitleLangLabel" else "No descarga archivos de subtítulos",
                        icon = Icons.Rounded.Subtitles,
                        checked = downloadSubtitles,
                        onCheckedChange = { settingsViewModel.setDownloadSubtitlesEnabled(it) }
                    )

                    if (downloadSubtitles) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val languagePresets = listOf(
                                "Esp + Ing" to "es.*,en.*,.*-orig",
                                "Español" to "es.*,.*-orig",
                                "Original" to ".*-orig"
                            )
                            languagePresets.forEach { (label, value) ->
                                FilterChip(
                                    selected = subtitleLanguages == value,
                                    onClick = { settingsViewModel.setSubtitleLanguages(value) },
                                    label = {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                )
                            }
                        }

                        SettingsToggleItem(
                            title = "Incrustar en el video",
                            subtitle = if (embedSubtitles) "Incluye los subtítulos dentro del archivo de video" else "Guarda los subtítulos en un archivo aparte",
                            icon = Icons.Rounded.ClosedCaption,
                            checked = embedSubtitles,
                            onCheckedChange = { settingsViewModel.setEmbedSubtitles(it) }
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    // Sesiones de otros sitios (Cookies)
                    val connectedSitesSubtitle = remember(connectedCookieSites) {
                        val names = SupportedCookieSite.entries
                            .filter { it.id in connectedCookieSites }
                            .map { it.displayName }
                        if (names.isNotEmpty()) {
                            "Conectado: ${names.joinToString(", ")}"
                        } else {
                            "Instagram, TikTok, Facebook, X / Twitter (opcional)"
                        }
                    }
                    SettingsItem(
                        title = "Sesiones de otros sitios (Cookies)",
                        subtitle = connectedSitesSubtitle,
                        icon = if (connectedCookieSites.isNotEmpty()) Icons.Rounded.VerifiedUser else Icons.Rounded.Cookie,
                        onClick = {
                            refreshConnectedCookieSites()
                            showSiteCookiesSheet = true
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    // Motor yt-dlp
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Motor yt-dlp",
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Versión instalada: $ytDlpVersion",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = {
                                    if (!isUpdatingYtDlp) {
                                        isUpdatingYtDlp = true
                                        scope.launch {
                                            val status = com.amurayada.music.MusicApplication.getInstance()
                                                ?.updateYoutubeDLIfNeeded(force = true)
                                            isUpdatingYtDlp = false
                                            ytDlpVersionTick++
                                            val msg = when (status) {
                                                com.yausername.youtubedl_android.YoutubeDL.UpdateStatus.DONE ->
                                                    "Motor yt-dlp actualizado"
                                                com.yausername.youtubedl_android.YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE ->
                                                    "Motor yt-dlp ya está al día"
                                                else -> "No se pudo actualizar yt-dlp"
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                enabled = !isUpdatingYtDlp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                if (isUpdatingYtDlp) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = if (isUpdatingYtDlp) "Actualizando…" else "Actualizar",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 40.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Canal:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilterChip(
                                selected = ytDlpChannel != "nightly",
                                onClick = {
                                    ytDlpChannel = "stable"
                                    com.amurayada.music.MusicApplication.getInstance()?.setYoutubeDLChannel("stable")
                                    Toast.makeText(context, "Canal Stable guardado. Pulsa Actualizar para aplicarlo.", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Stable", fontSize = 12.sp, maxLines = 1) }
                            )
                            FilterChip(
                                selected = ytDlpChannel == "nightly",
                                onClick = {
                                    ytDlpChannel = "nightly"
                                    com.amurayada.music.MusicApplication.getInstance()?.setYoutubeDLChannel("nightly")
                                    Toast.makeText(context, "Canal Nightly guardado. Pulsa Actualizar para aplicarlo.", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Nightly", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    }
                }
            }
            
            // Audio Section
            item {
                SettingsSection(title = stringResource(R.string.settings_audio_section), icon = Icons.Rounded.Equalizer) {
                    SettingsItem(
                        title = stringResource(R.string.settings_eq_title),
                        subtitle = stringResource(R.string.settings_eq_sub),
                        icon = Icons.Rounded.Tune,
                        onClick = onEqualizerClick
                    )
                }
            }


            
            // Content Section
            item {
                SettingsSection(title = stringResource(R.string.settings_content_section), icon = Icons.Rounded.Web) {
                    val onlineMode by settingsViewModel.onlineMode.collectAsState()
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_online_mode),
                        subtitle = stringResource(R.string.settings_online_mode_sub),
                        icon = Icons.Rounded.Public,
                        checked = onlineMode,
                        onCheckedChange = { settingsViewModel.setOnlineMode(it) }
                    )
                    
                    val isCanvasEnabled by settingsViewModel.isCanvasEnabled.collectAsState()
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_canvas),
                        subtitle = stringResource(R.string.settings_canvas_sub),
                        icon = Icons.Rounded.Movie,
                        checked = isCanvasEnabled,
                        onCheckedChange = { settingsViewModel.setCanvasEnabled(it) }
                    )

               }
            }
            
            // Storage Section
            item {
                SettingsSection(title = stringResource(R.string.settings_storage_section), icon = Icons.Rounded.Storage) {
                    SettingsItem(
                        title = stringResource(R.string.settings_download_location),
                        subtitle = stringResource(R.string.settings_download_location_sub),
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onChangeDownloadLocation
                    )
                }
            }
            
            // Vault & Capture Section
            item {
                val authManager = remember { com.amurayada.music.data.auth.YouTubeAuthManager.getInstance(context) }
                val isYtLoggedIn by authManager.isLoggedInFlow.collectAsState()
                var showYtSessionDialog by remember { mutableStateOf(false) }

                SettingsSection(title = stringResource(R.string.settings_vault_section), icon = Icons.Rounded.CloudDownload) {
                    val clipboardEnabled by settingsViewModel.clipboardMonitorEnabled.collectAsState()

                    SettingsToggleItem(
                        title = stringResource(R.string.settings_clipboard_monitor),
                        subtitle = stringResource(R.string.settings_clipboard_monitor_sub),
                        icon = Icons.Rounded.ContentPaste,
                        checked = clipboardEnabled,
                        onCheckedChange = {
                            settingsViewModel.setClipboardMonitorEnabled(it)
                            if (it) {
                                com.amurayada.music.service.ClipboardMonitorService.startService(context)
                            } else {
                                com.amurayada.music.service.ClipboardMonitorService.stopService(context)
                            }
                        }
                    )

                    SettingsItem(
                        title = stringResource(R.string.settings_yt_session),
                        subtitle = stringResource(if (isYtLoggedIn) R.string.settings_yt_session_on else R.string.settings_yt_session_off),
                        icon = if (isYtLoggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.AccountCircle,
                        onClick = { showYtSessionDialog = true }
                    )
                }

                if (showYtSessionDialog) {
                    com.amurayada.music.ui.components.YouTubeSessionDialog(
                        isLoggedIn = isYtLoggedIn,
                        onDismiss = { showYtSessionDialog = false },
                        onLogin = { clearCookies -> onLoginClick(clearCookies) },
                        onLogout = {
                            authManager.logout()
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.settings_yt_logout_toast),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }
            }
            
            // Spotify Section REMOVED (Consolidated into Content)

            // Library Section
            item {
                val filterShortAudio by settingsViewModel.filterShortAudio.collectAsState()
                SettingsSection(title = stringResource(R.string.settings_library_section), icon = Icons.Rounded.LibraryMusic) {
                    SettingsToggleItem(
                        title = stringResource(R.string.settings_filter_short),
                        subtitle = stringResource(R.string.settings_filter_short_sub),
                        icon = Icons.Rounded.FilterAlt,
                        checked = filterShortAudio,
                        onCheckedChange = { enabled ->
                            settingsViewModel.setFilterShortAudio(enabled)
                            onRescanLibrary()
                        }
                    )
                    SettingsItem(
                        title = stringResource(R.string.settings_listening_recap),
                        subtitle = stringResource(R.string.settings_listening_recap_sub),
                        icon = Icons.Rounded.Insights,
                        onClick = onRecapClick
                    )
                    SettingsItem(
                        title = stringResource(R.string.settings_time_capsule),
                        subtitle = stringResource(R.string.settings_time_capsule_sub),
                        icon = Icons.Rounded.History,
                        onClick = onTimeCapsuleClick
                    )
                    SettingsItem(
                        title = stringResource(R.string.settings_rescan),
                        subtitle = stringResource(R.string.settings_rescan_sub),
                        icon = Icons.Rounded.Refresh,
                        onClick = { showRescanDialog = true }
                    )
                    SettingsItem(
                        title = stringResource(if (isScanningStandardize) R.string.settings_standardize_scanning else R.string.settings_standardize),
                        subtitle = stringResource(R.string.settings_standardize_sub),
                        icon = Icons.Rounded.AutoFixHigh,
                        onClick = {
                            if (!isScanningStandardize) {
                                isScanningStandardize = true
                                scope.launch {
                                    val found = BulkMediaStandardizer.scanCandidates(context)
                                    isScanningStandardize = false
                                    if (found.isEmpty()) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.settings_standardize_done_all),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        standardizeCandidates = found
                                    }
                                }
                            }
                        }
                    )
                    if (lastStandardizedUndoBatch.isNotEmpty()) {
                        SettingsItem(
                            title = stringResource(R.string.settings_standardize_undo),
                            subtitle = stringResource(R.string.settings_standardize_undo_sub, lastStandardizedUndoBatch.size),
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            onClick = {
                                val undoBatch = lastStandardizedUndoBatch
                                lastStandardizedUndoBatch = emptyList()
                                scope.launch {
                                    val result = BulkMediaStandardizer.applyBatch(context, undoBatch)
                                    if (result.pendingPermissionChunks.isNotEmpty()) {
                                        launchNextPermissionChunk?.invoke(result.pendingPermissionChunks)
                                    } else {
                                        onRescanLibrary()
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.settings_standardize_restored, result.renamedCount),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        )
                    }
                    if (libraryViewModel != null) {
                        SettingsItem(
                            title = stringResource(if (isScanningAudioDuplicates) R.string.settings_dup_audio_scanning else R.string.settings_dup_audio),
                            subtitle = stringResource(R.string.settings_dup_audio_sub),
                            icon = Icons.Rounded.LibraryMusic,
                            onClick = {
                                if (!isScanningAudioDuplicates) {
                                    isScanningAudioDuplicates = true
                                    settingsViewModel.findDuplicateAudios(libraryViewModel.songs) { extras ->
                                        isScanningAudioDuplicates = false
                                        if (extras.isEmpty()) {
                                            Toast.makeText(context, context.getString(R.string.settings_dup_audio_none), Toast.LENGTH_SHORT).show()
                                        } else {
                                            duplicateSongsToDelete = extras
                                        }
                                    }
                                }
                            }
                        )
                    }
                    SettingsItem(
                        title = stringResource(if (isScanningDuplicates) R.string.settings_dup_video_scanning else R.string.settings_dup_video),
                        subtitle = stringResource(R.string.settings_dup_video_sub),
                        icon = Icons.Rounded.ContentCopy,
                        onClick = {
                            if (!isScanningDuplicates) {
                                isScanningDuplicates = true
                                settingsViewModel.findDuplicateVideos { extras ->
                                    isScanningDuplicates = false
                                    if (extras.isEmpty()) {
                                        Toast.makeText(context, context.getString(R.string.settings_dup_video_none), Toast.LENGTH_SHORT).show()
                                    } else {
                                        duplicateVideosToDelete = extras
                                    }
                                }
                            }
                        }
                    )
                    if (playlistViewModel != null) {
                        val lastBackupText = remember(lastBackupTimestamp) {
                            if (lastBackupTimestamp > 0L) {
                                "Último respaldo: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(lastBackupTimestamp))
                            } else {
                                "Sin respaldos recientes"
                            }
                        }
                        val backupSubtitle = if (backupTreeLabel != null) {
                            "Carpeta: ${backupTreeLabel}\n$lastBackupText"
                        } else {
                            "Por defecto: Documents/AuraPlayer/Backups\n$lastBackupText"
                        }
                        SettingsItem(
                            title = "Carpeta de respaldo automático",
                            subtitle = backupSubtitle,
                            icon = Icons.Rounded.FolderCopy,
                            subtitleMaxLines = 3,
                            onClick = { backupFolderLauncher.launch(null) }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                onClick = {
                                    playlistViewModel.backupNow { ok ->
                                        if (ok) {
                                            lastBackupTimestamp = PlaylistBackupManager.getLastBackupTimestamp(context)
                                            Toast.makeText(context, "Respaldo de playlists guardado", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "No se pudo guardar el respaldo (verifica la carpeta o crea una playlist)", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Respaldar",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                onClick = {
                                    playlistViewModel.restoreFromBackup { count ->
                                        val msg = when {
                                            count == 1 -> "Se restauró 1 playlist"
                                            count > 1 -> "Se restauraron $count playlists"
                                            else -> "No se encontró ninguna copia de respaldo"
                                        }
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Restaurar",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = "Si reinstalas la app, se restaura automáticamente desde Documents/AuraPlayer/Backups o desde la carpeta que elijas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        SettingsItem(
                            title = stringResource(R.string.settings_export_playlists),
                            subtitle = stringResource(R.string.settings_export_playlists_sub),
                            icon = Icons.Rounded.UploadFile,
                            onClick = { exportPlaylistsLauncher.launch("auraplayer_playlists_backup.json") }
                        )
                        SettingsItem(
                            title = stringResource(R.string.settings_import_playlists),
                            subtitle = stringResource(R.string.settings_import_playlists_sub),
                            icon = Icons.Rounded.DownloadForOffline,
                            onClick = { importPlaylistsLauncher.launch(arrayOf("application/json", "*/*")) }
                        )
                    }
                }
            }
            settingsBatteryUpdatesAndAboutSections(
                context = context,
                settingsViewModel = settingsViewModel,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                dismissedUpdateDialogVersion = dismissedUpdateDialogVersion,
                onDismissUpdateDialog = { dismissedUpdateDialogVersion = it },
                onResetDismissedUpdateDialog = { dismissedUpdateDialogVersion = null },
                showCrashLogDialog = showCrashLogDialog,
                onOpenCrashLogDialog = { showCrashLogDialog = true },
                crashLogSizeKb = crashLogSizeKb,
                onCrashLogLoaded = { sizeKb, logText ->
                    crashLogSizeKb = sizeKb
                    if (logText != null) crashLogText = logText
                }
            )
        }
    }

    SettingsDialogsHost(
        settingsViewModel = settingsViewModel,
        scope = scope,
        themeMode = themeMode,
        sleepTimerMinutes = sleepTimerMinutes,
        showCrashLogDialog = showCrashLogDialog,
        onDismissCrashLog = { showCrashLogDialog = false },
        crashLogText = crashLogText,
        onClearCrashLog = {
            crashLogText = ""
            crashLogSizeKb = 0L
        },
        showThemeDialog = showThemeDialog,
        onDismissThemeDialog = { showThemeDialog = false },
        showSleepTimerDialog = showSleepTimerDialog,
        onDismissSleepTimerDialog = { showSleepTimerDialog = false },
        showRescanDialog = showRescanDialog,
        onDismissRescanDialog = { showRescanDialog = false },
        onRescanLibrary = onRescanLibrary,
        standardizeCandidates = standardizeCandidates,
        onDismissStandardize = { standardizeCandidates = null },
        onStandardizeSuccess = { renamedCount, undoBatch, pendingChunks ->
            totalRenamedSoFar = renamedCount
            if (undoBatch.isNotEmpty()) {
                lastStandardizedUndoBatch = undoBatch
            }
            if (pendingChunks.isNotEmpty()) {
                launchNextPermissionChunk?.invoke(pendingChunks)
            } else {
                onRescanLibrary()
                Toast.makeText(
                    context,
                    context.getString(R.string.settings_standardize_count_ok, totalRenamedSoFar),
                    Toast.LENGTH_LONG
                ).show()
            }
        },
        duplicateVideosToDelete = duplicateVideosToDelete,
        onDismissDuplicateVideos = { duplicateVideosToDelete = null },
        duplicateSongsToDelete = duplicateSongsToDelete,
        onDismissDuplicateSongs = { duplicateSongsToDelete = null }
    )

    if (showSiteCookiesSheet) {
        SiteCookiesManagerSheet(
            connectedSiteIds = connectedCookieSites,
            onSitesChanged = refreshConnectedCookieSites,
            onDismiss = {
                showSiteCookiesSheet = false
                refreshConnectedCookieSites()
            }
        )
    }
}
