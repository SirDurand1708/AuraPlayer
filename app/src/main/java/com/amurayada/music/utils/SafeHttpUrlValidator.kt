package com.amurayada.music.utils

import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.Locale

/**
 * Validación centralizada de URLs HTTP/HTTPS, protección SSRF (DNS + redirecciones),
 * coincidencia exacta de host, sanitización de cabeceras y lectura acotada de cuerpos HTTP.
 */
object SafeHttpUrlValidator {

    const val DEFAULT_MAX_HTML_BYTES: Long = 4L * 1024L * 1024L // 4 MiB
    const val DEFAULT_MAX_COVER_BYTES: Long = 6L * 1024L * 1024L // 6 MiB
    const val DEFAULT_MAX_THUMB_BYTES: Long = 4L * 1024L * 1024L // 4 MiB

    private const val READ_BUFFER_BYTES = 8 * 1024

    /**
     * Comprueba que [raw] sea una URL HTTP/HTTPS bien formada, sin prefijo de flag CLI (`-`),
     * sin credenciales embebidas y sin apuntar a hosts locales/IPs privadas.
     */
    fun isSafeHttpUrl(raw: String?, allowHttp: Boolean = true): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.startsWith("-")) return false
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        // Rechazar barras invertidas que causan diferenciales de parser (e.g. https://evil.com\@target.com/)
        if (trimmed.contains('\\')) return false

        val parsed = trimmed.toHttpUrlOrNull() ?: return false
        return isSafeHttpUrl(parsed, allowHttp)
    }

    fun isSafeHttpUrl(url: HttpUrl, allowHttp: Boolean = true): Boolean {
        val scheme = url.scheme.lowercase(Locale.ROOT)
        if (scheme != "https" && !(allowHttp && scheme == "http")) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false

        val host = url.host.lowercase(Locale.ROOT)
        if (host.isBlank()) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
            return false
        }

        // Si el host es un literal IP, validar de inmediato sin DNS
        if (isIpLiteral(host)) {
            val addr = try {
                InetAddress.getByName(host.removePrefix("[").removeSuffix("]"))
            } catch (_: Exception) {
                return false
            }
            if (!isPublicInetAddress(addr)) return false
        }
        return true
    }

    /**
     * Comprueba coincidencia exacta o por subdominio real (nunca por subcadena).
     * Ejemplo: `hostMatches("https://dropbox.com/foo", "x.com")` devuelve `false`.
     */
    fun hostMatches(rawUrl: String?, vararg domains: String): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.contains('\\')) return false
        val host = trimmed.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT) ?: return false
        return domains.any { rawDomain ->
            val d = rawDomain.trim().trimStart('.').lowercase(Locale.ROOT)
            d.isNotEmpty() && (host == d || host.endsWith(".$d"))
        }
    }

    /**
     * Devuelve el host en minúsculas únicamente si [rawUrl] es una URL válida con esquema permitido
     * y sin barras invertidas (evita diferenciales `Uri.parse` vs WHATWG/OkHttp).
     */
    fun extractSafeHost(rawUrl: String?, requireHttps: Boolean = false): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.startsWith("-") || trimmed.contains('\\')) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        val scheme = parsed.scheme.lowercase(Locale.ROOT)
        if (requireHttps && scheme != "https") return null
        if (scheme != "https" && scheme != "http") return null
        return parsed.host.lowercase(Locale.ROOT).takeIf { it.isNotBlank() }
    }

    /**
     * Valida que la dirección IP sea enrutable públicamente (rechaza loopback, LAN privada,
     * link-local, CGNAT 100.64.0.0/10, multicast, unspecified y ULA IPv6 fc00::/7).
     */
    fun isPublicInetAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }

        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 0.0.0.0/8 ("this network")
            if (b0 == 0) return false
            // 100.64.0.0/10 (RFC 6598 CGNAT)
            if (b0 == 100 && b1 in 64..127) return false
            // 198.18.0.0/15 (benchmarking)
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return false
            // 240.0.0.0/4 (reserved)
            if (b0 >= 240) return false
        } else if (address is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            // fc00::/7 (Unique Local Address)
            if ((b0 and 0xFE) == 0xFC) return false
            // IPv4-mapped IPv6 (::ffff:a.b.c.d)
            val isIpv4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            if (isIpv4Mapped) {
                val ipv4Bytes = bytes.copyOfRange(12, 16)
                return isPublicInetAddress(InetAddress.getByAddress(ipv4Bytes))
            }
            // IPv4-compatible IPv6 deprecated (::a.b.c.d)
            val isIpv4Compatible = (0..11).all { bytes[it].toInt() == 0 } &&
                (12..15).any { bytes[it].toInt() != 0 }
            if (isIpv4Compatible) {
                val ipv4Bytes = bytes.copyOfRange(12, 16)
                return isPublicInetAddress(InetAddress.getByAddress(ipv4Bytes))
            }
            // NAT64 well-known prefix (64:ff9b::/96)
            val isNat64 = (bytes[0].toInt() and 0xFF) == 0x00 &&
                (bytes[1].toInt() and 0xFF) == 0x64 &&
                (bytes[2].toInt() and 0xFF) == 0xFF &&
                (bytes[3].toInt() and 0xFF) == 0x9B &&
                (4..11).all { bytes[it].toInt() == 0 }
            if (isNat64) {
                val ipv4Bytes = bytes.copyOfRange(12, 16)
                return isPublicInetAddress(InetAddress.getByAddress(ipv4Bytes))
            }
        }
        return true
    }

    /**
     * `Dns` de OkHttp que bloquea resoluciones hacia IPs privadas, loopback, link-local,
     * CGNAT o ULA antes de abrir el socket TCP.
     */
    val safeDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            if (addresses.isEmpty()) {
                throw UnknownHostException("Sin direcciones para $hostname")
            }
            for (addr in addresses) {
                if (!isPublicInetAddress(addr)) {
                    throw UnknownHostException("Acceso bloqueado a dirección no pública: $hostname")
                }
            }
            return addresses
        }
    }

    /**
     * Interceptor de redirecciones seguro: valida cada `Location` contra [isSafeHttpUrl]
     * y opcionalmente bloquea downgrades `https -> http`.
     */
    fun safeRedirectInterceptor(
        maxRedirects: Int = 6,
        blockHttpsDowngrade: Boolean = true,
        allowHttp: Boolean = true
    ): Interceptor = Interceptor { chain ->
        var request = chain.request()
        if (!isSafeHttpUrl(request.url, allowHttp = allowHttp)) {
            throw IOException("URL bloqueada por política de seguridad")
        }
        var redirects = 0
        var response: Response = chain.proceed(request)
        while (response.code in intArrayOf(301, 302, 303, 307, 308)) {
            val location = response.header("Location") ?: return@Interceptor response
            if (++redirects > maxRedirects) {
                response.close()
                throw IOException("Demasiadas redirecciones HTTP")
            }
            val nextUrl = request.url.resolve(location)
                ?: run {
                    response.close()
                    throw IOException("Redirección con URL inválida")
                }
            if (!isSafeHttpUrl(nextUrl, allowHttp = allowHttp)) {
                response.close()
                throw IOException("Redirección bloqueada hacia destino no permitido")
            }
            if (blockHttpsDowngrade &&
                request.url.scheme.equals("https", ignoreCase = true) &&
                nextUrl.scheme.equals("http", ignoreCase = true)
            ) {
                response.close()
                throw IOException("Redirección insegura HTTPS → HTTP bloqueada")
            }
            val nextBuilder = request.newBuilder().url(nextUrl)
            if (response.code == 303 || ((response.code == 301 || response.code == 302) && request.method != "GET" && request.method != "HEAD")) {
                nextBuilder.method("GET", null)
                nextBuilder.removeHeader("Transfer-Encoding")
                nextBuilder.removeHeader("Content-Length")
                nextBuilder.removeHeader("Content-Type")
            }
            if (!nextUrl.host.equals(request.url.host, ignoreCase = true) ||
                nextUrl.port != request.url.port ||
                !nextUrl.scheme.equals(request.url.scheme, ignoreCase = true)
            ) {
                nextBuilder.removeHeader("Authorization")
                nextBuilder.removeHeader("Proxy-Authorization")
                nextBuilder.removeHeader("Cookie")
            }
            response.close()
            request = nextBuilder.build()
            response = chain.proceed(request)
        }
        response
    }

    /**
     * Lee el cuerpo HTTP en chunks con un límite estricto de bytes para evitar OOM.
     */
    @Throws(IOException::class)
    fun readBoundedBytes(body: ResponseBody, maxBytes: Long): ByteArray {
        val contentLength = body.contentLength()
        if (contentLength > maxBytes) {
            throw IOException("Respuesta excede el límite permitido ($contentLength > $maxBytes bytes)")
        }
        val out = ByteArrayOutputStream(
            if (contentLength in 1L..maxBytes) contentLength.toInt() else 16 * 1024
        )
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Respuesta excede el límite permitido (> $maxBytes bytes)")
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }

    @Throws(IOException::class)
    fun readBoundedString(body: ResponseBody, maxBytes: Long = DEFAULT_MAX_HTML_BYTES): String {
        val charset: Charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        return String(readBoundedBytes(body, maxBytes), charset)
    }

    /**
     * Elimina todos los caracteres de control ASCII (0x00..0x1F y 0x7F) para evitar
     * inyección CRLF o `IllegalArgumentException` en cabeceras OkHttp.
     */
    fun sanitizeHeaderValue(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch.code >= 0x20 && ch.code != 0x7F) {
                sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private fun isIpLiteral(host: String): Boolean {
        val clean = host.removePrefix("[").removeSuffix("]")
        if (clean.contains(':')) return true // IPv6 literal
        // IPv4 literal estricto (dígitos y puntos)
        return clean.isNotEmpty() && clean.all { it.isDigit() || it == '.' }
    }
}
