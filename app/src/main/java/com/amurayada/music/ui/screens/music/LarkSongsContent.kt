package com.amurayada.music.ui.screens.music

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.amurayada.music.ui.components.AuraFastScroller
import com.amurayada.music.ui.components.EqualizerIndicator
import com.amurayada.music.ui.theme.LocalAuraPalette
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.model.SongSort
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun SongsListContent(
    songs: List<Song>,
    currentSong: Song?,
    isPlaying: Boolean,
    currentSort: SongSort = SongSort.RECENT,
    searchQuery: String = "",
    onClearSearch: () -> Unit = {},
    isGridView: Boolean = false,
    onToggleGridView: () -> Unit = {},
    lrcKeys: Set<String> = emptySet(),
    hiddenSongsCount: Int = 0,
    isInitialLoading: Boolean = false,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    onShowHiddenSongs: () -> Unit = {},
    onSongClick: (Song) -> Unit,
    onPlayAll: () -> Unit = {},
    onShuffle: () -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit = {},
    onAddToPlaylist: (Song) -> Unit,
    onAddMultipleToQueue: (List<Song>) -> Unit = {},
    onAddMultipleToPlaylist: (List<Song>) -> Unit = {},
    onHideMultiple: (List<Song>) -> Unit = {},
    onDeleteMultiple: (List<Song>) -> Unit = {},
    onEditTags: (Song) -> Unit = {},
    onShowDetails: (Song) -> Unit = {},
    onStandardize: (Song) -> Unit,
    onShare: (Song) -> Unit,
    onHide: (Song) -> Unit,
    onDelete: (Song) -> Unit
) {
    if (songs.isEmpty() && isInitialLoading) {
        val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
        val pulseAlpha by infiniteTransition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.65f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(750),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            repeat(10) {
                Surface(
                    color = MusicCardBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MusicBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MusicBorder.copy(alpha = pulseAlpha))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.68f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MusicBorder.copy(alpha = pulseAlpha))
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.42f)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MusicBorder.copy(alpha = pulseAlpha * 0.8f))
                            )
                        }
                    }
                }
            }
        }
        return
    } else if (songs.isEmpty()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Color.Gray.copy(alpha = 0.5f)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            "Sin resultados para \"${searchQuery.trim()}\""
                        } else {
                            "No se encontraron canciones locales"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.Gray
                    )
                    if (searchQuery.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onClearSearch) {
                            Text("Limpiar búsqueda", color = MusicAccent)
                        }
                    } else if (hiddenSongsCount > 0) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = onShowHiddenSongs) {
                            Text("Ver canciones ocultas ($hiddenSongsCount)", color = MusicAccent)
                        }
                    }
                }
            }
        }
        return
    }

    var selectedIds by rememberSaveable(
        stateSaver = listSaver(
            save = { it.toList() },
            restore = { it.toSet() }
        )
    ) { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(songs) {
        if (selectedIds.isNotEmpty()) {
            val validIds = songs.mapTo(HashSet()) { it.id }
            val pruned = selectedIds.intersect(validIds)
            if (pruned.size != selectedIds.size) {
                selectedIds = pruned
            }
        }
    }
    val inSelectionMode = selectedIds.isNotEmpty()
    var lastSelectedCount by remember { mutableIntStateOf(0) }
    if (inSelectionMode) {
        lastSelectedCount = selectedIds.size
    }
    val allSelected = songs.isNotEmpty() && selectedIds.size == songs.size
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val songRows = remember(songs, isGridView) { if (isGridView) songs.chunked(4) else emptyList() }
    val showScrollToTop by remember(isGridView) {
        derivedStateOf { listState.firstVisibleItemIndex > if (isGridView) 4 else 12 }
    }
    val showAlphabetIndex = (currentSort == SongSort.NAME_ASC || currentSort == SongSort.NAME_DESC || currentSort == SongSort.ARTIST_ASC) && songs.size > 30
    val currentSongIndex = remember(songs, currentSong?.id) {
        if (currentSong == null) -1 else songs.indexOfFirst { it.id == currentSong.id }
    }

    BackHandler(enabled = inSelectionMode) {
        selectedIds = emptySet()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = inSelectionMode,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                color = MusicCardBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MusicAccent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { selectedIds = emptySet() },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancelar selección", tint = MusicTextPrimary, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$lastSelectedCount",
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = MusicAccent
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            selectedIds = if (allSelected) {
                                emptySet()
                            } else {
                                songs.mapTo(HashSet()) { it.id }
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (allSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                            contentDescription = if (allSelected) "Deseleccionar todo" else "Seleccionar todo",
                            tint = if (allSelected) MusicAccent else MusicTextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val batch = songs.filter { it.id in selectedIds }
                            onAddMultipleToPlaylist(batch)
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Añadir a playlist", tint = MusicTextPrimary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            val batch = songs.filter { it.id in selectedIds }
                            onAddMultipleToQueue(batch)
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.QueueMusic, contentDescription = "Añadir a la cola", tint = MusicTextPrimary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            val batch = songs.filter { it.id in selectedIds }
                            onHideMultiple(batch)
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.VisibilityOff, contentDescription = "Ocultar", tint = MusicTextPrimary, modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            val batch = songs.filter { it.id in selectedIds }
                            onDeleteMultiple(batch)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Eliminar", tint = LocalAuraPalette.current.danger, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item(key = "songs_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    text = "${songs.size} canciones",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.sp,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    color = LocalAuraPalette.current.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hiddenSongsCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 40.dp)
                                            .clickable { onShowHiddenSongs() }
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = "Ocultas ($hiddenSongsCount)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MusicAccent
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (currentSongIndex >= 0) {
                                    Surface(
                                        onClick = {
                                            val targetIndex = if (isGridView) (currentSongIndex / 4) + 1 else currentSongIndex + 1
                                            scope.launch { listState.animateScrollToItem(targetIndex) }
                                        },
                                        color = MusicCardBg,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MusicBorder),
                                        modifier = Modifier.heightIn(min = 40.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MyLocation,
                                                contentDescription = "Ir a canción actual",
                                                tint = MusicAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    onClick = onPlayAll,
                                    color = MusicCardBg,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MusicBorder),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = MusicAccent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = "Todo",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MusicTextPrimary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Surface(
                                    onClick = onShuffle,
                                    color = MusicCardBg,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MusicBorder),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = null,
                                            tint = MusicAccent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = "Aleatorio",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MusicTextPrimary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Surface(
                                    onClick = onToggleGridView,
                                    color = if (isGridView) MusicAccent.copy(alpha = 0.16f) else MusicCardBg,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (isGridView) MusicAccent else MusicBorder),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                            contentDescription = if (isGridView) "Vista lista" else "Vista cuadrícula",
                                            tint = if (isGridView) MusicAccent else MusicTextPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isGridView) {
                        items(
                            items = songRows,
                            key = { row -> "song_grid_row_${row.first().id}" },
                            contentType = { "song_grid_row" }
                        ) { rowSongs ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowSongs.forEach { song ->
                                    androidx.compose.runtime.key(song.id) {
                                        val isCurrent = currentSong?.id == song.id
                                        val isSelected = selectedIds.contains(song.id)
                                        SongGridCell(
                                            song = song,
                                            isCurrent = isCurrent,
                                            isPlaying = isCurrent && isPlaying,
                                            inSelectionMode = inSelectionMode,
                                            isSelected = isSelected,
                                            onClick = {
                                                if (inSelectionMode) {
                                                    selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                                } else {
                                                    onSongClick(song)
                                                }
                                            },
                                            onLongClick = {
                                                selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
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
                        items(songs, key = { it.id }, contentType = { "song_item" }) { song ->
                            val isCurrent = currentSong?.id == song.id
                            val isSelected = selectedIds.contains(song.id)
                            LarkSongRow(
                                song = song,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                inSelectionMode = inSelectionMode,
                                isSelected = isSelected,
                                lrcKeys = lrcKeys,
                                showAlphabetPadding = false,
                                onClick = {
                                    if (inSelectionMode) {
                                        selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                    } else {
                                        onSongClick(song)
                                    }
                                },
                                onLongClick = {
                                    selectedIds = if (isSelected) selectedIds - song.id else selectedIds + song.id
                                },
                                onPlayNext = { onPlayNext(song) },
                                onAddToQueue = { onAddToQueue(song) },
                                onAddToPlaylist = { onAddToPlaylist(song) },
                                onEditTags = { onEditTags(song) },
                                onShowDetails = { onShowDetails(song) },
                                onStandardize = { onStandardize(song) },
                                onShare = { onShare(song) },
                                onHide = { onHide(song) },
                                onDelete = { onDelete(song) }
                            )
                        }
                    }
                }

                AuraFastScroller(
                    listState = listState,
                    totalItems = if (isGridView) songRows.size else songs.size,
                    headerItemCount = 1,
                    labelForIndex = { idx ->
                        val songIdx = if (isGridView) idx * 4 else idx
                        val song = songs.getOrNull(songIdx)
                        if (song == null) {
                            null
                        } else if (showAlphabetIndex) {
                            val labelSource = if (currentSort == SongSort.ARTIST_ASC) song.artist else song.title
                            normalizeSortInitial(labelSource)
                        } else {
                            "#${songIdx + 1}"
                        }
                    }
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToTop,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = if ((if (isGridView) songRows.size else songs.size) >= 15) 44.dp else 16.dp, bottom = 16.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                        containerColor = MusicCardBg,
                        contentColor = MusicAccent
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Ir arriba")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongGridCell(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    inSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalAuraPalette.current
    val artModel = remember(song.id, song.path, song.albumArtUri) {
        com.amurayada.music.ui.utils.toArtModel(song)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.cardBg)
                .border(
                    width = if (isCurrent || isSelected) 1.5.dp else 0.5.dp,
                    color = when {
                        isSelected -> palette.accent
                        isCurrent -> palette.accent
                        else -> palette.border
                    },
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (artModel != null) {
                val artRequest = remember(song.id, song.path, song.albumArtUri) {
                    ImageRequest.Builder(context)
                        .data(artModel)
                        .size(240)
                        .crossfade(true)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                }
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = palette.textSecondary.copy(alpha = 0.65f),
                    modifier = Modifier.size(26.dp)
                )
            }

            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (isPlaying) 0.45f else 0.28f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isPlaying) {
                        EqualizerIndicator(
                            isAnimating = true,
                            color = palette.accent,
                            maxHeight = 18.dp,
                            barCount = 3,
                            barWidth = 2.5.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "En pausa",
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (inSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) palette.accent else Color.Black.copy(alpha = 0.55f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) palette.accent else Color.White.copy(alpha = 0.75f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Seleccionada",
                            tint = palette.onAccent,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = song.title,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isCurrent) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
