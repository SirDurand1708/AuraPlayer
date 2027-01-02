package com.amurayada.music.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.amurayada.music.domain.repository.YouTubeAuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * Manages YouTube Music authentication via cookies.
 * Uses encrypted SharedPreferences for secure storage.
 */
class YouTubeAuthManager(context: Context) : YouTubeAuthRepository {
    private val appContext: Context = context.applicationContext
    
    companion object {
        private const val PREFS_NAME = "youtube_auth"
        private const val KEY_COOKIES = "cookies"
        private const val KEY_VISITOR_DATA = "visitor_data"
        private const val KEY_DATA_SYNC_ID = "data_sync_id"
        
        // Essential cookies for authentication (exact key=value match)
        private val SESSION_COOKIE_KEYS = listOf("SID", "__Secure-3PSID")
        private val SIGNATURE_COOKIE_KEYS = listOf("SAPISID", "__Secure-3PAPISID")
        
        @Volatile
        private var INSTANCE: YouTubeAuthManager? = null
        
        fun getInstance(context: Context): YouTubeAuthManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: YouTubeAuthManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
    
    private val prefs: SharedPreferences? by lazy {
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
        try {
            createEncrypted()
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("YouTubeAuthManager", e.message ?: "Error inesperado", e)
            // Si la MasterKey quedó corrupta (p. ej. tras restauración de backup), regeneramos sin caer a texto plano
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    appContext.deleteSharedPreferences(PREFS_NAME)
                }
                createEncrypted()
            } catch (e2: Exception) {
                com.amurayada.music.utils.AuraLogger.w("YouTubeAuthManager", e2.message ?: "Error inesperado", e2)
                // Nunca persistimos cookies de Google en texto plano
                null
            }
        }
    }

    private val _isLoggedInFlow = MutableStateFlow(computeIsLoggedIn())
    override val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    /**
     * Save cookies extracted from WebView after successful login.
     * Returns false if encrypted storage is unavailable.
     */
    override fun saveCookies(cookieString: String): Boolean {
        val store = prefs ?: return false
        store.edit().putString(KEY_COOKIES, cookieString).apply()
        _isLoggedInFlow.value = hasValidCookies(cookieString)
        return true
    }

    /**
     * Get stored cookies.
     */
    override fun getCookies(): String? {
        return prefs?.getString(KEY_COOKIES, null)
    }

    /**
     * Validate that a cookie string contains both a session cookie and a signing cookie.
     */
    override fun hasValidCookies(cookieString: String?): Boolean {
        if (cookieString.isNullOrBlank()) return false
        val hasSession = SESSION_COOKIE_KEYS.any { !extractCookieValue(cookieString, it).isNullOrBlank() }
        val hasSignature = SIGNATURE_COOKIE_KEYS.any { !extractCookieValue(cookieString, it).isNullOrBlank() }
        return hasSession && hasSignature
    }

    private fun computeIsLoggedIn(): Boolean {
        return hasValidCookies(getCookies())
    }

    /**
     * Check if user is logged in (has valid encrypted cookies).
     */
    override fun isLoggedIn(): Boolean {
        val loggedIn = computeIsLoggedIn()
        if (_isLoggedInFlow.value != loggedIn) {
            _isLoggedInFlow.value = loggedIn
        }
        return loggedIn
    }

    /**
     * Clear YouTube authentication data (logout) and expire only YouTube/Google WebView cookies
     * so sessions from other sites (Instagram, TikTok, Facebook, X) stay intact.
     */
    override fun logout() {
        val previousCookies = getCookies().orEmpty()
        prefs?.edit()?.clear()?.apply()
        _isLoggedInFlow.value = false
        val clearWebViewCookies = Runnable {
            try {
                val cm = CookieManager.getInstance()
                val ytDomains = listOf(
                    "youtube.com",
                    "music.youtube.com",
                    "www.youtube.com",
                    "google.com",
                    "accounts.google.com"
                )
                val cookieNames = linkedSetOf<String>()
                previousCookies.split(";").forEach { seg ->
                    val name = seg.substringBefore("=", "").trim()
                    if (name.isNotEmpty()) cookieNames.add(name)
                }
                for (domain in ytDomains) {
                    cm.getCookie("https://$domain")?.split(";")?.forEach { seg ->
                        val name = seg.substringBefore("=", "").trim()
                        if (name.isNotEmpty()) cookieNames.add(name)
                    }
                    for (name in cookieNames) {
                        val base = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
                        cm.setCookie("https://$domain", base)
                        cm.setCookie("https://$domain", "$base; Secure")
                        cm.setCookie("https://$domain", "$base; Domain=.$domain")
                        cm.setCookie("https://$domain", "$base; Domain=.$domain; Secure")
                    }
                }
                cm.flush()
            } catch (_: Exception) {}
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            clearWebViewCookies.run()
        } else {
            Handler(Looper.getMainLooper()).post(clearWebViewCookies)
        }
    }
    
    /**
     * Get Cookie header value for HTTP requests.
     */
    fun getCookieHeader(): String {
        return getCookies() ?: ""
    }
    
    /**
     * Generate SAPISIDHASH for authenticated API requests.
     * Format: SAPISIDHASH {timestamp}_{sha1(timestamp + " " + SAPISID + " " + origin)}
     */
    fun generateSapisidHash(origin: String = "https://music.youtube.com"): String? {
        val cookies = getCookies() ?: return null
        
        // Extract SAPISID from cookies
        val sapisid = extractCookieValue(cookies, "SAPISID") 
            ?: extractCookieValue(cookies, "__Secure-3PAPISID")
            ?: return null
        
        val timestamp = System.currentTimeMillis() / 1000
        val dataToHash = "$timestamp $sapisid $origin"
        
        return try {
            val md = MessageDigest.getInstance("SHA-1")
            val hashBytes = md.digest(dataToHash.toByteArray())
            val hashHex = hashBytes.joinToString("") { "%02x".format(it) }
            "SAPISIDHASH ${timestamp}_$hashHex"
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("YouTubeAuthManager", e.message ?: "Error inesperado", e)
            null
        }
    }
    
    /**
     * Extract a specific cookie value from cookie string.
     */
    private fun extractCookieValue(cookies: String, name: String): String? {
        return cookies.split(";")
            .map { it.trim() }
            .find { it.startsWith("$name=") }
            ?.substringAfter("=")
    }
    
    /**
     * Save visitor data for session continuity.
     */
    fun saveVisitorData(visitorData: String) {
        prefs?.edit()?.putString(KEY_VISITOR_DATA, visitorData)?.apply()
    }
    
    /**
     * Get visitor data.
     */
    fun getVisitorData(): String? {
        return prefs?.getString(KEY_VISITOR_DATA, null)
    }
    
    /**
     * Save data sync ID.
     */
    fun saveDataSyncId(dataSyncId: String) {
        prefs?.edit()?.putString(KEY_DATA_SYNC_ID, dataSyncId)?.apply()
    }
    
    /**
     * Get data sync ID.
     */
    fun getDataSyncId(): String? {
        return prefs?.getString(KEY_DATA_SYNC_ID, null)
    }
}
