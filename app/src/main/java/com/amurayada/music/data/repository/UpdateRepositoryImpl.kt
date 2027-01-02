package com.amurayada.music.data.repository

import android.os.Build
import com.amurayada.music.utils.SafeHttpUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class UpdateRepositoryImpl(client: OkHttpClient) : UpdateRepository {

    private val safeClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(SafeHttpUrlValidator.safeDns)
        .addInterceptor(
            SafeHttpUrlValidator.safeRedirectInterceptor(
                maxRedirects = 6,
                blockHttpsDowngrade = true,
                allowHttp = false
            )
        )
        .build()

    override suspend fun getLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/SirDurand1708/AuraPlayer/releases/latest")
                .header("Accept", "application/vnd.github.v3+json")
                .build()

            safeClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        Exception("Hubo un error al conectar con el servidor: ${response.code}")
                    )
                }

                val responseBody = response.body
                val rawJson = SafeHttpUrlValidator.readBoundedString(responseBody, MAX_RELEASE_JSON_BYTES)
                val json = JSONObject(rawJson)
                val versionName = if (json.isNull("tag_name")) {
                    ""
                } else {
                    json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                }
                if (versionName.isBlank()) {
                    return@withContext Result.failure(Exception("Versión remota inválida"))
                }
                val body = if (json.isNull("body")) "" else json.optString("body", "")

                // Seleccionar APK específico de la arquitectura del dispositivo con fallback a universal
                val assets = json.optJSONArray("assets")
                val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                var abiUrl = ""
                var universalUrl = ""
                var fallbackApkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (!name.endsWith(".apk", ignoreCase = true)) continue
                        val url = asset.optString("browser_download_url", "")
                        if (!SafeHttpUrlValidator.isSafeHttpUrl(url, allowHttp = false) ||
                            !SafeHttpUrlValidator.hostMatches(url, "github.com", "githubusercontent.com")
                        ) continue
                        if (fallbackApkUrl.isEmpty()) fallbackApkUrl = url
                        val isAbiMatch = primaryAbi.isNotEmpty() &&
                            name.contains(primaryAbi, ignoreCase = true) &&
                            !(primaryAbi.equals("x86", ignoreCase = true) && name.contains("x86_64", ignoreCase = true))
                        if (abiUrl.isEmpty() && isAbiMatch) {
                            abiUrl = url
                        } else if (universalUrl.isEmpty() && name.contains("universal", ignoreCase = true)) {
                            universalUrl = url
                        }
                    }
                }
                val htmlUrl = json.optString("html_url", "").takeIf {
                    SafeHttpUrlValidator.isSafeHttpUrl(it, allowHttp = false) &&
                        SafeHttpUrlValidator.hostMatches(it, "github.com", "githubusercontent.com")
                }.orEmpty()
                val downloadUrl = abiUrl.ifEmpty { universalUrl }.ifEmpty { fallbackApkUrl }.ifEmpty { htmlUrl }

                Result.success(ReleaseInfo(versionName, downloadUrl, body))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private companion object {
        const val MAX_RELEASE_JSON_BYTES = 2L * 1024L * 1024L
    }
}
