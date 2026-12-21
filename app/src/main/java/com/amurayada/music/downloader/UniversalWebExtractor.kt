package com.amurayada.music.downloader

import com.google.gson.JsonParser
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.PlatformType
import com.amurayada.music.utils.UrlUtils
import com.amurayada.music.data.newpipe.NewPipeDownloader
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Extractor web genérico (resolución de redirecciones, OpenGraph y streams progresivos HTML5).
 */
internal object UniversalWebExtractor {
    /**
     * Resuelve redirecciones para enlaces acortados (vm.tiktok.com, vt.tiktok.com, fb.watch, ig.me, t.co).
     */
    fun resolveRedirect(url: String): String {
        val lower = url.lowercase()
        val isShortener = lower.contains("vm.tiktok.com") || lower.contains("vt.tiktok.com") ||
            lower.contains("fb.watch") || lower.contains("ig.me") || lower.contains("t.co/") ||
            lower.contains("bit.ly/") || lower.contains("tinyurl.com/") || lower.contains("on.soundcloud.com")
        if (!isShortener) return url
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .build()
            MediaExtractor.previewClient.newCall(req).execute().use { resp ->
                resp.request.url.toString()
            }
        } catch (_: Exception) {
            url
        }
    }


    fun analyzeUniversal(url: String, platform: PlatformType): MediaPreview {
        val cleanUrl = url.trim()
        val lower = cleanUrl.lowercase()

        // 1. Enlace directo a archivo multimedia
        val directExtensions = listOf(".mp4", ".mp3", ".m4a", ".webm", ".m3u8", ".wav", ".aac", ".flv", ".mov", ".ogg")
        if (directExtensions.any { lower.contains(it) }) {
            val fileName = cleanUrl.substringAfterLast("/").substringBefore("?").ifBlank { "Archivo Multimedia" }
            return MediaPreview(
                title = fileName,
                author = "Enlace Directo",
                thumbnailUrl = "",
                platform = platform,
                originalUrl = cleanUrl
            )
        }

        // 2. Rastreo profundo de la página con bypass para adultos (+18) y web players
        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Cookie", "age_verified=1; has_age_verified=1; accessAgeDisclaimerPH=1; platform=pc; consent=1; mature_content=1; over18=1; il=es")
                .header("Referer", cleanUrl)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)

                    // Título (XVideos, Pornhub, OpenGraph, <title>)
                    var title: String? = null
                    val xvTitle = Pattern.compile("setVideoTitle\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                    if (xvTitle.find()) {
                        title = xvTitle.group(1)
                    }

                    if (title.isNullOrBlank()) {
                        val ogTitle = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (ogTitle.find()) {
                            title = ogTitle.group(1)
                        }
                    }

                    if (title.isNullOrBlank()) {
                        val pageTitle = Pattern.compile("<title>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (pageTitle.find()) {
                            title = pageTitle.group(1)
                        }
                    }

                    val cleanTitle = (title ?: "Video Web")
                        .replace("&amp;", "&")
                        .replace("&#039;", "'")
                        .replace("&quot;", "\"")
                        .replace(Regex("(?i)\\s*-\\s*(?:XVIDEOS\\.COM|Pornhub\\.com|SpankBang|RedTube|YouPorn)"), "")
                        .trim()

                    // Miniatura
                    var thumbUrl: String? = null
                    val xvThumb = Pattern.compile("setThumbUrl169\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                    if (xvThumb.find()) {
                        thumbUrl = xvThumb.group(1)
                    }
                    if (thumbUrl.isNullOrBlank()) {
                        val xvThumb2 = Pattern.compile("setThumbUrl\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (xvThumb2.find()) {
                            thumbUrl = xvThumb2.group(1)
                        }
                    }
                    if (thumbUrl.isNullOrBlank()) {
                        val ogImg = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image(?::url)?[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (ogImg.find()) {
                            thumbUrl = ogImg.group(1)
                        }
                    }

                    // Autor / Sitio
                    val domain = try {
                        java.net.URI(cleanUrl).host?.removePrefix("www.") ?: platform.displayName
                    } catch (_: Exception) {
                        platform.displayName
                    }

                    return MediaPreview(
                        title = cleanTitle,
                        author = domain,
                        thumbnailUrl = thumbUrl?.let { MediaExtractorHelpers.cleanStreamUrl(it) } ?: "",
                        platform = platform,
                        originalUrl = cleanUrl
                    )
                }
            }
        } catch (_: Exception) {}

        val og = parseOpenGraph(cleanUrl)
        val defaultName = og["title"] ?: cleanUrl.substringAfterLast("/").substringBefore("?").ifBlank { platform.displayName }
        return MediaPreview(
            title = defaultName,
            author = platform.displayName,
            thumbnailUrl = og["image"] ?: "",
            platform = platform,
            originalUrl = cleanUrl
        )
    }

    fun extractUniversal(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo {
        val cleanUrl = url.trim()
        val lower = cleanUrl.lowercase()

        // 1. Si la URL ya apunta directamente a un archivo de video/audio
        val directExts = listOf(".mp4", ".mp3", ".m4a", ".webm", ".wav", ".aac", ".flv", ".mov", ".ogg", ".m3u8")
        if (directExts.any { lower.contains(it) }) {
            val fileName = cleanUrl.substringAfterLast("/").substringBefore("?").ifBlank { "Media_Download" }
            return ExtractedMediaInfo(
                title = fileName,
                directStreamUrl = cleanUrl,
                format = requestedFormat,
                author = "Direct Stream"
            )
        }

        // 2. Rastreo profundo de HTML con cookies para adultos (+18) y emulando navegador de escritorio
        try {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,video/*,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Cookie", "age_verified=1; has_age_verified=1; accessAgeDisclaimerPH=1; platform=pc; consent=1; mature_content=1; over18=1; il=es")
                .header("Referer", cleanUrl)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)

                    // a. XVideos / XNXX (html5player.setVideoUrlHigh / Low)
                    var streamUrl: String? = null
                    val highMatcher = Pattern.compile("setVideoUrlHigh\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                    if (highMatcher.find()) {
                        streamUrl = highMatcher.group(1)
                    }

                    if (streamUrl.isNullOrBlank()) {
                        val lowMatcher = Pattern.compile("setVideoUrlLow\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (lowMatcher.find()) {
                            streamUrl = lowMatcher.group(1)
                        }
                    }

                    // b. Pornhub / MindGeek / SpankBang (mediaDefinitions, videoUrl, video_url)
                    if (streamUrl.isNullOrBlank()) {
                        val videoUrlMatcher = Pattern.compile("['\"]videoUrl['\"]\\s*:\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (videoUrlMatcher.find()) {
                            streamUrl = videoUrlMatcher.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                        }
                    }

                    if (streamUrl.isNullOrBlank()) {
                        val videoUrlMatcher2 = Pattern.compile("['\"]video_url['\"]\\s*:\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (videoUrlMatcher2.find()) {
                            streamUrl = videoUrlMatcher2.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                        }
                    }

                    if (streamUrl.isNullOrBlank()) {
                        val streamUrlMatcher = Pattern.compile("['\"]stream_url['\"]\\s*:\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (streamUrlMatcher.find()) {
                            streamUrl = streamUrlMatcher.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                        }
                    }

                    if (streamUrl.isNullOrBlank()) {
                        val qualityMatcher = Pattern.compile("['\"]quality_(?:1080p|720p|480p|best)['\"]\\s*:\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (qualityMatcher.find()) {
                            streamUrl = qualityMatcher.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                        }
                    }

                    // c. Etiquetas HTML5 <video src="..."> o <source src="...">
                    if (streamUrl.isNullOrBlank()) {
                        val sourceMatcher = Pattern.compile("<source\\s+[^>]*src=['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (sourceMatcher.find()) {
                            streamUrl = sourceMatcher.group(1)
                        }
                    }

                    if (streamUrl.isNullOrBlank()) {
                        val videoTagMatcher = Pattern.compile("<video\\s+[^>]*src=['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (videoTagMatcher.find()) {
                            streamUrl = videoTagMatcher.group(1)
                        }
                    }

                    // d. Búsqueda de cualquier URL de video progresivo .mp4 incrustada en scripts
                    if (streamUrl.isNullOrBlank()) {
                        val progressiveMatcher = Pattern.compile("(https?:[/\\\\]{2}[a-zA-Z0-9_.-]+(?:[/\\\\][a-zA-Z0-9_.-]+)*\\.(?:mp4|webm)(?:\\?[^\"'\\s<>]*)?)").matcher(html)
                        while (progressiveMatcher.find()) {
                            val rawCandidate = progressiveMatcher.group(1) ?: continue
                            val candidate = MediaExtractorHelpers.cleanStreamUrl(rawCandidate)
                            if (!candidate.contains("doubleclick") && !candidate.contains("googleads") && !candidate.contains("pixel")) {
                                streamUrl = candidate
                                break
                            }
                        }
                    }

                    // Si se encontró un flujo directo
                    if (!streamUrl.isNullOrBlank()) {
                        val cleanFinalStream = MediaExtractorHelpers.cleanStreamUrl(streamUrl)

                        // Título
                        var title: String? = null
                        val xvTitle = Pattern.compile("setVideoTitle\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (xvTitle.find()) title = xvTitle.group(1)

                        if (title.isNullOrBlank()) {
                            val ogTitle = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                            if (ogTitle.find()) title = ogTitle.group(1)
                        }

                        if (title.isNullOrBlank()) {
                            val pageTitle = Pattern.compile("<title>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
                            if (pageTitle.find()) title = pageTitle.group(1)
                        }

                        val cleanTitle = (title ?: "Video Descargado")
                            .replace("&amp;", "&")
                            .replace("&#039;", "'")
                            .replace("&quot;", "\"")
                            .replace(Regex("(?i)\\s*-\\s*(?:XVIDEOS\\.COM|Pornhub\\.com|SpankBang|RedTube|YouPorn)"), "")
                            .trim()

                        // Miniatura
                        var thumbUrl: String? = null
                        val xvThumb = Pattern.compile("setThumbUrl169\\s*\\(\\s*['\"]([^'\"]+)['\"]").matcher(html)
                        if (xvThumb.find()) thumbUrl = xvThumb.group(1)
                        if (thumbUrl.isNullOrBlank()) {
                            val ogImg = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image(?::url)?[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                            if (ogImg.find()) thumbUrl = ogImg.group(1)
                        }

                        val domain = try {
                            java.net.URI(cleanUrl).host?.removePrefix("www.") ?: "Web"
                        } catch (_: Exception) {
                            "Web"
                        }

                        return ExtractedMediaInfo(
                            title = cleanTitle,
                            directStreamUrl = cleanFinalStream,
                            format = requestedFormat,
                            author = domain,
                            thumbnailUrl = thumbUrl?.let { MediaExtractorHelpers.cleanStreamUrl(it) } ?: "",
                            requestHeaders = mapOf(
                                "User-Agent" to MediaExtractor.DESKTOP_USER_AGENT,
                                "Referer" to cleanUrl,
                                "Cookie" to "age_verified=1; platform=pc"
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback OpenGraph
        val og = parseOpenGraph(cleanUrl)
        val defaultName = og["title"] ?: cleanUrl.substringAfterLast("/").substringBefore("?").ifBlank { "Media_Download" }
        val stream = og["video"] ?: cleanUrl
        return ExtractedMediaInfo(
            title = defaultName,
            directStreamUrl = stream,
            format = requestedFormat,
            thumbnailUrl = og["image"] ?: "",
            requestHeaders = mapOf(
                "User-Agent" to MediaExtractor.DESKTOP_USER_AGENT,
                "Referer" to cleanUrl
            )
        )
    }

    /**
     * Rastrea metadatos OpenGraph estándar (og:video, og:image, og:title) de cualquier página web.
     */
    fun parseOpenGraph(url: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MediaExtractor.BOT_USER_AGENT)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)

                    // Regex para og:video
                    val videoMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:video[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (videoMatcher.find()) videoMatcher.group(1)?.let { result["video"] = it.replace("&amp;", "&") }

                    // Regex para og:image
                    val imageMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (imageMatcher.find()) imageMatcher.group(1)?.let { result["image"] = it.replace("&amp;", "&") }

                    // Regex para og:title
                    val titleMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (titleMatcher.find()) titleMatcher.group(1)?.let { result["title"] = it.replace("&amp;", "&") }
                }
            }
        } catch (_: Exception) {}
        return result
    }

}