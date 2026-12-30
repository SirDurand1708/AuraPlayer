package com.amurayada.music.ui.screens.playlist

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.Song

enum class PlaylistSort(val label: String) {
    MANUAL("Orden añadido / Manual"),
    RECENTLY_ADDED("Más recientes primero"),
    NAME_ASC("A - Z"),
    NAME_DESC("Z - A");

    companion object {
        fun fromName(raw: String?): PlaylistSort =
            entries.firstOrNull { it.name == raw } ?: MANUAL
    }
}

internal fun sortPlaylistSongs(
    uniqueSongs: List<Song>,
    songAddedAt: Map<Long, Long>,
    sort: PlaylistSort
): List<Song> {
    return when (sort) {
        PlaylistSort.RECENTLY_ADDED -> {
            val indexById = uniqueSongs.withIndex().associate { it.value.id to it.index }
            uniqueSongs.sortedWith(
                compareByDescending<Song> { songAddedAt[it.id] ?: Long.MIN_VALUE }
                    .thenByDescending { it.dateAdded }
                    .thenBy { indexById[it.id] ?: Int.MAX_VALUE }
            )
        }
        PlaylistSort.NAME_ASC -> uniqueSongs.sortedBy { it.title.lowercase() }
        PlaylistSort.NAME_DESC -> uniqueSongs.sortedByDescending { it.title.lowercase() }
        PlaylistSort.MANUAL -> uniqueSongs
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlaylistDetailScreen(
    playlist: Playlist?,
    songs: List<Song>,
    allSongs: List<Song> = emptyList(),
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    isReadOnly: Boolean = false,
    onBackClick: () -> Unit,
    onSongClick: (Song) -> Unit,
    onRemoveSong: (Long) -> Unit,
    onRemoveSongs: ((List<Long>) -> Unit)? = null,
    onPlayNext: ((Song) -> Unit)? = null,
    onAddToQueue: ((Song) -> Unit)? = null,
    onMoveToBoundary: ((Long, Boolean) -> Unit)? = null,
    onAddSong: (Song) -> Unit = {},
    onAddSongs: ((List<Song>) -> Unit)? = null,
    onMoveSong: ((Int, Int) -> Unit)? = null,
    onConfirmReorderSongs: ((List<Long>) -> Unit)? = null,
    onPlayOrderedList: ((Song, List<Song>) -> Unit)? = null,
    onRenamePlaylist: ((String) -> Unit)? = null,
    onDeletePlaylist: (() -> Unit)? = null,
    onDuplicatePlaylist: (() -> Unit)? = null,
    onChangeArtwork: ((android.net.Uri?) -> Unit)? = null,
    onAddPlaylistToQueue: ((List<Song>) -> Unit)? = null,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit
) {
    if (playlist == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Playlist no encontrada")
        }
        return
    }

    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val prefsRepo = remember {
        (appContext as? com.amurayada.music.MusicApplication)?.appContainer?.preferencesRepository
            ?: com.amurayada.music.data.repository.SharedPreferencesRepositoryImpl(appContext)
    }
    val currentPlaylistId by rememberUpdatedState(playlist.id)
    var currentSort by remember(playlist.id, isReadOnly) {
        mutableStateOf(
            if (isReadOnly) PlaylistSort.MANUAL
            else PlaylistSort.fromName(prefsRepo.getPlaylistSort(playlist.id, PlaylistSort.MANUAL.name))
        )
    }
    var isGridView by remember { mutableStateOf(prefsRepo.isPlaylistSongsGridView()) }

    var showAddSongDialog by remember(playlist.id) { mutableStateOf(false) }
    var showSortMenu by remember(playlist.id) { mutableStateOf(false) }
    var showMoreMenu by remember(playlist.id) { mutableStateOf(false) }
    var showRenameDialog by remember(playlist.id) { mutableStateOf(false) }
    var showManualReorderDialog by remember(playlist.id) { mutableStateOf(false) }
    var isManualReorderMode by remember(playlist.id) { mutableStateOf(false) }
    var draftSongs by remember(playlist.id) { mutableStateOf<List<Song>>(emptyList()) }
    var renameText by remember(playlist.id, playlist.name) { mutableStateOf(playlist.name) }
    var isSearchActive by remember(playlist.id) { mutableStateOf(false) }
    var searchQuery by remember(playlist.id) { mutableStateOf("") }
    var contextMenuSong by remember(playlist.id) { mutableStateOf<Song?>(null) }
    var selectedIds by remember(playlist.id) { mutableStateOf(emptySet<Long>()) }
    val inSelectionMode = selectedIds.isNotEmpty() && !isManualReorderMode

    val artworkPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onChangeArtwork?.invoke(uri)
        }
    }

    var draggingIndex by remember(playlist.id) { mutableIntStateOf(-1) }
    var draggingOffsetY by remember(playlist.id) { mutableFloatStateOf(0f) }
    var pointerViewportY by remember(playlist.id) { mutableFloatStateOf(0f) }

    val exitManualReorder = {
        isManualReorderMode = false
        draftSongs = emptyList()
        draggingIndex = -1
        draggingOffsetY = 0f
    }

    BackHandler(enabled = isManualReorderMode) {
        exitManualReorder()
    }
    BackHandler(enabled = inSelectionMode) {
        selectedIds = emptySet()
    }
    BackHandler(enabled = isSearchActive && !inSelectionMode && !isManualReorderMode) {
        isSearchActive = false
        searchQuery = ""
    }

    val uniqueSongs = remember(songs) { songs.distinctBy { it.id } }

    LaunchedEffect(uniqueSongs) {
        if (selectedIds.isNotEmpty()) {
            val validIds = uniqueSongs.mapTo(HashSet()) { it.id }
            val pruned = selectedIds.filterTo(LinkedHashSet()) { it in validIds }
            if (pruned.size != selectedIds.size) {
                selectedIds = pruned
            }
        }
    }

    val baseOrderedSongs = remember(uniqueSongs, playlist.songAddedAt, currentSort, isReadOnly) {
        if (isReadOnly) uniqueSongs
        else sortPlaylistSongs(uniqueSongs, playlist.songAddedAt, currentSort)
    }

    val displayedSongs = remember(baseOrderedSongs, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) baseOrderedSongs
        else baseOrderedSongs.filter {
            it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
        }
    }
    val activeSongs = if (isManualReorderMode) draftSongs else displayedSongs
    val effectiveGridView = isGridView && !isManualReorderMode
    val songRows = remember(activeSongs, effectiveGridView) {
        if (effectiveGridView) activeSongs.chunked(4) else emptyList()
    }

    val totalSeconds = remember(uniqueSongs) { uniqueSongs.sumOf { it.duration } / 1000L }
    val totalDurationText = remember(totalSeconds) {
        val hours = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        when {
            hours > 0 -> "${hours}h ${mins}m"
            totalSeconds in 1L..59L -> "< 1 min"
            else -> "${mins} min"
        }
    }

    val coverArtUri = remember(uniqueSongs, playlist.artworkUri) {
        playlist.artworkUri
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
            ?: uniqueSongs.firstOrNull { it.albumArtUri != null }?.albumArtUri
    }
    val palette = com.amurayada.music.ui.theme.LocalAuraPalette.current
    val themeBg = MaterialTheme.colorScheme.background
    val scrimBaseColor = when {
        palette.isDark -> Color.Black
        themeBg != Color.Transparent -> themeBg
        else -> MaterialTheme.colorScheme.surface
    }
    val hasCoverArt = coverArtUri != null

    val listState = rememberLazyListState()
    val hapticFeedback = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }
    var actualItemHeightPx by remember { mutableFloatStateOf(itemHeightPx) }
    var containerHeightPx by remember { mutableFloatStateOf(0f) }
    var overlayHeightPx by remember { mutableIntStateOf(0) }
    val headerItemCount = 1
    val fastScrollerLabel = remember(effectiveGridView) {
        { idx: Int -> "#${if (effectiveGridView) idx * 4 + 1 else idx + 1}" }
    }

    val canDragGlobally = !isReadOnly && isManualReorderMode && draftSongs.size > 1
    LaunchedEffect(canDragGlobally, playlist.id, draftSongs.size) {
        if (!canDragGlobally || draggingIndex >= draftSongs.size) {
            draggingIndex = -1
            draggingOffsetY = 0f
        }
    }

    val overlayInnerHeightDp = remember(overlayHeightPx, density) {
        if (overlayHeightPx > 0) with(density) { overlayHeightPx.toDp() } else 60.dp
    }
    val heroTopPaddingDp = maxOf(84.dp, overlayInnerHeightDp + 12.dp)
    val navBottomPaddingDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPaddingDp = navBottomPaddingDp + 96.dp
    val showMoreOptionsMenu = !isReadOnly || (onAddPlaylistToQueue != null && displayedSongs.isNotEmpty())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .onSizeChanged { containerHeightPx = it.height.toFloat() }
    ) {
        val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()

        LaunchedEffect(draggingIndex >= 0, isManualReorderMode) {
            if (draggingIndex >= 0 && isManualReorderMode) {
                val topThreshold = statusBarTopPx + overlayHeightPx.toFloat() + with(density) { 48.dp.toPx() }
                val bottomThreshold = with(density) { 84.dp.toPx() }
                val maxSpeed = with(density) { 14.dp.toPx() }
                while (draggingIndex >= 0 && isManualReorderMode) {
                    var scrollDelta = 0f
                    if (pointerViewportY < topThreshold) {
                        scrollDelta = -maxSpeed * ((topThreshold - pointerViewportY) / topThreshold).coerceIn(0f, 1f)
                    } else if (containerHeightPx > 0f && pointerViewportY > containerHeightPx - bottomThreshold) {
                        scrollDelta = maxSpeed * ((pointerViewportY - (containerHeightPx - bottomThreshold)) / bottomThreshold).coerceIn(0f, 1f)
                    }
                    if (scrollDelta != 0f) {
                        val consumed = listState.scrollBy(scrollDelta)
                        if (consumed != 0f) {
                            draggingOffsetY += consumed
                            var curIdx = draggingIndex
                            val stepThreshold = actualItemHeightPx * 0.5f
                            while (curIdx >= 0 && draggingOffsetY > stepThreshold && curIdx < draftSongs.lastIndex) {
                                val mutable = draftSongs.toMutableList()
                                val moved = mutable.removeAt(curIdx)
                                mutable.add(curIdx + 1, moved)
                                draftSongs = mutable
                                curIdx += 1
                                draggingIndex = curIdx
                                draggingOffsetY -= actualItemHeightPx
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            while (curIdx > 0 && draggingOffsetY < -stepThreshold) {
                                val mutable = draftSongs.toMutableList()
                                val moved = mutable.removeAt(curIdx)
                                mutable.add(curIdx - 1, moved)
                                draftSongs = mutable
                                curIdx -= 1
                                draggingIndex = curIdx
                                draggingOffsetY += actualItemHeightPx
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    withFrameNanos { }
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = listBottomPaddingDp)
            ) {
                // Cabecera Hero Inmersiva — Backdrop Cinemático OLED (Stitch Opción 2)
                item(key = "playlist_hero_header", contentType = "playlist_hero_header") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 264.dp)
                    ) {
                        if (hasCoverArt) {
                            AsyncImage(
                                model = coverArtUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.16f),
                                                palette.cardBg.copy(alpha = if (palette.isDark) 0.45f else 0.08f),
                                                scrimBaseColor
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = palette.accent.copy(alpha = 0.18f),
                                    modifier = Modifier.size(112.dp)
                                )
                            }
                        }

                        // Gradiente vertical OLED (sin banda gris en modo claro ni oscurecer placeholder sin portada)
                        if (hasCoverArt) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        if (palette.isDark) {
                                            Brush.verticalGradient(
                                                0.00f to Color.Black.copy(alpha = 0.42f),
                                                0.30f to Color.Black.copy(alpha = 0.42f),
                                                0.65f to scrimBaseColor.copy(alpha = 0.86f),
                                                1.00f to scrimBaseColor
                                            )
                                        } else {
                                            Brush.verticalGradient(
                                                0.00f to scrimBaseColor.copy(alpha = 0.10f),
                                                0.30f to scrimBaseColor.copy(alpha = 0.35f),
                                                0.62f to scrimBaseColor.copy(alpha = 0.90f),
                                                1.00f to scrimBaseColor
                                            )
                                        }
                                    )
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomStart)
                                .statusBarsPadding()
                                .displayCutoutPadding()
                                .padding(start = 16.dp, end = 16.dp, top = heroTopPaddingDp, bottom = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    if (!isReadOnly && onChangeArtwork != null) {
                                        Surface(
                                            onClick = { artworkPickerLauncher.launch(arrayOf("image/*")) },
                                            shape = RoundedCornerShape(50),
                                            color = if (hasCoverArt && palette.isDark) {
                                                Color.Black.copy(alpha = 0.56f)
                                            } else {
                                                palette.cardBg.copy(alpha = 0.90f)
                                            },
                                            border = BorderStroke(
                                                1.dp,
                                                if (hasCoverArt && palette.isDark) {
                                                    Color.White.copy(alpha = 0.24f)
                                                } else {
                                                    palette.border
                                                }
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.PhotoCamera,
                                                    contentDescription = null,
                                                    tint = if (hasCoverArt && palette.isDark) {
                                                        Color.White.copy(alpha = 0.92f)
                                                    } else {
                                                        palette.textPrimary.copy(alpha = 0.9f)
                                                    },
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = "Portada",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (hasCoverArt && palette.isDark) {
                                                        Color.White.copy(alpha = 0.94f)
                                                    } else {
                                                        palette.textPrimary
                                                    },
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = playlist.name,
                                            fontSize = 24.sp,
                                            lineHeight = 28.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = palette.textPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (!isReadOnly && onRenamePlaylist != null) {
                                            IconButton(
                                                onClick = {
                                                    renameText = playlist.name
                                                    showRenameDialog = true
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Edit,
                                                    contentDescription = "Renombrar playlist",
                                                    tint = palette.textPrimary.copy(alpha = 0.8f),
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(3.dp))

                                    val songUnit = if (uniqueSongs.size == 1) "Canción" else "Canciones"
                                    val metaText = when {
                                        searchQuery.isNotBlank() -> "${displayedSongs.size} de ${uniqueSongs.size} $songUnit"
                                        uniqueSongs.isNotEmpty() -> "${uniqueSongs.size} $songUnit · $totalDurationText"
                                        else -> "0 Canciones"
                                    }
                                    Text(
                                        text = metaText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!isReadOnly) {
                                        Surface(
                                            onClick = { showAddSongDialog = true },
                                            shape = CircleShape,
                                            color = palette.cardBg.copy(alpha = 0.9f),
                                            border = BorderStroke(1.dp, palette.border),
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Rounded.Add,
                                                    contentDescription = "Agregar canciones",
                                                    tint = palette.textPrimary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }

                                    val hasSongs = displayedSongs.isNotEmpty()
                                    Surface(
                                        onClick = {
                                            if (hasSongs) {
                                                if (searchQuery.isNotBlank() && onPlayOrderedList != null) {
                                                    val shuffled = displayedSongs.shuffled()
                                                    onPlayOrderedList(shuffled.first(), shuffled)
                                                } else {
                                                    onShuffle()
                                                }
                                            }
                                        },
                                        enabled = hasSongs,
                                        shape = CircleShape,
                                        color = palette.accent.copy(alpha = if (hasSongs) 0.16f else 0.06f),
                                        border = BorderStroke(1.dp, if (hasSongs) palette.accent.copy(alpha = 0.42f) else palette.border),
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.Shuffle,
                                                contentDescription = "Aleatorio",
                                                tint = if (hasSongs) palette.accent else palette.textSecondary.copy(alpha = 0.45f),
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }

                                    Surface(
                                        onClick = {
                                            if (hasSongs) {
                                                if (onPlayOrderedList != null) {
                                                    onPlayOrderedList(displayedSongs.first(), displayedSongs)
                                                } else {
                                                    onPlayAll()
                                                }
                                            }
                                        },
                                        enabled = hasSongs,
                                        shape = CircleShape,
                                        color = if (hasSongs) palette.accent else palette.cardBg,
                                        border = if (hasSongs) null else BorderStroke(1.dp, palette.border),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Rounded.PlayArrow,
                                                contentDescription = "Reproducir",
                                                tint = if (hasSongs) palette.onAccent else palette.textSecondary.copy(alpha = 0.5f),
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (canDragGlobally) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Usa el asa para arrastrar y reordenar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (activeSongs.isEmpty()) {
                    item(key = "playlist_empty", contentType = "playlist_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank()) "No se encontraron canciones" else "Esta playlist está vacía",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textSecondary
                            )
                            if (!isReadOnly && searchQuery.isBlank()) {
                                Spacer(Modifier.height(14.dp))
                                Button(onClick = { showAddSongDialog = true }) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Agregar canciones")
                                }
                            }
                        }
                    }
                } else if (effectiveGridView) {
                    items(
                        items = songRows,
                        key = { row -> "playlist_grid_row_${row.first().id}" },
                        contentType = { "playlist_song_grid_row" }
                    ) { rowSongs ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowSongs.forEach { song ->
                                key(song.id) {
                                    val isCurrent = currentSong?.id == song.id
                                    val isSelected = song.id in selectedIds
                                    com.amurayada.music.ui.screens.music.SongGridCell(
                                        song = song,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && isPlaying,
                                        inSelectionMode = inSelectionMode,
                                        isSelected = isSelected,
                                        onClick = {
                                            if (inSelectionMode) {
                                                selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                            } else if (onPlayOrderedList != null) {
                                                onPlayOrderedList(song, displayedSongs)
                                            } else {
                                                onSongClick(song)
                                            }
                                        },
                                        onLongClick = {
                                            if (!inSelectionMode) {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                contextMenuSong = song
                                            } else {
                                                selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            repeat(4 - rowSongs.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = activeSongs,
                        key = { _, song -> song.id },
                        contentType = { _, _ -> "playlist_song" }
                    ) { index, song ->
                        val currentIndex by rememberUpdatedState(index)
                        val isDragging = index == draggingIndex
                        val isCurrent = currentSong?.id == song.id
                        val isSelected = song.id in selectedIds
                        val dragHandleModifier = if (canDragGlobally) {
                            Modifier.pointerInput(song.id) {
                                detectDragGestures(
                                    onDragStart = {
                                        val startIdx = currentIndex
                                        draggingIndex = startIdx
                                        draggingOffsetY = 0f
                                        val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                            it.index == startIdx + headerItemCount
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
                                        val stepThreshold = actualItemHeightPx * 0.5f
                                        while (curIdx >= 0 && draggingOffsetY > stepThreshold && curIdx < draftSongs.lastIndex) {
                                            val mutable = draftSongs.toMutableList()
                                            val moved = mutable.removeAt(curIdx)
                                            mutable.add(curIdx + 1, moved)
                                            draftSongs = mutable
                                            curIdx += 1
                                            draggingIndex = curIdx
                                            draggingOffsetY -= actualItemHeightPx
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        while (curIdx > 0 && draggingOffsetY < -stepThreshold) {
                                            val mutable = draftSongs.toMutableList()
                                            val moved = mutable.removeAt(curIdx)
                                            mutable.add(curIdx - 1, moved)
                                            draftSongs = mutable
                                            curIdx -= 1
                                            draggingIndex = curIdx
                                            draggingOffsetY += actualItemHeightPx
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
                            }
                        } else Modifier

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) draggingOffsetY else 0f
                                    scaleX = if (isDragging) 1.02f else 1f
                                    scaleY = if (isDragging) 1.02f else 1f
                                }
                                .background(
                                    when {
                                        isDragging -> palette.cardBgActive
                                        isSelected -> palette.accent.copy(alpha = 0.20f)
                                        isCurrent -> palette.accent.copy(alpha = 0.12f)
                                        else -> Color.Transparent
                                    }
                                )
                                .semantics {
                                    if (isCurrent) {
                                        stateDescription = if (isPlaying) "Reproduciendo ahora" else "Pausada (canción actual)"
                                    } else if (isSelected) {
                                        stateDescription = "Seleccionada"
                                    }
                                }
                                .combinedClickable(
                                    enabled = !isManualReorderMode,
                                    onClick = {
                                        if (inSelectionMode) {
                                            selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                        } else if (onPlayOrderedList != null) {
                                            onPlayOrderedList(song, displayedSongs)
                                        } else {
                                            onSongClick(song)
                                        }
                                    },
                                    onLongClick = {
                                        if (!inSelectionMode) {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                            contextMenuSong = song
                                        }
                                    }
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (inSelectionMode) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = null
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.cardBg),
                                contentAlignment = Alignment.Center
                            ) {
                                val songArt = remember(song.id, song.albumArtUri) {
                                    com.amurayada.music.ui.utils.toArtModel(song)
                                }
                                if (songArt != null) {
                                    AsyncImage(
                                        model = songArt,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                if (isCurrent && isPlaying) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.GraphicEq,
                                            contentDescription = "Reproduciendo",
                                            tint = palette.accent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrent) palette.accent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (canDragGlobally) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .then(dragHandleModifier),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        contentDescription = "Arrastrar para ordenar",
                                        tint = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
            com.amurayada.music.ui.components.AuraFastScroller(
                listState = listState,
                totalItems = if (effectiveGridView) songRows.size else activeSongs.size,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = overlayInnerHeightDp, bottom = listBottomPaddingDp),
                headerItemCount = headerItemCount,
                enabled = !isManualReorderMode && draggingIndex < 0 && activeSongs.isNotEmpty(),
                labelForIndex = fastScrollerLabel
            )

            // Barra superior flotante sobre el backdrop + barras contextuales opacas
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .onSizeChanged { overlayHeightPx = it.height }
                    .zIndex(2f)
            ) {
                if (isManualReorderMode) {
                    Surface(
                        color = palette.cardBg.copy(alpha = 0.96f),
                        border = BorderStroke(1.dp, palette.border),
                        shadowElevation = 4.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = { exitManualReorder() }) {
                                Text(
                                    text = "Cancelar",
                                    color = palette.textSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Text(
                                text = "Arrastra para ordenar",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                            )
                            Surface(
                                onClick = {
                                    val orderedIds = draftSongs.map { it.id }
                                    onConfirmReorderSongs?.invoke(orderedIds)
                                    currentSort = PlaylistSort.MANUAL
                                    prefsRepo.setPlaylistSort(playlist.id, PlaylistSort.MANUAL.name)
                                    exitManualReorder()
                                    Toast.makeText(appContext, "Orden guardado", Toast.LENGTH_SHORT).show()
                                },
                                shape = CircleShape,
                                color = palette.accent,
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
                                        color = palette.onAccent,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onBackClick,
                        shape = CircleShape,
                        color = palette.cardBg.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Atrás",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = palette.cardBg.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    isSearchActive = !isSearchActive
                                    if (!isSearchActive) searchQuery = ""
                                    else scope.launch { listState.animateScrollToItem(0) }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    if (isSearchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = if (isSearchActive) "Cerrar búsqueda" else "Buscar en playlist",
                                    tint = if (isSearchActive) palette.accent else palette.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    val next = !isGridView
                                    isGridView = next
                                    prefsRepo.setPlaylistSongsGridView(next)
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                    contentDescription = if (isGridView) "Vista lista" else "Vista cuadrícula",
                                    tint = if (isGridView) palette.accent else palette.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (!isReadOnly) {
                                Box {
                                    IconButton(
                                        onClick = { showSortMenu = true },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.Sort,
                                            contentDescription = "Ordenar playlist",
                                            tint = palette.textPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false }
                                    ) {
                                        val manualSelected = currentSort == PlaylistSort.MANUAL
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = PlaylistSort.MANUAL.label,
                                                    fontWeight = if (manualSelected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (manualSelected) palette.accent else palette.textPrimary
                                                )
                                            },
                                            leadingIcon = {
                                                if (manualSelected) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent)
                                                }
                                            },
                                            onClick = {
                                                currentSort = PlaylistSort.MANUAL
                                                prefsRepo.setPlaylistSort(playlist.id, PlaylistSort.MANUAL.name)
                                                showSortMenu = false
                                            }
                                        )
                                        val canStartManual = displayedSongs.size > 1 && searchQuery.isBlank() && !isSearchActive
                                        DropdownMenuItem(
                                            text = { Text("Organizar manualmente") },
                                            enabled = canStartManual,
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.DragHandle,
                                                    contentDescription = null,
                                                    tint = if (canStartManual) palette.accent else palette.textSecondary.copy(alpha = 0.45f)
                                                )
                                            },
                                            onClick = {
                                                showSortMenu = false
                                                showManualReorderDialog = true
                                            }
                                        )
                                        HorizontalDivider()
                                        listOf(
                                            PlaylistSort.RECENTLY_ADDED,
                                            PlaylistSort.NAME_ASC,
                                            PlaylistSort.NAME_DESC
                                        ).forEach { option ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = option.label,
                                                        fontWeight = if (currentSort == option) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (currentSort == option) palette.accent else palette.textPrimary
                                                    )
                                                },
                                                leadingIcon = {
                                                    if (currentSort == option) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent)
                                                    }
                                                },
                                                onClick = {
                                                    currentSort = option
                                                    prefsRepo.setPlaylistSort(playlist.id, option.name)
                                                    showSortMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            if (showMoreOptionsMenu) {
                                Box {
                                    IconButton(
                                        onClick = { showMoreMenu = true },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.MoreVert,
                                            contentDescription = "Más opciones",
                                            tint = palette.textPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showMoreMenu,
                                        onDismissRequest = { showMoreMenu = false }
                                    ) {
                                        if (!isReadOnly) {
                                            DropdownMenuItem(
                                                text = { Text("Agregar canciones") },
                                                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    showAddSongDialog = true
                                                }
                                            )
                                        }
                                        if (onAddPlaylistToQueue != null && displayedSongs.isNotEmpty()) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        if (searchQuery.isNotBlank()) "Añadir resultados a la cola"
                                                        else "Añadir playlist a la cola"
                                                    )
                                                },
                                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    onAddPlaylistToQueue(displayedSongs)
                                                }
                                            )
                                        }
                                        if (!isReadOnly && onChangeArtwork != null) {
                                            DropdownMenuItem(
                                                text = { Text("Cambiar portada") },
                                                leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    artworkPickerLauncher.launch(arrayOf("image/*"))
                                                }
                                            )
                                            if (!playlist.artworkUri.isNullOrBlank()) {
                                                DropdownMenuItem(
                                                    text = { Text("Restablecer portada") },
                                                    leadingIcon = { Icon(Icons.Rounded.HideImage, contentDescription = null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        onChangeArtwork(null)
                                                    }
                                                )
                                            }
                                        }
                                        if (!isReadOnly && onDuplicatePlaylist != null) {
                                            DropdownMenuItem(
                                                text = { Text("Duplicar playlist") },
                                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    onDuplicatePlaylist()
                                                    Toast.makeText(appContext, "Playlist duplicada", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        }
                                        if (!isReadOnly && onRenamePlaylist != null) {
                                            DropdownMenuItem(
                                                text = { Text("Renombrar playlist") },
                                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    renameText = playlist.name
                                                    showRenameDialog = true
                                                }
                                            )
                                        }
                                        if (!isReadOnly && onDeletePlaylist != null) {
                                            DropdownMenuItem(
                                                text = { Text("Eliminar playlist", color = palette.danger) },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = palette.danger)
                                                },
                                                onClick = {
                                                    showMoreMenu = false
                                                    onDeletePlaylist()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isSearchActive && !isManualReorderMode) {
                    Surface(
                        color = scrimBaseColor.copy(alpha = 0.97f),
                        shape = RoundedCornerShape(12.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Buscar en ${playlist.name}...", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.accent) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Clear, contentDescription = "Limpiar búsqueda", tint = palette.textSecondary)
                                    }
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = palette.border,
                                focusedTextColor = palette.textPrimary,
                                unfocusedTextColor = palette.textPrimary,
                                cursorColor = palette.accent
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (inSelectionMode) {
                    val visibleSelectedIds = remember(displayedSongs, selectedIds) {
                        displayedSongs.mapTo(HashSet()) { it.id }.filter { it in selectedIds }.toSet()
                    }
                    Surface(
                        color = palette.cardBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectedIds = emptySet() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancelar selección", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                            }
                            val selCount = visibleSelectedIds.size
                            Text(
                                text = "$selCount ${if (selCount == 1) "seleccionada" else "seleccionadas"}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.accent
                            )
                            Spacer(Modifier.weight(1f))
                            if (onAddToQueue != null) {
                                IconButton(
                                    onClick = {
                                        val batch = displayedSongs.filter { it.id in visibleSelectedIds }
                                        batch.forEach { onAddToQueue(it) }
                                        selectedIds = emptySet()
                                        Toast.makeText(appContext, "${batch.size} canciones añadidas a la cola", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Añadir seleccionadas a la cola", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                                }
                            }
                            if (!isReadOnly) {
                                IconButton(
                                    onClick = {
                                        val idsToRemove = visibleSelectedIds.toList()
                                        if (onRemoveSongs != null) {
                                            onRemoveSongs(idsToRemove)
                                        } else {
                                            idsToRemove.forEach { onRemoveSong(it) }
                                        }
                                        selectedIds = emptySet()
                                        Toast.makeText(appContext, "${idsToRemove.size} canciones quitadas", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Quitar de playlist", tint = palette.danger, modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(
                                onClick = {
                                    val allVisibleIds = displayedSongs.mapTo(HashSet()) { it.id }
                                    selectedIds = if (visibleSelectedIds.size == allVisibleIds.size && allVisibleIds.isNotEmpty()) {
                                        emptySet()
                                    } else {
                                        allVisibleIds
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.SelectAll, contentDescription = "Seleccionar todo", tint = palette.accent, modifier = Modifier.size(20.dp))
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
                        "Vas a ingresar al modo de organización manual. Si estás en cuadrícula, se mostrará en lista temporalmente. Arrastra las canciones para establecer el orden que desees y pulsa Guardar."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showManualReorderDialog = false
                            isSearchActive = false
                            searchQuery = ""
                            selectedIds = emptySet()
                            draftSongs = displayedSongs.toList()
                            draggingIndex = -1
                            draggingOffsetY = 0f
                            isManualReorderMode = true
                        }
                    ) {
                        Text("Comenzar", color = palette.accent, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showManualReorderDialog = false }) {
                        Text("Cancelar")
                    }
                }
            )
        }

        if (showAddSongDialog) {
            com.amurayada.music.ui.components.SongSelectionSheet(
                allSongs = allSongs,
                currentPlaylistSongIds = playlist.songIds,
                onDismiss = { showAddSongDialog = false },
                onSongSelected = { song -> onAddSong(song) },
                onSongsSelected = onAddSongs
            )
        }

        if (showRenameDialog && onRenamePlaylist != null) {
            AlertDialog(
                onDismissRequest = { showRenameDialog = false },
                title = { Text("Renombrar Playlist", fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        label = { Text("Nuevo nombre") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = renameText.trim().isNotEmpty(),
                        onClick = {
                            val trimmed = renameText.trim()
                            if (trimmed.isNotEmpty()) {
                                onRenamePlaylist(trimmed)
                                showRenameDialog = false
                                Toast.makeText(appContext, "Playlist renombrada", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text("Guardar")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRenameDialog = false }) {
                        Text("Cancelar")
                    }
                }
            )
        }

        // Menú contextual al mantener presionada una canción dentro de la playlist
        contextMenuSong?.let { targetSong ->
            ModalBottomSheet(
                onDismissRequest = { contextMenuSong = null }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = targetSong.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = targetSong.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()

                    ListItem(
                        headlineContent = { Text("Reproducir ahora") },
                        leadingContent = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        modifier = Modifier.clickable {
                            contextMenuSong = null
                            if (onPlayOrderedList != null) onPlayOrderedList(targetSong, displayedSongs)
                            else onSongClick(targetSong)
                        }
                    )
                    if (onPlayNext != null) {
                        ListItem(
                            headlineContent = { Text("Reproducir a continuación") },
                            leadingContent = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                            modifier = Modifier.clickable {
                                contextMenuSong = null
                                onPlayNext(targetSong)
                                Toast.makeText(appContext, "Se reproducirá a continuación", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                    if (onAddToQueue != null) {
                        ListItem(
                            headlineContent = { Text("Añadir a la cola") },
                            leadingContent = { Icon(Icons.Rounded.AddToQueue, contentDescription = null) },
                            modifier = Modifier.clickable {
                                contextMenuSong = null
                                onAddToQueue(targetSong)
                                Toast.makeText(appContext, "Añadido a la cola", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                    if (!isReadOnly && currentSort == PlaylistSort.MANUAL && searchQuery.isBlank() && onMoveToBoundary != null) {
                        ListItem(
                            headlineContent = { Text("Mover al principio") },
                            leadingContent = { Icon(Icons.Rounded.VerticalAlignTop, contentDescription = null) },
                            modifier = Modifier.clickable {
                                contextMenuSong = null
                                onMoveToBoundary(targetSong.id, true)
                            }
                        )
                        ListItem(
                            headlineContent = { Text("Mover al final") },
                            leadingContent = { Icon(Icons.Rounded.VerticalAlignBottom, contentDescription = null) },
                            modifier = Modifier.clickable {
                                contextMenuSong = null
                                onMoveToBoundary(targetSong.id, false)
                            }
                        )
                    }
                    ListItem(
                        headlineContent = { Text("Seleccionar varias") },
                        leadingContent = { Icon(Icons.Rounded.Checklist, contentDescription = null) },
                        modifier = Modifier.clickable {
                            contextMenuSong = null
                            selectedIds = selectedIds + targetSong.id
                        }
                    )
                    if (!isReadOnly) {
                        ListItem(
                            headlineContent = { Text("Quitar de la playlist", color = palette.danger) },
                            leadingContent = { Icon(Icons.Rounded.PlaylistRemove, contentDescription = null, tint = palette.danger) },
                            modifier = Modifier.clickable {
                                val undoPlaylistId = playlist.id
                                contextMenuSong = null
                                onRemoveSong(targetSong.id)
                                scope.launch {
                                    val res = snackbarHostState.showSnackbar(
                                        message = "Quitada: ${targetSong.title}",
                                        actionLabel = "Deshacer",
                                        duration = SnackbarDuration.Short
                                    )
                                    if (res == SnackbarResult.ActionPerformed && currentPlaylistId == undoPlaylistId) {
                                        onAddSong(targetSong)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp)
        )
    }
}
