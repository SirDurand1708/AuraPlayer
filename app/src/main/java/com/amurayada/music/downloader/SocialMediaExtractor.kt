package com.amurayada.music.downloader

import com.google.gson.JsonParser
import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.PlatformType
import com.amurayada.music.utils.SafeHttpUrlValidator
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
 * Extractor dedicado para redes sociales (TikTok, Facebook, Instagram y X/Twitter).
 */
internal object SocialMediaExtractor {
    fun analyzeTikTok(url: String): MediaPreview {
        try {
            // Intentar GET TikWM
            val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}"
            val req = Request.Builder().url(apiUrl).header("User-Agent", MediaExtractor.BROWSER_USER_AGENT).build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val json = JsonParser.parseString(body).asJsonObject
                    if (json.get("code")?.asInt == 0) {
                        val data = json.getAsJsonObject("data")
                        val title = data?.get("title")?.asString?.ifBlank { "TikTok Video" } ?: "TikTok Video"
                        val author = data?.getAsJsonObject("author")?.get("nickname")?.asString ?: "TikTok Creator"
                        val cover = data?.get("cover")?.asString?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: ""
                        val duration = data?.get("duration")?.asInt ?: 0
                        val durationStr = if (duration > 0) String.format("%02d:%02d", duration / 60, duration % 60) else ""

                        return MediaPreview(
                            title = title,
                            author = author,
                            thumbnailUrl = cover,
                            platform = PlatformType.TIKTOK,
                            durationText = durationStr,
                            originalUrl = url
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback OpenGraph
        val og = UniversalWebExtractor.parseOpenGraph(url)
        return MediaPreview(
            title = og["title"] ?: "Contenido de TikTok",
            author = "TikTok",
            thumbnailUrl = og["image"] ?: "",
            platform = PlatformType.TIKTOK,
            originalUrl = url
        )
    }

    fun analyzeFacebook(url: String): MediaPreview {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)

                    // 1. Título
                    var title = "Video de Facebook"
                    val titleMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (titleMatcher.find()) {
                        title = titleMatcher.group(1)
                            .replace("&amp;", "&")
                            .replace("&#xb7;", "•")
                            .replace("&#039;", "'")
                            .replace("&quot;", "\"")
                            .replace(" | Facebook", "")
                            .trim()
                    }

                    // 2. Miniatura
                    var thumbUrl = ""
                    val imgMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image(?::url)?[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (imgMatcher.find()) {
                        thumbUrl = imgMatcher.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) } ?: ""
                    } else {
                        val jsonThumb = Pattern.compile("\"(?:preferred_thumbnail|thumbnailImage)\":\\{\"image\":\\{\"uri\":\"([^\"]+)\"").matcher(html)
                        if (jsonThumb.find()) {
                            thumbUrl = jsonThumb.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) } ?: ""
                        }
                    }

                    // 3. Autor
                    var author = "Facebook Video"
                    val authorMatcher = Pattern.compile("\"video_owner\":\\{\"name\":\"([^\"]+)\"").matcher(html)
                    if (authorMatcher.find()) {
                        author = authorMatcher.group(1) ?: author
                    }

                    return MediaPreview(
                        title = title,
                        author = author,
                        thumbnailUrl = thumbUrl,
                        platform = PlatformType.FACEBOOK,
                        originalUrl = url
                    )
                }
            }
        } catch (_: Exception) {}

        // Fallback OpenGraph
        val og = UniversalWebExtractor.parseOpenGraph(url)
        return MediaPreview(
            title = og["title"] ?: "Video de Facebook",
            author = "Facebook",
            thumbnailUrl = og["image"] ?: "",
            platform = PlatformType.FACEBOOK,
            originalUrl = url
        )
    }

    fun analyzeSocial(url: String, platform: PlatformType): MediaPreview {
        // TikWM también soporta Instagram y Twitter
        try {
            val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}"
            val req = Request.Builder().url(apiUrl).header("User-Agent", MediaExtractor.BROWSER_USER_AGENT).build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val json = JsonParser.parseString(body).asJsonObject
                    if (json.get("code")?.asInt == 0) {
                        val data = json.getAsJsonObject("data")
                        val title = data?.get("title")?.asString?.ifBlank { platform.displayName } ?: platform.displayName
                        val author = data?.getAsJsonObject("author")?.get("nickname")?.asString ?: platform.displayName
                        val cover = data?.get("cover")?.asString?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: ""

                        return MediaPreview(
                            title = title,
                            author = author,
                            thumbnailUrl = cover,
                            platform = platform,
                            originalUrl = url
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback OpenGraph
        val og = UniversalWebExtractor.parseOpenGraph(url)
        return MediaPreview(
            title = og["title"] ?: "${platform.displayName} Media",
            author = platform.displayName,
            thumbnailUrl = og["image"] ?: "",
            platform = platform,
            originalUrl = url
        )
    }


    fun extractTikTok(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo {
        // 1. Intentar TikWM vía GET
        try {
            val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}"
            val req = Request.Builder().url(apiUrl).header("User-Agent", MediaExtractor.BROWSER_USER_AGENT).build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val json = JsonParser.parseString(body).asJsonObject
                    if (json.get("code")?.asInt == 0) {
                        return parseTikWMResponse(json, requestedFormat)
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. Intentar TikWM vía POST
        try {
            val form = FormBody.Builder().add("url", url).add("hd", "1").build()
            val req = Request.Builder()
                .url("https://www.tikwm.com/api/")
                .post(form)
                .header("User-Agent", MediaExtractor.BROWSER_USER_AGENT)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val json = JsonParser.parseString(body).asJsonObject
                    if (json.get("code")?.asInt == 0) {
                        return parseTikWMResponse(json, requestedFormat)
                    }
                }
            }
        } catch (_: Exception) {}

        // 3. Fallback a OpenGraph
        val og = UniversalWebExtractor.parseOpenGraph(url)
        val videoUrl = (og["video"] ?: og["stream"])?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) }
        if (!videoUrl.isNullOrBlank()) {
            return ExtractedMediaInfo(
                title = og["title"] ?: "TikTok Video",
                directStreamUrl = videoUrl,
                format = requestedFormat,
                author = "TikTok",
                thumbnailUrl = og["image"]?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: ""
            )
        }

        throw Exception("No se pudo procesar el enlace de TikTok. Asegúrate de que el video sea público.")
    }

    private fun parseTikWMResponse(json: com.google.gson.JsonObject, requestedFormat: MediaFormat): ExtractedMediaInfo {
        val dataElem = json.get("data")
        val data = if (dataElem != null && dataElem.isJsonObject) dataElem.asJsonObject else throw Exception("Respuesta de TikTok inválida")
        val title = data.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.ifBlank { "TikTok Video" } ?: "TikTok Video"
        val authorElem = data.get("author")?.takeIf { it.isJsonObject }?.asJsonObject
        val author = authorElem?.get("nickname")?.takeIf { it.isJsonPrimitive }?.asString ?: "TikTok Creator"
        val cover = data.get("cover")?.takeIf { it.isJsonPrimitive }?.asString ?: ""

        val streamUrl = if (requestedFormat.isAudio) {
            var music = data.get("music")?.takeIf { it.isJsonPrimitive }?.asString
            if (music.isNullOrBlank()) music = data.get("play")?.takeIf { it.isJsonPrimitive }?.asString
            music ?: throw Exception("No se encontró audio disponible en este video")
        } else {
            data.get("play")?.takeIf { it.isJsonPrimitive }?.asString ?: throw Exception("No se encontró video disponible en este enlace")
        }

        val fullStreamUrl = if (streamUrl.startsWith("/")) "https://www.tikwm.com$streamUrl" else streamUrl
        if (!SafeHttpUrlValidator.isSafeHttpUrl(fullStreamUrl, allowHttp = false)) {
            throw Exception("URL de stream no válida o insegura")
        }
        val rawCoverUrl = if (cover.startsWith("/")) "https://www.tikwm.com$cover" else cover
        val fullCoverUrl = rawCoverUrl.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: ""

        return ExtractedMediaInfo(
            title = title,
            directStreamUrl = fullStreamUrl,
            format = requestedFormat,
            author = author,
            thumbnailUrl = fullCoverUrl
        )
    }

    /**
     * Extractor dedicado de alta fidelidad para videos y Reels de Facebook.
     * Soporta enlaces de facebook.com, fb.watch, fb.me, reels y posts con video.
     */
    fun extractFacebook(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MediaExtractor.DESKTOP_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .header("Sec-Fetch-Mode", "navigate")
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)

                    var hdUrl: String? = null
                    var sdUrl: String? = null

                    val hdPatterns = listOf(
                        "\"browser_native_hd_url\"\\s*:\\s*\"([^\"]+)\"",
                        "\"playable_url_quality_hd\"\\s*:\\s*\"([^\"]+)\"",
                        "\"hd_src\"\\s*:\\s*\"([^\"]+)\"",
                        "\"hd_src_no_ratelimit\"\\s*:\\s*\"([^\"]+)\""
                    )

                    for (p in hdPatterns) {
                        val m = Pattern.compile(p).matcher(html)
                        if (m.find()) {
                            hdUrl = m.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                            break
                        }
                    }

                    val sdPatterns = listOf(
                        "\"browser_native_sd_url\"\\s*:\\s*\"([^\"]+)\"",
                        "\"playable_url\"\\s*:\\s*\"([^\"]+)\"",
                        "\"sd_src\"\\s*:\\s*\"([^\"]+)\"",
                        "\"sd_src_no_ratelimit\"\\s*:\\s*\"([^\"]+)\"",
                        "\"progressive_url\"\\s*:\\s*\"([^\"]+)\"",
                        "<meta\\s+(?:property|name)=[\"']og:video(?::url)?[\"']\\s+content=[\"']([^\"']+)[\"']"
                    )

                    for (p in sdPatterns) {
                        val m = Pattern.compile(p, Pattern.CASE_INSENSITIVE).matcher(html)
                        if (m.find()) {
                            sdUrl = m.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) }
                            break
                        }
                    }

                    val streamUrl = (if (requestedFormat == MediaFormat.MP4_720 && sdUrl != null) {
                        sdUrl
                    } else {
                        hdUrl ?: sdUrl
                    })?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) }

                    if (!streamUrl.isNullOrBlank()) {
                        var title = "Video de Facebook"
                        val titleMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (titleMatcher.find()) {
                            title = titleMatcher.group(1)
                                ?.replace("&amp;", "&")
                                ?.replace("&#xb7;", "•")
                                ?.replace("&#039;", "'")
                                ?.replace("&quot;", "\"")
                                ?.replace(" | Facebook", "")
                                ?.trim()
                                ?: title
                        }

                        var thumbUrl = ""
                        val imgMatcher = Pattern.compile("<meta\\s+(?:property|name)=[\"']og:image(?::url)?[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (imgMatcher.find()) {
                            thumbUrl = imgMatcher.group(1)?.let { MediaExtractorHelpers.cleanStreamUrl(it) } ?: ""
                        }

                        var author = "Facebook Creator"
                        val authorMatcher = Pattern.compile("\"video_owner\":\\{\"name\":\"([^\"]+)\"").matcher(html)
                        if (authorMatcher.find()) {
                            author = authorMatcher.group(1) ?: author
                        }

                        return ExtractedMediaInfo(
                            title = title,
                            directStreamUrl = streamUrl,
                            format = requestedFormat,
                            author = author,
                            thumbnailUrl = thumbUrl,
                            requestHeaders = mapOf(
                                "User-Agent" to MediaExtractor.DESKTOP_USER_AGENT,
                                "Referer" to "https://www.facebook.com/"
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // Fallback: versión móvil
        try {
            val mobileUrl = if (SafeHttpUrlValidator.hostMatches(url, "facebook.com")) {
                url.replace("www.facebook.com", "mbasic.facebook.com").replace("web.facebook.com", "mbasic.facebook.com")
            } else url

            val req = Request.Builder()
                .url(mobileUrl)
                .header("User-Agent", MediaExtractor.BROWSER_USER_AGENT)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = MediaExtractorHelpers.readBoundedHtml(resp)
                    val videoMatcher = Pattern.compile("/video_redirect/\\?src=([^\"&]+)").matcher(html)
                    if (videoMatcher.find()) {
                        val encodedStream = videoMatcher.group(1)
                        val stream = java.net.URLDecoder.decode(encodedStream, "UTF-8")
                        if (SafeHttpUrlValidator.isSafeHttpUrl(stream, allowHttp = false)) {
                            return ExtractedMediaInfo(
                                title = "Facebook Video",
                                directStreamUrl = stream,
                                format = requestedFormat,
                                author = "Facebook",
                                requestHeaders = mapOf("User-Agent" to MediaExtractor.BROWSER_USER_AGENT)
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        throw Exception("No se pudo extraer el video de Facebook. Verifica que el enlace sea un video o Reel público.")
    }

    /**
     * Extractor para Instagram, Facebook, Twitter / X y otras redes sociales.
     */
    fun extractSocial(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo {
        // 1. Probar TikWM (soporta Reels, TikTok, Twitter)
        try {
            val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}"
            val req = Request.Builder().url(apiUrl).header("User-Agent", MediaExtractor.BROWSER_USER_AGENT).build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val json = JsonParser.parseString(body).asJsonObject
                    if (json.get("code")?.asInt == 0) {
                        return parseTikWMResponse(json, requestedFormat)
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. Extractor OpenGraph con User-Agent de rastreador oficial (Facebook / Twitter)
        val og = UniversalWebExtractor.parseOpenGraph(url)
        val stream = (og["video"] ?: og["stream"])?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) }
        if (!stream.isNullOrBlank()) {
            val cleanTitle = og["title"] ?: "Social Media Video"
            return ExtractedMediaInfo(
                title = cleanTitle,
                directStreamUrl = stream,
                format = requestedFormat,
                author = "Social",
                thumbnailUrl = og["image"]?.takeIf { SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) } ?: ""
            )
        }

        return UniversalWebExtractor.extractUniversal(url, requestedFormat)
    }

    /**
     * Extractor profundo universal para sitios web, reproductores HTML5 y plataformas de contenido para adultos (+18).
     * Bypassa barreras de edad e inspecciona etiquetas de video progresivo y variables de reproductores.
     */
}