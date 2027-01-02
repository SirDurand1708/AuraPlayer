package com.amurayada.music.downloader

import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.PlatformType
import com.amurayada.music.utils.SafeHttpUrlValidator
import com.amurayada.music.utils.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Fachada/enrutador principal para análisis y extracción de medios.
 * Delega por plataforma a [YouTubeStreamExtractor], [SocialMediaExtractor] y [UniversalWebExtractor].
 */
object MediaExtractor {
    internal val client = OkHttpClient.Builder()
        .dns(SafeHttpUrlValidator.safeDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor(blockHttpsDowngrade = true, allowHttp = true))
        .build()

    internal val previewClient = OkHttpClient.Builder()
        .dns(SafeHttpUrlValidator.safeDns)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor(blockHttpsDowngrade = true, allowHttp = true))
        .build()

    internal val YT_API_KEY: String
        get() = com.amurayada.music.BuildConfig.YT_INNERTUBE_KEY
    internal const val YT_USER_AGENT = "com.google.android.youtube/20.10.38 (Linux; U; Android 14)"
    internal const val YT_VISIONOS_USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    internal const val BROWSER_USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    internal const val DESKTOP_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    internal const val BOT_USER_AGENT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"

    internal val YT_VIDEO_ID_PATTERN: Pattern = Pattern.compile(
        "(?:youtu\\.be/|youtube\\.com/(?:embed/|v/|shorts/|watch\\?v=|watch\\?.+&v=))([\\w-]{11})"
    )

    fun isYouTubePlaylist(url: String): Boolean =
        YouTubeStreamExtractor.isYouTubePlaylist(url)

    fun extractPlaylistVideoUrls(playlistUrl: String): List<String> =
        YouTubeStreamExtractor.extractPlaylistVideoUrls(playlistUrl)

    suspend fun analyze(url: String): MediaPreview = withContext(Dispatchers.IO) {
        val clean = UrlUtils.extractUrlFromText(url) ?: url.trim()
        if (!SafeHttpUrlValidator.isSafeHttpUrl(clean, allowHttp = true)) {
            throw IllegalArgumentException("URL no válida o no permitida")
        }
        val resolved = UniversalWebExtractor.resolveRedirect(clean)
        val platform = PlatformType.fromUrl(resolved)

        when (platform) {
            PlatformType.YOUTUBE -> YouTubeStreamExtractor.analyzeYouTube(resolved)
            PlatformType.TIKTOK -> SocialMediaExtractor.analyzeTikTok(resolved)
            PlatformType.FACEBOOK -> SocialMediaExtractor.analyzeFacebook(resolved)
            PlatformType.TWITTER, PlatformType.INSTAGRAM -> SocialMediaExtractor.analyzeSocial(resolved, platform)
            else -> UniversalWebExtractor.analyzeUniversal(resolved, platform)
        }
    }

    suspend fun extract(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo = withContext(Dispatchers.IO) {
        val clean = UrlUtils.extractUrlFromText(url) ?: url.trim()
        if (!SafeHttpUrlValidator.isSafeHttpUrl(clean, allowHttp = true)) {
            throw IllegalArgumentException("URL no válida o no permitida")
        }
        val resolved = UniversalWebExtractor.resolveRedirect(clean)

        when {
            SafeHttpUrlValidator.hostMatches(resolved, "youtube.com", "youtu.be", "youtube-nocookie.com") ->
                YouTubeStreamExtractor.extractYouTube(resolved, requestedFormat)
            SafeHttpUrlValidator.hostMatches(resolved, "tiktok.com") ->
                SocialMediaExtractor.extractTikTok(resolved, requestedFormat)
            SafeHttpUrlValidator.hostMatches(resolved, "facebook.com", "fb.watch", "fb.me") ->
                SocialMediaExtractor.extractFacebook(resolved, requestedFormat)
            SafeHttpUrlValidator.hostMatches(resolved, "twitter.com", "x.com", "instagram.com") ->
                SocialMediaExtractor.extractSocial(resolved, requestedFormat)
            else -> UniversalWebExtractor.extractUniversal(resolved, requestedFormat)
        }
    }

    suspend fun refreshYouTubeStreamUrl(
        url: String,
        requestedFormat: MediaFormat,
        isAudioStream: Boolean,
        preferVisionOs: Boolean = true,
        targetItag: Int? = null
    ): Pair<String, Map<String, String>>? = YouTubeStreamExtractor.refreshYouTubeStreamUrl(
        url = url,
        requestedFormat = requestedFormat,
        isAudioStream = isAudioStream,
        preferVisionOs = preferVisionOs,
        targetItag = targetItag
    )

    fun extractEmergencyFallback(url: String, requestedFormat: MediaFormat): ExtractedMediaInfo? =
        YouTubeStreamExtractor.extractEmergencyFallback(url, requestedFormat)
}