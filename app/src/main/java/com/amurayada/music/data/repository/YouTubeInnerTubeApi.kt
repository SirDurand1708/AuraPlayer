package com.amurayada.music.data.repository

import com.amurayada.music.data.newpipe.NewPipeDownloader
import com.amurayada.music.data.youtube.YouTubeMusicClient
import com.amurayada.music.utils.AuraLogger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Cliente HTTP dedicado para peticiones InnerTube de YouTube Music
 * (artistas, álbumes, inicio y búsqueda directa).
 */
internal object YouTubeInnerTubeApi {

    private const val TAG = "YouTubeInnerTubeApi"

    private fun buildClientContextJson(): String {
        val locale = YouTubeMusicClient.getLocale()
        return """
            "client": {
                "clientName": "${YouTubeMusicClient.CLIENT_NAME}",
                "clientVersion": "${YouTubeMusicClient.CLIENT_VERSION}",
                "hl": "${locale.hl}",
                "gl": "${locale.gl}",
                "utcOffsetMinutes": ${YouTubeMusicClient.getUtcOffsetMinutes()},
                "visitorData": "${YouTubeMusicClient.visitorData}"
            }
        """.trimIndent()
    }

    private fun buildEndpoint(path: String): String {
        val keyParam = YouTubeMusicClient.API_KEY.takeIf { it.isNotBlank() }?.let { "key=$it&" } ?: ""
        return "${YouTubeMusicClient.BASE_URL}$path?${keyParam}prettyPrint=false"
    }

    fun fetchArtistRawJson(channelId: String): String? {
        return try {
            val browseId = if (channelId.startsWith("UC")) channelId else "UC$channelId"
            val apiUrl = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
            val requestBody = """
                {
                    "context": {
                        ${buildClientContextJson()}
                    },
                    "browseId": "$browseId"
                }
            """.trimIndent()

            val request = Request.Builder()
                .url(apiUrl)
                .post(requestBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", YouTubeMusicClient.USER_AGENT)
                .header("Referer", YouTubeMusicClient.REFERER)
                .header("Origin", "https://music.youtube.com")
                .header("X-Goog-Api-Format-Version", "1")
                .header("X-YouTube-Client-Name", YouTubeMusicClient.INNER_TUBE_NAME.toString())
                .header("X-YouTube-Client-Version", YouTubeMusicClient.CLIENT_VERSION)
                .header("X-Goog-Visitor-Id", YouTubeMusicClient.visitorData)
                .build()

            NewPipeDownloader.getClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    AuraLogger.e(TAG, "YTM Artist API error: ${response.code}")
                    return null
                }
                val body = response.body?.string() ?: ""
                AuraLogger.d(TAG, "YTM Artist API response length: ${body.length}")
                body
            }
        } catch (e: Exception) {
            AuraLogger.e(TAG, "Error fetching YTM artist", e)
            null
        }
    }

    fun fetchAlbumRawJson(browseId: String, params: String? = null): String {
        return try {
            val apiUrl = buildEndpoint("browse")
            val paramsField = if (params != null) ", \"params\": \"$params\"" else ""
            val requestBody = """
                {
                    "context": {
                        ${buildClientContextJson()}
                    },
                    "browseId": "$browseId"
                    $paramsField
                }
            """.trimIndent()

            val authHeaders = YouTubeMusicClient.getAuthHeaders()
            val cookies = authHeaders["Cookie"] ?: ""
            val authorization = authHeaders["Authorization"] ?: ""
            AuraLogger.d(TAG, "Auth state: isLoggedIn=${YouTubeMusicClient.isLoggedIn()}, hasCookies=${cookies.isNotEmpty()}, hasAuth=${authorization.isNotEmpty()}")

            val request = Request.Builder()
                .url(apiUrl)
                .post(requestBody.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .addHeader("User-Agent", YouTubeMusicClient.USER_AGENT)
                .addHeader("Content-Type", "application/json")
                .addHeader("Referer", YouTubeMusicClient.REFERER)
                .addHeader("X-Goog-AuthUser", "0")
                .addHeader("X-Goog-Api-Format-Version", "1")
                .addHeader("X-YouTube-Client-Name", YouTubeMusicClient.INNER_TUBE_NAME.toString())
                .addHeader("X-YouTube-Client-Version", YouTubeMusicClient.CLIENT_VERSION)
                .addHeader("X-Goog-Visitor-Id", YouTubeMusicClient.visitorData)
                .addHeader("Origin", "https://music.youtube.com")
                .apply {
                    if (cookies.isNotEmpty()) addHeader("Cookie", cookies)
                    if (authorization.isNotEmpty()) addHeader("Authorization", authorization)
                }
                .build()

            NewPipeDownloader.getClient().newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    AuraLogger.e(TAG, "YTM Album API error: ${response.code} for browseId: $browseId")
                } else if (responseBody.contains("\"error\"")) {
                    AuraLogger.w(TAG, "YTM Album API returned error payload for browseId: $browseId")
                }
                responseBody
            }
        } catch (e: Exception) {
            AuraLogger.e(TAG, "Error fetching YTM album", e)
            ""
        }
    }

    fun fetchHomeRawJson(browseId: String? = null, params: String? = null, continuation: String? = null): String? {
        return try {
            val apiUrl = buildEndpoint("browse")
            val requestBody = if (continuation != null) {
                """
                {
                    "context": {
                        ${buildClientContextJson()}
                    },
                    "continuation": "$continuation"
                }
                """.trimIndent()
            } else {
                """
                {
                    "context": {
                        ${buildClientContextJson()}
                    },
                    "browseId": "$browseId"
                    ${if (params != null) ", \"params\": \"$params\"" else ""}
                }
                """.trimIndent()
            }

            val requestBuilder = Request.Builder()
                .url(apiUrl)
                .post(requestBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", YouTubeMusicClient.USER_AGENT)
                .header("X-Goog-Api-Format-Version", "1")
                .header("X-YouTube-Client-Name", YouTubeMusicClient.INNER_TUBE_NAME.toString())
                .header("X-YouTube-Client-Version", YouTubeMusicClient.CLIENT_VERSION)
                .header("X-Goog-Visitor-Id", YouTubeMusicClient.visitorData)

            YouTubeMusicClient.getAuthHeaders().forEach { (key, value) ->
                requestBuilder.header(key, value)
            }

            NewPipeDownloader.getClient().newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string() ?: ""
            }
        } catch (e: Exception) {
            AuraLogger.e(TAG, "Error fetching Home", e)
            null
        }
    }

    fun searchDirectRawJson(query: String, params: String): String? {
        return try {
            val apiUrl = buildEndpoint("search")
            val requestBody = """
                {
                    "context": {
                        ${buildClientContextJson()},
                        "user": {
                            "enableSafetyMode": false,
                            "lockedSafetyMode": false
                        }
                    },
                    "racyCheckOk": true,
                    "contentCheckOk": true,
                    "query": ${JSONObject.quote(query)},
                    "params": ${JSONObject.quote(params)}
                }
            """.trimIndent()

            val request = Request.Builder()
                .url(apiUrl)
                .post(requestBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .header("User-Agent", YouTubeMusicClient.USER_AGENT)
                .header("Referer", YouTubeMusicClient.REFERER)
                .header("Origin", "https://music.youtube.com")
                .header("X-Goog-Api-Format-Version", "1")
                .header("X-YouTube-Client-Name", YouTubeMusicClient.INNER_TUBE_NAME.toString())
                .header("X-YouTube-Client-Version", YouTubeMusicClient.CLIENT_VERSION)
                .header("X-Goog-Visitor-Id", YouTubeMusicClient.visitorData)
                .header("x-origin", "https://music.youtube.com")
                .build()

            NewPipeDownloader.getClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    AuraLogger.e(TAG, "YTM Direct API error: ${response.code}")
                    return null
                }
                response.body?.string() ?: ""
            }
        } catch (e: Exception) {
            AuraLogger.e(TAG, "Error in direct YTM search", e)
            null
        }
    }
}
