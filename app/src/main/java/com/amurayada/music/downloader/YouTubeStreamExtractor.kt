package com.amurayada.music.downloader

import com.google.gson.JsonObject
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
 * Extractor dedicado para YouTube y YouTube Music (InnerTube, Piped y NewPipe).
 */
internal object YouTubeStreamExtractor {
    private val newPipeInitLock = Any()

    private fun ensureNewPipeInitialized() {
        if (NewPipe.getDownloader() == null) {
            synchronized(newPipeInitLock) {
                if (NewPipe.getDownloader() == null) {
                    NewPipe.init(NewPipeDownloader())
                }
            }
        }
    }

    /**
     * Detecta si una URL corresponde a una lista de reproducción o álbum de YouTube.
     */
    fun isYouTubePlaylist(url: String): Boolean {
        val isYt = SafeHttpUrlValidator.hostMatches(url, "youtube.com", "youtu.be", "youtube-nocookie.com")
        return isYt && url.lowercase().contains("list=")
    }

    /**
     * Extrae todos los identificadores de video de un álbum o lista de reproducción de YouTube.
     */
    fun extractPlaylistVideoUrls(playlistUrl: String): List<String> {
        if (MediaExtractor.YT_API_KEY.isBlank()) return emptyList()
        val listMatcher = Pattern.compile("[?&]list=([a-zA-Z0-9_-]+)").matcher(playlistUrl)
        val listId = if (listMatcher.find()) listMatcher.group(1) else return emptyList()

        try {
            val endpoint = "https://www.youtube.com/youtubei/v1/browse?key=${MediaExtractor.YT_API_KEY}"
            val payload = """
                {
                    "context": {
                        "client": {
                            "clientName": "ANDROID",
                            "clientVersion": "20.10.38",
                            "hl": "es",
                            "gl": "US"
                        }
                    },
                    "browseId": "VL$listId"
                }
            """.trimIndent()

            val req = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", MediaExtractor.YT_USER_AGENT)
                .header("Content-Type", "application/json")
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val videoIdMatcher = Pattern.compile("\"videoId\":\\s*\"([a-zA-Z0-9_-]{11})\"").matcher(body)
                    val ids = mutableListOf<String>()
                    val seen = mutableSetOf<String>()
                    while (videoIdMatcher.find()) {
                        val vid = videoIdMatcher.group(1)
                        if (seen.add(vid)) {
                            ids.add("https://youtu.be/$vid")
                        }
                    }
                    if (ids.isNotEmpty()) return ids
                }
            }
        } catch (_: Exception) {}

        return emptyList()
    }

    fun analyzeYouTube(url: String): MediaPreview {
        val isPlaylist = isYouTubePlaylist(url)
        val matcher = MediaExtractor.YT_VIDEO_ID_PATTERN.matcher(url)
        val videoId = if (matcher.find()) matcher.group(1) else ""
        val thumb = if (videoId.isNotBlank()) "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" else ""

        if (isPlaylist && videoId.isBlank()) {
            val listMatcher = Pattern.compile("[?&]list=([a-zA-Z0-9_-]+)").matcher(url)
            val listId = if (listMatcher.find()) listMatcher.group(1) else ""
            try {
                val oembedUrl = "https://www.youtube.com/oembed?url=https://www.youtube.com/playlist?list=$listId&format=json"
                val req = Request.Builder().url(oembedUrl).header("User-Agent", MediaExtractor.BROWSER_USER_AGENT).build()
                MediaExtractor.previewClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                        val root = JsonParser.parseString(body).asJsonObject
                        val title = root.get("title")?.asString ?: "Álbum / Lista de Reproducción"
                        val author = root.get("author_name")?.asString ?: "YouTube Music"
                        return MediaPreview(
                            title = "📀 Álbum: $title",
                            author = author,
                            thumbnailUrl = "https://www.gstatic.com/youtube/media/ytm/images/channel/default_channel_art.png",
                            platform = PlatformType.YOUTUBE,
                            originalUrl = url
                        )
                    }
                }
            } catch (_: Exception) {}

            return MediaPreview(
                title = "📀 Álbum / Lista de YouTube ($listId)",
                author = "YouTube Playlist",
                thumbnailUrl = "",
                platform = PlatformType.YOUTUBE,
                originalUrl = url
            )
        }

        // 1. Intentar mediante NewPipeExtractor para duración exacta y carátula HD
        try {
            ensureNewPipeInitialized()
            val service = ServiceList.YouTube
            val ytWatchUrl = "https://www.youtube.com/watch?v=$videoId"
            val extractor = service.getStreamExtractor(ytWatchUrl) as StreamExtractor
            extractor.fetchPage()

            val rawTitle = extractor.name ?: "YouTube Video"
            val title = if (isPlaylist) "📀 Álbum/Video: $rawTitle" else rawTitle
            val author = extractor.uploaderName ?: "YouTube Creator"
            val durationSec = extractor.length
            val mins = durationSec / 60
            val secs = durationSec % 60
            val durText = if (durationSec > 0) String.format("%d:%02d", mins, secs) else ""
            val bestThumb = extractor.thumbnails.maxByOrNull { it.width * it.height }?.url ?: thumb

            return MediaPreview(
                title = title,
                author = author,
                thumbnailUrl = bestThumb,
                platform = PlatformType.YOUTUBE,
                durationText = durText,
                originalUrl = url
            )
        } catch (_: Exception) {}

        try {
            val oembedUrl = "https://www.youtube.com/oembed?url=https://youtu.be/$videoId&format=json"
            val req = Request.Builder()
                .url(oembedUrl)
                .header("User-Agent", MediaExtractor.BROWSER_USER_AGENT)
                .build()

            MediaExtractor.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val root = JsonParser.parseString(body).asJsonObject
                    val rawTitle = root.get("title")?.asString ?: "YouTube Video"
                    val title = if (isPlaylist) "📀 Álbum/Video: $rawTitle" else rawTitle
                    val author = root.get("author_name")?.asString ?: "YouTube Creator"
                    val thumbUrl = root.get("thumbnail_url")?.asString ?: thumb
                    return MediaPreview(
                        title = title,
                        author = author,
                        thumbnailUrl = thumbUrl,
                        platform = PlatformType.YOUTUBE,
                        originalUrl = url
                    )
                }
            }
        } catch (_: Exception) {}

        return MediaPreview(
            title = if (videoId.isNotBlank()) "Video de YouTube ($videoId)" else "Video de YouTube",
            author = "YouTube",
            thumbnailUrl = thumb,
            platform = PlatformType.YOUTUBE,
            originalUrl = url
        )
    }


    private data class YtStreamCandidate(
        val itag: Int,
        val mime: String,
        val height: Int,
        val bitrate: Int,
        val url: String
    )

    fun extractYouTubeVideoId(url: String): String? {
        val matcher = MediaExtractor.YT_VIDEO_ID_PATTERN.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    private fun buildYouTubeHeadersForUrl(streamUrl: String): Map<String, String> {
        val lower = streamUrl.lowercase()
        return when {
            lower.contains("c=android") -> mapOf("User-Agent" to MediaExtractor.YT_USER_AGENT)
            lower.contains("c=visionos") -> mapOf("User-Agent" to MediaExtractor.YT_VISIONOS_USER_AGENT)
            lower.contains("c=ios") -> mapOf(
                "User-Agent" to "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)"
            )
            else -> mapOf(
                "User-Agent" to MediaExtractor.DESKTOP_USER_AGENT,
                "Referer" to "https://www.youtube.com/",
                "Origin" to "https://www.youtube.com"
            )
        }
    }

    private fun parseInnerTubeCandidates(array: com.google.gson.JsonArray?): List<YtStreamCandidate> {
        if (array == null) return emptyList()
        val result = mutableListOf<YtStreamCandidate>()
        for (elem in array) {
            if (!elem.isJsonObject) continue
            val obj = elem.asJsonObject
            val streamUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim() ?: continue
            if (streamUrl.isBlank()) continue
            val itag = obj.get("itag")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val mime = obj.get("mimeType")?.takeIf { !it.isJsonNull }?.asString ?: ""
            val height = obj.get("height")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val bitrate = obj.get("bitrate")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            result.add(YtStreamCandidate(itag = itag, mime = mime, height = height, bitrate = bitrate, url = streamUrl))
        }
        return result
    }

    private fun prioritizeItag(list: List<YtStreamCandidate>, preferredItag: Int?): List<YtStreamCandidate> {
        if (preferredItag == null) return list
        val preferred = list.filter { it.itag == preferredItag }
        if (preferred.isEmpty()) return list
        return preferred + list.filter { it.itag != preferredItag }
    }

    @Volatile
    private var cachedVisitorData: String? = null
    @Volatile
    private var cachedVisitorDataAtMs: Long = 0L
    private const val VISITOR_DATA_TTL_MS = 30L * 60L * 1000L

    private fun fetchYouTubeVisitorData(videoId: String): String {
        val existing = cachedVisitorData
        if (!existing.isNullOrBlank() && (System.currentTimeMillis() - cachedVisitorDataAtMs) < VISITOR_DATA_TTL_MS) {
            return existing
        }
        try {
            val watchReq = Request.Builder()
                .url("https://www.youtube.com/watch?v=$videoId")
                .header("User-Agent", "Mozilla/5.0")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            MediaExtractor.client.newCall(watchReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = SafeHttpUrlValidator.readBoundedString(resp.body, SafeHttpUrlValidator.DEFAULT_MAX_HTML_BYTES)
                    val m = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""").find(html)
                    val vd = m?.groupValues?.get(1)?.let { SafeHttpUrlValidator.sanitizeHeaderValue(it) }
                    if (!vd.isNullOrBlank()) {
                        cachedVisitorData = vd
                        cachedVisitorDataAtMs = System.currentTimeMillis()
                        return vd
                    }
                }
            }
        } catch (_: Exception) {}

        existing?.takeIf { it.isNotBlank() }?.let { return it }
        return try {
            com.amurayada.music.data.youtube.YouTubeMusicClient.visitorData
                ?.let { SafeHttpUrlValidator.sanitizeHeaderValue(it) } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractYouTubeInnerTube(
        videoId: String,
        requestedFormat: MediaFormat,
        useVisionOs: Boolean,
        preferredItag: Int? = null,
        forceProgressiveOnly: Boolean = false
    ): ExtractedMediaInfo? {
        try {
            if (!useVisionOs && MediaExtractor.YT_API_KEY.isBlank()) return null
            val endpoint = if (useVisionOs) {
                "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
            } else {
                "https://www.youtube.com/youtubei/v1/player?key=${MediaExtractor.YT_API_KEY}"
            }
            val clientUserAgent = if (useVisionOs) MediaExtractor.YT_VISIONOS_USER_AGENT else MediaExtractor.YT_USER_AGENT
            val clientHeaders = mapOf("User-Agent" to clientUserAgent)
            val visitorData = if (useVisionOs) fetchYouTubeVisitorData(videoId) else ""

            val payload = if (useVisionOs) {
                val clientObj = JsonObject().apply {
                    addProperty("clientName", "VISIONOS")
                    addProperty("clientVersion", "1.02")
                    addProperty("deviceMake", "Apple")
                    addProperty("deviceModel", "RealityDevice17,1")
                    addProperty("hl", "en")
                    addProperty("osName", "visionOS")
                    addProperty("osVersion", "26.5.23O471")
                    addProperty("userAgent", MediaExtractor.YT_VISIONOS_USER_AGENT)
                    addProperty("visitorData", visitorData)
                }
                val ctx = JsonObject().apply { add("client", clientObj) }
                JsonObject().apply {
                    add("context", ctx)
                    addProperty("videoId", videoId)
                    addProperty("contentCheckOk", true)
                    addProperty("racyCheckOk", true)
                }.toString()
            } else {
                val clientObj = JsonObject().apply {
                    addProperty("clientName", "ANDROID")
                    addProperty("clientVersion", "20.10.38")
                    addProperty("hl", "es")
                    addProperty("gl", "US")
                    addProperty("androidSdkVersion", 34)
                    addProperty("osName", "Android")
                    addProperty("osVersion", "14")
                }
                val userObj = JsonObject().apply { addProperty("lockedSafetyMode", false) }
                val ctx = JsonObject().apply {
                    add("client", clientObj)
                    add("user", userObj)
                }
                JsonObject().apply {
                    add("context", ctx)
                    addProperty("videoId", videoId)
                    addProperty("contentCheckOk", true)
                    addProperty("racyCheckOk", true)
                }.toString()
            }

            val reqBuilder = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", clientUserAgent)
                .header("Content-Type", "application/json")

            if (useVisionOs) {
                val cleanVd = SafeHttpUrlValidator.sanitizeHeaderValue(visitorData)
                if (cleanVd.isNotBlank()) {
                    reqBuilder.header("X-Goog-Visitor-Id", cleanVd)
                }
                reqBuilder.header("X-YouTube-Client-Name", "101")
                reqBuilder.header("X-YouTube-Client-Version", "1.02")
                reqBuilder.header("Origin", "https://www.youtube.com")
            }

            MediaExtractor.client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                if (body.isBlank()) return null

                val root = JsonParser.parseString(body).asJsonObject
                val videoDetails = root.getAsJsonObject("videoDetails")
                val rawTitle = videoDetails?.get("title")?.takeIf { !it.isJsonNull }?.asString ?: "YouTube Media"
                val title = com.amurayada.music.utils.FilenameStandardizer.standardizeTitle(rawTitle)
                val author = videoDetails?.get("author")?.takeIf { !it.isJsonNull }?.asString ?: "YouTube"
                val lengthSec = videoDetails?.get("lengthSeconds")?.takeIf { !it.isJsonNull }?.asLong ?: 0L

                val defaultThumb = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                val bestThumb = videoDetails
                    ?.getAsJsonObject("thumbnail")
                    ?.getAsJsonArray("thumbnails")
                    ?.mapNotNull { el ->
                        val obj = el.asJsonObject
                        val u = obj.get("url")?.takeIf { !it.isJsonNull }?.asString
                        val w = obj.get("width")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        val h = obj.get("height")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                        if (!u.isNullOrBlank()) (w * h) to u else null
                    }
                    ?.maxByOrNull { it.first }
                    ?.second
                    ?: defaultThumb

                val streaming = root.getAsJsonObject("streamingData") ?: return null
                val adaptiveList = parseInnerTubeCandidates(streaming.getAsJsonArray("adaptiveFormats"))
                val progressiveList = parseInnerTubeCandidates(streaming.getAsJsonArray("formats"))

                val audioMp4 = adaptiveList
                    .filter { it.mime.startsWith("audio/mp4") }
                    .sortedByDescending { it.bitrate }
                val audioOther = adaptiveList
                    .filter { it.mime.startsWith("audio/") && !it.mime.startsWith("audio/mp4") }
                    .sortedByDescending { it.bitrate }
                val progressiveMp4 = progressiveList
                    .filter { it.mime.startsWith("video/mp4") }
                    .sortedWith(compareByDescending<YtStreamCandidate> { it.height }.thenByDescending { it.bitrate })

                if (requestedFormat.isAudio) {
                    val orderedAudios = prioritizeItag((audioMp4 + audioOther).distinctBy { it.url }, preferredItag)
                    val orderedProg = prioritizeItag(progressiveMp4.distinctBy { it.url }, preferredItag)
                    // En ANDROID sin PoToken, los flujos adaptativos tienen límite GVS de 60s, mientras que progressiveMp4 (itag 18) no tiene límite.
                    val candidateList = if (useVisionOs && !forceProgressiveOnly) {
                        orderedAudios + orderedProg
                    } else {
                        orderedProg + orderedAudios
                    }
                    val primaryUrl = candidateList.firstOrNull()?.url
                    if (!primaryUrl.isNullOrBlank()) {
                        val backups = candidateList.drop(1).map { it.url }
                            .filter { it != primaryUrl }
                            .distinct()
                        return ExtractedMediaInfo(
                            title = title,
                            directStreamUrl = primaryUrl,
                            format = requestedFormat,
                            durationSeconds = lengthSec,
                            author = author,
                            thumbnailUrl = bestThumb,
                            requestHeaders = clientHeaders,
                            backupStreamUrls = backups,
                            progressiveFallbackUrls = orderedProg.map { it.url }.distinct()
                        )
                    }
                    return null
                }

                val progressiveUrls = progressiveMp4.map { it.url }.distinct()
                // En ANDROID sin PoToken, los flujos adaptativos se cortan a los ~60s con HTTP 403,
                // por lo que para ANDROID usamos directamente el flujo progresivo completo (itag 18).
                if (forceProgressiveOnly || !useVisionOs) {
                    val orderedProg = prioritizeItag(progressiveMp4.distinctBy { it.url }, preferredItag).map { it.url }
                    if (orderedProg.isNotEmpty()) {
                        return ExtractedMediaInfo(
                            title = title,
                            directStreamUrl = orderedProg.first(),
                            format = requestedFormat,
                            durationSeconds = lengthSec,
                            author = author,
                            thumbnailUrl = bestThumb,
                            requestHeaders = clientHeaders,
                            backupStreamUrls = orderedProg.drop(1),
                            progressiveFallbackUrls = orderedProg
                        )
                    }
                    if (forceProgressiveOnly) return null
                }

                val targetHeight = when (requestedFormat) {
                    MediaFormat.MP4_MAX -> 4320
                    MediaFormat.MP4_1080 -> 1080
                    MediaFormat.MP4_720 -> 720
                    else -> 480
                }
                val videoMp4Adaptive = adaptiveList.filter { it.mime.startsWith("video/mp4") }
                val orderedVideoCandidates = if (requestedFormat == MediaFormat.MP4_MAX) {
                    videoMp4Adaptive
                        .filter { it.height in 1..targetHeight }
                        .sortedWith(
                            compareByDescending<YtStreamCandidate> { it.height }
                                .thenByDescending { it.bitrate }
                                .thenByDescending { it.mime.contains("avc1", ignoreCase = true) }
                        )
                } else {
                    val avc1Candidates = videoMp4Adaptive.filter { it.mime.contains("avc1", ignoreCase = true) }
                    val matchingAvc1 = avc1Candidates
                        .filter { it.height in 1..targetHeight }
                        .sortedWith(compareByDescending<YtStreamCandidate> { it.height }.thenByDescending { it.bitrate })
                    val fallbackAvc1 = avc1Candidates
                        .filter { it.height > targetHeight }
                        .sortedWith(compareBy<YtStreamCandidate> { it.height }.thenByDescending { it.bitrate })
                    val otherMp4 = videoMp4Adaptive
                        .filter { !it.mime.contains("avc1", ignoreCase = true) }
                        .sortedWith(compareByDescending<YtStreamCandidate> { it.height }.thenByDescending { it.bitrate })
                    matchingAvc1 + fallbackAvc1 + otherMp4
                }

                val orderedVideos = prioritizeItag(
                    orderedVideoCandidates.distinctBy { it.url },
                    preferredItag
                )
                val orderedDashAudios = prioritizeItag(
                    (audioMp4.ifEmpty { audioOther }).distinctBy { it.url },
                    preferredItag
                )

                if (orderedVideos.isNotEmpty() && orderedDashAudios.isNotEmpty()) {
                    return ExtractedMediaInfo(
                        title = title,
                        directStreamUrl = orderedVideos.first().url,
                        format = requestedFormat,
                        durationSeconds = lengthSec,
                        author = author,
                        thumbnailUrl = bestThumb,
                        requestHeaders = clientHeaders,
                        audioStreamUrl = orderedDashAudios.first().url,
                        backupStreamUrls = orderedVideos.drop(1).map { it.url },
                        backupAudioUrls = orderedDashAudios.drop(1).map { it.url },
                        progressiveFallbackUrls = progressiveUrls
                    )
                }

                if (progressiveUrls.isNotEmpty()) {
                    return ExtractedMediaInfo(
                        title = title,
                        directStreamUrl = progressiveUrls.first(),
                        format = requestedFormat,
                        durationSeconds = lengthSec,
                        author = author,
                        thumbnailUrl = bestThumb,
                        requestHeaders = clientHeaders,
                        backupStreamUrls = progressiveUrls.drop(1),
                        progressiveFallbackUrls = progressiveUrls
                    )
                }
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("MediaExtractor", "InnerTube (visionOs=$useVisionOs) failed: ${e.message}")
        }
        return null
    }

    suspend fun refreshYouTubeStreamUrl(
        url: String,
        requestedFormat: MediaFormat,
        isAudioStream: Boolean,
        preferVisionOs: Boolean = true,
        targetItag: Int? = null
    ): Pair<String, Map<String, String>>? = withContext(Dispatchers.IO) {
        val videoId = extractYouTubeVideoId(url) ?: return@withContext null
        val info = extractYouTubeInnerTube(
            videoId = videoId,
            requestedFormat = requestedFormat,
            useVisionOs = preferVisionOs,
            preferredItag = targetItag
        ) ?: extractYouTubeInnerTube(
            videoId = videoId,
            requestedFormat = requestedFormat,
            useVisionOs = !preferVisionOs,
            preferredItag = targetItag
        ) ?: return@withContext null

        val candidate = if (isAudioStream) {
            if (targetItag != null) {
                val allAudio = listOfNotNull(info.audioStreamUrl) + info.backupAudioUrls +
                    if (requestedFormat.isAudio) listOf(info.directStreamUrl) + info.backupStreamUrls else emptyList()
                allAudio.firstOrNull { u ->
                    u.contains("itag=$targetItag&") || u.endsWith("itag=$targetItag")
                } ?: info.audioStreamUrl ?: if (requestedFormat.isAudio) info.directStreamUrl else null
            } else {
                info.audioStreamUrl ?: if (requestedFormat.isAudio) info.directStreamUrl else null
            }
        } else {
            if (targetItag != null) {
                val allVideo = listOf(info.directStreamUrl) + info.backupStreamUrls + info.progressiveFallbackUrls
                allVideo.firstOrNull { u ->
                    u.contains("itag=$targetItag&") || u.endsWith("itag=$targetItag")
                } ?: info.directStreamUrl
            } else {
                info.directStreamUrl
            }
        } ?: return@withContext null

        candidate to info.requestHeaders
    }

    private fun isUsablePipedStream(streamUrl: String, quality: String = "", format: String = ""): Boolean {
        if (!SafeHttpUrlValidator.isSafeHttpUrl(streamUrl, allowHttp = false)) return false
        val lowerUrl = streamUrl.lowercase()
        val lowerQ = quality.lowercase()
        val lowerF = format.lowercase()
        return !lowerQ.contains("lbry") &&
            !lowerF.contains("hls") &&
            !lowerUrl.contains(".m3u8") &&
            !lowerUrl.contains("odycdn.com")
    }

    private fun extractYouTubeFromPiped(videoId: String, requestedFormat: MediaFormat): ExtractedMediaInfo? {
        val pipedInstances = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.ducks.party",
            "https://pipedapi.tokhmi.xyz"
        )
        val thumbUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        for (host in pipedInstances) {
            try {
                val pReq = Request.Builder()
                    .url("$host/streams/$videoId")
                    .header("User-Agent", MediaExtractor.BROWSER_USER_AGENT)
                    .build()

                MediaExtractor.client.newCall(pReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = SafeHttpUrlValidator.readBoundedString(resp.body)
                    val root = JsonParser.parseString(body).asJsonObject
                    val title = root.get("title")?.takeIf { !it.isJsonNull }?.asString ?: "YouTube Media"

                    val audioUrls = mutableListOf<String>()
                    root.getAsJsonArray("audioStreams")?.forEach { elem ->
                        val obj = elem.asJsonObject
                        val sUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        val q = obj.get("quality")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        val fmt = obj.get("format")?.takeIf { !it.isJsonNull }?.asString ?: ""
                        if (isUsablePipedStream(sUrl, q, fmt)) {
                            audioUrls.add(sUrl)
                        }
                    }

                    if (requestedFormat.isAudio) {
                        if (audioUrls.isNotEmpty()) {
                            return ExtractedMediaInfo(
                                title = title,
                                directStreamUrl = audioUrls.first(),
                                format = requestedFormat,
                                thumbnailUrl = thumbUrl,
                                backupStreamUrls = audioUrls.drop(1)
                            )
                        }
                        return@use
                    }

                    val videos = root.getAsJsonArray("videoStreams")
                    if (videos != null && videos.size() > 0) {
                        val targetHeight = when (requestedFormat) {
                            MediaFormat.MP4_MAX -> 4320
                            MediaFormat.MP4_1080 -> 1080
                            MediaFormat.MP4_720 -> 720
                            else -> 480
                        }
                        var vTargetUrl: String? = null
                        var bestHeight = -1
                        val candidateVideoUrls = mutableListOf<String>()
                        val heightRegex = Regex("""(\d+)""")

                        for (elem in videos) {
                            val obj = elem.asJsonObject
                            val q = obj.get("quality")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            val fmt = obj.get("format")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            val sUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString ?: ""
                            if (!isUsablePipedStream(sUrl, q, fmt)) continue
                            candidateVideoUrls.add(sUrl)
                            val h = heightRegex.find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                            if (h in 1..targetHeight && (h > bestHeight || (h == bestHeight && fmt.contains("mp4", ignoreCase = true)))) {
                                bestHeight = h
                                vTargetUrl = sUrl
                            }
                        }

                        val aUrl = audioUrls.firstOrNull()
                        if (vTargetUrl != null && aUrl != null) {
                            return ExtractedMediaInfo(
                                title = title,
                                directStreamUrl = vTargetUrl,
                                format = requestedFormat,
                                thumbnailUrl = thumbUrl,
                                audioStreamUrl = aUrl,
                                backupStreamUrls = candidateVideoUrls.filter { it != vTargetUrl },
                                backupAudioUrls = audioUrls.drop(1)
                            )
                        }

                        if (candidateVideoUrls.isNotEmpty()) {
                            return ExtractedMediaInfo(
                                title = title,
                                directStreamUrl = vTargetUrl ?: candidateVideoUrls.first(),
                                format = requestedFormat,
                                thumbnailUrl = thumbUrl,
                                audioStreamUrl = aUrl,
                                backupStreamUrls = candidateVideoUrls.drop(1),
                                backupAudioUrls = audioUrls.drop(1)
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    /**
     * Extractor oficial de YouTube mediante API InnerTube multi-cliente (ANDROID + VISIONOS),
     * con respaldo secundario en NewPipeExtractor e instancias Piped filtradas.
     */
    fun extractYouTube(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo {
        val videoId = extractYouTubeVideoId(url)
            ?: throw Exception("No se pudo identificar el ID del video de YouTube en el enlace proporcionado")

        val thumbUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        // 1. MOTOR PRIMARIO: InnerTube VISIONOS (1.02 + visitorData, sin requisito de PoToken GVS para 1080p/720p/M4A).
        // Evitar la llamada secuencial redundante a ANDROID cuando VISIONOS ya entregó un par DASH completo.
        val visionOsInfo = extractYouTubeInnerTube(videoId, requestedFormat, useVisionOs = true)
        val needsAndroidFallback = visionOsInfo == null ||
            requestedFormat.isAudio ||
            visionOsInfo.directStreamUrl.isBlank() ||
            visionOsInfo.audioStreamUrl.isNullOrBlank()
        val androidProgInfo = if (needsAndroidFallback) {
            extractYouTubeInnerTube(videoId, requestedFormat, useVisionOs = false, forceProgressiveOnly = true)
        } else {
            null
        }

        if (visionOsInfo != null) {
            if (androidProgInfo != null) {
                val combinedProg = (visionOsInfo.progressiveFallbackUrls + androidProgInfo.progressiveFallbackUrls + listOf(androidProgInfo.directStreamUrl))
                    .filter { it.isNotBlank() }
                    .distinct()
                val combinedBackups = if (requestedFormat.isAudio) {
                    (visionOsInfo.backupStreamUrls + combinedProg).distinct()
                } else {
                    visionOsInfo.backupStreamUrls
                }
                return visionOsInfo.copy(
                    backupStreamUrls = combinedBackups,
                    progressiveFallbackUrls = combinedProg
                )
            }
            return visionOsInfo
        }

        if (androidProgInfo != null) {
            return androidProgInfo
        }

        // 2. RESPALDO SECUNDARIO: NewPipeExtractor
        try {
            ensureNewPipeInitialized()
            val service = ServiceList.YouTube
            val ytWatchUrl = "https://www.youtube.com/watch?v=$videoId"
            val extractor = service.getStreamExtractor(ytWatchUrl) as StreamExtractor
            extractor.fetchPage()

            val rawTitle = extractor.name ?: "YouTube Media"
            val title = com.amurayada.music.utils.FilenameStandardizer.standardizeTitle(rawTitle)
            val author = extractor.uploaderName ?: "YouTube"
            val lengthSec = extractor.length
            val bestThumb = extractor.thumbnails.maxByOrNull { it.width * it.height }?.url ?: thumbUrl

            if (!requestedFormat.isAudio) {
                val targetHeight = when (requestedFormat) {
                    MediaFormat.MP4_MAX -> 4320
                    MediaFormat.MP4_1080 -> 1080
                    MediaFormat.MP4_720 -> 720
                    else -> 480
                }
                val muxedList = extractor.videoStreams
                    .filter { it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 }
                val bestMuxed = muxedList
                    .filter { (it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0) <= targetHeight }
                    .maxByOrNull { it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0 }
                    ?: muxedList.maxByOrNull { it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0 }
                val progBackups = muxedList.map { it.content }

                val mp4VideoOnly = extractor.videoOnlyStreams
                    .filter { it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 }
                val bestVideoOnly = mp4VideoOnly
                    .filter { (it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0) <= targetHeight }
                    .maxByOrNull { it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0 }
                    ?: mp4VideoOnly.maxByOrNull { it.getResolution().orEmpty().replace("p", "").toIntOrNull() ?: 0 }

                val mp4Audio = extractor.audioStreams
                    .filter { it.format == org.schabi.newpipe.extractor.MediaFormat.M4A }
                    .sortedByDescending { it.averageBitrate }
                val bestAudio = mp4Audio.firstOrNull()

                if (bestVideoOnly != null && bestAudio != null) {
                    return ExtractedMediaInfo(
                        title = title,
                        directStreamUrl = bestVideoOnly.content,
                        format = requestedFormat,
                        durationSeconds = lengthSec,
                        author = author,
                        thumbnailUrl = bestThumb,
                        requestHeaders = buildYouTubeHeadersForUrl(bestVideoOnly.content),
                        audioStreamUrl = bestAudio.content,
                        backupStreamUrls = mp4VideoOnly.map { it.content }.filter { it != bestVideoOnly.content },
                        backupAudioUrls = mp4Audio.drop(1).map { it.content },
                        progressiveFallbackUrls = progBackups
                    )
                } else if (bestMuxed != null) {
                    return ExtractedMediaInfo(
                        title = title,
                        directStreamUrl = bestMuxed.content,
                        format = requestedFormat,
                        durationSeconds = lengthSec,
                        author = author,
                        thumbnailUrl = bestThumb,
                        requestHeaders = buildYouTubeHeadersForUrl(bestMuxed.content),
                        backupStreamUrls = progBackups.filter { it != bestMuxed.content },
                        progressiveFallbackUrls = progBackups
                    )
                }
            } else {
                val audioList = extractor.audioStreams
                val bestAudio = audioList
                    .filter { it.format == org.schabi.newpipe.extractor.MediaFormat.M4A }
                    .maxByOrNull { it.averageBitrate }
                    ?: audioList.maxByOrNull { it.averageBitrate }

                if (bestAudio != null) {
                    return ExtractedMediaInfo(
                        title = title,
                        directStreamUrl = bestAudio.content,
                        format = requestedFormat,
                        durationSeconds = lengthSec,
                        author = author,
                        thumbnailUrl = bestThumb,
                        requestHeaders = buildYouTubeHeadersForUrl(bestAudio.content),
                        backupStreamUrls = audioList.map { it.content }.filter { it != bestAudio.content }
                    )
                }
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("MediaExtractor", "NewPipeExtractor YouTube failed, attempting Piped fallback", e)
        }

        // 3. Respaldo mediante instancias Piped filtradas
        extractYouTubeFromPiped(videoId, requestedFormat)?.let { return it }

        throw Exception("No se pudo obtener el flujo de descarga de YouTube. Por favor revisa tu conexión a internet.")
    }

    /**
     * Respaldo de emergencia directo para videos de YouTube cuando el flujo principal falla:
     * 1) InnerTube VISIONOS (1.02) sin PoToken requerido para flujos GVS
     * 2) Flujo progresivo oficial (itag 18) de ANDROID (20.10.38)
     * 3) Instancias públicas de Piped filtrando flujos LBRY / HLS no compatibles
     */
    fun extractEmergencyFallback(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo? {
        val videoId = extractYouTubeVideoId(url) ?: return null

        extractYouTubeInnerTube(videoId, requestedFormat, useVisionOs = true)?.let { return it }
        extractYouTubeInnerTube(videoId, requestedFormat, useVisionOs = false, forceProgressiveOnly = true)?.let { return it }

        return extractYouTubeFromPiped(videoId, requestedFormat)
    }

    /**
     * Extractor universal de TikTok sin marcas de agua mediante la API TikWM con fallback OpenGraph.
     * Resuelve URLs acortadas (vm.tiktok.com, vt.tiktok.com) y entrega MP4 y MP3 genuinos con carátula.
     */
}