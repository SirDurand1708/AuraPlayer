package com.amurayada.music.ui.screens.music

import android.net.Uri
import android.widget.Toast
import coil3.request.crossfade
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.theme.LocalAuraPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistsContent(
    playlists: List<Playlist>,
    smartPlaylists: List<Playlist> = emptyList(),
    allSongs: List<Song>,
    searchQuery: String = "",
    currentSongId: Long? = null,
    isPlaying: Boolean = false,
    isGridView: Boolean = false,
    onToggleGridView: () -> Unit = {},
    onCreatePlaylist: (parentFolderId: Long?) -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onPlaylistPlay: (Playlist) -> Unit = {},
    onPlayPlaylist: (Playlist) -> Unit = onPlaylistPlay,
    onPlayFolderSongs: (Playlist, List<Long>) -> Unit = { _, _ -> },
    onMovePlaylistToFolder: (Playlist) -> Unit = {},
    onUpdatePlaylistArtwork: (Playlist, Uri?) -> Unit = { _, _ -> },
    onDuplicatePlaylist: (Playlist) -> Unit = {},
    onRenamePlaylist: (Playlist) -> Unit,
    onDeletePlaylist: (Playlist) -> Unit,
    onExportPlaylistsJson: () -> String = { "[]" },
    onImportPlaylistsJson: (String, (Int) -> Unit) -> Unit = { _, cb -> cb(0) },
    onReorderPlaylists: (List<Long>) -> Unit = {},
    onManualReorderModeChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val validSongIds = remember(allSongs) { allSongs.map { it.id }.toSet() }
    val songMap = remember(allSongs) { allSongs.associateBy { it.id } }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var openedFolderId by rememberSaveable { mutableStateOf<Long?>(null) }
    var artworkTargetPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showManualReorderDialog by remember { mutableStateOf(false) }
    var isManualReorderMode by remember { mutableStateOf(false) }
    var draftOrder by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
    var pointerViewportY by remember { mutableFloatStateOf(0f) }
    val defaultRowHeightPx = with(density) { 64.dp.toPx() }
    val reorderItemSpacingPx = with(density) { 8.dp.toPx() }
    var actualItemHeightPx by remember { mutableFloatStateOf(defaultRowHeightPx) }
    var listContainerHeightPx by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val currentOnManualReorderModeChanged by rememberUpdatedState(onManualReorderModeChanged)

    LaunchedEffect(isManualReorderMode) {
        currentOnManualReorderModeChanged(isManualReorderMode)
    }
    DisposableEffect(Unit) {
        onDispose { currentOnManualReorderModeChanged(false) }
    }

    val exitManualReorder = {
        isManualReorderMode = false
        draftOrder = emptyList()
        draggingIndex = -1
        draggingOffsetY = 0f
    }

    val artworkPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = artworkTargetPlaylistId
        artworkTargetPlaylistId = null
        val target = targetId?.let { id -> playlists.find { it.id == id } }
        if (target != null && uri != null) {
            onUpdatePlaylistArtwork(target, uri)
            Toast.makeText(context, "Guardando portada…", Toast.LENGTH_SHORT).show()
        }
    }

    val openedFolder = remember(playlists, openedFolderId) {
        openedFolderId?.let { fid -> playlists.find { it.id == fid && it.isFolder } }
    }
    LaunchedEffect(playlists, openedFolderId, openedFolder) {
        if (playlists.isNotEmpty() && openedFolderId != null && openedFolder == null) {
            openedFolderId = null
        }
    }

    BackHandler(enabled = isManualReorderMode) {
        exitManualReorder()
    }
    BackHandler(enabled = openedFolder != null && !isManualReorderMode) {
        openedFolderId = null
    }

    val childMap = remember(playlists) {
        playlists.filter { !it.isFolder && it.parentId != null }.groupBy { it.parentId!! }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val json = onExportPlaylistsJson()
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: throw IOException("No se pudo abrir el archivo de destino")
                    out.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Playlists exportadas correctamente", Toast.LENGTH_SHORT).show()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Error al exportar: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IOException("No se pudo leer el archivo seleccionado")
                    val text = input.bufferedReader().use { it.readText() }
                    withContext(Dispatchers.Main) {
                        onImportPlaylistsJson(text) { count ->
                            val msg = when {
                                count > 0 -> "$count playlists importadas"
                                count == 0 -> "No se encontraron playlists nuevas en el archivo"
                                else -> "Archivo JSON inválido"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Error al importar: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val folderAllSongIds = remember(openedFolder, childMap, validSongIds) {
        if (openedFolder == null) emptyList()
        else childMap[openedFolder.id].orEmpty()
            .flatMap { it.songIds }
            .filter { it in validSongIds }
            .distinct()
    }

    val visiblePlaylists = remember(playlists, openedFolder, searchQuery, sortMode, validSongIds, childMap) {
        val baseList = when {
            openedFolder != null -> childMap[openedFolder.id].orEmpty()
            searchQuery.isNotBlank() -> playlists
            else -> playlists.filter { it.isFolder || it.parentId == null }
        }
        val filtered = when {
            searchQuery.isBlank() -> baseList
            openedFolder != null && openedFolder.name.lowercase().contains(searchQuery.trim().lowercase()) -> baseList
            else -> {
                val q = searchQuery.trim().lowercase()
                baseList.filter { it.name.lowercase().contains(q) }
            }
        }
        sortPlaylists(
            playlists = filtered,
            sortMode = sortMode,
            childMap = childMap,
            validSongIds = validSongIds
        )
    }
    val effectiveGridView = isGridView && !isManualReorderMode
    val playlistRows = remember(visiblePlaylists, effectiveGridView) {
        if (effectiveGridView) visiblePlaylists.chunked(3) else emptyList()
    }

    LaunchedEffect(draggingIndex >= 0, isManualReorderMode) {
        if (isManualReorderMode && draggingIndex >= 0) {
            val edgeThreshold = with(density) { 56.dp.toPx() }
            val maxSpeed = with(density) { 14.dp.toPx() }
            while (isManualReorderMode && draggingIndex >= 0) {
                var scrollDelta = 0f
                if (pointerViewportY < edgeThreshold) {
                    scrollDelta = -maxSpeed * ((edgeThreshold - pointerViewportY) / edgeThreshold).coerceIn(0f, 1f)
                } else if (listContainerHeightPx > 0f && pointerViewportY > listContainerHeightPx - edgeThreshold) {
                    scrollDelta = maxSpeed * ((pointerViewportY - (listContainerHeightPx - edgeThreshold)) / edgeThreshold).coerceIn(0f, 1f)
                }
                if (scrollDelta != 0f) {
                    val consumed = listState.scrollBy(scrollDelta)
                    if (consumed != 0f) {
                        draggingOffsetY += consumed
                        var curIdx = draggingIndex
                        val stepDistance = actualItemHeightPx + reorderItemSpacingPx
                        val stepThreshold = stepDistance * 0.5f
                        while (curIdx >= 0 && draggingOffsetY > stepThreshold && curIdx < draftOrder.lastIndex) {
                            val mutable = draftOrder.toMutableList()
                            val moved = mutable.removeAt(curIdx)
                            mutable.add(curIdx + 1, moved)
                            draftOrder = mutable
                            curIdx += 1
                            draggingIndex = curIdx
                            draggingOffsetY -= stepDistance
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        while (curIdx > 0 && draggingOffsetY < -stepThreshold) {
                            val mutable = draftOrder.toMutableList()
                            val moved = mutable.removeAt(curIdx)
                            mutable.add(curIdx - 1, moved)
                            draftOrder = mutable
                            curIdx -= 1
                            draggingIndex = curIdx
                            draggingOffsetY += stepDistance
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
                withFrameNanos { }
            }
        }
    }

    val rootFoldersCount = remember(playlists) { playlists.count { it.isFolder } }
    val rootPlaylistsCount = remember(playlists) { playlists.count { !it.isFolder && it.parentId == null } }
    val totalUniqueSongs = remember(playlists, validSongIds) {
        val visibleIds = playlists.filter { it.isFolder || it.parentId == null }.map { it.id }.toSet()
        val relevant = playlists.filter { !it.isFolder && (it.parentId == null || it.parentId in visibleIds) }
        val distinctIds = relevant.flatMap { it.songIds }.filter { it in validSongIds }.distinct().size
        if (distinctIds > 0) distinctIds else relevant.sumOf { it.songCount.coerceAtLeast(0) }
    }
    val songsUnit = if (totalUniqueSongs == 1) "canción" else "canciones"
    val rootSummaryText = remember(rootFoldersCount, rootPlaylistsCount, totalUniqueSongs, songsUnit) {
        when {
            rootFoldersCount > 0 && rootPlaylistsCount == 0 ->
                "$rootFoldersCount ${if (rootFoldersCount == 1) "carpeta" else "carpetas"} · $totalUniqueSongs $songsUnit"
            rootFoldersCount == 0 ->
                "$rootPlaylistsCount ${if (rootPlaylistsCount == 1) "playlist" else "playlists"} · $totalUniqueSongs $songsUnit"
            else ->
                "$rootFoldersCount carp. · $rootPlaylistsCount listas · $totalUniqueSongs"
        }
    }

    val auraPalette = LocalAuraPalette.current

    Column(modifier = Modifier.fillMaxSize()) {
        if (isManualReorderMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(auraPalette.cardBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { exitManualReorder() }) {
                    Text(
                        text = "Cancelar",
                        color = auraPalette.textSecondary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = "Arrastra para ordenar",
                    fontSize = 12.sp,
                    color = auraPalette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Surface(
                    onClick = {
                        val orderedIds = draftOrder.map { it.id }
                        onReorderPlaylists(orderedIds)
                        sortMode = 0
                        exitManualReorder()
                        Toast.makeText(context, "Orden guardado", Toast.LENGTH_SHORT).show()
                    },
                    shape = CircleShape,
                    color = auraPalette.accent,
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Guardar",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = auraPalette.onAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        } else if (openedFolder != null) {
            val subCount = childMap[openedFolder.id].orEmpty().size
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { openedFolderId = null },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver a playlists",
                            tint = MusicTextPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Playlists",
                                fontSize = 12.sp,
                                color = auraPalette.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.clickable { openedFolderId = null }
                            )
                            Text(
                                text = " / ",
                                fontSize = 12.sp,
                                color = auraPalette.textSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = openedFolder.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MusicTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        val folderSongsLabel = if (folderAllSongIds.size == 1) "canción" else "canciones"
                        Text(
                            text = "$subCount ${if (subCount == 1) "subplaylist" else "subplaylists"} · ${folderAllSongIds.size} $folderSongsLabel",
                            fontSize = 12.sp,
                            color = auraPalette.textSecondary,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canPlayFolder = folderAllSongIds.isNotEmpty()
                    Surface(
                        onClick = { onPlayFolderSongs(openedFolder, folderAllSongIds) },
                        enabled = canPlayFolder,
                        shape = CircleShape,
                        color = if (canPlayFolder) MusicAccent else MusicAccent.copy(alpha = 0.3f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Reproducir todo",
                                tint = auraPalette.onAccent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { onCreatePlaylist(openedFolder.id) },
                        shape = CircleShape,
                        color = MusicCardBg,
                        border = BorderStroke(1.dp, MusicBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Crear subplaylist",
                                tint = MusicTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = onToggleGridView,
                        shape = CircleShape,
                        color = if (isGridView) MusicAccent.copy(alpha = 0.16f) else MusicCardBg,
                        border = BorderStroke(1.dp, if (isGridView) MusicAccent else MusicBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = if (isGridView) "Vista lista" else "Vista cuadrícula",
                                tint = if (isGridView) MusicAccent else MusicTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    PlaylistSortMenu(
                        expanded = sortMenuExpanded,
                        onExpandedChange = { sortMenuExpanded = it },
                        sortMode = sortMode,
                        canManualReorder = visiblePlaylists.size > 1 && searchQuery.isBlank(),
                        onSelectSortMode = { mode ->
                            sortMode = mode
                            sortMenuExpanded = false
                        },
                        onRequestManualReorder = {
                            sortMenuExpanded = false
                            showManualReorderDialog = true
                        }
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = rootSummaryText,
                    fontSize = 12.sp,
                    color = auraPalette.textSecondary,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { onCreatePlaylist(null) },
                        shape = CircleShape,
                        color = MusicAccent,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Crear nueva playlist",
                                tint = auraPalette.onAccent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    val canExport = playlists.isNotEmpty()
                    Surface(
                        onClick = { exportLauncher.launch("omnivault_playlists.json") },
                        enabled = canExport,
                        shape = CircleShape,
                        color = MusicCardBg,
                        border = BorderStroke(1.dp, MusicBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Upload,
                                contentDescription = "Exportar JSON",
                                tint = if (canExport) MusicTextPrimary else auraPalette.textSecondary.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        shape = CircleShape,
                        color = MusicCardBg,
                        border = BorderStroke(1.dp, MusicBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = "Importar JSON",
                                tint = MusicTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = onToggleGridView,
                        shape = CircleShape,
                        color = if (isGridView) MusicAccent.copy(alpha = 0.16f) else MusicCardBg,
                        border = BorderStroke(1.dp, if (isGridView) MusicAccent else MusicBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = if (isGridView) "Vista lista" else "Vista cuadrícula",
                                tint = if (isGridView) MusicAccent else MusicTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    PlaylistSortMenu(
                        expanded = sortMenuExpanded,
                        onExpandedChange = { sortMenuExpanded = it },
                        sortMode = sortMode,
                        canManualReorder = visiblePlaylists.size > 1 && searchQuery.isBlank(),
                        onSelectSortMode = { mode ->
                            sortMode = mode
                            sortMenuExpanded = false
                        },
                        onRequestManualReorder = {
                            sortMenuExpanded = false
                            showManualReorderDialog = true
                        }
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MusicBorder.copy(alpha = 0.6f)
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { listContainerHeightPx = it.height.toFloat() },
            contentPadding = PaddingValues(horizontal = if (effectiveGridView) 12.dp else 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (effectiveGridView) 12.dp else 8.dp)
        ) {

        if (visiblePlaylists.isEmpty() && !isManualReorderMode) {
            item(key = "empty_playlists") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (openedFolder != null) Icons.Rounded.FolderOpen else Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = auraPalette.textSecondary.copy(alpha = 0.45f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = when {
                                searchQuery.isNotBlank() -> "Sin resultados para \"$searchQuery\""
                                openedFolder != null -> "Esta carpeta aún no tiene subplaylists"
                                else -> "No tienes playlists todavía"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = auraPalette.textSecondary
                        )
                    }
                }
            }
        }

        if (isManualReorderMode) {
            itemsIndexed(
                items = draftOrder,
                key = { _, pl -> pl.id },
                contentType = { _, pl -> if (pl.isFolder) "reorder_folder" else "reorder_playlist" }
            ) { index, playlist ->
                val currentIndex by rememberUpdatedState(index)
                val isDragging = index == draggingIndex
                val folderChildren = remember(playlist, childMap) {
                    if (playlist.isFolder) childMap[playlist.id].orEmpty() else emptyList()
                }
                val folderSongIds = remember(playlist, folderChildren, validSongIds) {
                    if (!playlist.isFolder) emptyList()
                    else folderChildren.flatMap { it.songIds }.filter { it in validSongIds }.distinct()
                }
                val validCount = remember(playlist, folderSongIds, validSongIds) {
                    if (playlist.isFolder) folderSongIds.size
                    else if (playlist.songIds.isNotEmpty()) playlist.songIds.count { it in validSongIds }
                    else playlist.songCount
                }
                val firstArt = remember(playlist, songMap) {
                    playlist.artworkUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                        ?: if (playlist.isFolder) null
                        else playlist.songIds.firstNotNullOfOrNull { songMap[it]?.albumArtUri }
                }
                Surface(
                    color = if (isDragging) MusicCardActive else MusicCardBg.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        if (isDragging) 1.5.dp else 1.dp,
                        if (isDragging) MusicAccent else if (playlist.isFolder) MusicAccent.copy(alpha = 0.35f) else MusicBorder
                    ),
                    shadowElevation = if (isDragging) 6.dp else 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) draggingOffsetY else 0f
                            scaleX = if (isDragging) 1.02f else 1f
                            scaleY = if (isDragging) 1.02f else 1f
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (firstArt != null) {
                            Box(modifier = Modifier.size(44.dp)) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(firstArt)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                if (playlist.isFolder) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(2.dp)
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.Black.copy(alpha = 0.7f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = MusicAccent,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (playlist.isFolder) MusicAccent.copy(alpha = 0.16f)
                                        else if (LocalAuraPalette.current.isDark) Color(0xFF1E2838)
                                        else Color(0xFFE2E8F0)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (playlist.isFolder) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = MusicAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = playlist.name,
                                fontWeight = FontWeight.SemiBold,
                                color = MusicTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val countLabel = if (validCount == 1) "canción" else "canciones"
                            val subtitle = if (playlist.isFolder) {
                                "${folderChildren.size} ${if (folderChildren.size == 1) "subplaylist" else "subplaylists"} · $validCount $countLabel"
                            } else {
                                "$validCount $countLabel"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = auraPalette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .pointerInput(playlist.id) {
                                    detectDragGestures(
                                        onDragStart = {
                                            val startIdx = currentIndex
                                            draggingIndex = startIdx
                                            draggingOffsetY = 0f
                                            val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                                it.index == startIdx
                                            }
                                            if (itemInfo != null && itemInfo.size > 0) {
                                                actualItemHeightPx = itemInfo.size.toFloat()
                                            }
                                            val rowCenter = (itemInfo?.size?.toFloat() ?: actualItemHeightPx) * 0.5f
                                            pointerViewportY = (itemInfo?.offset?.toFloat() ?: 0f) + rowCenter
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            draggingOffsetY += dragAmount.y
                                            pointerViewportY += dragAmount.y
                                            var curIdx = draggingIndex
                                            val stepDistance = actualItemHeightPx + reorderItemSpacingPx
                                            val stepThreshold = stepDistance * 0.5f
                                            while (curIdx >= 0 && draggingOffsetY > stepThreshold && curIdx < draftOrder.lastIndex) {
                                                val mutable = draftOrder.toMutableList()
                                                val moved = mutable.removeAt(curIdx)
                                                mutable.add(curIdx + 1, moved)
                                                draftOrder = mutable
                                                curIdx += 1
                                                draggingIndex = curIdx
                                                draggingOffsetY -= stepDistance
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            while (curIdx > 0 && draggingOffsetY < -stepThreshold) {
                                                val mutable = draftOrder.toMutableList()
                                                val moved = mutable.removeAt(curIdx)
                                                mutable.add(curIdx - 1, moved)
                                                draftOrder = mutable
                                                curIdx -= 1
                                                draggingIndex = curIdx
                                                draggingOffsetY += stepDistance
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        },
                                        onDragEnd = {
                                            draggingIndex = -1
                                            draggingOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            draggingIndex = -1
                                            draggingOffsetY = 0f
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.DragHandle,
                                contentDescription = "Arrastrar para ordenar",
                                tint = if (isDragging) MusicAccent else auraPalette.textSecondary
                            )
                        }
                    }
                }
            }
        } else if (effectiveGridView) {
            items(
                items = playlistRows,
                key = { row -> "playlist_grid_row_${row.first().id}" },
                contentType = { "playlist_grid_row" }
            ) { rowPlaylists ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowPlaylists.forEach { playlist ->
                        key(playlist.id) {
                        var itemMenuExpanded by remember(playlist.id) { mutableStateOf(false) }
                        val folderChildren = remember(playlist, childMap) {
                            if (playlist.isFolder) childMap[playlist.id].orEmpty() else emptyList()
                        }
                        val folderSongIds = remember(playlist, folderChildren, validSongIds) {
                            if (!playlist.isFolder) emptyList()
                            else folderChildren.flatMap { it.songIds }.filter { it in validSongIds }.distinct()
                        }
                        val validCount = remember(playlist, folderSongIds, validSongIds) {
                            if (playlist.isFolder) {
                                folderSongIds.size
                            } else if (playlist.songIds.isNotEmpty()) {
                                playlist.songIds.count { it in validSongIds }
                            } else {
                                playlist.songCount
                            }
                        }
                        val firstArt = remember(playlist, songMap) {
                            playlist.artworkUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                                ?: if (playlist.isFolder) {
                                    null
                                } else {
                                    playlist.songIds.firstNotNullOfOrNull { songMap[it]?.albumArtUri }
                                }
                        }
                        val hasActiveSong = currentSongId != null && (
                            if (playlist.isFolder) currentSongId in folderSongIds else currentSongId in playlist.songIds
                        )
                        val palette = LocalAuraPalette.current

                        Box(modifier = Modifier.weight(1f)) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = {
                                            if (playlist.isFolder) {
                                                openedFolderId = playlist.id
                                            } else {
                                                onPlaylistClick(playlist)
                                            }
                                        },
                                        onLongClick = { itemMenuExpanded = true }
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            when {
                                                playlist.isFolder -> palette.accent.copy(alpha = 0.14f)
                                                palette.isDark -> Color(0xFF1E2838)
                                                else -> Color(0xFFE2E8F0)
                                            }
                                        )
                                        .border(
                                            width = if (hasActiveSong) 1.5.dp else if (playlist.isFolder) 1.dp else 0.5.dp,
                                            color = when {
                                                hasActiveSong -> palette.accent
                                                playlist.isFolder -> palette.accent.copy(alpha = 0.35f)
                                                else -> palette.border
                                            },
                                            shape = RoundedCornerShape(10.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (firstArt != null) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(LocalContext.current)
                                                .data(firstArt)
                                                .size(320)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (playlist.isFolder) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.QueueMusic,
                                            contentDescription = null,
                                            tint = palette.accent,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }

                                    if (playlist.isFolder && firstArt != null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(Color.Black.copy(alpha = 0.68f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Rounded.Folder,
                                                contentDescription = null,
                                                tint = palette.accent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }

                                    if (hasActiveSong) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.72f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.Pause,
                                                contentDescription = null,
                                                tint = palette.accent,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (playlist.isFolder) "${folderChildren.size}" else "$validCount",
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                            maxLines = 1
                                        )
                                    }
                                }

                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = playlist.name,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (hasActiveSong) palette.accent else palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            DropdownMenu(
                                expanded = itemMenuExpanded,
                                onDismissRequest = { itemMenuExpanded = false }
                            ) {
                                val canPlayItem = if (playlist.isFolder) folderSongIds.isNotEmpty() else validCount > 0
                                DropdownMenuItem(
                                    text = { Text(if (playlist.isFolder) "Reproducir todo" else "Reproducir") },
                                    enabled = canPlayItem,
                                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        if (playlist.isFolder) {
                                            onPlayFolderSongs(playlist, folderSongIds)
                                        } else {
                                            onPlayPlaylist(playlist)
                                        }
                                    }
                                )
                                if (!playlist.isFolder) {
                                    DropdownMenuItem(
                                        text = { Text("Mover a carpeta…") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                                        onClick = {
                                            itemMenuExpanded = false
                                            onMovePlaylistToFolder(playlist)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Duplicar") },
                                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                        onClick = {
                                            itemMenuExpanded = false
                                            onDuplicatePlaylist(playlist)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Cambiar portada") },
                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        artworkTargetPlaylistId = playlist.id
                                        artworkPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                                if (!playlist.artworkUri.isNullOrBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Quitar portada") },
                                        leadingIcon = { Icon(Icons.Rounded.HideImage, contentDescription = null) },
                                        onClick = {
                                            itemMenuExpanded = false
                                            onUpdatePlaylistArtwork(playlist, null)
                                            Toast.makeText(context, "Portada restaurada", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Renombrar") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        onRenamePlaylist(playlist)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (playlist.isFolder) "Eliminar carpeta" else "Eliminar playlist", color = palette.danger) },
                                    leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = palette.danger) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        onDeletePlaylist(playlist)
                                    }
                                )
                            }
                        }
                        }
                    }
                    repeat(3 - rowPlaylists.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
        items(visiblePlaylists, key = { it.id }, contentType = { if (it.isFolder) "playlist_folder" else "user_playlist" }) { playlist ->
            var itemMenuExpanded by remember { mutableStateOf(false) }
            val folderChildren = remember(playlist, childMap) {
                if (playlist.isFolder) childMap[playlist.id].orEmpty() else emptyList()
            }
            val folderSongIds = remember(playlist, folderChildren, validSongIds) {
                if (!playlist.isFolder) emptyList()
                else folderChildren.flatMap { it.songIds }.filter { it in validSongIds }.distinct()
            }
            val validCount = remember(playlist, folderSongIds, validSongIds) {
                if (playlist.isFolder) {
                    folderSongIds.size
                } else if (playlist.songIds.isNotEmpty()) {
                    playlist.songIds.count { it in validSongIds }
                } else {
                    playlist.songCount
                }
            }
            val firstArt = remember(playlist, songMap) {
                playlist.artworkUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                    ?: if (playlist.isFolder) {
                        null
                    } else {
                        playlist.songIds.firstNotNullOfOrNull { songMap[it]?.albumArtUri }
                    }
            }
            val hasActiveSong = currentSongId != null && (
                if (playlist.isFolder) currentSongId in folderSongIds else currentSongId in playlist.songIds
            )

            Surface(
                onClick = {
                    if (playlist.isFolder) {
                        openedFolderId = playlist.id
                    } else {
                        onPlaylistClick(playlist)
                    }
                },
                color = if (hasActiveSong) MusicCardActive.copy(alpha = 0.9f) else MusicCardBg.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    if (hasActiveSong) 1.5.dp else 1.dp,
                    if (hasActiveSong) MusicAccent else if (playlist.isFolder) MusicAccent.copy(alpha = 0.35f) else MusicBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (firstArt != null) {
                        Box(modifier = Modifier.size(44.dp)) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(firstArt)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop
                            )
                            if (playlist.isFolder) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(2.dp)
                                        .size(16.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MusicAccent,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (playlist.isFolder) MusicAccent.copy(alpha = 0.16f)
                                    else if (LocalAuraPalette.current.isDark) Color(0xFF1E2838)
                                    else Color(0xFFE2E8F0)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (playlist.isFolder) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = MusicAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = playlist.name,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasActiveSong) MusicAccent else MusicTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (hasActiveSong) {
                                Surface(
                                    color = MusicAccent.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.Pause,
                                            contentDescription = null,
                                            tint = MusicAccent,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = if (isPlaying) "Reproduciendo" else "En pausa",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MusicAccent,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                        val countLabel = if (validCount == 1) "canción" else "canciones"
                        val subtitle = if (playlist.isFolder) {
                            "${folderChildren.size} ${if (folderChildren.size == 1) "subplaylist" else "subplaylists"} · $validCount $countLabel"
                        } else {
                            "$validCount $countLabel"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = auraPalette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box {
                        IconButton(onClick = { itemMenuExpanded = true }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "Opciones",
                                tint = MusicTextPrimary.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = itemMenuExpanded,
                            onDismissRequest = { itemMenuExpanded = false }
                        ) {
                            val canPlayItem = if (playlist.isFolder) folderSongIds.isNotEmpty() else validCount > 0
                            DropdownMenuItem(
                                text = { Text(if (playlist.isFolder) "Reproducir todo" else "Reproducir") },
                                enabled = canPlayItem,
                                leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                                onClick = {
                                    itemMenuExpanded = false
                                    if (playlist.isFolder) {
                                        onPlayFolderSongs(playlist, folderSongIds)
                                    } else {
                                        onPlayPlaylist(playlist)
                                    }
                                }
                            )
                            if (!playlist.isFolder) {
                                DropdownMenuItem(
                                    text = { Text("Mover a carpeta…") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        onMovePlaylistToFolder(playlist)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Duplicar") },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        onDuplicatePlaylist(playlist)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Cambiar portada") },
                                leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                onClick = {
                                    itemMenuExpanded = false
                                    artworkTargetPlaylistId = playlist.id
                                    artworkPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            )
                            if (!playlist.artworkUri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Quitar portada") },
                                    leadingIcon = { Icon(Icons.Rounded.HideImage, contentDescription = null) },
                                    onClick = {
                                        itemMenuExpanded = false
                                        onUpdatePlaylistArtwork(playlist, null)
                                        Toast.makeText(context, "Portada restaurada", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Renombrar") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = {
                                    itemMenuExpanded = false
                                    onRenamePlaylist(playlist)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (playlist.isFolder) "Eliminar carpeta" else "Eliminar playlist", color = auraPalette.danger) },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = auraPalette.danger) },
                                onClick = {
                                    itemMenuExpanded = false
                                    onDeletePlaylist(playlist)
                                }
                            )
                        }
                    }
                }
            }
        }
        }
        }
    }

    if (showManualReorderDialog) {
        AlertDialog(
            onDismissRequest = { showManualReorderDialog = false },
            title = { Text("Organizar manualmente", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Vas a ingresar al modo de organización manual. Si estás en cuadrícula, se mostrará en lista temporalmente. Arrastra los elementos para establecer el orden que desees y pulsa Guardar."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showManualReorderDialog = false
                        draftOrder = visiblePlaylists.toList()
                        draggingIndex = -1
                        draggingOffsetY = 0f
                        isManualReorderMode = true
                    }
                ) {
                    Text("Comenzar", color = auraPalette.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualReorderDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun PlaylistSortMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    sortMode: Int,
    canManualReorder: Boolean,
    onSelectSortMode: (Int) -> Unit,
    onRequestManualReorder: () -> Unit
) {
    Box {
        Surface(
            onClick = { onExpandedChange(true) },
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = "Ordenar playlists",
                    tint = MusicAccent,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            val manualSelected = sortMode == 0
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Orden añadido / Manual",
                        fontWeight = if (manualSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (manualSelected) MusicAccent else MusicTextPrimary
                    )
                },
                trailingIcon = if (manualSelected) {
                    {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MusicAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null,
                onClick = { onSelectSortMode(0) }
            )
            DropdownMenuItem(
                text = { Text("Organizar manualmente") },
                enabled = canManualReorder,
                leadingIcon = {
                    Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = if (canManualReorder) MusicAccent else LocalAuraPalette.current.textSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = onRequestManualReorder
            )
            HorizontalDivider()
            listOf(
                3 to "Más recientes primero",
                1 to "A - Z",
                2 to "Más canciones"
            ).forEach { (mode, label) ->
                val selected = sortMode == mode
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MusicAccent else MusicTextPrimary
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MusicAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    onClick = { onSelectSortMode(mode) }
                )
            }
        }
    }
}

internal fun sortPlaylists(
    playlists: List<Playlist>,
    sortMode: Int,
    childMap: Map<Long, List<Playlist>>,
    validSongIds: Set<Long>
): List<Playlist> {
    return when (sortMode) {
        1 -> playlists.sortedWith(
            compareByDescending<Playlist> { it.isFolder }.thenBy { it.name.lowercase() }
        )
        2 -> playlists.sortedWith(
            compareByDescending<Playlist> { it.isFolder }.thenByDescending { pl ->
                if (pl.isFolder) {
                    childMap[pl.id].orEmpty().flatMap { it.songIds }.filter { it in validSongIds }.distinct().size
                } else if (pl.songIds.isNotEmpty()) {
                    pl.songIds.count { it in validSongIds }
                } else {
                    pl.songCount
                }
            }
        )
        3 -> playlists.sortedWith(
            compareByDescending<Playlist> { it.isFolder }
                .thenByDescending { pl -> playlistRecentActivity(pl, childMap[pl.id].orEmpty()) }
        )
        else -> playlists.sortedWith(
            compareBy<Playlist> { if (it.manualOrder >= 0L) it.manualOrder else Long.MAX_VALUE }
                .thenBy { it.dateCreated }
                .thenBy { it.id }
        )
    }
}

internal fun playlistRecentActivity(playlist: Playlist, children: List<Playlist>): Long {
    val ownRecent = maxOf(playlist.dateCreated, playlist.songAddedAt.values.maxOrNull() ?: 0L)
    if (!playlist.isFolder) return ownRecent
    val childRecent = children.maxOfOrNull { child ->
        maxOf(child.dateCreated, child.songAddedAt.values.maxOrNull() ?: 0L)
    } ?: 0L
    return maxOf(ownRecent, childRecent)
}
