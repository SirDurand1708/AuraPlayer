package com.amurayada.music.downloader

import com.amurayada.music.model.MediaFormat
import com.amurayada.music.model.PlatformType
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Modelos de datos y utilidades de limpieza/lectura HTML acotada
 * extraídos de [MediaExtractor].
 */
data class ExtractedMediaInfo(
    val title: String,
    val directStreamUrl: String,
    val format: MediaFormat,
    val durationSeconds: Long = 0,
    val author: String = "",
    val thumbnailUrl: String = "",
    val requestHeaders: Map<String, String> = emptyMap(),
    val audioStreamUrl: String? = null,
    val backupStreamUrls: List<String> = emptyList(),
    val backupAudioUrls: List<String> = emptyList(),
    val progressiveFallbackUrls: List<String> = emptyList()
)

data class MediaPreview(
    val title: String,
    val author: String,
    val thumbnailUrl: String,
    val platform: PlatformType,
    val durationText: String = "",
    val originalUrl: String
)

internal object MediaExtractorHelpers {
    private val UNICODE_ESCAPE_PATTERN: Pattern = Pattern.compile("\\\\u([0-9a-fA-F]{4})")

    fun cleanStreamUrl(raw: String): String {
        val clean = raw.replace("\\/", "/").replace("&amp;", "&")
        val matcher = UNICODE_ESCAPE_PATTERN.matcher(clean)
        val sb = StringBuffer()
        while (matcher.find()) {
            val code = matcher.group(1)?.toInt(16) ?: continue
            matcher.appendReplacement(sb, Matcher.quoteReplacement(code.toChar().toString()))
        }
        matcher.appendTail(sb)
        return sb.toString().trim()
    }

    fun readBoundedHtml(resp: Response, maxBytes: Long = 2L * 1024L * 1024L): String {
        val ct = resp.header("Content-Type")?.lowercase() ?: ""
        if (ct.startsWith("video/") || ct.startsWith("audio/") || ct.contains("application/octet-stream")) {
            return ""
        }
        val body = resp.body
        val contentLen = body.contentLength()
        if (contentLen > maxBytes) return ""
        return try {
            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            body.byteStream().use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                var total = 0L
                while (total < maxBytes) {
                    val read = stream.read(buf, 0, minOf(buf.size.toLong(), maxBytes - total).toInt())
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                String(out.toByteArray(), charset)
            }
        } catch (_: Exception) {
            ""
        }
    }
}
