package com.amurayada.music.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.amurayada.music.data.model.DownloadProgress
import com.amurayada.music.data.model.DownloadStatus

@Composable
fun DownloadButton(
    isDownloaded: Boolean,
    downloadProgress: DownloadProgress?,
    onDownloadClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        isDownloaded -> {
            IconButton(onClick = onDeleteClick, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Descargado",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        downloadProgress?.status == DownloadStatus.DOWNLOADING -> {
            val pct = downloadProgress.progress.coerceIn(0f, 1f)
            IconButton(onClick = {}, modifier = modifier, enabled = false) {
                if (pct > 0f) {
                    CircularProgressIndicator(
                        progress = { pct },
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        downloadProgress?.status == DownloadStatus.QUEUED -> {
            IconButton(onClick = {}, modifier = modifier, enabled = false) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> {
            IconButton(onClick = onDownloadClick, modifier = modifier) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Descargar"
                )
            }
        }
    }
}
