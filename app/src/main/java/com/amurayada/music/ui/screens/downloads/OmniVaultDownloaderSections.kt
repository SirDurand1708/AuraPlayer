package com.amurayada.music.ui.screens.downloads

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.theme.AuraAdaptivePalette
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.downloader.MediaPreview
import com.amurayada.music.downloader.UniversalDownloadState
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.UrlUtils

internal fun LazyListScope.newDownloadPreviewAndControls(
    context: Context,
    palette: AuraAdaptivePalette,
    cardBg: Color,
    borderCol: Color,
    accentColor: Color,
    darkOnAccent: Color,
    downloadViewModel: DownloadViewModel,
    mediaPreview: MediaPreview?,
    isAudioFormatTab: Boolean,
    onAudioFormatTabChange: (Boolean) -> Unit,
    selectedFormat: MediaFormat,
    batchUrls: List<String>,
    urlInput: String,
    activeDownloadList: List<UniversalDownloadState>,
    pausedDownloadList: List<UniversalDownloadState>,
    failedDownloadList: List<UniversalDownloadState>,
    downloadedSongs: List<Song>,
    onPlayMedia: (DownloadItem) -> Unit,
    onNavigateToCompletedTab: () -> Unit
) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AnimatedVisibility(visible = mediaPreview != null) {
                mediaPreview?.let { preview ->
                    Surface(
                        color = cardBg,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black)
                            ) {
                                AsyncImage(
                                    model = preview.thumbnailUrl,
                                    contentDescription = preview.title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                                if (preview.durationText.isNotBlank()) {
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp),
                                        color = Color.Black.copy(alpha = 0.78f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = preview.durationText,
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = preview.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = preview.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            val durPart = if (preview.durationText.isNotBlank()) "${preview.durationText} • " else ""
                            Text(
                                text = "${durPart}${preview.platform.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Tarjeta Hero unificada: Audio/Video tonal + Chips compactos sin truncar + CTA sólido único
            Surface(
                color = cardBg,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, borderCol),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = if (palette.isDark) Color(0xFF0B1117).copy(alpha = 0.72f) else palette.trackBg.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, borderCol.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val audioBg by animateColorAsState(
                                if (isAudioFormatTab) accentColor.copy(alpha = if (palette.isDark) 0.18f else 0.14f) else Color.Transparent,
                                tween(160),
                                label = "audio_tab_bg"
                            )
                            val audioBorder by animateColorAsState(
                                if (isAudioFormatTab) accentColor.copy(alpha = 0.55f) else Color.Transparent,
                                tween(160),
                                label = "audio_tab_border"
                            )
                            Surface(
                                onClick = {
                                    onAudioFormatTabChange(true)
                                    if (!selectedFormat.isAudio) {
                                        downloadViewModel.selectedFormat.value = MediaFormat.M4A
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = audioBg,
                                border = BorderStroke(1.dp, audioBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = if (isAudioFormatTab) accentColor else palette.textPrimary.copy(alpha = 0.72f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Audio",
                                        fontSize = 14.sp,
                                        fontWeight = if (isAudioFormatTab) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isAudioFormatTab) accentColor else palette.textPrimary.copy(alpha = 0.72f),
                                        maxLines = 1
                                    )
                                }
                            }

                            val videoBg by animateColorAsState(
                                if (!isAudioFormatTab) accentColor.copy(alpha = if (palette.isDark) 0.18f else 0.14f) else Color.Transparent,
                                tween(160),
                                label = "video_tab_bg"
                            )
                            val videoBorder by animateColorAsState(
                                if (!isAudioFormatTab) accentColor.copy(alpha = 0.55f) else Color.Transparent,
                                tween(160),
                                label = "video_tab_border"
                            )
                            Surface(
                                onClick = {
                                    onAudioFormatTabChange(false)
                                    if (selectedFormat.isAudio) {
                                        downloadViewModel.selectedFormat.value = MediaFormat.MP4_MAX
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = videoBg,
                                border = BorderStroke(1.dp, videoBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        tint = if (!isAudioFormatTab) accentColor else palette.textPrimary.copy(alpha = 0.72f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Video",
                                        fontSize = 14.sp,
                                        fontWeight = if (!isAudioFormatTab) FontWeight.Bold else FontWeight.Medium,
                                        color = if (!isAudioFormatTab) accentColor else palette.textPrimary.copy(alpha = 0.72f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = isAudioFormatTab,
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                        label = "format_chips_anim"
                    ) { isAudio ->
                        if (isAudio) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FormatChip(
                                    label = "MP3 • 320",
                                    selected = selectedFormat == MediaFormat.MP3_320,
                                    modifier = Modifier.weight(1f),
                                    onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP3_320 }
                                )
                                FormatChip(
                                    label = "M4A • HQ",
                                    selected = selectedFormat == MediaFormat.M4A,
                                    modifier = Modifier.weight(1f),
                                    onClick = { downloadViewModel.selectedFormat.value = MediaFormat.M4A }
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FormatChip(
                                    label = "4K / Máx",
                                    selected = selectedFormat == MediaFormat.MP4_MAX,
                                    modifier = Modifier.weight(1f),
                                    onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP4_MAX }
                                )
                                FormatChip(
                                    label = "1080p",
                                    selected = selectedFormat == MediaFormat.MP4_1080,
                                    modifier = Modifier.weight(1f),
                                    onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP4_1080 }
                                )
                                FormatChip(
                                    label = "720p",
                                    selected = selectedFormat == MediaFormat.MP4_720,
                                    modifier = Modifier.weight(1f),
                                    onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP4_720 }
                                )
                            }
                        }
                    }

                    val btnLabel = if (batchUrls.size > 1) {
                        "Descargar lote (${batchUrls.size} enlaces)"
                    } else {
                        when (selectedFormat) {
                            MediaFormat.MP3_320 -> "Iniciar descarga (MP3 320)"
                            MediaFormat.M4A -> "Iniciar descarga (M4A HQ)"
                            MediaFormat.MP4_MAX -> "Iniciar descarga (4K / Máx)"
                            MediaFormat.MP4_1080 -> "Iniciar descarga (1080p)"
                            MediaFormat.MP4_720 -> "Iniciar descarga (720p)"
                            MediaFormat.MP4_480 -> "Iniciar descarga (480p)"
                        }
                    }

                    val ctaInteraction = remember { MutableInteractionSource() }
                    val ctaPressed by ctaInteraction.collectIsPressedAsState()
                    val ctaScale by animateFloatAsState(
                        targetValue = if (ctaPressed) 0.975f else 1f,
                        animationSpec = tween(100),
                        label = "cta_scale"
                    )

                    Button(
                        onClick = {
                            if (batchUrls.size > 1) {
                                downloadViewModel.enqueueBatch(batchUrls, selectedFormat) {
                                    onNavigateToCompletedTab()
                                }
                            } else {
                                val targetUrl = mediaPreview?.originalUrl?.takeIf { it.isNotBlank() } ?: urlInput
                                if (targetUrl.isBlank()) {
                                    Toast.makeText(context, "Por favor pega un enlace multimedia", Toast.LENGTH_SHORT).show()
                                } else if (UrlUtils.isDirectPlaylistUrl(targetUrl)) {
                                    downloadViewModel.analyzeUrl(targetUrl, forcePlaylist = true)
                                } else {
                                    downloadViewModel.startUniversalDownload(targetUrl, selectedFormat) {
                                        onNavigateToCompletedTab()
                                    }
                                }
                            }
                        },
                        interactionSource = ctaInteraction,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .graphicsLayer {
                                scaleX = ctaScale
                                scaleY = ctaScale
                            },
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = darkOnAccent
                        )
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        AnimatedContent(
                            targetState = btnLabel,
                            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
                            label = "cta_label_anim"
                        ) { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    val pendingQueueCount = activeDownloadList.size + pausedDownloadList.size + failedDownloadList.size
    if (pendingQueueCount > 0) {
        item {
            Surface(
                onClick = onNavigateToCompletedTab,
                color = cardBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = buildString {
                            val parts = mutableListOf<String>()
                            if (activeDownloadList.isNotEmpty()) parts.add("${activeDownloadList.size} descargando")
                            if (pausedDownloadList.isNotEmpty()) parts.add("${pausedDownloadList.size} en pausa")
                            if (failedDownloadList.isNotEmpty()) parts.add("${failedDownloadList.size} con error")
                            append(parts.joinToString(" • "))
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Ver →",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }
        }
    }

    // Contenido útil cuando no hay vista previa ni lote activo (evita sensación de pantalla vacía)
    if (mediaPreview == null && batchUrls.isEmpty()) {
        item(key = "supported_platforms_row") {
            val platforms = listOf("YouTube", "YT Music", "TikTok", "Instagram", "Facebook", "SoundCloud", "X")
            androidx.compose.foundation.layout.Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Plataformas compatibles",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary
                )
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(platforms, key = { it }) { name ->
                        Surface(
                            color = cardBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, borderCol.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = name,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary.copy(alpha = 0.8f),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        if (downloadedSongs.isNotEmpty()) {
            item(key = "recent_downloads_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recientes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    TextButton(
                        onClick = onNavigateToCompletedTab,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = "Ver todas →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor
                        )
                    }
                }
            }

            items(downloadedSongs.take(3), key = { "recent_${it.id}" }) { song ->
                val isVideoSong = song.isVideoDownload()
                CompletedDownloadSongCard(
                    song = song,
                    isVideo = isVideoSong,
                    onPlay = { onPlayMedia(song.toCompletedDownloadItem(isVideoSong)) },
                    onDelete = {
                        downloadViewModel.deleteDownload(song.id)
                        Toast.makeText(context, "Descarga eliminada", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }

        item(key = "share_tip_card") {
            Surface(
                color = cardBg.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, borderCol.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Tip: comparte cualquier enlace desde otra app directo a Aura Player.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 2
                    )
                }
            }
        }
    }
}

private fun Song.isVideoDownload(): Boolean =
    mimeType?.startsWith("video/") == true ||
        album.contains("Video", ignoreCase = true) ||
        path.contains("/video/", ignoreCase = true) ||
        path.endsWith(".mp4", ignoreCase = true) ||
        path.endsWith(".mkv", ignoreCase = true) ||
        path.endsWith(".webm", ignoreCase = true)

private fun Song.toCompletedDownloadItem(isVideo: Boolean): DownloadItem =
    DownloadItem(
        id = id.toString(),
        url = path,
        title = title,
        artist = artist,
        thumbnailUrl = albumArtUri?.toString(),
        format = if (isVideo) MediaFormat.MP4_1080 else MediaFormat.M4A,
        status = DownloadStatus.COMPLETED,
        progress = 100,
        localFilePath = path
    )

internal fun LazyListScope.completedDownloadsTab(
    context: Context,
    palette: AuraAdaptivePalette,
    cardBg: Color,
    borderCol: Color,
    accentColor: Color,
    downloadViewModel: DownloadViewModel,
    activeDownloadList: List<UniversalDownloadState>,
    pausedDownloadList: List<UniversalDownloadState>,
    failedDownloadList: List<UniversalDownloadState>,
    downloadedSongs: List<Song>,
    filteredCompletedSongs: List<Song>,
    completedFilter: Int,
    onCompletedFilterChange: (Int) -> Unit,
    completedSearchQuery: String,
    onCompletedSearchQueryChange: (String) -> Unit,
    onPlayMedia: (DownloadItem) -> Unit
) {
    if (activeDownloadList.isNotEmpty() || pausedDownloadList.isNotEmpty() || failedDownloadList.isNotEmpty()) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pausedDownloadList.isNotEmpty() || failedDownloadList.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { downloadViewModel.retryFailedAndPaused() },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor)
                    ) {
                        Text("Reanudar / Reintentar todas", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = { downloadViewModel.cancelAllDownloads() },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80))
                ) {
                    Text("Cancelar todas", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (activeDownloadList.isNotEmpty()) {
        item {
            Text(
                text = "DESCARGAS ACTIVAS (${activeDownloadList.size})",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                letterSpacing = 1.sp
            )
        }

        items(activeDownloadList, key = { it.processId }) { state ->
            UniversalActiveDownloadCard(
                state = state,
                onCancel = { downloadViewModel.cancelOmniDownload(state.processId) }
            )
        }
    }

    if (pausedDownloadList.isNotEmpty()) {
        item {
            Text(
                text = "EN PAUSA (${pausedDownloadList.size})",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFB300),
                letterSpacing = 1.sp
            )
        }
        items(pausedDownloadList, key = { "paused_${it.processId}" }) { state ->
            Surface(
                color = if (palette.isDark) Color(0xFF1A1914) else Color(0xFFFFFBEB),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFFFFB300).copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.errorReason ?: "Pausada • Toca Reanudar",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (palette.isDark) Color(0xFFFFE082) else Color(0xFFB45309),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = {
                            downloadViewModel.cancelOmniDownload(state.processId)
                            downloadViewModel.startUniversalDownload(state.url, state.format, forceDuplicate = true)
                        }
                    ) {
                        Text("Reanudar", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (failedDownloadList.isNotEmpty()) {
        item {
            Text(
                text = "DESCARGAS CON ERROR (${failedDownloadList.size})",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF5252),
                letterSpacing = 1.sp
            )
        }

        items(failedDownloadList, key = { "err_${it.processId}" }) { state ->
            Surface(
                color = if (palette.isDark) Color(0xFF1A1418) else Color(0xFFFEF2F2),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.errorReason ?: "Error de red o enlace",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (palette.isDark) Color(0xFFFF8A80) else palette.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = {
                            downloadViewModel.cancelOmniDownload(state.processId)
                            downloadViewModel.startUniversalDownload(state.url, state.format)
                        }
                    ) {
                        Text("Reintentar", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    IconButton(
                        onClick = { downloadViewModel.cancelOmniDownload(state.processId) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Descartar", tint = Color.Gray, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Historial (${filteredCompletedSongs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                if (downloadedSongs.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            downloadViewModel.clearCompletedHistory()
                            Toast.makeText(context, "Historial limpiado (los archivos siguen en tu dispositivo)", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Limpiar", fontSize = 11.sp, color = Color.Gray)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Todos", "Audios", "Videos").forEachIndexed { index, label ->
                    FilterChip(
                        selected = completedFilter == index,
                        onClick = { onCompletedFilterChange(index) },
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accentColor.copy(alpha = 0.2f),
                            selectedLabelColor = accentColor
                        )
                    )
                }
            }

            OutlinedTextField(
                value = completedSearchQuery,
                onValueChange = onCompletedSearchQueryChange,
                placeholder = { Text("Buscar en descargas...", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (completedSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { onCompletedSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Limpiar búsqueda", tint = Color.Gray, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = borderCol
                )
            )
        }
    }

    if (filteredCompletedSongs.isEmpty()) {
        item {
            Surface(
                color = cardBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, borderCol),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = Color.Gray,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (downloadedSongs.isEmpty()) {
                            "Aún no tienes descargas completadas"
                        } else {
                            "No hay descargas que coincidan con el filtro"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary.copy(alpha = 0.7f)
                    )
                }
            }
        }
    } else {
        items(filteredCompletedSongs, key = { it.id }) { song ->
            val isVideoSong = song.isVideoDownload()

            CompletedDownloadSongCard(
                song = song,
                isVideo = isVideoSong,
                onPlay = { onPlayMedia(song.toCompletedDownloadItem(isVideoSong)) },
                onDelete = {
                    downloadViewModel.deleteDownload(song.id)
                    Toast.makeText(context, "Descarga eliminada", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.animateItem()
            )
        }
    }
}
