package com.amurayada.music.ui.screens.videos
import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amurayada.music.R
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.viewmodel.VideoPlaylist
import com.amurayada.music.ui.viewmodel.VideosViewModel
import com.amurayada.music.utils.BulkMediaStandardizer
import com.amurayada.music.utils.StandardizeCandidate
import kotlinx.coroutines.launch

internal val VideoNeonCyan @Composable get() = LocalAuraPalette.current.accent
internal val VideoNeonGreen @Composable get() = LocalAuraPalette.current.accentGreen
internal val VideoTitaniumCard @Composable get() = LocalAuraPalette.current.cardBg
internal val VideoBorderSlate @Composable get() = LocalAuraPalette.current.border
internal val VideoTextSecondary @Composable get() = LocalAuraPalette.current.textSecondary
internal val VideoTextPrimary @Composable get() = LocalAuraPalette.current.textPrimary
internal val VideoOnAccent @Composable get() = LocalAuraPalette.current.onAccent
internal val VideoDangerRed @Composable get() = LocalAuraPalette.current.danger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideosScreen(
    videosViewModel: VideosViewModel,
    onVideoClick: (DownloadItem) -> Unit
) {
    val context = LocalContext.current
    val videos by videosViewModel.videos.collectAsState()
    val rawVideos by videosViewModel.rawVideos.collectAsState()
    val videoPlaylists by videosViewModel.videoPlaylists.collectAsState()
    val isLoading by videosViewModel.isLoading.collectAsState()
    val hasLoadedOnce by videosViewModel.hasLoadedOnce.collectAsState()
    val searchQuery by videosViewModel.searchQuery.collectAsState()
    val currentSort by videosViewModel.sortOption.collectAsState()
    val hideShortClips by videosViewModel.hideShortClips.collectAsState()
    val hideWhatsAppClips by videosViewModel.hideWhatsAppClips.collectAsState()
    val onlyDownloaded by videosViewModel.onlyDownloaded.collectAsState()
    val onlyCamera by videosViewModel.onlyCamera.collectAsState()

    val focusManager = LocalFocusManager.current
    val prefsRepo = remember {
        (context.applicationContext as? com.amurayada.music.MusicApplication)?.appContainer?.preferencesRepository
            ?: com.amurayada.music.data.repository.SharedPreferencesRepositoryImpl(context)
    }
    var isGridView by remember { mutableStateOf(prefsRepo.getVideoGridView()) }
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var selectedVideoIdsList by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selectedVideoIds = remember(selectedVideoIdsList) { selectedVideoIdsList.toSet() }
    var confirmDeleteSingleVideo by remember { mutableStateOf<DownloadItem?>(null) }
    var confirmDeleteBatchVideos by remember { mutableStateOf<List<DownloadItem>?>(null) }
    var lastPlayClickMs by remember { mutableLongStateOf(0L) }

    var selectedSection by rememberSaveable { mutableIntStateOf(0) } // 0 = Todos, 1 = Playlists
    var openedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var pendingPlaylistInitialVideos by remember { mutableStateOf<List<String>>(emptyList()) }
    var videoIdsPendingPlaylist by remember { mutableStateOf<List<String>?>(null) }
    var renameTargetPlaylist by remember { mutableStateOf<VideoPlaylist?>(null) }
    var deleteTargetPlaylist by remember { mutableStateOf<VideoPlaylist?>(null) }
    val openedPlaylist = remember(videoPlaylists, openedPlaylistId) {
        videoPlaylists.find { it.id == openedPlaylistId }
    }

    LaunchedEffect(videos, hasLoadedOnce, isLoading) {
        if (hasLoadedOnce && !isLoading && selectedVideoIdsList.isNotEmpty()) {
            val validIds = videos.mapTo(HashSet()) { it.id }
            val pruned = selectedVideoIdsList.filter { it in validIds }
            if (pruned.size != selectedVideoIdsList.size) {
                selectedVideoIdsList = pruned
            }
        }
    }

    val deleteBatchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pending = videosViewModel.pendingBatchDeleteVideos
        val directCount = videosViewModel.pendingBatchDirectDeletedCount
        videosViewModel.pendingBatchDeleteVideos = emptyList()
        videosViewModel.pendingBatchDirectDeletedCount = 0
        if (result.resultCode == Activity.RESULT_OK && pending.isNotEmpty()) {
            val total = directCount + pending.size
            videosViewModel.confirmVideosBatchDeleted(pending)
            Toast.makeText(context, context.getString(R.string.videos_deleted_count, total), Toast.LENGTH_SHORT).show()
        } else if (directCount > 0) {
            Toast.makeText(context, context.getString(R.string.videos_delete_partial_count, directCount), Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = selectedVideoIds.isNotEmpty()) {
        selectedVideoIdsList = emptyList()
    }
    BackHandler(enabled = selectedVideoIds.isEmpty() && selectedSection == 0 && (showSearchBar || searchQuery.isNotEmpty())) {
        videosViewModel.searchQuery.value = ""
        showSearchBar = false
    }
    BackHandler(enabled = selectedVideoIds.isEmpty() && selectedSection == 1 && openedPlaylist != null) {
        openedPlaylistId = null
    }
    BackHandler(enabled = selectedVideoIds.isEmpty() && selectedSection == 1 && openedPlaylist == null) {
        openedPlaylistId = null
        selectedSection = 0
    }

    var showSortDialog by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var isScanningStandardize by remember { mutableStateOf(false) }
    var videoStandardizeCandidates by remember { mutableStateOf<List<StandardizeCandidate>?>(null) }
    var pendingWriteChunks by remember { mutableStateOf<List<List<StandardizeCandidate>>>(emptyList()) }
    var totalVideosRenamed by remember { mutableIntStateOf(0) }
    var launchNextVideoChunk: ((List<List<StandardizeCandidate>>) -> Unit)? = null

    val writePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val currentChunk = pendingWriteChunks.firstOrNull()
        val remaining = if (pendingWriteChunks.size > 1) pendingWriteChunks.drop(1) else emptyList()
        if (result.resultCode == Activity.RESULT_OK && currentChunk != null) {
            scope.launch {
                val res = BulkMediaStandardizer.applyBatch(context, currentChunk, collectPermissionChunks = false)
                totalVideosRenamed += res.renamedCount
                if (remaining.isNotEmpty()) {
                    launchNextVideoChunk?.invoke(remaining)
                } else {
                    pendingWriteChunks = emptyList()
                    videosViewModel.loadVideos()
                    Toast.makeText(context, context.getString(R.string.videos_standardized_count, totalVideosRenamed), Toast.LENGTH_LONG).show()
                }
            }
        } else {
            pendingWriteChunks = emptyList()
            if (totalVideosRenamed > 0) {
                videosViewModel.loadVideos()
                Toast.makeText(context, context.getString(R.string.videos_standardized_count, totalVideosRenamed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    launchNextVideoChunk = { chunks ->
        val first = chunks.firstOrNull()
        val sender = if (first != null) BulkMediaStandardizer.createWriteRequestIntentSender(context, first) else null
        if (sender != null) {
            pendingWriteChunks = chunks
            writePermissionLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } else {
            pendingWriteChunks = emptyList()
            if (totalVideosRenamed > 0) {
                videosViewModel.loadVideos()
                Toast.makeText(context, context.getString(R.string.videos_standardized_count, totalVideosRenamed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val target = videosViewModel.pendingDeleteVideo
        videosViewModel.pendingDeleteVideo = null
        if (result.resultCode == Activity.RESULT_OK) {
            if (target != null) {
                videosViewModel.confirmVideoDeleted(target)
            } else {
                videosViewModel.loadVideos()
            }
            Toast.makeText(context, context.getString(R.string.videos_deleted_single), Toast.LENGTH_SHORT).show()
        }
    }

    var permissionTick by remember { mutableIntStateOf(0) }
    val videoLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(videoLifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permissionTick++
            }
        }
        videoLifecycleOwner.lifecycle.addObserver(obs)
        onDispose { videoLifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val missingVideoPermission = remember(context, permissionTick) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            val hasVideo = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_MEDIA_VIDEO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val hasPartial = if (android.os.Build.VERSION.SDK_INT >= 34) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else false
            !hasVideo && !hasPartial
        } else {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
    var wasMissingPermission by remember { mutableStateOf(missingVideoPermission) }
    LaunchedEffect(missingVideoPermission) {
        if (wasMissingPermission && !missingVideoPermission) {
            videosViewModel.loadVideos()
        }
        wasMissingPermission = missingVideoPermission
    }
    LaunchedEffect(Unit) {
        if (rawVideos.isEmpty() && !isLoading) {
            videosViewModel.loadVideos()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // Cabecera comprimida: Videos + contador tabular + acciones compactas
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.videos_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = VideoTextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Surface(
                    color = VideoTitaniumCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(0.5.dp, VideoBorderSlate.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = if (selectedSection == 0) "${videos.size}" else "${videoPlaylists.size}",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = VideoTextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                if (selectedSection == 0) {
                    IconButton(
                        onClick = {
                            if (showSearchBar && searchQuery.isNotEmpty()) {
                                videosViewModel.searchQuery.value = ""
                            }
                            showSearchBar = !showSearchBar
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (showSearchBar || searchQuery.isNotEmpty()) Icons.Rounded.SearchOff else Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.videos_search_desc),
                            tint = if (showSearchBar || searchQuery.isNotEmpty()) VideoNeonCyan else VideoTextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val next = !isGridView
                        isGridView = next
                        prefsRepo.setVideoGridView(next)
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = stringResource(if (isGridView) R.string.videos_view_list else R.string.videos_view_grid),
                        tint = VideoTextSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Box {
                    IconButton(
                        onClick = { showHeaderMenu = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.action_more_options),
                            tint = VideoTextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showHeaderMenu,
                        onDismissRequest = { showHeaderMenu = false }
                    ) {
                        if (selectedSection == 0) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.videos_menu_sort)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                                onClick = {
                                    showHeaderMenu = false
                                    showSortDialog = true
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.videos_menu_standardize)) },
                            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
                            onClick = {
                                showHeaderMenu = false
                                if (!isScanningStandardize) {
                                    isScanningStandardize = true
                                    scope.launch {
                                        try {
                                            val found = BulkMediaStandardizer.scanCandidates(
                                                context = context,
                                                includeAudio = false,
                                                includeVideo = true
                                            )
                                            if (found.isEmpty()) {
                                                Toast.makeText(context, context.getString(R.string.videos_already_standardized), Toast.LENGTH_SHORT).show()
                                            } else {
                                                videoStandardizeCandidates = found
                                            }
                                        } catch (_: Exception) {
                                            Toast.makeText(context, context.getString(R.string.videos_standardize_fail), Toast.LENGTH_SHORT).show()
                                        } finally {
                                            isScanningStandardize = false
                                        }
                                    }
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.videos_menu_reload)) },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            onClick = {
                                showHeaderMenu = false
                                videosViewModel.loadVideos()
                            }
                        )
                    }
                }
            }
        }

        // Tabs sobrios con indicador inferior: Todos los videos | Playlists (N)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                val allSelected = selectedSection == 0
                val allTextColor by androidx.compose.animation.animateColorAsState(
                    if (allSelected) VideoTextPrimary else VideoTextSecondary,
                    androidx.compose.animation.core.tween(150),
                    label = "video_all_text"
                )
                val allIndicator by androidx.compose.animation.animateColorAsState(
                    if (allSelected) VideoNeonCyan else Color.Transparent,
                    androidx.compose.animation.core.tween(150),
                    label = "video_all_ind"
                )
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable {
                            selectedSection = 0
                            openedPlaylistId = null
                        }
                        .padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.videos_tab_all),
                        fontSize = 13.5.sp,
                        fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = allTextColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(allIndicator)
                    )
                }

                val playlistsSelected = selectedSection == 1
                val plTextColor by androidx.compose.animation.animateColorAsState(
                    if (playlistsSelected) VideoTextPrimary else VideoTextSecondary,
                    androidx.compose.animation.core.tween(150),
                    label = "video_pl_text"
                )
                val plIndicator by androidx.compose.animation.animateColorAsState(
                    if (playlistsSelected) VideoNeonCyan else Color.Transparent,
                    androidx.compose.animation.core.tween(150),
                    label = "video_pl_ind"
                )
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable {
                            selectedSection = 1
                            selectedVideoIdsList = emptyList()
                        }
                        .padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.videos_tab_playlists, videoPlaylists.size),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.5.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = if (playlistsSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = plTextColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(plIndicator)
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.75.dp,
                color = VideoBorderSlate.copy(alpha = 0.5f)
            )
        }

        val videoSectionStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        androidx.compose.animation.Crossfade(
            targetState = selectedSection,
            animationSpec = androidx.compose.animation.core.tween(150),
            label = "videos_subtab_crossfade",
            modifier = Modifier.weight(1f)
        ) { activeSection ->
            videoSectionStateHolder.SaveableStateProvider("video_sec_$activeSection") {
                Column(modifier = Modifier.fillMaxSize()) {
        if (activeSection == 0) {
        // Buscador colapsable para dar mayor espacio a los videos
        AnimatedVisibility(
            visible = showSearchBar || searchQuery.isNotEmpty(),
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { videosViewModel.searchQuery.value = it },
                placeholder = { Text(stringResource(R.string.videos_search_placeholder), color = VideoTextSecondary) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = VideoNeonCyan)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { videosViewModel.searchQuery.value = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_clear), tint = VideoTextSecondary)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VideoNeonCyan,
                    unfocusedBorderColor = VideoBorderSlate,
                    focusedContainerColor = VideoTitaniumCard,
                    unfocusedContainerColor = VideoTitaniumCard,
                    focusedTextColor = VideoTextPrimary,
                    unfocusedTextColor = VideoTextPrimary,
                    cursorColor = VideoNeonCyan
                )
            )
        }

        // Chips de filtro finos y ligeros
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                VideoSlimFilterPill(
                    label = stringResource(R.string.videos_filter_all),
                    selected = !onlyDownloaded && !onlyCamera,
                    onClick = {
                        videosViewModel.setOnlyDownloaded(false)
                        videosViewModel.setOnlyCamera(false)
                    }
                )
            }
            item {
                VideoSlimFilterPill(
                    label = stringResource(R.string.videos_filter_downloaded),
                    selected = onlyDownloaded,
                    onClick = { videosViewModel.setOnlyDownloaded(!onlyDownloaded) }
                )
            }
            item {
                VideoSlimFilterPill(
                    label = stringResource(R.string.videos_filter_camera),
                    selected = onlyCamera,
                    onClick = { videosViewModel.setOnlyCamera(!onlyCamera) }
                )
            }
            item {
                VideoSlimFilterPill(
                    label = stringResource(R.string.videos_filter_no_whatsapp),
                    selected = hideWhatsAppClips,
                    onClick = { videosViewModel.setHideWhatsAppClips(!hideWhatsAppClips) }
                )
            }
            item {
                VideoSlimFilterPill(
                    label = stringResource(R.string.videos_filter_no_short),
                    selected = hideShortClips,
                    onClick = { videosViewModel.setHideShortClips(!hideShortClips) }
                )
            }
        }

        if (selectedVideoIds.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                color = VideoTitaniumCard,
                border = BorderStroke(1.dp, VideoNeonCyan.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedVideoIdsList = emptyList() }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel_selection), tint = VideoTextPrimary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = stringResource(R.string.videos_selected_count, selectedVideoIds.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = VideoNeonCyan,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            videoIdsPendingPlaylist = selectedVideoIdsList
                            selectedVideoIdsList = emptyList()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = stringResource(R.string.action_add_to_playlist), tint = VideoNeonCyan)
                    }
                    IconButton(
                        onClick = {
                            val batch = videos.filter { it.id in selectedVideoIds }
                            if (batch.isNotEmpty()) {
                                confirmDeleteBatchVideos = batch
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete_selected), tint = VideoDangerRed)
                    }
                    IconButton(
                        onClick = {
                            selectedVideoIdsList = if (selectedVideoIds.size == videos.size) {
                                emptyList()
                            } else {
                                videos.map { it.id }
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.action_select_all), tint = VideoNeonCyan)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Content
        val hasActiveFilters = onlyDownloaded || onlyCamera || hideWhatsAppClips || hideShortClips
        if (isLoading && rawVideos.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = VideoNeonCyan)
            }
        } else {
            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = { videosViewModel.loadVideos() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (videos.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = VideoTextSecondary.copy(alpha = 0.45f)
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = when {
                                    missingVideoPermission -> stringResource(R.string.videos_perm_denied)
                                    searchQuery.isNotBlank() -> stringResource(R.string.videos_empty_search)
                                    hasActiveFilters -> stringResource(R.string.videos_empty_filtered)
                                    else -> stringResource(R.string.videos_empty)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = VideoTextSecondary
                            )
                            if (missingVideoPermission) {
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        try {
                                            val intent = android.content.Intent(
                                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                android.net.Uri.fromParts("package", context.packageName, null)
                                            )
                                            context.startActivity(intent)
                                        } catch (_: Exception) {}
                                    }
                                ) {
                                    Text(stringResource(R.string.videos_open_settings))
                                }
                            } else if (searchQuery.isNotBlank() || hasActiveFilters) {
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (searchQuery.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = { videosViewModel.searchQuery.value = "" },
                                            border = BorderStroke(1.dp, VideoNeonCyan.copy(alpha = 0.6f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = VideoNeonCyan)
                                        ) {
                                            Text(stringResource(R.string.videos_clear_search))
                                        }
                                    }
                                    if (hasActiveFilters) {
                                        OutlinedButton(
                                            onClick = {
                                                videosViewModel.setOnlyDownloaded(false)
                                                videosViewModel.setOnlyCamera(false)
                                                videosViewModel.setHideWhatsAppClips(false)
                                                videosViewModel.setHideShortClips(false)
                                            },
                                            border = BorderStroke(1.dp, VideoNeonCyan.copy(alpha = 0.6f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = VideoNeonCyan)
                                        ) {
                                            Text(stringResource(R.string.videos_clear_filters))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    VideoMediaCollection(
                        items = videos,
                        isGridView = isGridView,
                        selectedVideoIds = selectedVideoIds,
                        onToggleSelect = { id ->
                            selectedVideoIdsList = if (id in selectedVideoIds) {
                                selectedVideoIdsList.filterNot { it == id }
                            } else {
                                selectedVideoIdsList + id
                            }
                        },
                        onVideoClick = { video ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastPlayClickMs > 500L) {
                                lastPlayClickMs = now
                                videosViewModel.setPlaybackQueue(videos)
                                onVideoClick(video)
                            }
                        },
                        onStandardize = { video ->
                            videosViewModel.standardizeVideo(video) { success ->
                                Toast.makeText(
                                    context,
                                    context.getString(if (success) R.string.videos_standardize_ok else R.string.videos_standardize_fail),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onAddToPlaylist = { video ->
                            videoIdsPendingPlaylist = listOf(video.id)
                        },
                        onShare = { video -> shareVideoItem(context, video) },
                        onDelete = { video ->
                            confirmDeleteSingleVideo = video
                        }
                    )
                }
            }
        }
        } else {
            VideosPlaylistsSection(
                videosViewModel = videosViewModel,
                rawVideos = rawVideos,
                videoPlaylists = videoPlaylists,
                openedPlaylist = openedPlaylist,
                isGridView = isGridView,
                onOpenPlaylist = { openedPlaylistId = it },
                onShowCreatePlaylist = {
                    pendingPlaylistInitialVideos = emptyList()
                    showCreatePlaylistDialog = true
                },
                onRenamePlaylist = { renameTargetPlaylist = it },
                onDeletePlaylist = { deleteTargetPlaylist = it },
                onAddVideoToPlaylist = { video -> videoIdsPendingPlaylist = listOf(video.id) },
                onVideoClick = onVideoClick,
                onRequestDeleteVideo = { video ->
                    confirmDeleteSingleVideo = video
                }
            )
        }
                }
            }
        }
    }

    // Sort Dialog
    VideoDialogsHost(
        videosViewModel = videosViewModel,
        rawVideos = rawVideos,
        videoPlaylists = videoPlaylists,
        currentSort = currentSort,
        showSortDialog = showSortDialog,
        onDismissSortDialog = { showSortDialog = false },
        videoStandardizeCandidates = videoStandardizeCandidates,
        onDismissStandardize = { videoStandardizeCandidates = null },
        onConfirmStandardize = { batch ->
            totalVideosRenamed = 0
            scope.launch {
                try {
                    val result = BulkMediaStandardizer.applyBatch(context, batch)
                    totalVideosRenamed += result.renamedCount
                    if (result.pendingPermissionChunks.isNotEmpty()) {
                        launchNextVideoChunk.invoke(result.pendingPermissionChunks)
                    } else {
                        videosViewModel.loadVideos()
                        Toast.makeText(context, context.getString(R.string.videos_standardized_count, totalVideosRenamed), Toast.LENGTH_LONG).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(context, context.getString(R.string.videos_standardize_fail), Toast.LENGTH_SHORT).show()
                }
            }
        },
        videoIdsPendingPlaylist = videoIdsPendingPlaylist,
        onDismissVideoIdsPendingPlaylist = { videoIdsPendingPlaylist = null },
        showCreatePlaylistDialog = showCreatePlaylistDialog,
        onShowCreatePlaylistDialogChange = { showCreatePlaylistDialog = it },
        pendingPlaylistInitialVideos = pendingPlaylistInitialVideos,
        onPendingPlaylistInitialVideosChange = { pendingPlaylistInitialVideos = it },
        renameTargetPlaylist = renameTargetPlaylist,
        onDismissRenamePlaylist = { renameTargetPlaylist = null },
        deleteTargetPlaylist = deleteTargetPlaylist,
        onDismissDeletePlaylist = { deleteTargetPlaylist = null },
        onClearOpenedPlaylistIfMatches = { id -> if (openedPlaylistId == id) openedPlaylistId = null },
        confirmDeleteSingleVideo = confirmDeleteSingleVideo,
        onDismissDeleteSingleVideo = { confirmDeleteSingleVideo = null },
        onConfirmDeleteSingleVideo = { video ->
            confirmDeleteSingleVideo = null
            videosViewModel.deleteVideo(
                item = video,
                onRequirePermission = { req ->
                    videosViewModel.pendingDeleteVideo = video
                    deleteLauncher.launch(req)
                },
                onComplete = { success ->
                    if (success) {
                        Toast.makeText(context, context.getString(R.string.videos_deleted_single), Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, context.getString(R.string.videos_delete_fail), Toast.LENGTH_SHORT).show()
                    }
                }
            )
        },
        confirmDeleteBatchVideos = confirmDeleteBatchVideos,
        onDismissDeleteBatchVideos = { confirmDeleteBatchVideos = null },
        onConfirmDeleteBatchVideos = { batch ->
            confirmDeleteBatchVideos = null
            selectedVideoIdsList = emptyList()
            videosViewModel.deleteVideosBatch(
                items = batch,
                onRequirePermission = { req, directDeletedCount, pendingItems ->
                    videosViewModel.pendingBatchDirectDeletedCount = directDeletedCount
                    videosViewModel.pendingBatchDeleteVideos = pendingItems
                    deleteBatchLauncher.launch(req)
                },
                onComplete = { count ->
                    videosViewModel.pendingBatchDirectDeletedCount = 0
                    videosViewModel.pendingBatchDeleteVideos = emptyList()
                    Toast.makeText(context, context.getString(R.string.videos_deleted_count, count), Toast.LENGTH_SHORT).show()
                }
            )
        }
    )
}
