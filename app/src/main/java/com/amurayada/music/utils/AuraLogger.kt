package com.amurayada.music.utils

import android.util.Log
import com.amurayada.music.BuildConfig
import com.amurayada.music.utils.LocalCrashLogger

/**
 * Logger centralizado para Aura Player:
 * - En `release`, omite por completo los logs de depuración (`v`, `d`, `i`).
 * - En `w` y `e`, censura valores sensibles (cookies, tokens, claves API) antes de registrar.
 * - Los errores se envían además a [LocalCrashLogger] para diagnóstico local sin telemetría externa.
 */
object AuraLogger {

    private val sensitivePatterns = listOf(
        Regex("""(?i)(cookie|set-cookie)\s*[:=]\s*[^\r\n;]+"""),
        Regex("""(?i)(authorization)\s*[:=]\s*bearer\s+[A-Za-z0-9._\-]+"""),
        Regex("""(?i)(sapisid|__secure-3psid|__secure-1psid|sid|hsid|ssid)\s*=\s*[^;\s&]+"""),
        Regex("""(?i)(api_?key|key|token|access_token|refresh_token|password)\s*[:=]\s*["']?[A-Za-z0-9._\-]+["']?""")
    )

    internal fun sanitize(message: String): String {
        var result = message
        for (pattern in sensitivePatterns) {
            result = pattern.replace(result) { match ->
                val label = match.groupValues.getOrNull(1).orEmpty().ifBlank { "secret" }
                "$label=[REDACTED]"
            }
        }
        return result
    }

    fun v(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            try { Log.v(tag, sanitize(message)) } catch (_: Throwable) {}
        }
    }

    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            try { Log.d(tag, sanitize(message)) } catch (_: Throwable) {}
        }
    }

    fun i(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            try { Log.i(tag, sanitize(message)) } catch (_: Throwable) {}
        }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        val safeMessage = sanitize(message)
        if (BuildConfig.DEBUG) {
            try {
                if (throwable != null) Log.w(tag, safeMessage, throwable) else Log.w(tag, safeMessage)
            } catch (_: Throwable) {}
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val safeMessage = sanitize(message)
        if (BuildConfig.DEBUG) {
            try {
                if (throwable != null) Log.e(tag, safeMessage, throwable) else Log.e(tag, safeMessage)
            } catch (_: Throwable) {}
        }
        LocalCrashLogger.logError(tag, safeMessage, throwable)
    }
}
