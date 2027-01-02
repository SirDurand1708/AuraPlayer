package com.amurayada.music.ui.screens.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.downloader.PlaylistEntryPreview
import com.amurayada.music.downloader.UniversalDownloadState
import com.amurayada.music.model.MediaFormat

@Composable
internal fun DownloadErrorReportDialog(
    state: UniversalDownloadState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val palette = com.amurayada.music.ui.theme.LocalAuraPalette.current
    val report = androidx.compose.runtime.remember(state) {
        buildString {
            appendLine("Aura Player v${com.amurayada.music.BuildConfig.VERSION_NAME}")
            if (state.title.isNotBlank()) appendLine("Título: ${state.title}")
            appendLine("URL: ${state.url}")
            appendLine("Formato: ${state.format.name}")
            appendLine("Estado: ${state.status.name}")
            appendLine()
            append(state.errorReason?.takeIf { it.isNotBlank() } ?: "Error desconocido")
        }.trim()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardBg,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Detalle del error", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Copia este reporte si necesitas ayuda o reintenta la descarga.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = report,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        try {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Error de descarga", report))
                            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                                android.widget.Toast.makeText(context, "Reporte copiado", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Copiar reporte", maxLines = 1, softWrap = false)
                }
            }
        },
        confirmButton = {
            var lastRetryClickMs by androidx.compose.runtime.remember(state.processId) {
                androidx.compose.runtime.mutableLongStateOf(0L)
            }
            Button(
                onClick = {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastRetryClickMs < 500L) return@Button
                    lastRetryClickMs = now
                    onDismiss()
                    onRetry()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent
                )
            ) {
                Text("Reintentar", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = palette.textSecondary, maxLines = 1, softWrap = false)
            }
        }
    )
}

@Composable
internal fun DownloadDialogsHost(
    downloadViewModel: DownloadViewModel,
    hybridPlaylistPromptUrl: String?,
    duplicateWarning: DownloadViewModel.DuplicateDownloadWarning?,
    playlistEntries: List<PlaylistEntryPreview>,
    selectedFormat: MediaFormat,
    accentColor: Color,
    onBeforeStartDownload: (() -> Unit) -> Unit = { it() },
    onDownloadStarted: () -> Unit
) {
    val palette = com.amurayada.music.ui.theme.LocalAuraPalette.current

    // Diálogo URL híbrida (video + playlist)
    hybridPlaylistPromptUrl?.let { hybridUrl ->
        AlertDialog(
            onDismissRequest = { downloadViewModel.hybridPlaylistPromptUrl.value = null },
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Playlist detectada en enlace") },
            text = { Text("Este enlace pertenece a una playlist de YouTube. ¿Qué deseas analizar o descargar?") },
            confirmButton = {
                Button(
                    onClick = { downloadViewModel.analyzeUrl(hybridUrl, forcePlaylist = true) },
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = palette.onAccent)
                ) {
                    Text("Playlist completa")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { downloadViewModel.analyzeUrl(hybridUrl, forceSingleVideo = true) }
                ) {
                    Text("Solo este video", color = palette.textSecondary)
                }
            }
        )
    }

    // Diálogo de confirmación de duplicado
    duplicateWarning?.let { dup ->
        AlertDialog(
            onDismissRequest = { downloadViewModel.duplicateWarning.value = null },
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Ya descargado") },
            text = { Text("Ya tienes este enlace descargado en formato ${if (dup.format.isAudio) "Audio" else "Video"}. ¿Deseas descargar una copia adicional?") },
            confirmButton = {
                Button(
                    onClick = {
                        downloadViewModel.duplicateWarning.value = null
                        onBeforeStartDownload {
                            downloadViewModel.startUniversalDownload(
                                url = dup.url,
                                format = dup.format,
                                forceDuplicate = true,
                                useExplicitClipRange = true,
                                explicitClipRange = dup.clipRange
                            ) {
                                onDownloadStarted()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = palette.onAccent)
                ) {
                    Text("Descargar copia")
                }
            },
            dismissButton = {
                TextButton(onClick = { downloadViewModel.duplicateWarning.value = null }) {
                    Text("Cancelar", color = palette.textSecondary)
                }
            }
        )
    }

    // Diálogo de selección de ítems de Playlist
    if (playlistEntries.isNotEmpty()) {
        var selectedIndices by androidx.compose.runtime.saveable.rememberSaveable(
            playlistEntries,
            stateSaver = androidx.compose.runtime.saveable.listSaver(
                save = { it.toList() },
                restore = { saved -> saved.filter { idx -> idx in playlistEntries.indices }.toSet() }
            )
        ) {
            mutableStateOf(playlistEntries.indices.toSet())
        }
        var isSubmittingBatch by remember(playlistEntries) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { downloadViewModel.dismissPlaylistSheet() },
            containerColor = palette.cardBg,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = {
                Text(
                    text = "Playlist (${playlistEntries.size} elementos)",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedIndices.size} seleccionados",
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor
                        )
                        TextButton(
                            onClick = {
                                selectedIndices = if (selectedIndices.size == playlistEntries.size) {
                                    emptySet()
                                } else {
                                    playlistEntries.indices.toSet()
                                }
                            }
                        ) {
                            Text(if (selectedIndices.size == playlistEntries.size) "Ninguno" else "Todos", color = accentColor)
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(playlistEntries.size) { idx ->
                            val entry = playlistEntries[idx]
                            val checked = idx in selectedIndices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIndices = if (checked) selectedIndices - idx else selectedIndices + idx
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.durationText.isNotBlank()) {
                                        Text(
                                            text = entry.durationText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedIndices.isNotEmpty() && !isSubmittingBatch,
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = palette.onAccent),
                    onClick = {
                        val urls = selectedIndices.sorted().map { playlistEntries[it].url }
                        onBeforeStartDownload {
                            if (!isSubmittingBatch) {
                                isSubmittingBatch = true
                                downloadViewModel.enqueueBatch(urls, selectedFormat) {
                                    onDownloadStarted()
                                }
                            }
                        }
                    }
                ) {
                    Text("Descargar (${selectedIndices.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { downloadViewModel.dismissPlaylistSheet() }) {
                    Text("Cancelar", color = palette.textSecondary)
                }
            }
        )
    }
}
