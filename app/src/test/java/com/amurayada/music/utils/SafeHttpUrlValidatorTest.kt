package com.amurayada.music.utils

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class SafeHttpUrlValidatorTest {

    @Test
    fun `isSafeHttpUrl allows valid public https and http urls`() {
        assertTrue(SafeHttpUrlValidator.isSafeHttpUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(SafeHttpUrlValidator.isSafeHttpUrl("http://example.com/media.mp4", allowHttp = true))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://example.com/media.mp4", allowHttp = false))
    }

    @Test
    fun `isSafeHttpUrl blocks cli flags non-http schemes credentials and backslashes`() {
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("-exec"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("--output=/tmp/x"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("file:///etc/passwd"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("content://media/external/audio"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("https://user:pass@example.com/video.mp4"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("https://evil.com\\@instagram.com/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("https://example.com/\r\nInjected: 1"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl(null))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("   "))
    }

    @Test
    fun `isSafeHttpUrl blocks localhost private link-local cgnat and ipv6 ula`() {
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://localhost/admin"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://api.localhost/test"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://printer.local/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://metadata.internal/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://127.0.0.1:8080/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://10.0.0.1/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://192.168.1.1/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://169.254.169.254/latest/meta-data/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://100.64.0.1/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://[fc00::1]/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://[::1]/"))
        assertFalse(SafeHttpUrlValidator.isSafeHttpUrl("http://[::ffff:127.0.0.1]/"))
    }

    @Test
    fun `hostMatches performs exact and subdomain matching only`() {
        assertTrue(SafeHttpUrlValidator.hostMatches("https://x.com/user/status/123", "x.com"))
        assertTrue(SafeHttpUrlValidator.hostMatches("https://mobile.x.com/user/status/123", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://dropbox.com/file", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://netflix.com/watch", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://max.com/show", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://xnxx.com/video", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://evilx.com/", "x.com"))
        assertFalse(SafeHttpUrlValidator.hostMatches("https://evil.com\\@x.com/", "x.com"))
    }

    @Test
    fun `extractSafeHost respects requireHttps and rejects backslashes`() {
        assertEquals("www.instagram.com", SafeHttpUrlValidator.extractSafeHost("https://WWW.Instagram.com/p/1", requireHttps = true))
        assertNull(SafeHttpUrlValidator.extractSafeHost("http://www.instagram.com/p/1", requireHttps = true))
        assertEquals("www.instagram.com", SafeHttpUrlValidator.extractSafeHost("http://www.instagram.com/p/1", requireHttps = false))
        assertNull(SafeHttpUrlValidator.extractSafeHost("https://evil.com\\@www.instagram.com/", requireHttps = true))
        assertNull(SafeHttpUrlValidator.extractSafeHost("-https://www.instagram.com/", requireHttps = true))
    }

    @Test
    fun `readBoundedBytes accepts payloads within limit`() {
        val payload = "hola mundo".toByteArray(Charsets.UTF_8)
        val body = payload.toResponseBody("text/plain".toMediaType())
        assertArrayEquals(payload, SafeHttpUrlValidator.readBoundedBytes(body, payload.size.toLong()))
    }

    @Test(expected = IOException::class)
    fun `readBoundedBytes throws when payload exceeds limit`() {
        val body = "1234567890".toResponseBody("text/plain".toMediaType())
        SafeHttpUrlValidator.readBoundedBytes(body, 5L)
    }

    @Test
    fun `readBoundedString decodes utf8 within limit`() {
        val body = "café aura".toResponseBody("text/html; charset=utf-8".toMediaType())
        assertEquals("café aura", SafeHttpUrlValidator.readBoundedString(body, 64L))
    }

    @Test(expected = IOException::class)
    fun `readBoundedString throws when payload exceeds limit`() {
        val body = "abcdefghij".toResponseBody("text/html".toMediaType())
        SafeHttpUrlValidator.readBoundedString(body, 4L)
    }

    @Test
    fun `sanitizeHeaderValue strips control characters`() {
        val dirty = "  Mozilla/5.0\r\nX-Evil: 1\t\u0000\u007F  "
        assertEquals("Mozilla/5.0X-Evil: 1", SafeHttpUrlValidator.sanitizeHeaderValue(dirty))
    }

    @Test
    fun `isPublicInetAddress blocks ipv4-compatible and nat64 private addresses`() {
        assertFalse(SafeHttpUrlValidator.isPublicInetAddress(InetAddress.getByName("::127.0.0.1")))
        assertFalse(SafeHttpUrlValidator.isPublicInetAddress(InetAddress.getByName("64:ff9b::127.0.0.1")))
        assertFalse(SafeHttpUrlValidator.isPublicInetAddress(InetAddress.getByName("64:ff9b::10.0.0.5")))
        assertTrue(SafeHttpUrlValidator.isPublicInetAddress(InetAddress.getByName("8.8.8.8")))
    }

    @Test(expected = IOException::class)
    fun `safeRedirectInterceptor blocks redirect to loopback`() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor())
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://127.0.0.1:8080/secret")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        client.newCall(Request.Builder().url("https://example.com/start").build()).execute().close()
    }

    @Test(expected = IOException::class)
    fun `safeRedirectInterceptor blocks https to http downgrade`() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor(blockHttpsDowngrade = true))
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://example.com/insecure")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        client.newCall(Request.Builder().url("https://example.com/start").build()).execute().close()
    }

    @Test
    fun `safeRedirectInterceptor strips sensitive headers on cross-host redirect`() {
        var seenAuth: String? = "sentinel"
        var seenProxyAuth: String? = "sentinel"
        var seenCookie: String? = "sentinel"
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor())
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host == "a.example.com") {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://b.example.com/final")
                        .body("".toResponseBody())
                        .build()
                } else {
                    seenAuth = req.header("Authorization")
                    seenProxyAuth = req.header("Proxy-Authorization")
                    seenCookie = req.header("Cookie")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("ok".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()
        val req = Request.Builder()
            .url("https://a.example.com/start")
            .header("Authorization", "Bearer secret")
            .header("Proxy-Authorization", "Basic secret")
            .header("Cookie", "sid=123")
            .build()
        client.newCall(req).execute().use { assertEquals(200, it.code) }
        assertNull(seenAuth)
        assertNull(seenProxyAuth)
        assertNull(seenCookie)
    }

    @Test(expected = IOException::class)
    fun `safeRedirectInterceptor enforces maxRedirects limit`() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SafeHttpUrlValidator.safeRedirectInterceptor(maxRedirects = 2))
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Loop")
                    .header("Location", "https://example.com/loop")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        client.newCall(Request.Builder().url("https://example.com/loop").build()).execute().close()
    }
}
