package com.amurayada.music.data.repository

import org.json.JSONArray
import org.json.JSONObject

/**
 * Utilidades de caché, resolución de miniaturas y navegación recursiva de JSON
 * extraídas de [SearchRepositoryImpl] para mantener el repositorio enfocado.
 */
internal object SearchJsonHelpers {

    data class CacheEntry<T>(
        val data: T,
        val timestamp: Long
    )

    fun forceHighResThumbnail(url: String?): String {
        if (url == null) return ""
        var result = url

        if (result.contains("default.jpg")) {
            result = result.replace("hqdefault.jpg", "maxresdefault.jpg")
            result = result.replace("mqdefault.jpg", "maxresdefault.jpg")
            result = result.replace("sddefault.jpg", "maxresdefault.jpg")
            if (!result.contains("maxresdefault.jpg")) {
                result = result.replace("default.jpg", "maxresdefault.jpg")
            }
        }

        if (result.contains(Regex("=[whs]\\d+"))) {
            result = result.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
        }

        result = result.replace(Regex("/[whs]\\d+(-[wh]\\d+)*/"), "/s540/")
        return result
    }

    fun findJSONObject(json: JSONObject, key: String): JSONObject? {
        if (json.has(key)) return json.optJSONObject(key)

        val keys = json.keys()
        while (keys.hasNext()) {
            val nextKey = keys.next()
            val value = json.opt(nextKey)
            if (value is JSONObject) {
                val found = findJSONObject(value, key)
                if (found != null) return found
            } else if (value is JSONArray) {
                for (i in 0 until value.length()) {
                    val item = value.optJSONObject(i) ?: continue
                    val found = findJSONObject(item, key)
                    if (found != null) return found
                }
            }
        }
        return null
    }

    fun findAllJSONObjects(json: JSONObject, key: String): List<JSONObject> {
        val results = mutableListOf<JSONObject>()
        if (json.has(key)) {
            json.optJSONObject(key)?.let { results.add(it) }
        }

        val keys = json.keys()
        while (keys.hasNext()) {
            val nextKey = keys.next()
            val value = json.opt(nextKey)
            if (value is JSONObject) {
                results.addAll(findAllJSONObjects(value, key))
            } else if (value is JSONArray) {
                for (i in 0 until value.length()) {
                    val item = value.optJSONObject(i) ?: continue
                    results.addAll(findAllJSONObjects(item, key))
                }
            }
        }
        return results
    }

    fun parseDuration(durationStr: String): Long {
        return try {
            val parts = durationStr.split(":")
            when (parts.size) {
                2 -> (parts[0].toInt() * 60 + parts[1].toInt()) * 1000L
                3 -> (parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toInt()) * 1000L
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }
}
