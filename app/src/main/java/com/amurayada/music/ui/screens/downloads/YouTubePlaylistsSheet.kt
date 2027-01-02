package com.amurayada.music.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.amurayada.music.data.model.Playlist
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.model.MediaFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubePlaylistsSheet(
    playlistsState: DownloadViewModel.YtPlaylistsUiState,
    tracksState: DownloadViewModel.YtPlaylistTracksUiState,
    selectedFormat: MediaFormat,
    onSelectPlaylist: (Playlist) -> Unit,
    onBackToPlaylists: () -> Unit,
    onRetryPlaylists: () -> Unit,
    onReconnectSession: () -> Unit,
    onDownloadMissing: (List<String>) -> Unit,
    onManageSession: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val accent = palette.accent
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    BackHandler(enabled = tracksState !is DownloadViewModel.YtPlaylistTracksUiState.Idle) {
        onBackToPlaylists()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.cardBg,
        contentColor = palette.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 280.dp, max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (tracksState !is DownloadViewModel.YtPlaylistTracksUiState.Idle) {
                    IconButton(
                        onClick = onBackToPlaylists,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver",
                            tint = palette.textPrimary
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (tracksState) {
                            is DownloadViewModel.YtPlaylistTracksUiState.Loading -> tracksState.playlistName
                            is DownloadViewModel.YtPlaylistTracksUiState.Success -> tracksState.playlist.name
                            is DownloadViewModel.YtPlaylistTracksUiState.Error -> tracksState.playlist.name
                            DownloadViewModel.YtPlaylistTracksUiState.Idle -> "Mis playlists de YT Music"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (tracksState is DownloadViewModel.YtPlaylistTracksUiState.Idle) {
                            "Elige una lista para descargar las canciones faltantes"
                        } else {
                            "Formato: ${if (selectedFormat.isAudio) selectedFormat.label else "M4A / Audio"}"
                        },
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (tracksState is DownloadViewModel.YtPlaylistTracksUiState.Idle) {
                    IconButton(
                        onClick = onManageSession,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ManageAccounts,
                            contentDescription = "Gestionar sesión de YouTube",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.5f))

            when (tracksState) {
                is DownloadViewModel.YtPlaylistTracksUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
                            Text("Cargando canciones…", color = palette.textSecondary, fontSize = 13.sp)
                        }
                    }
                }

                is DownloadViewModel.YtPlaylistTracksUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = palette.textSecondary, modifier = Modifier.size(36.dp))
                            Text(
                                text = tracksState.message,
                                color = palette.textSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = { onSelectPlaylist(tracksState.playlist) }) {
                                Text("Reintentar", color = accent)
                            }
                        }
                    }
                }

                is DownloadViewModel.YtPlaylistTracksUiState.Success -> {
                    val missing = remember(tracksState.tracks) { tracksState.tracks.filter { !it.alreadyDownloaded } }
                    val alreadyCount = tracksState.tracks.size - missing.size
                    var lastDispatchMs by remember(tracksState.playlist.remoteId) { mutableLongStateOf(0L) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${tracksState.tracks.size} canciones • $alreadyCount ya descargadas",
                            fontSize = 12.sp,
                            color = palette.textSecondary
                        )
                    }

                    if (tracksState.tracks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No se encontraron pistas en esta playlist.", color = palette.textSecondary, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(tracksState.tracks, key = { idx, it -> "${it.url}_$idx" }) { _, item ->
                                Surface(
                                    color = if (item.alreadyDownloaded) palette.accent.copy(alpha = 0.08f) else palette.cardBg,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, palette.border.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (item.alreadyDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = if (item.alreadyDownloaded) accent else palette.textSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.song.title,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.song.artist,
                                                fontSize = 11.sp,
                                                color = palette.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (item.alreadyDownloaded) {
                                            Text("Lista", fontSize = 11.sp, color = accent, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastDispatchMs >= 500L && missing.isNotEmpty()) {
                                    lastDispatchMs = now
                                    onDownloadMissing(missing.map { it.url })
                                }
                            },
                            enabled = missing.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = palette.onAccent
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (missing.isNotEmpty()) {
                                    "Descargar faltantes (${missing.size})"
                                } else {
                                    "Todas ya están descargadas"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                DownloadViewModel.YtPlaylistTracksUiState.Idle -> {
                    when (playlistsState) {
                        DownloadViewModel.YtPlaylistsUiState.Idle,
                        DownloadViewModel.YtPlaylistsUiState.Loading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
                                    Text("Obteniendo tus playlists…", color = palette.textSecondary, fontSize = 13.sp)
                                }
                            }
                        }

                        DownloadViewModel.YtPlaylistsUiState.AuthExpired -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.LockClock, null, tint = accent, modifier = Modifier.size(38.dp))
                                    Text(
                                        "Tu sesión de YouTube necesita renovarse",
                                        color = palette.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                    Button(
                                        onClick = onReconnectSession,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = accent,
                                            contentColor = palette.onAccent
                                        )
                                    ) {
                                        Text("Renovar sesión")
                                    }
                                }
                            }
                        }

                        DownloadViewModel.YtPlaylistsUiState.Empty -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.LibraryMusic, null, tint = palette.textSecondary, modifier = Modifier.size(36.dp))
                                    Text("No se encontraron playlists en tu cuenta.", color = palette.textSecondary, fontSize = 13.sp)
                                    TextButton(onClick = onRetryPlaylists) {
                                        Text("Reintentar", color = accent)
                                    }
                                }
                            }
                        }

                        is DownloadViewModel.YtPlaylistsUiState.Error -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.WifiOff, null, tint = palette.textSecondary, modifier = Modifier.size(36.dp))
                                    Text(
                                        text = playlistsState.message,
                                        color = palette.textSecondary,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = onRetryPlaylists) {
                                        Text("Reintentar", color = accent)
                                    }
                                }
                            }
                        }

                        is DownloadViewModel.YtPlaylistsUiState.Success -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(
                                    playlistsState.playlists,
                                    key = { idx, it -> "${it.remoteId ?: it.id}_$idx" }
                                ) { _, playlist ->
                                    Surface(
                                        color = palette.cardBg,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, palette.border.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectPlaylist(playlist) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            if (!playlist.artworkUri.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = playlist.artworkUri,
                                                    contentDescription = playlist.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(accent.copy(alpha = 0.14f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = accent, modifier = Modifier.size(24.dp))
                                                }
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = playlist.name,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.sp,
                                                    color = palette.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val authorText = playlist.author
                                                if (!authorText.isNullOrBlank()) {
                                                    Text(
                                                        text = authorText,
                                                        fontSize = 12.sp,
                                                        color = palette.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Icon(
                                                Icons.Rounded.ChevronRight,
                                                contentDescription = null,
                                                tint = palette.textSecondary,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
