package com.amurayada.music.ui.screens.videos
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import coil3.request.crossfade
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.viewmodel.isCameraVideoItem
import com.amurayada.music.ui.viewmodel.isDownloadedVideoItem
import com.amurayada.music.ui.viewmodel.isWhatsAppVideoItem

@Composable
internal fun SortOptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = VideoNeonCyan,
                unselectedColor = VideoTextSecondary
            )
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) VideoNeonCyan else VideoTextPrimary
        )
    }
}

internal fun videoOriginLabel(video: DownloadItem): String = when {
    isDownloadedVideoItem(video) -> "Descargado"
    isCameraVideoItem(video) -> "Cámara"
    isWhatsAppVideoItem(video) -> "WhatsApp"
    else -> "Local"
}

@Composable
internal fun VideoMediaCollection(
    items: List<DownloadItem>,
    isGridView: Boolean,
    selectedVideoIds: Set<String> = emptySet(),
    allowSelection: Boolean = true,
    onToggleSelect: (String) -> Unit = {},
    onVideoClick: (DownloadItem) -> Unit,
    onStandardize: (DownloadItem) -> Unit,
    onAddToPlaylist: (DownloadItem) -> Unit,
    onRemoveFromPlaylist: ((DownloadItem) -> Unit)? = null,
    onShare: (DownloadItem) -> Unit,
    onDelete: (DownloadItem) -> Unit
) {
    val inSelectionMode = allowSelection && selectedVideoIds.isNotEmpty()
    if (isGridView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items, key = { it.id }) { video ->
                val isSelected = allowSelection && selectedVideoIds.contains(video.id)
                VideoGridCard(
                    video = video,
                    inSelectionMode = inSelectionMode,
                    isSelected = isSelected,
                    onClick = {
                        if (inSelectionMode) {
                            onToggleSelect(video.id)
                        } else {
                            onVideoClick(video)
                        }
                    },
                    onLongClick = {
                        if (allowSelection) {
                            onToggleSelect(video.id)
                        }
                    },
                    onStandardize = { onStandardize(video) },
                    onAddToPlaylist = { onAddToPlaylist(video) },
                    onRemoveFromPlaylist = onRemoveFromPlaylist?.let { cb -> { cb(video) } },
                    onShare = { onShare(video) },
                    onDelete = { onDelete(video) }
                )
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            lazyItems(items, key = { it.id }) { video ->
                val isSelected = allowSelection && selectedVideoIds.contains(video.id)
                VideoListRow(
                    video = video,
                    inSelectionMode = inSelectionMode,
                    isSelected = isSelected,
                    onClick = {
                        if (inSelectionMode) {
                            onToggleSelect(video.id)
                        } else {
                            onVideoClick(video)
                        }
                    },
                    onLongClick = {
                        if (allowSelection) {
                            onToggleSelect(video.id)
                        }
                    },
                    onStandardize = { onStandardize(video) },
                    onAddToPlaylist = { onAddToPlaylist(video) },
                    onRemoveFromPlaylist = onRemoveFromPlaylist?.let { cb -> { cb(video) } },
                    onShare = { onShare(video) },
                    onDelete = { onDelete(video) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoListRow(
    video: DownloadItem,
    inSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onStandardize: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(inSelectionMode) {
        if (inSelectionMode) menuExpanded = false
    }
    val context = LocalContext.current
    val thumbData = video.thumbnailUrl ?: video.localFilePath ?: video.url
    val imageRequest = remember(video.id, thumbData) {
        ImageRequest.Builder(context)
            .data(thumbData)
            .size(320, 180)
            .crossfade(true)
            .build()
    }
    val origin = remember(video.id, video.localFilePath, video.speedText, video.title) { videoOriginLabel(video) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        border = if (isSelected) BorderStroke(1.5.dp, VideoNeonCyan) else BorderStroke(1.dp, VideoBorderSlate),
        color = if (isSelected) {
            VideoNeonCyan.copy(alpha = 0.14f)
        } else {
            VideoTitaniumCard
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(124.dp)
                    .height(70.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                if (inSelectionMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .size(20.dp),
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) VideoNeonCyan else Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(1.5.dp, if (isSelected) VideoNeonCyan else Color.White.copy(alpha = 0.8f))
                    ) {
                        if (isSelected) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = VideoOnAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
                if (video.durationFormatted.isNotBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                        color = Color.Black.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = video.durationFormatted,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VideoTextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = video.fileSizeFormatted.ifBlank { "Video" },
                        style = MaterialTheme.typography.labelSmall,
                        color = VideoTextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                    Surface(
                        color = VideoNeonCyan.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = origin,
                            color = VideoNeonCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (!inSelectionMode) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Opciones",
                            tint = VideoTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    VideoOptionsMenu(
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        onPlay = onClick,
                        onStandardize = onStandardize,
                        onAddToPlaylist = onAddToPlaylist,
                        onRemoveFromPlaylist = onRemoveFromPlaylist,
                        onShare = onShare,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

@Composable
internal fun VideoOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onStandardize: () -> Unit,
    onAddToPlaylist: (() -> Unit)?,
    onRemoveFromPlaylist: (() -> Unit)?,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Reproducir") },
            leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
            onClick = { onDismiss(); onPlay() }
        )
        DropdownMenuItem(
            text = { Text("Estandarizar nombre") },
            leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
            onClick = { onDismiss(); onStandardize() }
        )
        if (onAddToPlaylist != null) {
            DropdownMenuItem(
                text = { Text("Añadir a playlist") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                onClick = { onDismiss(); onAddToPlaylist() }
            )
        }
        if (onRemoveFromPlaylist != null) {
            DropdownMenuItem(
                text = { Text("Quitar de esta playlist") },
                leadingIcon = { Icon(Icons.Rounded.PlaylistRemove, contentDescription = null) },
                onClick = { onDismiss(); onRemoveFromPlaylist() }
            )
        }
        DropdownMenuItem(
            text = { Text("Compartir") },
            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
            onClick = { onDismiss(); onShare() }
        )
        DropdownMenuItem(
            text = { Text("Eliminar", color = VideoDangerRed) },
            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = VideoDangerRed) },
            onClick = { onDismiss(); onDelete() }
        )
    }
}

@Composable
internal fun VideoSlimFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalAuraPalette.current
    val bgColor = if (selected) VideoNeonCyan else VideoTitaniumCard
    val contentColor = if (selected) VideoOnAccent else VideoTextSecondary
    val borderStroke = if (selected) {
        null
    } else {
        BorderStroke(0.5.dp, palette.border.copy(alpha = if (palette.isDark) 0.45f else 0.7f))
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = bgColor,
        border = borderStroke
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoGridCard(
    video: DownloadItem,
    inSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onStandardize: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(inSelectionMode) {
        if (inSelectionMode) menuExpanded = false
    }
    val context = LocalContext.current
    val thumbData = video.thumbnailUrl ?: video.localFilePath ?: video.url
    val imageRequest = remember(video.id, thumbData) {
        ImageRequest.Builder(context)
            .data(thumbData)
            .size(360, 202)
            .crossfade(true)
            .build()
    }
    val origin = remember(video.id, video.localFilePath, video.speedText, video.title) { videoOriginLabel(video) }
    val thumbShape = RoundedCornerShape(10.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(thumbShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        // Miniatura 16:9 limpia de borde a borde, sin tarjeta pesada alrededor
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            shape = thumbShape,
            color = VideoTitaniumCard,
            border = if (isSelected) BorderStroke(2.dp, VideoNeonCyan) else null
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                if (inSelectionMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(20.dp),
                        shape = RoundedCornerShape(50),
                        color = if (isSelected) VideoNeonCyan else Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(1.5.dp, if (isSelected) VideoNeonCyan else Color.White.copy(alpha = 0.8f))
                    ) {
                        if (isSelected) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = VideoOnAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }

                if (video.durationFormatted.isNotBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = video.durationFormatted,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = VideoTextPrimary,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${video.fileSizeFormatted.ifBlank { "Video" }} · $origin",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = VideoTextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!inSelectionMode) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Opciones",
                            tint = VideoTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    VideoOptionsMenu(
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        onPlay = onClick,
                        onStandardize = onStandardize,
                        onAddToPlaylist = onAddToPlaylist,
                        onRemoveFromPlaylist = onRemoveFromPlaylist,
                        onShare = onShare,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

