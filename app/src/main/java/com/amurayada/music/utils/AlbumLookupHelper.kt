package com.amurayada.music.utils

import com.amurayada.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Consulta la API pública de MusicBrainz (sin API key) para identificar
 * el álbum original de una canción a partir de su título y artista.
 */
object AlbumLookupHelper {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private const val USER_AGENT = "AuraPlayer/${BuildConfig.VERSION_NAME} (https://github.com/SirDurand1708/AuraPlayer)"

    internal fun buildQueryUrl(title: String, artist: String): String? {
        val cleanTitle = cleanQueryTerm(title)
        val cleanArtist = cleanQueryTerm(artist)
        if (cleanTitle.isBlank()) return null

        val queryExpr = if (cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown", ignoreCase = true) && !cleanArtist.equals("<unknown>", ignoreCase = true)) {
            "recording:\"$cleanTitle\" AND artist:\"$cleanArtist\""
        } else {
            "recording:\"$cleanTitle\""
        }
        val encoded = URLEncoder.encode(queryExpr, Charsets.UTF_8.name())
        return "https://musicbrainz.org/ws/2/recording/?query=$encoded&fmt=json&limit=5"
    }

    internal fun cleanQueryTerm(raw: String): String {
        return raw
            .replace(
                Regex(
                    """\s*[\(\[](?:\d{4}\s*)?(?:official\s*(?:music\s*)?(?:video|audio|lyric\s*video)?|audio|video|lyrics?|hd|4k|remaster(?:ed)?(?:\s*\d{4})?|feat\.?[^)\]]*)[\)\]]""",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace("\"", " ")
            .trim()
    }

    internal fun parseBestAlbumTitle(jsonString: String): String? {
        return try {
            val root = JSONObject(jsonString)
            val recordings = root.optJSONArray("recordings") ?: return null
            var bestAlbum: String? = null
            var bestRank = Int.MIN_VALUE
            var bestDate = "9999-99-99"

            for (i in 0 until recordings.length()) {
                val rec = recordings.optJSONObject(i) ?: continue
                val score = rec.optInt("score", 0)
                if (score < 70) continue
                val releases = rec.optJSONArray("releases") ?: continue
                for (j in 0 until releases.length()) {
                    val release = releases.optJSONObject(j) ?: continue
                    val albumTitle = release.optString("title", "").trim()
                    if (albumTitle.isEmpty()) continue
                    val status = release.optString("status", "")
                    val releaseDate = release.optString("date", "").ifBlank { "9999-99-99" }
                    val rank = score + if (status.equals("Official", ignoreCase = true)) 20 else 0
                    if (rank > bestRank || (rank == bestRank && releaseDate < bestDate)) {
                        bestRank = rank
                        bestDate = releaseDate
                        bestAlbum = albumTitle
                    }
                }
            }
            bestAlbum
        } catch (_: Exception) {
            null
        }
    }

    suspend fun findOriginalAlbum(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val url = buildQueryUrl(title, artist) ?: return@withContext null
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                parseBestAlbumTitle(body)
            }
        } catch (e: Exception) {
            AuraLogger.w("AlbumLookupHelper", "No se pudo consultar MusicBrainz: ${e.message}")
            null
        }
    }
}
