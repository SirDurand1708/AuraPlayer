package com.amurayada.music.ui.screens.music

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.model.SongSort
import com.amurayada.music.ui.components.AddToPlaylistSheet
import com.amurayada.music.ui.viewmodel.LibraryViewModel
import com.amurayada.music.ui.viewmodel.PlaybackViewModel
import com.amurayada.music.ui.viewmodel.PlaylistViewModel

@Composable
internal fun LarkMusicDialogsHost(
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel,
    playbackViewModel: PlaybackViewModel,
    playlists: List<Playlist>,
    currentSort: SongSort,
    songsToDeleteBatch: List<Song>,
    onClearSongsToDeleteBatch: () -> Unit,
    showSortDialog: Boolean,
    onDismissSortDialog: () -> Unit,
    songForPlaylist: Song?,
    onClearSongForPlaylist: () -> Unit,
    songsForPlaylist: List<Song>,
    onClearSongsForPlaylist: () -> Unit,
    showCreatePlaylistDialog: Boolean,
    onShowCreatePlaylistDialogChange: (Boolean) -> Unit,
    createPlaylistParentId: Long? = null,
    onClearCreatePlaylistParentId: () -> Unit = {},
    newPlaylistName: String,
    onNewPlaylistNameChange: (String) -> Unit,
    playlistToMove: Playlist? = null,
    onClearPlaylistToMove: () -> Unit = {},
    playlistToRename: Playlist?,
    onClearPlaylistToRename: () -> Unit,
    renamePlaylistText: String,
    onRenamePlaylistTextChange: (String) -> Unit,
    playlistToDelete: Playlist?,
    onClearPlaylistToDelete: () -> Unit,
    songToDelete: Song?,
    onClearSongToDelete: () -> Unit,
    songToEditTags: Song?,
    onClearSongToEditTags: () -> Unit,
    songForDetails: Song?,
    onClearSongForDetails: () -> Unit,
    showHiddenSongsDialog: Boolean,
    onDismissHiddenSongsDialog: () -> Unit
) {
    val context = LocalContext.current
    val palette = com.amurayada.music.ui.theme.LocalAuraPalette.current
    val dangerOnContainer = if (palette.isDark) Color(0xFF1A0505) else Color.White

    if (songsToDeleteBatch.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onClearSongsToDeleteBatch,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("¿Eliminar ${songsToDeleteBatch.size} canciones?", fontWeight = FontWeight.Bold) },
            text = { Text("Se eliminarán permanentemente los archivos seleccionados de tu dispositivo.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer),
                    onClick = {
                        val batch = songsToDeleteBatch
                        onClearSongsToDeleteBatch()
                        libraryViewModel.deleteSongsBatch(batch, context) { deletedList ->
                            if (deletedList.isNotEmpty()) {
                                val deletedIds = deletedList.mapTo(HashSet()) { it.id }
                                playbackViewModel.removeSongsFromQueue(deletedIds)
                                playlistViewModel.playlists.value.forEach { playlist ->
                                    playlist.songIds.filter { it in deletedIds }.forEach { sid ->
                                        playlistViewModel.removeSongFromPlaylist(playlist.id, sid)
                                    }
                                }
                                Toast.makeText(context, "${deletedList.size} canciones eliminadas", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text("Eliminar", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onClearSongsToDeleteBatch) {
                    Text("Cancelar", color = palette.textSecondary)
                }
            }
        )
    }

    // Diálogo de ordenamiento
    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = onDismissSortDialog,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Ordenar música por", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SongSort.entries.forEach { sort ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    libraryViewModel.setSongSort(sort)
                                    onDismissSortDialog()
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = currentSort == sort,
                                onClick = {
                                    libraryViewModel.setSongSort(sort)
                                    onDismissSortDialog()
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(sort.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { libraryViewModel.setFilterShortAudio(!libraryViewModel.filterShortAudio) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ocultar audios cortos", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Filtra tonos y notas (< 15 s)", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Switch(
                            checked = libraryViewModel.filterShortAudio,
                            onCheckedChange = { libraryViewModel.setFilterShortAudio(it) }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { libraryViewModel.setFilterCallRecordings(!libraryViewModel.filterCallRecordings) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ocultar llamadas y notas de voz", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Filtra grabaciones de llamadas y WhatsApp", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Switch(
                            checked = libraryViewModel.filterCallRecordings,
                            onCheckedChange = { libraryViewModel.setFilterCallRecordings(it) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissSortDialog) {
                    Text("Cerrar")
                }
            }
        )
    }

    val songPlaylistsOnly = remember(playlists) { playlists.filter { !it.isFolder } }
    val folderPlaylistsOnly = remember(playlists) { playlists.filter { it.isFolder } }

    // Diálogo para añadir canción a playlist
    if (songForPlaylist != null && !showCreatePlaylistDialog) {
        val targetSong = songForPlaylist
        AddToPlaylistSheet(
            playlists = songPlaylistsOnly,
            onDismiss = onClearSongForPlaylist,
            onPlaylistSelected = { playlist ->
                playlistViewModel.addSongToPlaylist(playlist.id, targetSong.id)
                onClearSongForPlaylist()
                Toast.makeText(context, "Añadido a ${playlist.name}", Toast.LENGTH_SHORT).show()
            },
            onCreateNewPlaylist = {
                onShowCreatePlaylistDialogChange(true)
            }
        )
    }

    // Diálogo para añadir múltiples canciones a playlist
    if (songsForPlaylist.isNotEmpty() && !showCreatePlaylistDialog) {
        AddToPlaylistSheet(
            playlists = songPlaylistsOnly,
            onDismiss = onClearSongsForPlaylist,
            onPlaylistSelected = { playlist ->
                val count = songsForPlaylist.size
                playlistViewModel.addSongsToPlaylist(playlist.id, songsForPlaylist.map { it.id })
                onClearSongsForPlaylist()
                Toast.makeText(context, "$count canciones añadidas a ${playlist.name}", Toast.LENGTH_SHORT).show()
            },
            onCreateNewPlaylist = {
                onShowCreatePlaylistDialogChange(true)
            }
        )
    }

    // Diálogo para crear nueva playlist o carpeta de subplaylists
    if (showCreatePlaylistDialog) {
        val hasPendingSongs = songForPlaylist != null || songsForPlaylist.isNotEmpty()
        val allowFolderOption = createPlaylistParentId == null && !hasPendingSongs
        var createAsFolder by remember(showCreatePlaylistDialog, createPlaylistParentId, hasPendingSongs) {
            mutableStateOf(false)
        }
        val parentFolderName = remember(createPlaylistParentId, playlists) {
            createPlaylistParentId?.let { pid -> playlists.find { it.id == pid }?.name }
        }

        AlertDialog(
            onDismissRequest = {
                onShowCreatePlaylistDialogChange(false)
                onClearCreatePlaylistParentId()
                onNewPlaylistNameChange("")
            },
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = {
                Text(
                    when {
                        parentFolderName != null -> "Nueva subplaylist en \"$parentFolderName\""
                        createAsFolder -> "Nueva carpeta de subplaylists"
                        else -> "Nueva Playlist"
                    }
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (allowFolderOption) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { createAsFolder = false }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = !createAsFolder, onClick = { createAsFolder = false })
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Playlist de canciones", fontWeight = FontWeight.SemiBold)
                                    Text("Guarda canciones directamente", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { createAsFolder = true }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = createAsFolder, onClick = { createAsFolder = true })
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Carpeta de subplaylists", fontWeight = FontWeight.SemiBold)
                                    Text("Ej: Rock → Queen, Soda Stereo…", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = onNewPlaylistNameChange,
                        label = {
                            Text(if (createAsFolder) "Nombre de la carpeta" else "Nombre de la lista")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            val cleanName = newPlaylistName.trim()
                            val pendingIds = if (createAsFolder) emptyList() else buildList {
                                songForPlaylist?.let { add(it.id) }
                                addAll(songsForPlaylist.map { it.id })
                            }.distinct()
                            playlistViewModel.createPlaylist(
                                name = cleanName,
                                initialSongIds = pendingIds,
                                isFolder = createAsFolder,
                                parentId = if (createAsFolder) null else createPlaylistParentId
                            )
                            onClearSongForPlaylist()
                            onClearSongsForPlaylist()
                            onClearCreatePlaylistParentId()
                            onShowCreatePlaylistDialogChange(false)
                            val msg = when {
                                createAsFolder -> "Carpeta \"$cleanName\" creada"
                                parentFolderName != null -> "Subplaylist \"$cleanName\" creada"
                                pendingIds.isNotEmpty() -> "Playlist \"$cleanName\" creada con ${pendingIds.size} ${if (pendingIds.size == 1) "canción" else "canciones"}"
                                else -> "Playlist \"$cleanName\" creada"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onNewPlaylistNameChange("")
                        }
                    }
                ) {
                    Text("Crear")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    onShowCreatePlaylistDialogChange(false)
                    onClearCreatePlaylistParentId()
                    onNewPlaylistNameChange("")
                }) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Diálogo para mover una playlist a una carpeta (o a la raíz)
    playlistToMove?.let { pl ->
        AlertDialog(
            onDismissRequest = onClearPlaylistToMove,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Mover \"${pl.name}\"", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playlistViewModel.movePlaylistToFolder(pl.id, null)
                                    onClearPlaylistToMove()
                                    Toast.makeText(context, "Movida a la raíz", Toast.LENGTH_SHORT).show()
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = pl.parentId == null, onClick = {
                                playlistViewModel.movePlaylistToFolder(pl.id, null)
                                onClearPlaylistToMove()
                                Toast.makeText(context, "Movida a la raíz", Toast.LENGTH_SHORT).show()
                            })
                            Spacer(Modifier.width(8.dp))
                            Text("Raíz (sin carpeta)", fontWeight = FontWeight.Medium)
                        }
                    }
                    if (folderPlaylistsOnly.isEmpty()) {
                        item {
                            Text(
                                "Crea una carpeta de subplaylists primero para mover esta lista.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(folderPlaylistsOnly, key = { it.id }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        playlistViewModel.movePlaylistToFolder(pl.id, folder.id)
                                        onClearPlaylistToMove()
                                        Toast.makeText(context, "Movida a \"${folder.name}\"", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = pl.parentId == folder.id, onClick = {
                                    playlistViewModel.movePlaylistToFolder(pl.id, folder.id)
                                    onClearPlaylistToMove()
                                    Toast.makeText(context, "Movida a \"${folder.name}\"", Toast.LENGTH_SHORT).show()
                                })
                                Spacer(Modifier.width(8.dp))
                                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onClearPlaylistToMove) {
                    Text("Cerrar")
                }
            }
        )
    }

    // Diálogo para renombrar playlist
    playlistToRename?.let { pl ->
        AlertDialog(
            onDismissRequest = onClearPlaylistToRename,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Renombrar Playlist", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renamePlaylistText,
                    onValueChange = onRenamePlaylistTextChange,
                    label = { Text("Nuevo nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renamePlaylistText.isNotBlank()) {
                            playlistViewModel.renamePlaylist(pl.id, renamePlaylistText.trim())
                            onClearPlaylistToRename()
                            Toast.makeText(context, "Playlist renombrada", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = onClearPlaylistToRename) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Diálogo para eliminar playlist o carpeta de subplaylists
    playlistToDelete?.let { pl ->
        val childCount = remember(pl, playlists) {
            if (pl.isFolder) playlists.count { it.parentId == pl.id && !it.isFolder } else 0
        }
        if (pl.isFolder && childCount > 0) {
            AlertDialog(
                onDismissRequest = onClearPlaylistToDelete,
                containerColor = palette.cardBg,
                titleContentColor = palette.textPrimary,
                textContentColor = palette.textSecondary,
                title = { Text("¿Eliminar carpeta \"${pl.name}\"?", fontWeight = FontWeight.Bold) },
                text = {
                    Text("Esta carpeta contiene $childCount ${if (childCount == 1) "subplaylist" else "subplaylists"}. ¿Qué deseas hacer con ellas? Tus canciones originales no se borrarán del teléfono.")
                },
                confirmButton = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                playlistViewModel.deleteFolder(pl.id, deleteChildren = false)
                                onClearPlaylistToDelete()
                                Toast.makeText(context, "Carpeta eliminada; subplaylists movidas a la raíz", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Mover subplaylists a la raíz")
                        }
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer),
                            onClick = {
                                playlistViewModel.deleteFolder(pl.id, deleteChildren = true)
                                onClearPlaylistToDelete()
                                Toast.makeText(context, "Carpeta y subplaylists eliminadas", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Eliminar todo", fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = onClearPlaylistToDelete,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Cancelar")
                        }
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = onClearPlaylistToDelete,
                containerColor = palette.cardBg,
                titleContentColor = palette.textPrimary,
                textContentColor = palette.textSecondary,
                title = { Text(if (pl.isFolder) "¿Eliminar carpeta?" else "¿Eliminar Playlist?", fontWeight = FontWeight.Bold) },
                text = {
                    Text("¿Deseas eliminar \"${pl.name}\"? Las canciones originales no se borrarán de tu dispositivo.")
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer),
                        onClick = {
                            val name = pl.name
                            playlistViewModel.deletePlaylist(pl.id)
                            onClearPlaylistToDelete()
                            Toast.makeText(context, if (pl.isFolder) "Carpeta \"$name\" eliminada" else "Playlist \"$name\" eliminada", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Eliminar", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onClearPlaylistToDelete) {
                        Text("Cancelar")
                    }
                }
            )
        }
    }

    // Diálogo para eliminar canción del almacenamiento local
    songToDelete?.let { song ->
        AlertDialog(
            onDismissRequest = onClearSongToDelete,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("¿Eliminar canción del dispositivo?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Se eliminará permanentemente \"${song.title}\" de la memoria de tu dispositivo. Esta acción no se puede deshacer.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = dangerOnContainer),
                    onClick = {
                        val title = song.title
                        onClearSongToDelete()
                        libraryViewModel.deleteSong(song, context) {
                            playbackViewModel.removeFromQueue(song)
                            playlistViewModel.playlists.value.forEach { playlist ->
                                if (playlist.songIds.contains(song.id)) {
                                    playlistViewModel.removeSongFromPlaylist(playlist.id, song.id)
                                }
                            }
                            Toast.makeText(context, "Canción eliminada: $title", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Eliminar", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onClearSongToDelete) {
                    Text("Cancelar", color = palette.textSecondary)
                }
            }
        )
    }

    // Diálogo Editor de Etiquetas (JAudioTagger + MediaStore + DownloadDatabase + Imagen)
    songToEditTags?.let { song ->
        var editTitle by androidx.compose.runtime.saveable.rememberSaveable(song.id) { mutableStateOf(song.title) }
        var editArtist by androidx.compose.runtime.saveable.rememberSaveable(song.id) { mutableStateOf(song.artist) }
        var editAlbum by androidx.compose.runtime.saveable.rememberSaveable(song.id) { mutableStateOf(song.album) }
        var pickedArtUriStr by androidx.compose.runtime.saveable.rememberSaveable(song.id) { mutableStateOf<String?>(null) }
        val pickedArtUri = pickedArtUriStr?.let { Uri.parse(it) }
        var isLookingUpAlbum by remember(song.id) { mutableStateOf(false) }
        val lookupScope = rememberCoroutineScope()
        val artPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) pickedArtUriStr = uri.toString()
        }
        AlertDialog(
            onDismissRequest = onClearSongToEditTags,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Editar etiquetas", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = pickedArtUri ?: com.amurayada.music.ui.utils.toArtModel(song),
                            contentDescription = "Portada de la canción",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        OutlinedButton(
                            onClick = {
                                artPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        ) {
                            Text(if (pickedArtUri != null) "Imagen elegida" else "Cambiar imagen")
                        }
                    }
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Título") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editArtist,
                        onValueChange = { editArtist = it },
                        label = { Text("Artista") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editAlbum,
                        onValueChange = { editAlbum = it },
                        label = { Text("Álbum") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        enabled = !isLookingUpAlbum && editTitle.isNotBlank(),
                        onClick = {
                            val albumSnapshot = editAlbum
                            isLookingUpAlbum = true
                            lookupScope.launch {
                                val foundAlbum = com.amurayada.music.utils.AlbumLookupHelper.findOriginalAlbum(
                                    title = editTitle,
                                    artist = editArtist
                                )
                                isLookingUpAlbum = false
                                if (!foundAlbum.isNullOrBlank()) {
                                    if (editAlbum == albumSnapshot) {
                                        editAlbum = foundAlbum
                                    }
                                    Toast.makeText(context, "Álbum encontrado: $foundAlbum", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "No se encontró el álbum original", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isLookingUpAlbum) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Buscando álbum…")
                        } else {
                            Text("Buscar álbum original")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = editTitle.isNotBlank(),
                    onClick = {
                        val target = song
                        val chosenArt = pickedArtUri
                        onClearSongToEditTags()
                        libraryViewModel.updateSongMetadata(
                            context = context,
                            song = target,
                            newTitle = editTitle,
                            newArtist = editArtist,
                            newAlbum = editAlbum,
                            newArtworkUri = chosenArt
                        ) { _, msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = onClearSongToEditTags) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Diálogo Detalles del archivo
    songForDetails?.let { song ->
        val fmtLabel = resolveAudioFormatLabel(song)
        val durLabel = if (song.duration > 0L) com.amurayada.music.ui.screens.nowplaying.formatDuration(song.duration) else "Desconocida"
        val sizeLabel = if (song.fileSize > 0L) com.amurayada.music.utils.StorageHelper.formatFileSize(song.fileSize) else "No disponible"
        AlertDialog(
            onDismissRequest = onClearSongForDetails,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Detalles del archivo", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Título: ${song.title}", style = MaterialTheme.typography.bodySmall)
                    Text("Artista: ${song.artist}", style = MaterialTheme.typography.bodySmall)
                    Text("Álbum: ${song.album}", style = MaterialTheme.typography.bodySmall)
                    Text("Formato: $fmtLabel${song.mimeType?.let { " ($it)" } ?: ""}", style = MaterialTheme.typography.bodySmall)
                    Text("Duración: $durLabel", style = MaterialTheme.typography.bodySmall)
                    Text("Tamaño: $sizeLabel", style = MaterialTheme.typography.bodySmall)
                    Text("Ubicación: ${song.path}", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = onClearSongForDetails) {
                    Text("Cerrar")
                }
            }
        )
    }

    // Gestor ligero de canciones ocultadas
    if (showHiddenSongsDialog) {
        val hiddenList = libraryViewModel.hiddenSongs
        AlertDialog(
            onDismissRequest = onDismissHiddenSongsDialog,
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Canciones ocultas (${hiddenList.size})", fontWeight = FontWeight.Bold) },
            text = {
                if (hiddenList.isEmpty()) {
                    Text("No hay canciones ocultas.")
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(hiddenList, key = { it.id }) { hSong ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hSong.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(hSong.artist, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { libraryViewModel.unhideSong(hSong.id) }) {
                                    Text("Restaurar")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (hiddenList.isNotEmpty()) {
                    Button(onClick = {
                        libraryViewModel.unhideAllSongs()
                        onDismissHiddenSongsDialog()
                        Toast.makeText(context, "Todas las canciones restauradas", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Restaurar todas")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissHiddenSongsDialog) {
                    Text("Cerrar")
                }
            }
        )
    }
}
