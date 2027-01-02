package com.amurayada.music.downloader

import com.google.gson.JsonParser
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.PlatformType
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.amurayada.music.utils.UrlUtils
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.Locale
import java.util.regex.Pattern

/**
 * Extractor web genérico (resolución de redirecciones, OpenGraph y streams progresivos HTML5).
 */
internal object UniversalWebExtractor {
    private val DIRECT_MEDIA_EXTS = listOf(".mp4", ".mp3", ".m4a", ".webm", ".wav", ".aac", ".flv", ".mov", ".ogg", ".m3u8")
    private val ADULT_AGE_COOKIE_DOMAINS = arrayOf(
        "xvideos.com", "xnxx.com", "pornhub.com", "spankbang.com", "redtube.com", "youporn.com", "xhamster.com"
    )
    private const val ADULT_AGE_COOKIES =
        "age_verified=1; has_age_verified=1; accessAgeDisclaimerPH=1; platform=pc; consent=1; mature_content=1; over18=1; il=es"

    private fun isDirectMediaUrl(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase(Locale.ROOT) ?: return false
        return DIRECT_MEDIA_EXTS.any { path.endsWith(it) }
    }

    private fun requiresAdultAgeCookie(url: String): Boolean =
        SafeHttpUrlValidator.hostMatches(url, *ADULT_AGE_COOKIE_DOMAINS)

    /**
     * Resuelve redirecciones para enlaces acortados (vm.tiktok.com, vt.tiktok.com, fb.watch, ig.me, t.co).
     */
    fun resolveRedirect(url: String): String {
        val isShortener = SafeHttpUrlValidator.hostMatches(
            url,
            "vm.tiktok.com", "vt.tiktok.com", "fb.watch", "ig.me", "t.co",
            "bit.ly", "tinyurl.com", "on.soundcloud.com"
        )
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

        // 1. Enlace directo a archivo multimedia (solo contra encodedPath)
        if (isDirectMediaUrl(cleanUrl)) {
            val fileName = cleanUrl.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
                ?.takeIf { it.isNotBlank() } ?: "Archivo Multimedia"
            return MediaPreview(
                title = fileName,
                author = "Enlace Directo",
                thumbnailUrl = "",
                platform = platform,
                originalUrl = cleanUrl
            )
        }

        // 2. Rastreo profundo de la página (cookies +18 solo en dominios adultos conocidos)
        try {
            val reqBuilder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Referer", cleanUrl)
            if (requiresAdultAgeCookie(cleanUrl)) {
                reqBuilder.header("Cookie", ADULT_AGE_COOKIES)
            }
            val req = reqBuilder.build()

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

        // 1. Si la URL ya apunta directamente a un archivo de video/audio (solo contra encodedPath)
        if (isDirectMediaUrl(cleanUrl) && SafeHttpUrlValidator.isSafeHttpUrl(cleanUrl, allowHttp = true)) {
            val fileName = cleanUrl.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
                ?.takeIf { it.isNotBlank() } ?: "Media_Download"
            return ExtractedMediaInfo(
                title = fileName,
                directStreamUrl = cleanUrl,
                format = requestedFormat,
                author = "Direct Stream"
            )
        }

        // 2. Rastreo profundo de HTML (cookies +18 solo en dominios adultos conocidos)
        try {
            val reqBuilder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,video/*,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Referer", cleanUrl)
            if (requiresAdultAgeCookie(cleanUrl)) {
                reqBuilder.header("Cookie", ADULT_AGE_COOKIES)
            }
            val req = reqBuilder.build()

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

                    // Si se encontró un flujo directo válido (nunca file://, content://, javascript: ni IPs privadas)
                    val cleanFinalStream = streamUrl
                        ?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                        ?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = true) }
                    if (!cleanFinalStream.isNullOrBlank()) {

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

                        val headers = buildMap {
                            put("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                            put("Referer", cleanUrl)
                            if (requiresAdultAgeCookie(cleanUrl)) {
                                put("Cookie", "age_verified=1; platform=pc")
                            }
                        }
                        return ExtractedMediaInfo(
                            title = cleanTitle,
                            directStreamUrl = cleanFinalStream,
                            format = requestedFormat,
                            author = domain,
                            thumbnailUrl = thumbUrl?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                                ?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: "",
                            requestHeaders = headers
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback OpenGraph — solo si existe un og:video válido (nunca devolver la página HTML como stream)
        val og = parseOpenGraph(cleanUrl)
        val stream = og["video"]?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = true) }
            ?: throw Exception("No se encontró ningún stream multimedia válido en esta página")
        val defaultName = og["title"] ?: cleanUrl.substringAfterLast("/").substringBefore("?").ifBlank { "Media_Download" }
        return ExtractedMediaInfo(
            title = defaultName,
            directStreamUrl = stream,
            format = requestedFormat,
            thumbnailUrl = og["image"]?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: "",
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
                    if (videoMatcher.find()) {
                        videoMatcher.group(1)
                            ?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                            ?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = true) }
                            ?.let { result["video"] = it }
                    }

                    // Regex para og:image
                    val imageMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (imageMatcher.find()) {
                        imageMatcher.group(1)
                            ?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                            ?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) }
                            ?.let { result["image"] = it }
                    }

                    // Regex para og:title
                    val titleMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (titleMatcher.find()) titleMatcher.group(1)?.let { result["title"] = it.replace("&amp;", "&") }
                }
            }
        } catch (_: Exception) {}
        return result
    }

}