package com.amurayada.music.downloader

import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import java.io.File

/**
 * Modelos de estado, eventos y formateadores de errores/etapas
 * extraídos de [UniversalDownloadEngine].
 */
data class PlaylistEntryPreview(
    val title: String,
    val url: String,
    val durationText: String = ""
)

data class UniversalMediaMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val thumbnailUrl: String,
    val sourceUrl: String
)

data class UniversalDownloadState(
    val processId: String,
    val url: String,
    val format: MediaFormat,
    val title: String = "Analizando enlace…",
    val artist: String = "",
    val thumbnailUrl: String = "",
    val progress: Float = 0f,
    val etaInSeconds: Long = -1L,
    val speedText: String = "Conectando…",
    val status: DownloadStatus = DownloadStatus.FETCHING_METADATA,
    val localFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val errorReason: String? = null
)

data class UniversalDownloadResult(
    val processId: String,
    val metadata: UniversalMediaMetadata,
    val format: MediaFormat,
    val savedPath: String,
    val physicalFile: File?,
    val fileSizeBytes: Long,
    val localThumbnailPath: String?
)

sealed interface DownloadEvent {
    val state: UniversalDownloadState
    data class Completed(override val state: UniversalDownloadState) : DownloadEvent
    data class Failed(override val state: UniversalDownloadState) : DownloadEvent
}

internal object UniversalDownloadFormatters {

    fun describePreparingStage(line: String): String {
        val lower = line.lowercase()
        return when {
            lower.contains("extracting url") || lower.contains("downloading webpage") ->
                "Obteniendo información…"
            lower.contains("api json") || lower.contains("player") || lower.contains("m3u8") || lower.contains("manifest") ->
                "Buscando mejor calidad…"
            lower.contains("signature") || lower.contains("challenge") || lower.contains("[jsc]") ->
                "Verificando enlace…"
            lower.contains("destination:") || lower.contains("aria2c") ->
                "Conectando con el servidor…"
            lower.contains("resuming") ->
                "Reanudando descarga…"
            else ->
                "Preparando descarga…"
        }
    }

    fun extractCleanYtDlpError(e: Throwable): String {
        val raw = (e.message ?: e.localizedMessage ?: "").trim()
        if (raw.isBlank()) return "Error en descarga con yt-dlp"
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val errorLines = lines.filter { it.startsWith("ERROR:", ignoreCase = true) }
        if (errorLines.isNotEmpty()) {
            val cleaned = errorLines.takeLast(2).map { line ->
                line.replace(Regex("^ERROR:\\s*(?:\\[[^\\]]+\\]\\s*)*", RegexOption.IGNORE_CASE), "").trim()
            }.filter { it.isNotBlank() }
            if (cleaned.isNotEmpty()) {
                return cleaned.joinToString(" | ").take(260)
            }
        }
        val filtered = lines.filterNot {
            it.startsWith("WARNING:", ignoreCase = true) ||
                it.contains("older than 90 days", ignoreCase = true) ||
                it.contains("--no-update", ignoreCase = true) ||
                it.contains("Skipping client", ignoreCase = true) ||
                it.startsWith("It is strongly recommended", ignoreCase = true) ||
                it.startsWith("Run \"yt-dlp", ignoreCase = true) ||
                it.startsWith("To suppress this warning", ignoreCase = true)
        }
        return (filtered.lastOrNull() ?: lines.lastOrNull() ?: raw).take(260)
    }
}
