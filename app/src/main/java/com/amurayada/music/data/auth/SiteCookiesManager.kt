package com.amurayada.music.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.amurayada.music.utils.AuraLogger
import com.amurayada.music.utils.SafeHttpUrlValidator
import org.json.JSONObject
import java.io.File

/**
 * Supported third-party sites whose optional login cookies can be saved locally
 * in encrypted storage and exported per-download as a Netscape cookie file.
 */
enum class SupportedCookieSite(
    val id: String,
    val displayName: String,
    val loginUrl: String,
    val domains: List<String>
) {
    INSTAGRAM(
        id = "instagram",
        displayName = "Instagram",
        loginUrl = "https://www.instagram.com/accounts/login/",
        domains = listOf("instagram.com", "www.instagram.com", "cdninstagram.com")
    ),
    TIKTOK(
        id = "tiktok",
        displayName = "TikTok",
        loginUrl = "https://www.tiktok.com/login",
        domains = listOf("tiktok.com", "www.tiktok.com")
    ),
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        loginUrl = "https://m.facebook.com/login/",
        domains = listOf("facebook.com", "m.facebook.com", "fb.com", "fb.watch", "fb.me")
    ),
    X(
        id = "x",
        displayName = "X / Twitter",
        loginUrl = "https://x.com/i/flow/login",
        domains = listOf("x.com", "twitter.com")
    );

    companion object {
        fun fromId(id: String): SupportedCookieSite? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Manages optional per-site session cookies using EncryptedSharedPreferences.
 * Never falls back to plaintext storage if MasterKey / keystore operations fail.
 */
object SiteCookiesManager {
    private const val TAG = "SiteCookiesManager"
    private const val PREFS_NAME = "site_cookies_auth"
    private const val KEY_PREFIX_COOKIES = "cookies_"
    private const val KEY_USER_AGENT = "webview_user_agent"
    private const val EXPORT_FILENAME = "site_cookies.txt"
    private const val DEFAULT_EXPIRY_OFFSET_SECONDS = 30L * 24L * 3600L

    private val HOST_FALLBACK_REGEX = Regex("""^https?://(?:[^/@\s]+@)?([^/?#:\s]+)""", RegexOption.IGNORE_CASE)

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    private fun getEncryptedPrefs(context: Context): SharedPreferences? {
        cachedPrefs?.let { return it }
        val appContext = context.applicationContext
        return synchronized(this) {
            cachedPrefs?.let { return@synchronized it }
            fun createEncrypted(): SharedPreferences {
                val masterKey = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                return EncryptedSharedPreferences.create(
                    appContext,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            }
            val prefs = try {
                createEncrypted()
            } catch (e: Exception) {
                AuraLogger.w(TAG, e.message ?: "Error al abrir almacenamiento cifrado", e)
                // Si la MasterKey quedó corrupta, regeneramos sin caer a texto plano
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        appContext.deleteSharedPreferences(PREFS_NAME)
                    }
                    createEncrypted()
                } catch (e2: Exception) {
                    AuraLogger.w(TAG, e2.message ?: "Error al regenerar almacenamiento cifrado", e2)
                    null
                }
            }
            if (prefs != null) {
                cachedPrefs = prefs
            }
            prefs
        }
    }

    /**
     * Matches a URL host (exact domain or subdomain) against [SupportedCookieSite].
     */
    fun matchSiteForUrl(url: String): SupportedCookieSite? {
        val host = extractHost(url) ?: return null
        return SupportedCookieSite.entries.firstOrNull { site ->
            site.domains.any { domain ->
                val normalizedDomain = domain.lowercase()
                host == normalizedDomain || host.endsWith(".$normalizedDomain")
            }
        }
    }

    /**
     * Returns true if encrypted session cookies exist for the site matching [url].
     */
    fun hasCookiesForUrl(context: Context, url: String): Boolean {
        val site = matchSiteForUrl(url) ?: return false
        val prefs = getEncryptedPrefs(context) ?: return false
        return hasValidSessionCookies(site, readStoredCookiesMap(prefs, site.id))
    }

    /**
     * Checks whether [cookiesByDomain] contains real authenticated session cookies
     * (rejects anonymous pre-login cookies like csrftoken, mid, datr, guest_id).
     */
    fun hasValidSessionCookies(site: SupportedCookieSite, cookiesByDomain: Map<String, String>): Boolean {
        val cookieNames = mutableSetOf<String>()
        for ((_, header) in cookiesByDomain) {
            for ((name, value) in parseCookieHeader(header)) {
                if (name.isNotBlank() && value.isNotBlank()) {
                    cookieNames.add(name)
                }
            }
        }
        if (cookieNames.isEmpty()) return false
        return when (site) {
            SupportedCookieSite.INSTAGRAM -> "sessionid" in cookieNames
            SupportedCookieSite.TIKTOK -> "sessionid" in cookieNames || "sid_tt" in cookieNames || "sessionid_ss" in cookieNames
            SupportedCookieSite.FACEBOOK -> "c_user" in cookieNames && "xs" in cookieNames
            SupportedCookieSite.X -> "auth_token" in cookieNames
        }
    }

    /**
     * Exports a unique, owner-only (0600) Netscape-formatted cookie file inside a strictly private
     * directory containing only cookies belonging to the site matching [url].
     */
    fun exportNetscapeCookiesForUrl(context: Context, url: String, targetDir: File): File? {
        val site = matchSiteForUrl(url) ?: return null
        val prefs = getEncryptedPrefs(context) ?: return null
        val cookiesByDomain = readStoredCookiesMap(prefs, site.id)
        if (cookiesByDomain.isEmpty() || !hasValidSessionCookies(site, cookiesByDomain)) return null

        val expiryEpochSec = (System.currentTimeMillis() / 1000L) + DEFAULT_EXPIRY_OFFSET_SECONDS
        val lines = mutableListOf<String>()

        for ((domain, header) in cookiesByDomain) {
            if (domain.isBlank() || header.isBlank()) continue
            val pairs = parseCookieHeader(header)
            for ((name, value) in pairs) {
                val line = formatNetscapeCookieLine(
                    domain = domain,
                    name = name,
                    value = value,
                    expiryEpochSec = expiryEpochSec
                )
                if (line.isNotEmpty()) {
                    lines.add(line)
                }
            }
        }

        if (lines.isEmpty()) return null

        return try {
            val appContext = context.applicationContext
            val safeDir = resolvePrivateCookieDir(appContext, targetDir)
            if (!safeDir.exists()) {
                safeDir.mkdirs()
            }
            val outFile = File.createTempFile("sc_${site.id}_", ".txt", safeDir)
            // Permisos estrictos 0600 antes de escribir material sensible
            outFile.setReadable(false, false)
            outFile.setWritable(false, false)
            outFile.setExecutable(false, false)
            outFile.setReadable(true, true)
            outFile.setWritable(true, true)

            val content = buildString {
                append("# Netscape HTTP Cookie File\n")
                for (line in lines) {
                    append(line)
                    append('\n')
                }
            }
            outFile.writeText(content, Charsets.UTF_8)
            outFile
        } catch (e: Exception) {
            AuraLogger.w(TAG, e.message ?: "Error exportando cookies de sitio", e)
            null
        }
    }

    private fun resolvePrivateCookieDir(appContext: Context, requestedDir: File): File {
        val allowedRoots = listOfNotNull(
            appContext.noBackupFilesDir,
            appContext.filesDir,
            appContext.cacheDir
        ).mapNotNull { runCatching { it.canonicalPath }.getOrNull() }
        val requestedCanonical = runCatching { requestedDir.canonicalPath }.getOrNull()
        val isPrivate = requestedCanonical != null && allowedRoots.any { root ->
            requestedCanonical == root || requestedCanonical.startsWith(root + File.separator)
        }
        return if (isPrivate) requestedDir else File(appContext.noBackupFilesDir, "site_cookies")
    }

    /**
     * Returns the saved WebView User-Agent string, or null if unavailable.
     */
    fun getSavedUserAgent(context: Context): String? {
        val prefs = getEncryptedPrefs(context) ?: return null
        return prefs.getString(KEY_USER_AGENT, null)?.takeIf { it.isNotBlank() }
    }

    /**
     * Persists encrypted cookies for [siteId] and optional [userAgent].
     * Returns false if encrypted storage is unavailable or no valid cookies were provided.
     */
    fun saveSiteCookies(
        context: Context,
        siteId: String,
        cookiesByDomain: Map<String, String>,
        userAgent: String?
    ): Boolean {
        if (siteId.isBlank()) return false
        val cleaned = linkedMapOf<String, String>()
        for ((domain, header) in cookiesByDomain) {
            val cleanDomain = sanitizeControlChars(domain).trim().lowercase()
            val cleanHeader = sanitizeControlChars(header).trim()
            if (cleanDomain.isNotEmpty() && hasValidCookieHeader(cleanHeader)) {
                cleaned[cleanDomain] = cleanHeader
            }
        }
        if (cleaned.isEmpty()) return false

        val prefs = getEncryptedPrefs(context) ?: return false
        return try {
            val json = JSONObject()
            for ((domain, header) in cleaned) {
                json.put(domain, header)
            }
            val editor = prefs.edit().putString(KEY_PREFIX_COOKIES + siteId, json.toString())
            val cleanUa = userAgent?.let { sanitizeControlChars(it).trim() }
            if (!cleanUa.isNullOrBlank()) {
                editor.putString(KEY_USER_AGENT, cleanUa)
            }
            editor.apply()
            true
        } catch (e: Exception) {
            AuraLogger.w(TAG, e.message ?: "Error guardando cookies cifradas", e)
            false
        }
    }

    /**
     * Returns the IDs of all supported sites that currently have valid stored session cookies.
     */
    fun getConnectedSiteIds(context: Context): Set<String> {
        val prefs = getEncryptedPrefs(context) ?: return emptySet()
        return SupportedCookieSite.entries
            .filter { site -> hasValidSessionCookies(site, readStoredCookiesMap(prefs, site.id)) }
            .map { it.id }
            .toSet()
    }

    /**
     * Expires WebView cookies for [site] only (without disturbing unrelated sessions like YouTube).
     */
    fun clearWebViewCookiesForSite(site: SupportedCookieSite, storedMap: Map<String, String> = emptyMap()) {
        runOnMainThread {
            try {
                val cm = CookieManager.getInstance()
                expireCookiesForSite(cm, site, storedMap)
                cm.flush()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Clears stored encrypted cookies for [siteId] and expires WebView cookies for all
     * domains belonging to that site (without disturbing unrelated sessions like YouTube).
     * Also removes the saved User-Agent if no connected sites remain.
     */
    fun clearSiteCookies(context: Context, siteId: String) {
        val prefs = getEncryptedPrefs(context)
        val storedMap = if (prefs != null) readStoredCookiesMap(prefs, siteId) else emptyMap()
        if (prefs != null) {
            val editor = prefs.edit().remove(KEY_PREFIX_COOKIES + siteId)
            val anyOtherConnected = SupportedCookieSite.entries.any { other ->
                other.id != siteId && readStoredCookiesMap(prefs, other.id).values.any { hasValidCookieHeader(it) }
            }
            if (!anyOtherConnected) {
                editor.remove(KEY_USER_AGENT)
            }
            editor.apply()
        }

        val site = SupportedCookieSite.fromId(siteId) ?: return
        runOnMainThread {
            try {
                val cm = CookieManager.getInstance()
                expireCookiesForSite(cm, site, storedMap)
                cm.flush()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Clears all stored site cookies, saved user-agent, and WebView cookies only for
     * the domains belonging to [SupportedCookieSite] (preserving unrelated sessions like YouTube).
     */
    fun clearAllSiteCookies(context: Context) {
        val prefs = getEncryptedPrefs(context)
        val storedBySite = if (prefs != null) {
            SupportedCookieSite.entries.associateWith { site -> readStoredCookiesMap(prefs, site.id) }
        } else {
            emptyMap()
        }
        prefs?.edit()?.clear()?.apply()

        runOnMainThread {
            try {
                val cm = CookieManager.getInstance()
                for (site in SupportedCookieSite.entries) {
                    expireCookiesForSite(cm, site, storedBySite[site].orEmpty())
                }
                cm.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun expireCookiesForSite(
        cm: CookieManager,
        site: SupportedCookieSite,
        storedMap: Map<String, String>
    ) {
        for (domain in site.domains) {
            val cleanDomain = domain.trimStart('.').lowercase()
            val names = linkedSetOf<String>()
            storedMap[cleanDomain]?.let { header ->
                parseCookieHeader(header).forEach { (name, _) -> names.add(name) }
            }
            cm.getCookie("https://$cleanDomain")?.let { header ->
                parseCookieHeader(header).forEach { (name, _) -> names.add(name) }
            }
            for (name in names) {
                val cleanName = sanitizeControlChars(name).trim()
                if (cleanName.isEmpty()) continue
                val base = "$cleanName=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
                cm.setCookie("https://$cleanDomain", base)
                cm.setCookie("https://$cleanDomain", "$base; Secure")
                cm.setCookie("https://$cleanDomain", "$base; Domain=.$cleanDomain")
                cm.setCookie("https://$cleanDomain", "$base; Domain=.$cleanDomain; Secure")
            }
        }
    }

    /**
     * Formats a single Netscape HTTP cookie line, sanitizing `\r`, `\n`, and `\t`
     * and normalizing the domain with a leading dot.
     */
    internal fun formatNetscapeCookieLine(
        domain: String,
        name: String,
        value: String,
        expiryEpochSec: Long
    ): String {
        val rawDomain = sanitizeControlChars(domain).trim().trimStart('.')
        val cleanName = sanitizeControlChars(name).trim()
        val cleanValue = sanitizeControlChars(value)
        if (rawDomain.isEmpty() || cleanName.isEmpty()) return ""
        val normalizedDomain = ".$rawDomain"
        return "$normalizedDomain\tTRUE\t/\tTRUE\t$expiryEpochSec\t$cleanName\t$cleanValue"
    }

    private fun sanitizeControlChars(raw: String): String {
        return SafeHttpUrlValidator.sanitizeHeaderValue(raw)
    }

    private fun extractHost(url: String): String? {
        return SafeHttpUrlValidator.extractSafeHost(url, requireHttps = true)?.trimEnd('.')
    }

    private fun readStoredCookiesMap(prefs: SharedPreferences, siteId: String): Map<String, String> {
        val raw = prefs.getString(KEY_PREFIX_COOKIES + siteId, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val result = linkedMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.optString(key, "")
                if (key.isNotBlank() && value.isNotBlank()) {
                    result[key] = value
                }
            }
            result
        } catch (e: Exception) {
            AuraLogger.w(TAG, e.message ?: "Error leyendo cookies cifradas de $siteId", e)
            emptyMap()
        }
    }

    private fun parseCookieHeader(header: String): List<Pair<String, String>> {
        val pairs = mutableListOf<Pair<String, String>>()
        for (segment in header.split(';')) {
            val trimmed = segment.trim()
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) continue
            val name = sanitizeControlChars(trimmed.substring(0, eqIndex)).trim()
            val value = sanitizeControlChars(trimmed.substring(eqIndex + 1)).trim()
            if (name.isNotEmpty()) {
                pairs.add(name to value)
            }
        }
        return pairs
    }

    private fun hasValidCookieHeader(header: String): Boolean {
        return parseCookieHeader(header).any { (name, value) -> name.isNotBlank() && value.isNotBlank() }
    }

    private fun runOnMainThread(block: () -> Unit) {
        val isMain = try {
            Looper.myLooper() == Looper.getMainLooper()
        } catch (_: Exception) {
            false
        }
        if (isMain) {
            block()
        } else {
            try {
                Handler(Looper.getMainLooper()).post(block)
            } catch (_: Exception) {
            }
        }
    }
}
