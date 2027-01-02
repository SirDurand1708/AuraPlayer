package com.amurayada.music.utils

import com.amurayada.music.model.DownloadItem
import java.io.File

object FilenameStandardizer {

    private val JUNK_PATTERNS = listOf(
        Regex("(?i)^y2mate\\.com\\s*-\\s*"),
        Regex("(?i)^yt1s\\.com\\s*-\\s*"),
        Regex("(?i)^ytmp3\\.cc\\s*-\\s*"),
        Regex("(?i)^snapsave\\.app\\s*-\\s*"),
        Regex("(?i)\\[official\\s*(music\\s*)?video\\]"),
        Regex("(?i)\\((official\\s*)?(music\\s*)?video\\)"),
        Regex("(?i)\\[video\\s*oficial\\]"),
        Regex("(?i)\\(video\\s*oficial\\)"),
        Regex("(?i)\\[audio\\s*oficial\\]"),
        Regex("(?i)\\(audio\\s*oficial\\)"),
        Regex("(?i)\\[official\\s*audio\\]"),
        Regex("(?i)\\(official\\s*audio\\)"),
        Regex("(?i)\\[music\\s*video\\]"),
        Regex("(?i)\\(music\\s*video\\)"),
        Regex("(?i)\\[lyric\\s*(video)?\\]"),
        Regex("(?i)\\(lyric\\s*(video)?\\)"),
        Regex("(?i)\\[video\\s*con\\s*letra\\]"),
        Regex("(?i)\\(video\\s*con\\s*letra\\)"),
        Regex("(?i)\\[letra\\]"),
        Regex("(?i)\\(letra\\)"),
        Regex("(?i)\\[con\\s*letra\\]"),
        Regex("(?i)\\(con\\s*letra\\)"),
        Regex("(?i)\\[visualizer\\]"),
        Regex("(?i)\\(visualizer\\)"),
        Regex("(?i)\\[clip\\s*officiel\\]"),
        Regex("(?i)\\(clip\\s*officiel\\)"),
        Regex("(?i)\\[4k(\\s*uhd)?\\]"),
        Regex("(?i)\\(4k(\\s*uhd)?\\)"),
        Regex("(?i)\\[1080p(\\s*fhd)?\\]"),
        Regex("(?i)\\(1080p(\\s*fhd)?\\)"),
        Regex("(?i)\\[720p(\\s*hd)?\\]"),
        Regex("(?i)\\(720p(\\s*hd)?\\)"),
        Regex("(?i)\\[hd\\]"),
        Regex("(?i)\\(hd\\)"),
        Regex("(?i)\\[hq\\]"),
        Regex("(?i)\\(hq\\)"),
        Regex("(?i)\\[mp3(\\s*320\\s*kbps)?\\]"),
        Regex("(?i)\\(320\\s*kbps\\)"),
        Regex("(?i)\\[remastered(\\s*\\d{4})?\\]"),
        Regex("(?i)\\(remastered(\\s*\\d{4})?\\)"),
        Regex("(?i)\\[en\\s*vivo\\]"),
        Regex("(?i)\\(en\\s*vivo\\)"),
        Regex("(?i)\\[live(\\s*\\d{4})?\\]"),
        Regex("(?i)\\(live(\\s*\\d{4})?\\)"),
        Regex("(?i)\\[audio\\s*hq\\]"),
        Regex("(?i)\\(audio\\s*hq\\)")
    )

    private val MESSAGING_OR_CAMERA_FILE_REGEX = Regex("(?i)^(VID|AUD|PTT|IMG|PXL|VOICE)[-_]\\d{8}.*")
    private val ILLEGAL_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|]")

    /**
     * Limpia un título de canción o video eliminando etiquetas como [Official Video], (4K), etc.
     * y sanitizando caracteres ilegales en nombres de archivo.
     */
    fun standardizeTitle(raw: String): String {
        var clean = raw
        for (pattern in JUNK_PATTERNS) {
            clean = clean.replace(pattern, "")
        }
        // Quitar caracteres ilegales, espacios repetidos y guiones sueltos en los extremos
        clean = clean.replace(ILLEGAL_FILENAME_CHARS, " ")
        clean = clean.replace(Regex("\\s+"), " ")
        clean = clean.replace(Regex("^\\s*[-_—|•]+\\s*"), "")
        clean = clean.replace(Regex("\\s*[-_—|•]+\\s*$"), "")
        clean = clean.trim()
        return if (clean.isNotBlank()) {
            clean
        } else {
            raw.replace(ILLEGAL_FILENAME_CHARS, " ").replace(Regex("\\s+"), " ").trim()
        }
    }

    fun cleanArtistName(artist: String?): String {
        if (artist.isNullOrBlank()) return ""
        return artist
            .replace(" - Topic", "", ignoreCase = true)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun isValidArtist(artist: String?): Boolean {
        val cleaned = cleanArtistName(artist)
        if (cleaned.isBlank()) return false
        val lower = cleaned.lowercase()
        return lower != "<unknown>" &&
            lower != "unknown" &&
            lower != "unknown artist" &&
            lower != "artista desconocido" &&
            lower != "desconocido" &&
            lower != "omnivault" &&
            lower != "aura player"
    }

    /**
     * Formatea el nombre estándar aplicando limpieza de etiquetas (Regla A) y
     * formato uniforme "Artista - Título" cuando hay un artista válido (Regla B),
     * evitando duplicar el artista si el título ya lo incluye.
     */
    fun formatStandardName(rawTitle: String, artist: String? = null): String {
        val cleanTitle = standardizeTitle(rawTitle)
        val cleanArtist = cleanArtistName(artist)
        val combined = if (isValidArtist(cleanArtist) &&
            !cleanTitle.startsWith(cleanArtist, ignoreCase = true) &&
            !cleanTitle.contains("$cleanArtist -", ignoreCase = true)
        ) {
            "$cleanArtist - $cleanTitle"
        } else {
            cleanTitle
        }
        val sanitized = combined
            .replace(ILLEGAL_FILENAME_CHARS, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (sanitized.isNotBlank()) sanitized else standardizeTitle(rawTitle)
    }

    /**
     * Excluye notas de voz, archivos de WhatsApp/Telegram y grabaciones de cámara
     * del renombrado masivo automático.
     */
    fun isExcludedFromBulkStandardize(path: String, fileName: String): Boolean {
        val lowerPath = path.lowercase()
        if (lowerPath.contains("/whatsapp/") ||
            lowerPath.contains("whatsapp audio") ||
            lowerPath.contains("whatsapp video") ||
            lowerPath.contains("/dcim/camera/") ||
            lowerPath.contains("/telegram/") ||
            lowerPath.contains("/recordings/")
        ) {
            return true
        }
        return MESSAGING_OR_CAMERA_FILE_REGEX.matches(fileName.trim())
    }

    data class StandardizeFileResult(
        val newTitle: String,
        val newPath: String
    )

    private fun renameFileSafely(source: File, target: File, tempPrefix: String): Boolean {
        val isCaseOnlyRename = target.absolutePath.equals(source.absolutePath, ignoreCase = true) &&
            target.absolutePath != source.absolutePath
        if (target.exists() && !isCaseOnlyRename) return false
        return if (isCaseOnlyRename) {
            val safePrefix = tempPrefix.take(180)
            val extSuffix = if (source.extension.isNotBlank()) ".${source.extension}" else ""
            val tmp = File(source.parentFile, "$safePrefix.tmp_${System.nanoTime()}$extSuffix")
            if (!source.renameTo(tmp)) {
                false
            } else if (!tmp.renameTo(target)) {
                tmp.renameTo(source)
                false
            } else {
                true
            }
        } else {
            source.renameTo(target)
        }
    }

    /**
     * Estandariza un archivo en el almacenamiento sin mutar modelos en memoria.
     * Rechaza URIs content://, previene colisiones, soporta renombrados case-only y mueve sidecars.
     */
    fun standardizeFileOnDisk(path: String?): StandardizeFileResult? {
        if (path.isNullOrBlank() || path.startsWith("content://", ignoreCase = true)) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null

        val oldBase = file.nameWithoutExtension
        val ext = file.extension
        val cleanName = standardizeTitle(oldBase)
        if (cleanName.isBlank() || cleanName == oldBase) return null

        val parentDir = file.parentFile ?: return null
        val targetFile = File(parentDir, if (ext.isNotBlank()) "$cleanName.$ext" else cleanName)
        val renamed = renameFileSafely(file, targetFile, oldBase)
        if (!renamed) return null

        listOf("lrc", "jpg", "png", "srt", "vtt").forEach { sidecarExt ->
            val oldSidecar = File(parentDir, "$oldBase.$sidecarExt")
            if (oldSidecar.exists()) {
                val newSidecar = File(parentDir, "$cleanName.$sidecarExt")
                renameFileSafely(oldSidecar, newSidecar, "${oldBase}_$sidecarExt")
            }
        }
        return StandardizeFileResult(
            newTitle = cleanName,
            newPath = targetFile.absolutePath
        )
    }

    /**
     * Estandariza un archivo en el almacenamiento sin mutar el DownloadItem recibido.
     */
    fun standardizeItemFile(item: DownloadItem): Boolean =
        standardizeFileOnDisk(item.localFilePath) != null
}
