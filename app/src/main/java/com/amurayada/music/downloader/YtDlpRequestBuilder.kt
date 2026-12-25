package com.amurayada.music.downloader

import android.content.Context
import com.amurayada.music.data.auth.YouTubeAuthManager
import com.amurayada.music.model.MediaFormat
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * Constructor de comandos `yt-dlp`, gestor de cookies Netscape y limpieza de directorios temporales
 * extraído de [UniversalDownloadEngine].
 */
internal object YtDlpRequestBuilder {

    fun buildDownloadRequest(
        appContext: Context,
        cleanUrl: String,
        format: MediaFormat,
        tempCacheDir: File,
        outTemplate: String,
        useCookies: Boolean,
        playerClient: String,
        activeProcessCount: Int
    ): YoutubeDLRequest = YoutubeDLRequest(cleanUrl).apply {
        addOption("--no-playlist")
        addOption("--no-mtime")
        addOption("--no-update")
        addOption("--concurrent-fragments", 8)
        addOption("--buffer-size", "256K")
        addOption("--http-chunk-size", "10M")
        addOption("--extractor-args", "youtube:player_client=$playerClient")
        addOption("--retries", 3)
        addOption("--fragment-retries", 3)
        addOption("--socket-timeout", 15)
        addOption("-P", tempCacheDir.absolutePath)
        addOption("-o", outTemplate)

        val hasAria2c = File(appContext.applicationInfo.nativeLibraryDir, "libaria2c.so").exists()
        if (hasAria2c) {
            val connCount = if (activeProcessCount > 1) 4 else 16
            addOption("--downloader", "aria2c")
            addOption(
                "--downloader-args",
                "aria2c:-x $connCount -s $connCount --max-connection-per-server=$connCount -k 1M --min-split-size=1M --file-allocation=none --summary-interval=0"
            )
        }

        if (useCookies) {
            writeAuthCookiesIfAvailable(appContext, tempCacheDir)?.let { cookieFile ->
                addOption("--cookies", cookieFile.absolutePath)
            }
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
                addOption("-S", "res,fps,br")
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_1080 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=1080]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best"
                )
                addOption("-S", "res,fps,br")
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_720 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=720]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best"
                )
                addOption("-S", "res,fps,br")
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
            }
            MediaFormat.MP4_480 -> {
                addOption(
                    "-f",
                    "bestvideo[height<=480]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best"
                )
                addOption("-S", "res,fps,br")
                addOption("--merge-output-format", "mp4")
                addOption("--add-metadata")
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
                file.isFile &&
                    file.name != "cookies.txt" &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    !file.name.endsWith(".ytdl", ignoreCase = true) &&
                    !file.name.endsWith(".webp", ignoreCase = true) &&
                    !file.name.endsWith(".jpg", ignoreCase = true) &&
                    !file.name.endsWith(".png", ignoreCase = true) &&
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
            val cookieFile = File(targetDir, "cookies.txt")
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            val exp = (System.currentTimeMillis() / 1000L) + 31536000L
            val sanitize: (String) -> String = { raw ->
                raw.replace("\r", "").replace("\n", "").replace("\t", "").trim()
            }
            for (pair in cookieStr.split(";")) {
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = sanitize(trimmed.substring(0, eq))
                val value = sanitize(trimmed.substring(eq + 1))
                if (name.isNotEmpty()) {
                    sb.append(".youtube.com\tTRUE\t/\tTRUE\t$exp\t$name\t$value\n")
                }
            }
            cookieFile.writeText(sb.toString())
            cookieFile
        } catch (_: Exception) {
            null
        }
    }
}
