package com.amurayada.music.ui.screens.videos

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.viewmodel.VideoPlaylist
import com.amurayada.music.ui.viewmodel.VideosViewModel
import com.amurayada.music.model.DownloadItem
import java.io.File

internal fun shareVideoItem(context: Context, video: DownloadItem) {
    val path = video.localFilePath?.takeIf { it.isNotBlank() }
    if (path == null) {
        Toast.makeText(context, "Este video no tiene un archivo local disponible", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val uri = if (path.startsWith("content://")) {
            Uri.parse(path)
        } else {
            val file = File(path)
            if (!file.exists()) {
                Toast.makeText(context, "Archivo de video no encontrado", Toast.LENGTH_SHORT).show()
                return
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(video.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Compartir video")
        if (context !is android.app.Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (_: Exception) {
        Toast.makeText(context, "No se pudo compartir el video", Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun VideosPlaylistsSection(
    videosViewModel: VideosViewModel,
    rawVideos: List<DownloadItem>,
    videoPlaylists: List<VideoPlaylist>,
    openedPlaylist: VideoPlaylist?,
    isGridView: Boolean,
    onOpenPlaylist: (String?) -> Unit,
    onShowCreatePlaylist: () -> Unit,
    onRenamePlaylist: (VideoPlaylist) -> Unit,
    onDeletePlaylist: (VideoPlaylist) -> Unit,
    onAddVideoToPlaylist: (DownloadItem) -> Unit,
    onVideoClick: (DownloadItem) -> Unit,
    onRequireDeletePermission: (DownloadItem, IntentSenderRequest) -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val palette = LocalAuraPalette.current
    val videoMap = remember(rawVideos) { rawVideos.associateBy { it.id } }
    val totalVideosInPlaylists = remember(videoPlaylists, videoMap) {
        val seen = HashSet<String>()
        for (pl in videoPlaylists) {
            for (id in pl.videoIds) {
                if (id in videoMap) seen.add(id)
            }
        }
        seen.size
    }
    var lastPlayClickMs by remember { mutableLongStateOf(0L) }

    if (openedPlaylist == null) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Subencabezado Editorial Ultra-Denso (Stitch Opción 4) — fijado sobre la lista
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val plUnit = if (videoPlaylists.size == 1) "playlist" else "playlists"
                val vidUnit = if (totalVideosInPlaylists == 1) "video" else "videos"
                Text(
                    text = "${videoPlaylists.size} $plUnit · $totalVideosInPlaylists $vidUnit",
                    fontSize = 12.sp,
                    color = VideoTextSecondary,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    onClick = onShowCreatePlaylist,
                    shape = CircleShape,
                    color = VideoNeonCyan,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = "Nueva playlist de videos",
                            tint = VideoOnAccent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = VideoBorderSlate.copy(alpha = 0.6f)
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (videoPlaylists.isEmpty()) {
                    item(key = "empty_video_playlists", contentType = "empty_video_playlists") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp),
                                    tint = VideoTextSecondary.copy(alpha = 0.45f)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "No tienes playlists de videos todavía",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = VideoTextSecondary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Toca + para crear tu primera carpeta virtual",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VideoTextSecondary.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }

                lazyItems(videoPlaylists, key = { it.id }, contentType = { "video_playlist" }) { pl ->
                    val plVideos = remember(pl.videoIds, videoMap) {
                        pl.videoIds.asSequence().distinct().mapNotNull { videoMap[it] }.toList()
                    }
                    val thumb = remember(plVideos) {
                        plVideos.firstOrNull()?.let { video ->
                            video.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: video.localFilePath?.takeIf { it.isNotBlank() }
                                ?: video.url.takeIf { it.isNotBlank() }
                        }
                    }
                    var plMenuExpanded by remember { mutableStateOf(false) }

                    Surface(
                        onClick = { onOpenPlaylist(pl.id) },
                        color = VideoTitaniumCard.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, VideoBorderSlate),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.cardBgActive),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(VideoNeonCyan.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = VideoNeonCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    pl.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = VideoTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${plVideos.size} ${if (plVideos.size == 1) "video" else "videos"}",
                                    fontSize = 12.sp,
                                    color = VideoTextSecondary,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { plMenuExpanded = true },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.MoreVert,
                                        contentDescription = "Opciones de ${pl.name}",
                                        tint = VideoTextSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = plMenuExpanded,
                                    onDismissRequest = { plMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Renombrar") },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                        onClick = {
                                            plMenuExpanded = false
                                            onRenamePlaylist(pl)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Eliminar", color = palette.danger) },
                                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = palette.danger) },
                                        onClick = {
                                            plMenuExpanded = false
                                            onDeletePlaylist(pl)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        val plVideos = remember(openedPlaylist.videoIds, videoMap) {
            openedPlaylist.videoIds.asSequence().distinct().mapNotNull { videoMap[it] }.toList()
        }
        Column(modifier = Modifier.fillMaxSize()) {
            // Breadcrumb Editorial Ultra-Denso (Stitch Opción 4) — fijado sobre la colección
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onOpenPlaylist(null) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Volver a playlists",
                            tint = VideoTextPrimary.copy(alpha = 0.85f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Playlists",
                                fontSize = 12.sp,
                                color = VideoTextSecondary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .semantics { role = Role.Button }
                                    .clickable { onOpenPlaylist(null) }
                            )
                            Text(
                                text = " / ",
                                fontSize = 12.sp,
                                color = VideoTextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = openedPlaylist.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = VideoTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Text(
                            text = "${plVideos.size} ${if (plVideos.size == 1) "video" else "videos"}",
                            fontSize = 12.sp,
                            color = VideoTextSecondary,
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
                    val canPlay = plVideos.isNotEmpty()
                    Surface(
                        onClick = {
                            val now = SystemClock.elapsedRealtime()
                            if (plVideos.isNotEmpty() && now - lastPlayClickMs > 500L) {
                                lastPlayClickMs = now
                                videosViewModel.setPlaybackQueue(plVideos)
                                onVideoClick(plVideos.first())
                            }
                        },
                        enabled = canPlay,
                        shape = CircleShape,
                        color = if (canPlay) VideoNeonCyan else VideoTitaniumCard,
                        border = if (canPlay) null else BorderStroke(1.dp, VideoBorderSlate),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Reproducir todo",
                                tint = if (canPlay) VideoOnAccent else VideoTextSecondary.copy(alpha = 0.5f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { onRenamePlaylist(openedPlaylist) },
                        shape = CircleShape,
                        color = VideoTitaniumCard,
                        border = BorderStroke(1.dp, VideoBorderSlate),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Edit,
                                contentDescription = "Renombrar playlist",
                                tint = VideoTextPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = VideoBorderSlate.copy(alpha = 0.6f)
            )

            if (plVideos.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = VideoTextSecondary.copy(alpha = 0.45f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Esta playlist está vacía.\nAñade videos desde 'Todos los videos' con el menú (⋮).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VideoTextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    VideoMediaCollection(
                        items = plVideos,
                        isGridView = isGridView,
                        selectedVideoIds = null,
                        allowSelection = false,
                        onVideoClick = { video ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastPlayClickMs > 500L) {
                                lastPlayClickMs = now
                                videosViewModel.setPlaybackQueue(plVideos)
                                onVideoClick(video)
                            }
                        },
                        onStandardize = { video ->
                            videosViewModel.standardizeVideo(video) { success ->
                                Toast.makeText(
                                    appContext,
                                    if (success) "Nombre estandarizado con éxito" else "No se pudo renombrar el archivo",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onAddToPlaylist = onAddVideoToPlaylist,
                        onRemoveFromPlaylist = { video ->
                            videosViewModel.removeVideoFromPlaylist(openedPlaylist.id, video.id)
                            Toast.makeText(appContext, "Quitado de ${openedPlaylist.name}", Toast.LENGTH_SHORT).show()
                        },
                        onShare = { video -> shareVideoItem(context, video) },
                        onDelete = { video ->
                            videosViewModel.deleteVideo(
                                item = video,
                                onRequirePermission = { req -> onRequireDeletePermission(video, req) },
                                onComplete = { success ->
                                    Toast.makeText(
                                        appContext,
                                        if (success) "Video eliminado" else "No se pudo eliminar el video",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    )
                }
            }
        }
    }
}
