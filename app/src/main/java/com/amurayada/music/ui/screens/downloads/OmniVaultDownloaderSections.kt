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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import com.amurayada.music.downloader.VideoClipRange
import com.amurayada.music.downloader.formatClipTimestamp
import com.amurayada.music.ui.components.VideoClipSelector
import com.amurayada.music.ui.components.parseDurationTextToMs
import com.amurayada.music.model.DownloadItem
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.UrlUtils

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.newDownloadPreviewAndControls(
    context: Context,
    palette: AuraAdaptivePalette,
    cardBg: Color,
    borderCol: Color,
    accentColor: Color,
    darkOnAccent: Color,
    downloadViewModel: DownloadViewModel,
    mediaPreview: MediaPreview?,
    clipRange: VideoClipRange? = null,
    onClipRangeChange: (VideoClipRange?) -> Unit = {},
    isAudioFormatTab: Boolean,
    onAudioFormatTabChange: (Boolean) -> Unit,
    selectedFormat: MediaFormat,
    batchUrls: List<String>,
    urlInput: String,
    activeDownloadList: List<UniversalDownloadState>,
    pausedDownloadList: List<UniversalDownloadState>,
    failedDownloadList: List<UniversalDownloadState>,
    onBeforeStartDownload: (() -> Unit) -> Unit = { it() },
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
                            val previewDurationMs = remember(preview.durationText) {
                                parseDurationTextToMs(preview.durationText)
                            }
                            if (previewDurationMs >= 10_000L) {
                                Spacer(Modifier.height(10.dp))
                                VideoClipSelector(
                                    durationMs = previewDurationMs,
                                    clipRange = clipRange,
                                    onClipRangeChange = onClipRangeChange,
                                    resetKey = preview.originalUrl
                                )
                            }
                        }
                    }
                }
            }

            // Tarjeta Estudio Compacto: Tipo de archivo + Calidad y códec
            Surface(
                color = cardBg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, borderCol.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                val activeOptionBg = if (palette.isDark) Color(0xFF1F2735) else palette.cardBgActive
                val inactiveOptionBg = if (palette.isDark) {
                    MaterialTheme.colorScheme.background.copy(alpha = 0.7f)
                } else {
                    palette.chipUnselectedBg
                }

                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Tipo de archivo
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Tipo de archivo",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val audioBg by animateColorAsState(
                                if (isAudioFormatTab) activeOptionBg else inactiveOptionBg,
                                tween(150),
                                label = "audio_tab_bg"
                            )
                            val audioBorder by animateColorAsState(
                                if (isAudioFormatTab) accentColor else borderCol.copy(alpha = 0.65f),
                                tween(150),
                                label = "audio_tab_border"
                            )
                            Surface(
                                onClick = {
                                    onAudioFormatTabChange(true)
                                    if (!selectedFormat.isAudio) {
                                        downloadViewModel.selectedFormat.value = MediaFormat.M4A
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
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
                                        tint = if (isAudioFormatTab) accentColor else palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Audio",
                                        fontSize = 13.5.sp,
                                        fontWeight = if (isAudioFormatTab) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isAudioFormatTab) palette.textPrimary else palette.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }

                            val videoBg by animateColorAsState(
                                if (!isAudioFormatTab) activeOptionBg else inactiveOptionBg,
                                tween(150),
                                label = "video_tab_bg"
                            )
                            val videoBorder by animateColorAsState(
                                if (!isAudioFormatTab) accentColor else borderCol.copy(alpha = 0.65f),
                                tween(150),
                                label = "video_tab_border"
                            )
                            Surface(
                                onClick = {
                                    onAudioFormatTabChange(false)
                                    if (selectedFormat.isAudio) {
                                        downloadViewModel.selectedFormat.value = MediaFormat.MP4_MAX
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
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
                                        tint = if (!isAudioFormatTab) accentColor else palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Video",
                                        fontSize = 13.5.sp,
                                        fontWeight = if (!isAudioFormatTab) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (!isAudioFormatTab) palette.textPrimary else palette.textSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // Calidad y códec
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Calidad y códec",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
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
                                        label = "M4A · HQ",
                                        selected = selectedFormat == MediaFormat.M4A,
                                        modifier = Modifier.weight(1f),
                                        onClick = { downloadViewModel.selectedFormat.value = MediaFormat.M4A }
                                    )
                                    FormatChip(
                                        label = "MP3 · 320",
                                        selected = selectedFormat == MediaFormat.MP3_320,
                                        modifier = Modifier.weight(1f),
                                        onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP3_320 }
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FormatChip(
                                            label = "Máxima",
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
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FormatChip(
                                            label = "720p",
                                            selected = selectedFormat == MediaFormat.MP4_720,
                                            modifier = Modifier.weight(1f),
                                            onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP4_720 }
                                        )
                                        FormatChip(
                                            label = "480p",
                                            selected = selectedFormat == MediaFormat.MP4_480,
                                            modifier = Modifier.weight(1f),
                                            onClick = { downloadViewModel.selectedFormat.value = MediaFormat.MP4_480 }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Botón principal CTA + fila discreta de plataformas compatibles
            val activeClip = clipRange?.takeIf { it.isValid() }
            val btnLabel = if (batchUrls.size > 1) {
                "Descargar lote (${batchUrls.size} enlaces)"
            } else if (activeClip != null) {
                "Descargar (${formatClipTimestamp(activeClip.startSec)}–${formatClipTimestamp(activeClip.endSec)})"
            } else {
                when (selectedFormat) {
                    MediaFormat.MP3_320 -> "Iniciar descarga (MP3 320)"
                    MediaFormat.M4A -> "Iniciar descarga (M4A HQ)"
                    MediaFormat.MP4_MAX -> "Iniciar descarga (Máxima)"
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

            var lastCtaClickMs by remember { mutableLongStateOf(0L) }
            Button(
                onClick = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastCtaClickMs < 500L) return@Button
                    lastCtaClickMs = now
                    if (batchUrls.size > 1) {
                        onBeforeStartDownload {
                            downloadViewModel.enqueueBatch(batchUrls, selectedFormat) {
                                onNavigateToCompletedTab()
                            }
                        }
                    } else {
                        val rawTarget = mediaPreview?.originalUrl?.takeIf { it.isNotBlank() } ?: urlInput
                        val targetUrl = UrlUtils.extractUrlFromText(rawTarget)?.trim() ?: rawTarget.trim()
                        if (targetUrl.isBlank()) {
                            Toast.makeText(context, "Por favor pega un enlace multimedia", Toast.LENGTH_SHORT).show()
                        } else if (UrlUtils.isDirectPlaylistUrl(targetUrl)) {
                            downloadViewModel.analyzeUrl(targetUrl, forcePlaylist = true)
                        } else if (mediaPreview == null && UrlUtils.isHybridPlaylistUrl(targetUrl)) {
                            downloadViewModel.hybridPlaylistPromptUrl.value = targetUrl
                        } else {
                            onBeforeStartDownload {
                                downloadViewModel.startUniversalDownload(targetUrl, selectedFormat) {
                                    onNavigateToCompletedTab()
                                }
                            }
                        }
                    }
                },
                interactionSource = ctaInteraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .graphicsLayer {
                        scaleX = ctaScale
                        scaleY = ctaScale
                    },
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = darkOnAccent
                )
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(19.dp))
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
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (mediaPreview == null && batchUrls.isEmpty()) {
                val platforms = listOf("YouTube", "YT Music", "TikTok", "Instagram", "Facebook")
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    platforms.forEach { name ->
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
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
}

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
    onBeforeStartDownload: (() -> Unit) -> Unit = { it() },
    onShowErrorReport: (UniversalDownloadState) -> Unit = {},
    onRequestCancelAll: () -> Unit = { downloadViewModel.cancelAllDownloads() },
    onRequestClearHistory: () -> Unit = { downloadViewModel.clearCompletedHistory() },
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
                        onClick = { onBeforeStartDownload { downloadViewModel.retryFailedAndPaused() } },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor)
                    ) {
                        Text("Reanudar todas", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = onRequestCancelAll,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.danger)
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
                color = if (palette.isDark) Color(0xFFFFB300) else Color(0xFFB45309),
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
                    var lastResumeClickMs by remember(state.processId) { mutableLongStateOf(0L) }
                    TextButton(
                        onClick = {
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastResumeClickMs < 500L) return@TextButton
                            lastResumeClickMs = now
                            onBeforeStartDownload {
                                downloadViewModel.startUniversalDownload(
                                    url = state.url,
                                    format = state.format,
                                    forceDuplicate = true,
                                    useExplicitClipRange = true,
                                    explicitClipRange = state.clipRange
                                ) {
                                    downloadViewModel.cancelOmniDownload(state.processId)
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text("Reanudar", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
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
                color = palette.danger,
                letterSpacing = 1.sp
            )
        }

        items(failedDownloadList, key = { "err_${it.processId}" }) { state ->
            Surface(
                color = if (palette.isDark) Color(0xFF1A1418) else Color(0xFFFEF2F2),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                        IconButton(
                            onClick = { downloadViewModel.cancelOmniDownload(state.processId) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Descartar", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { onShowErrorReport(state) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text("Ver error", color = palette.textSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        Spacer(Modifier.width(4.dp))
                        var lastRetryClickMs by remember(state.processId) { mutableLongStateOf(0L) }
                        TextButton(
                            onClick = {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastRetryClickMs < 500L) return@TextButton
                                lastRetryClickMs = now
                                onBeforeStartDownload {
                                    downloadViewModel.startUniversalDownload(
                                        url = state.url,
                                        format = state.format,
                                        forceDuplicate = true,
                                        useExplicitClipRange = true,
                                        explicitClipRange = state.clipRange
                                    ) {
                                        downloadViewModel.cancelOmniDownload(state.processId)
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text("Reintentar", color = accentColor, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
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
                        onClick = onRequestClearHistory,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text("Limpiar", fontSize = 12.sp, color = palette.textSecondary)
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
            val isVideoSong = isDownloadedVideoSong(song)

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
