package com.amurayada.music.ui.screens.music
import coil3.request.crossfade

import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.amurayada.music.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.amurayada.music.data.model.Album
import com.amurayada.music.data.model.Artist
import com.amurayada.music.data.model.PlaybackState
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.ui.components.auraPressFeedback
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.components.auraPressFeedback
import com.amurayada.music.data.model.SongSort
import com.amurayada.music.ui.components.AddToPlaylistSheet
import com.amurayada.music.ui.components.EqualizerIndicator
import com.amurayada.music.ui.viewmodel.LibraryViewModel
import com.amurayada.music.ui.viewmodel.PlaybackViewModel
import com.amurayada.music.ui.viewmodel.PlaylistViewModel
import com.amurayada.music.utils.FilenameStandardizer
import java.io.File

internal val MusicAccent @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.accent
internal val MusicOnAccent @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.onAccent
internal val MusicCardBg @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.cardBg
internal val MusicCardActive @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.cardBgActive
internal val MusicBorder @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.border
internal val MusicTextPrimary @Composable get() = com.amurayada.music.ui.theme.LocalAuraPalette.current.textPrimary

internal fun normalizeDateAddedToSeconds(raw: Long): Long =
    if (raw > 10_000_000_000L) raw / 1000L else raw

private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

internal fun normalizeSortKey(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    val nfd = java.text.Normalizer.normalize(trimmed, java.text.Normalizer.Form.NFD)
    return COMBINING_MARKS_REGEX.replace(nfd, "").lowercase(java.util.Locale.ROOT)
}

internal fun normalizeSortInitial(text: String): String {
    val normalized = normalizeSortKey(text)
    val first = normalized.firstOrNull()?.uppercaseChar()
    return if (first != null && first in 'A'..'Z') first.toString() else "#"
}

enum class LarkCategory(@androidx.annotation.StringRes val labelRes: Int) {
    CANCIONES(com.amurayada.music.R.string.tab_songs),
    PLAYLISTS(com.amurayada.music.R.string.tab_playlists),
    CARPETAS(com.amurayada.music.R.string.tab_folders),
    ALBUMES(com.amurayada.music.R.string.tab_albums),
    ARTISTAS(com.amurayada.music.R.string.tab_artists)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LarkStyleMusicScreen(
    libraryViewModel: LibraryViewModel,
    playbackViewModel: PlaybackViewModel,
    playlistViewModel: PlaylistViewModel,
    onEqualizerClick: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit = {},
    onAlbumClick: (com.amurayada.music.data.model.Album) -> Unit = {},
    onArtistClick: (com.amurayada.music.data.model.Artist) -> Unit = {},
    onFolderClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentSong = playbackViewModel.currentSong
    val isPlaying = playbackViewModel.isPlaying

    var selectedCategory by rememberSaveable { mutableStateOf(LarkCategory.CANCIONES) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearchActive by rememberSaveable { mutableStateOf(false) }
    var isPlaylistsManualReorder by remember { mutableStateOf(false) }
    val currentSort = libraryViewModel.songSortOrder
    var showSortDialog by remember { mutableStateOf(false) }
    var songForPlaylist by remember { mutableStateOf<Song?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var createPlaylistParentId by remember { mutableStateOf<Long?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }
    var playlistToMove by remember { mutableStateOf<Playlist?>(null) }
    var playlistToRename by remember { mutableStateOf<Playlist?>(null) }
    var renamePlaylistText by remember { mutableStateOf("") }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var songToDelete by remember { mutableStateOf<Song?>(null) }
    var songToEditTags by remember { mutableStateOf<Song?>(null) }
    var songForDetails by remember { mutableStateOf<Song?>(null) }
    var showHiddenSongsDialog by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(libraryViewModel.isLoading) {
        if (!libraryViewModel.isLoading) {
            isRefreshing = false
        }
    }

    val rawSongs = remember(
        libraryViewModel.songs,
        libraryViewModel.hiddenSongIds,
        libraryViewModel.deletedSongPaths,
        libraryViewModel.filterShortAudio
    ) {
        val normDeletedPaths = libraryViewModel.deletedSongPaths.mapTo(HashSet()) { it.lowercase() }
        libraryViewModel.songs.filter {
            val lower = it.path.lowercase()
            val isVideo = com.amurayada.music.ui.screens.downloads.isDownloadedVideoSong(it)
            val passesDuration = !libraryViewModel.filterShortAudio || it.duration <= 0L || it.duration >= 15_000L
            !isVideo &&
                passesDuration &&
                !libraryViewModel.hiddenSongIds.contains(it.id) &&
                (it.path.isBlank() || !normDeletedPaths.contains(lower))
        }
    }
    val playlists by playlistViewModel.playlists.collectAsState()
    var songsForPlaylist by remember { mutableStateOf<List<Song>>(emptyList()) }

    BackHandler(enabled = selectedCategory != LarkCategory.CANCIONES) {
        selectedCategory = LarkCategory.CANCIONES
    }
    BackHandler(enabled = isSearchActive) {
        isSearchActive = false
        searchQuery = ""
    }

    // Filtrar y ordenar canciones locales
    val displayedSongs = remember(rawSongs, searchQuery, currentSort) {
        val filtered = if (searchQuery.isBlank()) {
            rawSongs
        } else {
            val q = normalizeSortKey(searchQuery)
            rawSongs.filter {
                normalizeSortKey(it.title).contains(q) ||
                    normalizeSortKey(it.artist).contains(q) ||
                    normalizeSortKey(it.album).contains(q)
            }
        }
        when (currentSort) {
            SongSort.RECENT -> filtered.sortedByDescending { normalizeDateAddedToSeconds(it.dateAdded) }
            SongSort.NAME_ASC -> filtered.sortedBy { normalizeSortKey(it.title) }
            SongSort.NAME_DESC -> filtered.sortedByDescending { normalizeSortKey(it.title) }
            SongSort.ARTIST_ASC -> filtered.sortedBy { normalizeSortKey(it.artist) }
            SongSort.DURATION_DESC -> filtered.sortedByDescending { it.duration }
        }
    }

    // Agrupación optimizada por carpetas locales sin depender de reproductores externos
    val folderGroups = remember(rawSongs) {
        rawSongs.groupBy { song ->
            val p = song.path
            when {
                p.startsWith("/") -> {
                    val lastSlash = p.lastIndexOf('/')
                    if (lastSlash > 0) {
                        val prevSlash = p.lastIndexOf('/', lastSlash - 1)
                        if (prevSlash >= 0) p.substring(prevSlash + 1, lastSlash) else "Almacenamiento Interno"
                    } else "Almacenamiento Interno"
                }
                p.startsWith("content://") -> "OmniVault"
                else -> "Almacenamiento Interno"
            }
        }.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Song>>> { it.key.equals("OmniVault", ignoreCase = true) }
                    .thenByDescending { it.value.size }
                    .thenBy { it.key.lowercase() }
            )
            .associate { it.key to it.value }
    }

    val neonCyan = MusicAccent
    val neonGreen = com.amurayada.music.ui.theme.LocalAuraPalette.current.accentGreen
    val titaniumCard = MusicCardBg

    val snackbarHostState = remember { SnackbarHostState() }
    val rootScope = rememberCoroutineScope()
    val prefsRepo = remember {
        (context.applicationContext as? com.amurayada.music.MusicApplication)?.appContainer?.preferencesRepository
            ?: com.amurayada.music.data.repository.SharedPreferencesRepositoryImpl(context)
    }
    var searchHistory by remember { mutableStateOf(prefsRepo.getMusicSearchHistory()) }
    var isSongsGridView by remember { mutableStateOf(prefsRepo.isSongsGridView()) }
    var isPlaylistsGridView by remember { mutableStateOf(prefsRepo.isPlaylistFoldersGridView()) }
    val saveSearchQuery: (String) -> Unit = { q ->
        searchHistory = prefsRepo.saveMusicSearchQuery(q)
    }
    var songsToDeleteBatch by remember { mutableStateOf<List<Song>>(emptyList()) }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        // 1. Barra Superior Estilo Lark Player con Nombre Aura Player
        if (!isSearchActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(neonGreen, neonCyan, Color(0xFF7C4DFF))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Aura Player",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MusicTextPrimary,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { isSearchActive = true },
                        enabled = !isPlaylistsManualReorder,
                        modifier = Modifier.auraPressFeedback(pressedScale = 0.88f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.music_search_desc),
                            tint = if (isPlaylistsManualReorder) MusicTextPrimary.copy(alpha = 0.35f) else MusicTextPrimary
                        )
                    }
                    IconButton(
                        onClick = { showSortDialog = true },
                        modifier = Modifier.auraPressFeedback(pressedScale = 0.88f)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = stringResource(R.string.music_sort_desc),
                            tint = MusicTextPrimary
                        )
                    }
                    IconButton(
                        onClick = onEqualizerClick,
                        modifier = Modifier.auraPressFeedback(pressedScale = 0.88f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.music_eq_desc),
                            tint = neonCyan
                        )
                    }
                }
            }
        } else {
            // Buscador activo en vivo (cápsula compacta de 1 línea)
            val searchFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                searchFocusRequester.requestFocus()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = CircleShape,
                    color = titaniumCard,
                    border = BorderStroke(
                        1.dp,
                        if (searchQuery.isNotEmpty()) neonCyan.copy(alpha = 0.65f) else MusicTextPrimary.copy(alpha = 0.12f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = neonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.music_search_placeholder),
                                    color = Color.Gray,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val searchFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    imeAction = androidx.compose.ui.text.input.ImeAction.Search
                                ),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                    onSearch = {
                                        if (searchQuery.isNotBlank()) saveSearchQuery(searchQuery)
                                        searchFocusManager.clearFocus()
                                    }
                                ),
                                textStyle = TextStyle(
                                    color = MusicTextPrimary,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(neonCyan),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clickable { searchQuery = "" },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(MusicTextPrimary.copy(alpha = 0.10f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.action_clear),
                                        tint = MusicTextPrimary.copy(alpha = 0.75f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = neonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            isSearchActive = false
                            searchQuery = ""
                        }
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                )
            }
            if (searchQuery.isBlank() && searchHistory.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(searchHistory, key = { it }, contentType = { "search_history" }) { recent ->
                        AssistChip(
                            onClick = { searchQuery = recent },
                            label = { Text(recent, fontSize = 12.sp, maxLines = 1) },
                            leadingIcon = {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        )
                    }
                }
            }
        }

        // 2. Chips de Categorías (Canciones, Playlists, Carpetas, Álbumes, Artistas)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(LarkCategory.entries, key = { it.name }, contentType = { "category_chip" }) { category ->
                val selected = selectedCategory == category
                val chipBg by androidx.compose.animation.animateColorAsState(
                    if (selected) neonCyan else titaniumCard,
                    androidx.compose.animation.core.tween(160),
                    label = "music_chip_bg"
                )
                val chipBorder by androidx.compose.animation.animateColorAsState(
                    if (selected) neonCyan else MusicBorder,
                    androidx.compose.animation.core.tween(160),
                    label = "music_chip_border"
                )
                val chipText by androidx.compose.animation.animateColorAsState(
                    if (selected) MusicOnAccent else MusicTextPrimary.copy(alpha = 0.85f),
                    androidx.compose.animation.core.tween(160),
                    label = "music_chip_text"
                )
                Surface(
                    onClick = { selectedCategory = category },
                    shape = RoundedCornerShape(20.dp),
                    color = chipBg,
                    border = androidx.compose.foundation.BorderStroke(1.dp, chipBorder),
                    modifier = Modifier.auraPressFeedback(pressedScale = 0.94f)
                ) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(category.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = chipText,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // 3. Contenido según categoría seleccionada (Crossfade suave + estado de scroll preservado)
        val musicTabStateHolder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        androidx.compose.animation.Crossfade(
            targetState = selectedCategory,
            animationSpec = androidx.compose.animation.core.tween(150),
            label = "music_subtab_crossfade",
            modifier = Modifier.weight(1f)
        ) { activeCategory ->
            musicTabStateHolder.SaveableStateProvider(activeCategory.name) {
                when (activeCategory) {
            LarkCategory.CANCIONES -> {
                SongsListContent(
                    songs = displayedSongs,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                    currentSort = currentSort,
                    searchQuery = searchQuery,
                    onClearSearch = { searchQuery = "" },
                    isGridView = isSongsGridView,
                    onToggleGridView = {
                        val next = !isSongsGridView
                        isSongsGridView = next
                        prefsRepo.setSongsGridView(next)
                    },
                    lrcKeys = libraryViewModel.lrcKeys,
                    hiddenSongsCount = libraryViewModel.hiddenSongs.size,
                    isInitialLoading = libraryViewModel.isLoading && displayedSongs.isEmpty() && searchQuery.isBlank(),
                    isRefreshing = isRefreshing,
                    onRefresh = {
                        isRefreshing = true
                        libraryViewModel.loadLibrary()
                    },
                    onShowHiddenSongs = { showHiddenSongsDialog = true },
                    onSongClick = { song ->
                        if (isSearchActive && searchQuery.isNotBlank()) saveSearchQuery(searchQuery)
                        playbackViewModel.playSong(song, displayedSongs)
                    },
                    onPlayAll = {
                        if (displayedSongs.isNotEmpty()) {
                            playbackViewModel.playSong(displayedSongs.first(), displayedSongs)
                        }
                    },
                    onShuffle = {
                        if (displayedSongs.isNotEmpty()) {
                            val shuffled = displayedSongs.shuffled()
                            playbackViewModel.playSong(shuffled.first(), shuffled)
                        }
                    },
                    onEditTags = { song -> songToEditTags = song },
                    onShowDetails = { song -> songForDetails = song },
                    onPlayNext = { song ->
                        playbackViewModel.playNext(song)
                        Toast.makeText(context, "Se reproducirá a continuación", Toast.LENGTH_SHORT).show()
                    },
                    onAddToQueue = { song ->
                        playbackViewModel.addToQueue(song)
                        Toast.makeText(context, "Añadido a la cola", Toast.LENGTH_SHORT).show()
                    },
                    onAddToPlaylist = { song ->
                        songForPlaylist = song
                    },
                    onAddMultipleToQueue = { songsBatch ->
                        songsBatch.forEach { playbackViewModel.addToQueue(it) }
                        Toast.makeText(context, "${songsBatch.size} canciones añadidas a la cola", Toast.LENGTH_SHORT).show()
                    },
                    onAddMultipleToPlaylist = { songsBatch ->
                        songsForPlaylist = songsBatch
                    },
                    onHideMultiple = { songsBatch ->
                        val ids = songsBatch.map { it.id }
                        libraryViewModel.hideSongs(ids)
                        rootScope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "${songsBatch.size} canciones ocultadas",
                                actionLabel = "Deshacer",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                libraryViewModel.unhideSongs(ids)
                            }
                        }
                    },
                    onDeleteMultiple = { songsBatch ->
                        songsToDeleteBatch = songsBatch
                    },
                    onStandardize = { song ->
                        if (song.path.startsWith("content://")) {
                            Toast.makeText(context, "Usa 'Estandarizar nombres' en Ajustes para archivos MediaStore", Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val f = File(song.path)
                                val message = if (!f.exists()) {
                                    "Archivo no encontrado"
                                } else {
                                    val clean = FilenameStandardizer.standardizeTitle(f.nameWithoutExtension)
                                        .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                                        .replace(Regex("\\s+"), " ")
                                        .trim()
                                    val parent = f.parentFile
                                    if (parent == null || clean.isBlank() || clean == f.nameWithoutExtension) {
                                        "El nombre ya está estandarizado"
                                    } else {
                                        val targetName = if (f.extension.isNotBlank()) "$clean.${f.extension}" else clean
                                        val target = File(parent, targetName)
                                        val isCaseOnlyRename = target.absolutePath.equals(f.absolutePath, ignoreCase = true)
                                        if (!isCaseOnlyRename && target.exists()) {
                                            "Ya existe un archivo llamado $targetName"
                                        } else if (f.renameTo(target)) {
                                            val scanPaths = mutableListOf(f.absolutePath, target.absolutePath)
                                            val oldLrc = File(parent, "${f.nameWithoutExtension}.lrc")
                                            val newLrc = File(parent, "$clean.lrc")
                                            if (oldLrc.exists() && oldLrc.renameTo(newLrc)) {
                                                scanPaths.add(oldLrc.absolutePath)
                                                scanPaths.add(newLrc.absolutePath)
                                            }
                                            val oldJpg = File(parent, "${f.nameWithoutExtension}.jpg")
                                            val newJpg = File(parent, "$clean.jpg")
                                            if (oldJpg.exists() && oldJpg.renameTo(newJpg)) {
                                                scanPaths.add(oldJpg.absolutePath)
                                                scanPaths.add(newJpg.absolutePath)
                                            }
                                            libraryViewModel.updateDownloadedPathAndTitle(f.absolutePath, target.absolutePath, clean)
                                            MediaScannerConnection.scanFile(context, scanPaths.toTypedArray(), null, null)
                                            libraryViewModel.loadLibrary()
                                            "Nombre estandarizado: $clean"
                                        } else {
                                            "No se pudo renombrar el archivo"
                                        }
                                    }
                                }
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    onShare = { song ->
                        try {
                            val uri = if (song.path.startsWith("content://")) {
                                android.net.Uri.parse(song.path)
                            } else {
                                val file = File(song.path)
                                if (!file.exists()) {
                                    Toast.makeText(context, "Archivo no encontrado", Toast.LENGTH_SHORT).show()
                                    return@SongsListContent
                                }
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            }
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "audio/*"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = android.content.ClipData.newRawUri(song.title, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            val chooser = Intent.createChooser(shareIntent, "Compartir canción").apply {
                                clipData = android.content.ClipData.newRawUri(song.title, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(chooser)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Error al compartir: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onHide = { song ->
                        libraryViewModel.hideSong(song.id)
                        rootScope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "Canción ocultada",
                                actionLabel = "Deshacer",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                libraryViewModel.unhideSong(song.id)
                            }
                        }
                    },
                    onDelete = { song ->
                        val isPrivateFile = song.path.contains(context.packageName)
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && !isPrivateFile) {
                            val title = song.title
                            libraryViewModel.deleteSong(song, context) {
                                playbackViewModel.removeFromQueue(song)
                                playlistViewModel.playlists.value.forEach { playlist ->
                                    if (playlist.songIds.contains(song.id)) {
                                        playlistViewModel.removeSongFromPlaylist(playlist.id, song.id)
                                    }
                                }
                                Toast.makeText(context, "Canción eliminada: $title", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            songToDelete = song
                        }
                    }
                )
            }

            LarkCategory.PLAYLISTS -> {
                PlaylistsContent(
                    playlists = playlists,
                    allSongs = rawSongs,
                    searchQuery = searchQuery,
                    currentSongId = currentSong?.id,
                    isPlaying = isPlaying,
                    isGridView = isPlaylistsGridView,
                    onToggleGridView = {
                        val next = !isPlaylistsGridView
                        isPlaylistsGridView = next
                        prefsRepo.setPlaylistFoldersGridView(next)
                    },
                    onCreatePlaylist = { parentFolderId ->
                        createPlaylistParentId = parentFolderId
                        showCreatePlaylistDialog = true
                    },
                    onPlaylistClick = onPlaylistClick,
                    onPlayPlaylist = { playlist ->
                        val songMap = rawSongs.associateBy { it.id }
                        val pSongs = playlist.songIds.mapNotNull { songMap[it] }
                        if (pSongs.isNotEmpty()) {
                            playbackViewModel.playSong(pSongs.first(), pSongs)
                            Toast.makeText(context, "Reproduciendo ${playlist.name}", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "La playlist está vacía", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onPlayFolderSongs = { folder, allSongIds ->
                        val songMap = rawSongs.associateBy { it.id }
                        val fSongs = allSongIds.mapNotNull { songMap[it] }
                        if (fSongs.isNotEmpty()) {
                            playbackViewModel.playSong(fSongs.first(), fSongs)
                            Toast.makeText(context, "Reproduciendo carpeta ${folder.name}", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Esta carpeta no tiene canciones", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onMovePlaylistToFolder = { playlist ->
                        playlistToMove = playlist
                    },
                    onUpdatePlaylistArtwork = { playlist, uri ->
                        playlistViewModel.updatePlaylistArtwork(playlist.id, uri)
                    },
                    onDuplicatePlaylist = { playlist ->
                        playlistViewModel.duplicatePlaylist(playlist.id)
                        Toast.makeText(context, "Playlist duplicada", Toast.LENGTH_SHORT).show()
                    },
                    onRenamePlaylist = { playlist ->
                        playlistToRename = playlist
                        renamePlaylistText = playlist.name
                    },
                    onDeletePlaylist = { playlist ->
                        playlistToDelete = playlist
                    },
                    onExportPlaylistsJson = { playlistViewModel.exportPlaylistsJson() },
                    onImportPlaylistsJson = { jsonText, onDone ->
                        playlistViewModel.importPlaylistsJson(jsonText, onDone)
                    },
                    onReorderPlaylists = { orderedIds ->
                        playlistViewModel.reorderPlaylists(orderedIds)
                    },
                    onManualReorderModeChanged = { active ->
                        isPlaylistsManualReorder = active
                        if (active && isSearchActive) {
                            isSearchActive = false
                            searchQuery = ""
                        }
                    }
                )
            }

            LarkCategory.CARPETAS -> {
                FoldersContent(
                    folderGroups = folderGroups,
                    searchQuery = searchQuery,
                    onFolderClick = { folderName, songs ->
                        val folderPath = if (folderName.equals("OmniVault", ignoreCase = true)) {
                            "OmniVault"
                        } else {
                            songs.firstOrNull { it.path.startsWith("/") }?.path?.let { p ->
                                val idx = p.lastIndexOf('/')
                                if (idx > 0) p.substring(0, idx) else folderName
                            } ?: folderName
                        }
                        onFolderClick(folderPath)
                    }
                )
            }

            LarkCategory.ALBUMES -> {
                AlbumsContent(
                    albums = libraryViewModel.albums,
                    searchQuery = searchQuery,
                    onAlbumClick = onAlbumClick
                )
            }

            LarkCategory.ARTISTAS -> {
                ArtistsContent(
                    artists = libraryViewModel.artists,
                    searchQuery = searchQuery,
                    onArtistClick = onArtistClick
                )
            }
                }
            }
        }
    }
    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 16.dp)
    )
    }

    LarkMusicDialogsHost(
        libraryViewModel = libraryViewModel,
        playlistViewModel = playlistViewModel,
        playbackViewModel = playbackViewModel,
        playlists = playlists,
        currentSort = currentSort,
        songsToDeleteBatch = songsToDeleteBatch,
        onClearSongsToDeleteBatch = { songsToDeleteBatch = emptyList() },
        showSortDialog = showSortDialog,
        onDismissSortDialog = { showSortDialog = false },
        songForPlaylist = songForPlaylist,
        onClearSongForPlaylist = { songForPlaylist = null },
        songsForPlaylist = songsForPlaylist,
        onClearSongsForPlaylist = { songsForPlaylist = emptyList() },
        showCreatePlaylistDialog = showCreatePlaylistDialog,
        onShowCreatePlaylistDialogChange = { showCreatePlaylistDialog = it },
        createPlaylistParentId = createPlaylistParentId,
        onClearCreatePlaylistParentId = { createPlaylistParentId = null },
        newPlaylistName = newPlaylistName,
        playlistToMove = playlistToMove,
        onClearPlaylistToMove = { playlistToMove = null },
        onNewPlaylistNameChange = { newPlaylistName = it },
        playlistToRename = playlistToRename,
        onClearPlaylistToRename = { playlistToRename = null },
        renamePlaylistText = renamePlaylistText,
        onRenamePlaylistTextChange = { renamePlaylistText = it },
        playlistToDelete = playlistToDelete,
        onClearPlaylistToDelete = { playlistToDelete = null },
        songToDelete = songToDelete,
        onClearSongToDelete = { songToDelete = null },
        songToEditTags = songToEditTags,
        onClearSongToEditTags = { songToEditTags = null },
        songForDetails = songForDetails,
        onClearSongForDetails = { songForDetails = null },
        showHiddenSongsDialog = showHiddenSongsDialog,
        onDismissHiddenSongsDialog = { showHiddenSongsDialog = false }
    )
}

/**
 * Vista de lista de canciones idéntica a Lark Player:
 * Fila compacta con carátula, título en negrita, insignia [LETRAS] y 3 puntos de opciones.
 */
