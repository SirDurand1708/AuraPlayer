package com.amurayada.music.ui.screens.music

import android.net.Uri
import android.widget.Toast
import coil3.request.crossfade
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

@Composable
internal fun PlaylistsContent(
    playlists: List<Playlist>,
    smartPlaylists: List<Playlist> = emptyList(),
    allSongs: List<Song>,
    searchQuery: String = "",
    currentSongId: Long? = null,
    isPlaying: Boolean = false,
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
    onImportPlaylistsJson: (String, (Int) -> Unit) -> Unit = { _, cb -> cb(0) }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val validSongIds = remember(allSongs) { allSongs.map { it.id }.toSet() }
    val songMap = remember(allSongs) { allSongs.associateBy { it.id } }
    var sortMode by rememberSaveable { mutableIntStateOf(0) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var openedFolderId by rememberSaveable { mutableStateOf<Long?>(null) }
    var artworkTargetPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }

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

    BackHandler(enabled = openedFolder != null) {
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
        when (sortMode) {
            1 -> filtered.sortedWith(compareByDescending<Playlist> { it.isFolder }.thenBy { it.name.lowercase() })
            2 -> filtered.sortedWith(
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
            else -> filtered.sortedWith(compareByDescending<Playlist> { it.isFolder }.thenByDescending { it.dateCreated })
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
                "$rootFoldersCount ${if (rootFoldersCount == 1) "carpeta" else "carpetas"} · $rootPlaylistsCount ${if (rootPlaylistsCount == 1) "playlist" else "playlists"} · $totalUniqueSongs $songsUnit"
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Subencabezado Editorial Ultra-Denso (Stitch Opción 4) — fijado sobre la lista
        if (openedFolder != null) {
            val subCount = childMap[openedFolder.id].orEmpty().size
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Playlists",
                                fontSize = 12.sp,
                                color = Color.Gray,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.clickable { openedFolderId = null }
                            )
                            Text(
                                text = " / ",
                                fontSize = 12.sp,
                                color = Color.Gray,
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
                            color = Color.Gray,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canPlayFolder = folderAllSongIds.isNotEmpty()
                    Surface(
                        onClick = { onPlayFolderSongs(openedFolder, folderAllSongIds) },
                        enabled = canPlayFolder,
                        shape = CircleShape,
                        color = if (canPlayFolder) MusicAccent else MusicAccent.copy(alpha = 0.3f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Reproducir todo",
                                tint = Color(0xFF060A10),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { onCreatePlaylist(openedFolder.id) },
                        shape = CircleShape,
                        color = MusicCardBg,
                        border = BorderStroke(1.dp, MusicBorder),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Crear subplaylist",
                                tint = MusicTextPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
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
                    color = Color.Gray,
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
                                tint = Color(0xFF060A10),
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
                                tint = if (canExport) MusicTextPrimary else Color.Gray.copy(alpha = 0.5f),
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
                    Box {
                        Surface(
                            onClick = { sortMenuExpanded = true },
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
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            listOf(
                                0 to "Recientes",
                                1 to "A-Z",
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
                                    onClick = {
                                        sortMode = mode
                                        sortMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MusicBorder.copy(alpha = 0.6f)
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

        if (visiblePlaylists.isEmpty()) {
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
                            tint = Color.Gray.copy(alpha = 0.4f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = when {
                                searchQuery.isNotBlank() -> "Sin resultados para \"$searchQuery\""
                                openedFolder != null -> "Esta carpeta aún no tiene subplaylists"
                                else -> "No tienes playlists todavía"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray
                        )
                    }
                }
            }
        }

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
                            color = Color.Gray,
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
                                text = { Text(if (playlist.isFolder) "Eliminar carpeta" else "Eliminar playlist", color = Color(0xFFFF5252)) },
                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFFF5252)) },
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
