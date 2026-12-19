package com.amurayada.music.data.repository

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class UpdateRepositoryImpl(private val client: OkHttpClient) : UpdateRepository {

    override suspend fun getLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/SirDurand1708/AuraPlayer/releases/latest")
                .header("Accept", "application/vnd.github.v3+json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext Result.failure(Exception("Hubo un error al conectar con el servidor: ${response.code}"))

                val json = JSONObject(response.body?.string() ?: "")
                val versionName = json.getString("tag_name").replace("v", "")
                val body = json.getString("body")
                
                // Seleccionar APK específico de la arquitectura del dispositivo con fallback a universal
                val assets = json.getJSONArray("assets")
                val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                var abiUrl = ""
                var universalUrl = ""
                var fallbackApkUrl = ""
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.getString("name")
                    if (!name.endsWith(".apk")) continue
                    val url = asset.getString("browser_download_url")
                    if (fallbackApkUrl.isEmpty()) fallbackApkUrl = url
                    if (primaryAbi.isNotEmpty() && name.contains(primaryAbi, ignoreCase = true)) {
                        abiUrl = url
                    } else if (name.contains("universal", ignoreCase = true)) {
                        universalUrl = url
                    }
                }
                val downloadUrl = abiUrl.ifEmpty { universalUrl }.ifEmpty { fallbackApkUrl }.ifEmpty {
                    json.getString("html_url")
                }

                Result.success(ReleaseInfo(versionName, downloadUrl, body))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
