package com.amurayada.music.downloader

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import com.amurayada.music.data.auth.YouTubeAuthManager
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * Constructor de comandos `yt-dlp`, gestor de cookies Netscape y limpieza de directorios temporales
 * extraído de [UniversalDownloadEngine].
 */
internal object YtDlpRequestBuilder {

    private const val PREFS_OMNIVAULT = "omnivault_prefs"
    private const val KEY_AV1_HW_ACCEL_CACHED = "av1_hw_accel_cached"
    internal const val DEFAULT_SUBTITLE_LANGUAGES = "es.*,en.*,.*-orig"

    fun isAv1HardwareAccelerated(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_OMNIVAULT, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_AV1_HW_ACCEL_CACHED)) {
            return prefs.getBoolean(KEY_AV1_HW_ACCEL_CACHED, false)
        }
        var succeeded = false
        val supported = try {
            val detected = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder &&
                    info.isHardwareAccelerated &&
                    info.supportedTypes.any { type -> type.equals("video/av01", ignoreCase = true) }
            }
            succeeded = true
            detected
        } catch (_: Exception) {
            false
        }
        if (succeeded) {
            prefs.edit().putBoolean(KEY_AV1_HW_ACCEL_CACHED, supported).apply()
        }
        return supported
    }

    internal fun buildVideoFormatSortArg(preferH264: Boolean, hasHwAv1: Boolean): String = when {
        preferH264 -> "proto,vcodec:h264,ext,res,fps,br"
        hasHwAv1 -> "res,fps,br,vcodec:av01"
        else -> "res,fps,br,vcodec:vp9"
    }

    internal fun isSponsorBlockError(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        return message.contains("Unable to communicate with SponsorBlock API", ignoreCase = true) ||
            message.contains("SponsorBlock", ignoreCase = true)
    }

    internal fun sanitizeSubtitleLangs(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\u0000-\\u001F\\u007F\\s]+"), "")
            .split(',')
            .filter { it.isNotEmpty() && !it.startsWith("-") }
            .joinToString(",")
        return cleaned.ifBlank { DEFAULT_SUBTITLE_LANGUAGES }
    }

    fun buildDownloadRequest(
        appContext: Context,
        cleanUrl: String,
        format: MediaFormat,
        tempCacheDir: File,
        outTemplate: String,
        useCookies: Boolean,
        playerClient: String,
        activeProcessCount: Int,
        preferH264: Boolean = false,
        sponsorBlockEnabled: Boolean = false,
        clipRange: VideoClipRange? = null,
        downloadSubtitles: Boolean = false,
        subtitleLanguages: String = DEFAULT_SUBTITLE_LANGUAGES,
        embedSubtitles: Boolean = true,
        multiSiteCookiesFile: File? = null,
        webViewUserAgent: String? = null
    ): YoutubeDLRequest {
        require(SafeHttpUrlValidator.isSafeHttpUrl(cleanUrl, allowHttp = true)) {
            "URL no válida o insegura para yt-dlp"
        }
        return YoutubeDLRequest(cleanUrl).apply {
        val hasValidClip = clipRange != null && clipRange.isValid()
        val shouldDownloadSubs = !format.isAudio && downloadSubtitles
        val extractorArgs = if (shouldDownloadSubs) {
            "youtube:player_client=$playerClient;skip=translated_subs"
        } else {
            "youtube:player_client=$playerClient"
        }

        addOption("--no-playlist")
        addOption("--no-mtime")
        addOption("--no-update")
        addOption("--concurrent-fragments", 8)
        addOption("--buffer-size", "256K")
        addOption("--http-chunk-size", "10M")
        addOption("--extractor-args", extractorArgs)
        addOption("--retries", 3)
        addOption("--fragment-retries", 3)
        addOption("--socket-timeout", 15)
        addOption("-P", tempCacheDir.absolutePath)
        addOption("-o", outTemplate)

        if (sponsorBlockEnabled) {
            addOption("--sponsorblock-remove", "default")
        }

        if (clipRange != null && clipRange.isValid()) {
            addOption("--download-sections", clipRange.toYtDlpSectionArg())
        }

        if (shouldDownloadSubs) {
            addOption("--write-subs")
            addOption("--write-auto-subs")
            addOption("--sub-langs", sanitizeSubtitleLangs(subtitleLanguages))
            if (embedSubtitles) {
                addOption("--convert-subs", "srt")
                addOption("--embed-subs")
            }
        }

        val hasAria2c = File(appContext.applicationInfo.nativeLibraryDir, "libaria2c.so").exists()
        if (hasAria2c && !hasValidClip) {
            val connCount = if (activeProcessCount > 1) 4 else 8
            addOption("--downloader", "aria2c")
            addOption(
                "--downloader-args",
                "aria2c:-x $connCount -s $connCount --max-connection-per-server=$connCount -k 4M --min-split-size=4M --file-allocation=none --summary-interval=0"
            )
        }

        if (multiSiteCookiesFile != null && multiSiteCookiesFile.exists() && multiSiteCookiesFile.length() > 0L) {
            addOption("--cookies", multiSiteCookiesFile.absolutePath)
            val ua = webViewUserAgent?.let { SafeHttpUrlValidator.sanitizeHeaderValue(it) }
            if (!ua.isNullOrEmpty()) {
                addOption("--add-header", "User-Agent:$ua")
            }
        } else if (useCookies) {
            writeAuthCookiesIfAvailable(appContext, tempCacheDir)?.let { cookieFile ->
                addOption("--cookies", cookieFile.absolutePath)
            }
        }

        val sortArg = if (!format.isAudio) {
            buildVideoFormatSortArg(
                preferH264 = preferH264,
                hasHwAv1 = if (preferH264) false else isAv1HardwareAccelerated(appContext)
            )
        } else {
            ""
        }

        when (format) {
            MediaFormat.MP3_320 -> {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "0")
                addOption("--add-metadata")
            }
            MediaFormat.M4A -> {
                addOption("-f", "bestaudio[ext=m4a]/bestaudio[acodec^=mp4a]/bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_MAX -> {
                addOption("-f", "bestvideo+bestaudio[ext=m4a]/bestvideo+bestaudio/best")
                addOption("-S", sortArg)
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_1080 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=1080]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best"
                )
                addOption("-S", sortArg)
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_720 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=720]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best"
                )
                addOption("-S", sortArg)
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_480 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=480]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best"
                )
                addOption("-S", sortArg)
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
        }
    }
    }

    fun cleanupOrphanCacheDirs(cacheDir: File, activeIds: Set<String>) {
        try {
            val prefixes = listOf("ytdl_cache_", "ytdl_info_", "ytdl_pl_cookie_")
            cacheDir.listFiles()?.forEach { file ->
                if (file.isDirectory) {
                    val matchedPrefix = prefixes.firstOrNull { file.name.startsWith(it) }
                    if (matchedPrefix != null) {
                        val id = file.name.removePrefix(matchedPrefix)
                        if (id !in activeIds) {
                            file.deleteRecursively()
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    fun findDownloadedFile(dir: File): File? {
        return dir.listFiles()
            ?.filter { file ->
                val lower = file.name.lowercase()
                file.isFile &&
                    lower != "cookies.txt" &&
                    lower != "site_cookies.txt" &&
                    !lower.startsWith("sc_") &&
                    !lower.endsWith(".part") &&
                    !lower.endsWith(".aria2") &&
                    !lower.endsWith(".ytdl") &&
                    !lower.endsWith(".webp") &&
                    !lower.endsWith(".jpg") &&
                    !lower.endsWith(".png") &&
                    !lower.endsWith(".vtt") &&
                    !lower.endsWith(".srt") &&
                    !lower.endsWith(".ass") &&
                    !lower.endsWith(".ttml") &&
                    !lower.endsWith(".srv1") &&
                    !lower.endsWith(".srv2") &&
                    !lower.endsWith(".srv3") &&
                    !lower.endsWith(".json3") &&
                    !lower.endsWith(".lrc") &&
                    file.length() > 0L
            }
            ?.maxByOrNull { it.length() }
    }

    fun writeAuthCookiesIfAvailable(appContext: Context, targetDir: File): File? {
        return try {
            val cookieStr = YouTubeAuthManager.getInstance(appContext).getCookies()
                ?.takeIf { it.isNotBlank() }
                ?: return null
            if (!targetDir.exists()) targetDir.mkdirs()
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            val exp = (System.currentTimeMillis() / 1000L) + 31536000L
            var validCount = 0
            for (pair in cookieStr.split(";")) {
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = SafeHttpUrlValidator.sanitizeHeaderValue(trimmed.substring(0, eq))
                val value = SafeHttpUrlValidator.sanitizeHeaderValue(trimmed.substring(eq + 1))
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    sb.append(".youtube.com\tTRUE\t/\tTRUE\t$exp\t$name\t$value\n")
                    validCount++
                }
            }
            if (validCount == 0) return null
            val cookieFile = File(targetDir, "cookies.txt")
            if (!cookieFile.exists()) {
                cookieFile.createNewFile()
            }
            cookieFile.setReadable(false, false)
            cookieFile.setWritable(false, false)
            cookieFile.setExecutable(false, false)
            cookieFile.setReadable(true, true)
            cookieFile.setWritable(true, true)
            cookieFile.writeText(sb.toString())
            cookieFile
        } catch (_: Exception) {
            null
        }
    }
}
