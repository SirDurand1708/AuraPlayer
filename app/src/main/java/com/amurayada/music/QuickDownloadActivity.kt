package com.amurayada.music

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.service.MediaDownloadService
import com.amurayada.music.ui.components.MeteredNetworkDialog
import com.amurayada.music.ui.components.isActiveNetworkMetered
import com.amurayada.music.ui.theme.LocalAuraPalette
import com.amurayada.music.ui.theme.MusicTheme
import com.amurayada.music.utils.UrlUtils

class QuickDownloadActivity : ComponentActivity() {

    companion object {
        const val EXTRA_FORCE_OPEN_MAIN_DOWNLOADER = "force_open_main_downloader"
        private const val MUSIC_PREFS_NAME = "music_settings"
        private const val OMNI_PREFS_NAME = "omnivault_prefs"
        private const val KEY_ALLOW_CELLULAR_DOWNLOAD = "allow_cellular_download"
    }

    private var sharedUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val extracted = extractValidUrl(intent)
        if (extracted == null) {
            Toast.makeText(this, "No se detectó un enlace válido", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        sharedUrl = extracted

        // SharedPreferencesRepositoryImpl stores appearance keys in "music_settings"
        // and downloader flags (including allow_cellular_download) in "omnivault_prefs".
        val musicPrefs = getSharedPreferences(MUSIC_PREFS_NAME, Context.MODE_PRIVATE)
        val omniPrefs = getSharedPreferences(OMNI_PREFS_NAME, Context.MODE_PRIVATE)

        val themeMode = musicPrefs.getString("theme_mode", "system") ?: "system"
        val isAmoledMode = musicPrefs.getBoolean("amoled_mode", false)
        val useDynamicColors = musicPrefs.getBoolean("dynamic_colors", true)
        val customPrimaryColor = if (musicPrefs.contains("custom_primary_color")) {
            musicPrefs.getInt("custom_primary_color", -1)
        } else {
            null
        }

        setContent {
            val darkTheme = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            MusicTheme(
                darkTheme = darkTheme,
                dynamicColor = useDynamicColors,
                amoledMode = isAmoledMode,
                customPrimaryColor = customPrimaryColor
            ) {
                val activeUrl = sharedUrl
                if (activeUrl != null) {
                    QuickDownloadSheetContent(
                        url = activeUrl,
                        isAmoledMode = isAmoledMode,
                        onOpenInApp = { openInMainApp(activeUrl) },
                        onDismiss = { finish() },
                        onStartDownload = { format, isMeteredOverrideAllowed ->
                            val allowCellular = omniPrefs.getBoolean(KEY_ALLOW_CELLULAR_DOWNLOAD, false)
                            if (!isMeteredOverrideAllowed && !allowCellular && isActiveNetworkMetered(this)) {
                                false
                            } else {
                                enqueueDownloadAndFinish(activeUrl, format)
                                true
                            }
                        },
                        onAllowCellularAlways = {
                            omniPrefs.edit().putBoolean(KEY_ALLOW_CELLULAR_DOWNLOAD, true).apply()
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extracted = extractValidUrl(intent)
        if (extracted == null) {
            Toast.makeText(this, "No se detectó un enlace válido", Toast.LENGTH_SHORT).show()
            if (sharedUrl == null) {
                finish()
            }
            return
        }
        sharedUrl = extracted
    }

    private fun extractValidUrl(intent: Intent?): String? {
        val rawText = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: return null
        val extracted = UrlUtils.extractUrlFromText(rawText)?.trim() ?: return null
        return if (extracted.startsWith("http://", ignoreCase = true) ||
            extracted.startsWith("https://", ignoreCase = true)
        ) {
            extracted
        } else {
            null
        }
    }

    private fun openInMainApp(url: String) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            putExtra(EXTRA_FORCE_OPEN_MAIN_DOWNLOADER, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(mainIntent)
        finish()
    }

    private fun enqueueDownloadAndFinish(url: String, format: MediaFormat) {
        val started = MediaDownloadService.startDownload(
            context = this,
            url = url,
            format = format
        )
        val message = if (started) "Descarga iniciada" else "No se pudo iniciar la descarga"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}

private data class FormatChipOption(
    val format: MediaFormat,
    val label: String
)

private val AUDIO_OPTIONS = listOf(
    FormatChipOption(MediaFormat.M4A, "M4A · HQ"),
    FormatChipOption(MediaFormat.MP3_320, "MP3 · 320")
)

private val VIDEO_OPTIONS = listOf(
    FormatChipOption(MediaFormat.MP4_MAX, "Máxima"),
    FormatChipOption(MediaFormat.MP4_1080, "1080p"),
    FormatChipOption(MediaFormat.MP4_720, "720p"),
    FormatChipOption(MediaFormat.MP4_480, "480p")
)

private fun formatDisplayUrl(rawUrl: String): String {
    return rawUrl
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("HTTPS://")
        .removePrefix("HTTP://")
        .removePrefix("www.")
        .removePrefix("WWW.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDownloadSheetContent(
    url: String,
    isAmoledMode: Boolean,
    onOpenInApp: () -> Unit,
    onDismiss: () -> Unit,
    onStartDownload: (format: MediaFormat, allowMeteredOnce: Boolean) -> Boolean,
    onAllowCellularAlways: () -> Unit
) {
    val auraPalette = LocalAuraPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isAudioMode by remember { mutableStateOf(true) }
    var selectedAudioFormat by remember { mutableStateOf(MediaFormat.M4A) }
    var selectedVideoFormat by remember { mutableStateOf(MediaFormat.MP4_MAX) }
    // Keyed by url so a new share via onNewIntent always clears any stale metered dialog/format.
    var showMeteredDialog by remember(url) { mutableStateOf(false) }
    var pendingFormatToDownload by remember(url) { mutableStateOf<MediaFormat?>(null) }

    val selectedFormat = if (isAudioMode) selectedAudioFormat else selectedVideoFormat
    val formatRows = remember(isAudioMode) {
        (if (isAudioMode) AUDIO_OPTIONS else VIDEO_OPTIONS).chunked(2)
    }
    val platformName = remember(url) { UrlUtils.detectPlatformName(url) }
    val displayUrl = remember(url) { formatDisplayUrl(url) }

    val sheetContainerColor = if (isAmoledMode) Color(0xFF0A0D12) else auraPalette.cardBg

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetContainerColor,
        contentColor = auraPalette.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.48f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = auraPalette.border)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // Cabecera compacta segura para 360dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Descarga rápida",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = auraPalette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (platformName != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = auraPalette.cardBgActive,
                            border = BorderStroke(1.dp, auraPalette.accent.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = platformName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = auraPalette.accent,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                TextButton(
                    onClick = onOpenInApp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = auraPalette.accent)
                ) {
                    Text(
                        text = "Abrir en app",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // URL a ancho completo debajo de la cabecera
            Text(
                text = displayUrl,
                style = MaterialTheme.typography.bodySmall,
                color = auraPalette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Selector segmentado Audio / Video
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                color = auraPalette.chipUnselectedBg,
                border = BorderStroke(1.dp, auraPalette.border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SegmentedModeButton(
                        modifier = Modifier.weight(1f),
                        label = "Audio",
                        icon = Icons.Rounded.MusicNote,
                        selected = isAudioMode,
                        onClick = { isAudioMode = true }
                    )
                    SegmentedModeButton(
                        modifier = Modifier.weight(1f),
                        label = "Video",
                        icon = Icons.Rounded.Videocam,
                        selected = !isAudioMode,
                        onClick = { isAudioMode = false }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Cuadrícula compacta: 1x2 para Audio, 2x2 para Video
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                formatRows.forEach { rowOptions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowOptions.forEach { option ->
                            val isSelected = selectedFormat == option.format
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .selectable(
                                        selected = isSelected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            if (isAudioMode) {
                                                selectedAudioFormat = option.format
                                            } else {
                                                selectedVideoFormat = option.format
                                            }
                                        }
                                    ),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) auraPalette.cardBgActive else auraPalette.chipUnselectedBg,
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) auraPalette.accent else auraPalette.chipUnselectedBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = auraPalette.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) auraPalette.textPrimary else auraPalette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Botón principal pill Descargar
            Button(
                onClick = {
                    val started = onStartDownload(selectedFormat, false)
                    if (!started) {
                        pendingFormatToDownload = selectedFormat
                        showMeteredDialog = true
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = auraPalette.accent,
                    contentColor = auraPalette.onAccent
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Descargar",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showMeteredDialog) {
        val formatToRun = pendingFormatToDownload ?: selectedFormat
        MeteredNetworkDialog(
            onAllowOnce = {
                showMeteredDialog = false
                pendingFormatToDownload = null
                onStartDownload(formatToRun, true)
            },
            onAllowAlways = {
                showMeteredDialog = false
                pendingFormatToDownload = null
                onAllowCellularAlways()
                onStartDownload(formatToRun, true)
            },
            onDismiss = {
                showMeteredDialog = false
                pendingFormatToDownload = null
            }
        )
    }
}

@Composable
private fun SegmentedModeButton(
    modifier: Modifier = Modifier,
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val auraPalette = LocalAuraPalette.current
    val bgColor = if (selected) auraPalette.accent else Color.Transparent
    val contentColor = if (selected) auraPalette.onAccent else auraPalette.textSecondary

    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
