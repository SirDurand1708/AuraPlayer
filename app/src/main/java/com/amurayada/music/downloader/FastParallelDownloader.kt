package com.amurayada.music.downloader

import com.amurayada.music.data.newpipe.NewPipeDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Descargador HTTP nativo ultrarrápido basado en OkHttp con soporte de rangos paralelos (multi-conexión),
 * escritura posicional segura mediante [RandomAccessFile.getChannel], progreso agregado con throttling
 * y cancelación inmediata de todas las llamadas activas.
 */
object FastParallelDownloader {

    internal const val DEFAULT_MIN_CHUNK_SIZE_BYTES = 2L * 1024L * 1024L
    private const val STREAM_BUFFER_SIZE_BYTES = 256 * 1024
    private const val PROGRESS_THROTTLE_MS = 200L
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    internal data class ByteRange(
        val start: Long,
        val endInclusive: Long
    ) {
        val length: Long
            get() = endInclusive - start + 1L
    }

    internal data class ProbeResult(
        val contentLength: Long,
        val acceptRanges: Boolean
    )

    class HttpStatusException(
        val statusCode: Int,
        val url: String,
        message: String = "HTTP $statusCode al descargar $url"
    ) : IOException(message)

    private val sharedClient: OkHttpClient by lazy {
        NewPipeDownloader.getClient().newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Divide [contentLength] en rangos contiguos sin huecos ni solapamientos que cubren exactamente
     * `0..contentLength - 1`. Para archivos menores a [minChunkSizeBytes] o [maxConnections] <= 1,
     * devuelve un único rango.
     */
    internal fun computeByteRanges(
        contentLength: Long,
        maxConnections: Int,
        minChunkSizeBytes: Long = DEFAULT_MIN_CHUNK_SIZE_BYTES
    ): List<ByteRange> {
        if (contentLength <= 0L) return emptyList()
        val safeMinChunk = minChunkSizeBytes.coerceAtLeast(1L)
        if (maxConnections <= 1 || contentLength < safeMinChunk) {
            return listOf(ByteRange(0L, contentLength - 1L))
        }
        val maxBySize = maxOf(1L, contentLength / safeMinChunk).toInt()
        val chunkCount = minOf(maxConnections, maxBySize)
        if (chunkCount <= 1) {
            return listOf(ByteRange(0L, contentLength - 1L))
        }
        val baseSize = contentLength / chunkCount
        val remainder = contentLength % chunkCount
        val ranges = ArrayList<ByteRange>(chunkCount)
        var offset = 0L
        for (i in 0 until chunkCount) {
            val size = baseSize + if (i < remainder) 1L else 0L
            val end = offset + size - 1L
            ranges.add(ByteRange(offset, end))
            offset = end + 1L
        }
        return ranges
    }

    internal fun formatSpeedText(bytesPerSec: Long): String = when {
        bytesPerSec <= 0L -> "Conectando directo…"
        bytesPerSec < 1024L -> "$bytesPerSec B/s"
        bytesPerSec < 1024L * 1024L -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
        else -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
    }

    internal fun parseTotalLengthFromContentRange(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val slashIdx = contentRange.lastIndexOf('/')
        if (slashIdx < 0 || slashIdx == contentRange.lastIndex) return -1L
        val totalPart = contentRange.substring(slashIdx + 1).trim()
        if (totalPart == "*") return -1L
        return totalPart.toLongOrNull()?.takeIf { it > 0L } ?: -1L
    }

    suspend fun download(
        url: String,
        destinationFile: File,
        maxConnections: Int = 8,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = sharedClient,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val normalizedHeaders = normalizeHeaders(headers)

        fun cancelAllActiveCalls() {
            activeCalls.forEach { call ->
                try {
                    call.cancel()
                } catch (_: Exception) {}
            }
            activeCalls.clear()
        }

        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelAllActiveCalls()
        }

        try {
            destinationFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }

            coroutineContext.ensureActive()
            val probe = probeResource(url, normalizedHeaders, client, activeCalls)
            val totalBytes = probe.contentLength
            val downloadedBytes = AtomicLong(0L)
            val startTimeMs = System.currentTimeMillis()
            val lastReportMs = AtomicLong(0L)

            fun reportProgress(force: Boolean) {
                val now = System.currentTimeMillis()
                val prev = lastReportMs.get()
                if (!force && now - prev < PROGRESS_THROTTLE_MS) return
                if (!force && !lastReportMs.compareAndSet(prev, now)) return
                if (force) lastReportMs.set(now)

                val done = downloadedBytes.get()
                val elapsedSec = maxOf(0.15, (now - startTimeMs) / 1000.0)
                val speed = if (done > 0L) (done / elapsedSec).toLong() else 0L
                onProgress(done, totalBytes, speed)
            }

            val useParallel = probe.acceptRanges &&
                totalBytes >= DEFAULT_MIN_CHUNK_SIZE_BYTES &&
                maxConnections > 1

            if (useParallel) {
                val ranges = computeByteRanges(totalBytes, maxConnections)
                if (destinationFile.exists()) destinationFile.delete()
                RandomAccessFile(destinationFile, "rw").use { raf ->
                    raf.setLength(totalBytes)
                    val channel = raf.channel
                    val semaphore = Semaphore(maxConnections)

                    coroutineScope {
                        ranges.forEach { range ->
                            launch(Dispatchers.IO) {
                                semaphore.withPermit {
                                    var attempt = 0
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        var chunkBytesAdded = 0L
                                        val req = buildRequest(url, normalizedHeaders)
                                            .header("Range", "bytes=${range.start}-${range.endInclusive}")
                                            .build()
                                        val call = client.newCall(req)
                                        activeCalls.add(call)
                                        try {
                                            call.execute().use { resp ->
                                                if (resp.code >= 400) {
                                                    throw HttpStatusException(resp.code, url)
                                                }
                                                if (resp.code != 206) {
                                                    throw IOException(
                                                        "El servidor no respetó Range (HTTP ${resp.code}) para $url"
                                                    )
                                                }
                                                val body = resp.body
                                                body.byteStream().use { input ->
                                                    val buffer = ByteArray(STREAM_BUFFER_SIZE_BYTES)
                                                    var position = range.start
                                                    while (true) {
                                                        coroutineContext.ensureActive()
                                                        val read = input.read(buffer)
                                                        if (read == -1) break
                                                        val byteBuf = ByteBuffer.wrap(buffer, 0, read)
                                                        var written = 0
                                                        while (byteBuf.hasRemaining()) {
                                                            val w = channel.write(byteBuf, position + written)
                                                            if (w <= 0) {
                                                                throw IOException("Error escribiendo bloque en posición ${position + written}")
                                                            }
                                                            written += w
                                                        }
                                                        position += read
                                                        downloadedBytes.addAndGet(read.toLong())
                                                        chunkBytesAdded += read.toLong()
                                                        reportProgress(force = false)
                                                    }
                                                    val actualLen = position - range.start
                                                    if (actualLen != range.length) {
                                                        throw IOException(
                                                            "Bloque incompleto (${range.start}-${range.endInclusive}): esperados ${range.length} B, recibidos $actualLen B"
                                                        )
                                                    }
                                                }
                                            }
                                            break
                                        } catch (ce: CancellationException) {
                                            throw ce
                                        } catch (hse: HttpStatusException) {
                                            throw hse
                                        } catch (ioe: IOException) {
                                            if (chunkBytesAdded > 0L) {
                                                downloadedBytes.addAndGet(-chunkBytesAdded)
                                            }
                                            if (attempt == 0) {
                                                attempt++
                                                continue
                                            }
                                            throw ioe
                                        } finally {
                                            activeCalls.remove(call)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val req = buildRequest(url, normalizedHeaders).build()
                val call = client.newCall(req)
                activeCalls.add(call)
                try {
                    call.execute().use { resp ->
                        if (resp.code >= 400) {
                            throw HttpStatusException(resp.code, url)
                        }
                        val body = resp.body
                        body.byteStream().use { input ->
                            BufferedOutputStream(FileOutputStream(destinationFile), STREAM_BUFFER_SIZE_BYTES).use { out ->
                                val buffer = ByteArray(STREAM_BUFFER_SIZE_BYTES)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    downloadedBytes.addAndGet(read.toLong())
                                    reportProgress(force = false)
                                }
                                out.flush()
                            }
                        }
                    }
                } finally {
                    activeCalls.remove(call)
                }
            }

            if (!destinationFile.exists() || destinationFile.length() <= 0L) {
                throw IOException("El archivo descargado está vacío: ${destinationFile.name}")
            }
            if (totalBytes > 0L && destinationFile.length() != totalBytes) {
                throw IOException(
                    "Tamaño descargado incompleto: esperados $totalBytes B, obtenidos ${destinationFile.length()} B"
                )
            }

            reportProgress(force = true)
        } catch (ce: CancellationException) {
            cancelAllActiveCalls()
            safeDelete(destinationFile)
            throw ce
        } catch (t: Throwable) {
            cancelAllActiveCalls()
            safeDelete(destinationFile)
            throw t
        } finally {
            cancelHandle?.dispose()
            cancelAllActiveCalls()
        }
    }

    private fun probeResource(
        url: String,
        headers: Map<String, String>,
        client: OkHttpClient,
        activeCalls: MutableSet<Call>
    ): ProbeResult {
        var headNeedsRangeFallback = false
        val headReq = buildRequest(url, headers).head().build()
        val headCall = client.newCall(headReq)
        activeCalls.add(headCall)
        try {
            headCall.execute().use { resp ->
                when {
                    resp.code == 404 || resp.code == 410 || resp.code >= 500 -> {
                        throw HttpStatusException(resp.code, url)
                    }
                    resp.code == 403 || resp.code == 405 || resp.code == 400 -> {
                        headNeedsRangeFallback = true
                    }
                    resp.code >= 400 -> {
                        throw HttpStatusException(resp.code, url)
                    }
                    resp.isSuccessful -> {
                        val contentLength = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
                        val acceptRanges = resp.header("Accept-Ranges")
                            ?.contains("bytes", ignoreCase = true) == true
                        if (contentLength > 0L) {
                            return ProbeResult(contentLength = contentLength, acceptRanges = acceptRanges)
                        }
                        headNeedsRangeFallback = true
                    }
                    else -> {
                        headNeedsRangeFallback = true
                    }
                }
            }
        } catch (hse: HttpStatusException) {
            throw hse
        } catch (_: IOException) {
            headNeedsRangeFallback = true
        } finally {
            activeCalls.remove(headCall)
        }

        if (!headNeedsRangeFallback) {
            return ProbeResult(contentLength = -1L, acceptRanges = false)
        }

        val rangeReq = buildRequest(url, headers)
            .header("Range", "bytes=0-0")
            .build()
        val rangeCall = client.newCall(rangeReq)
        activeCalls.add(rangeCall)
        return try {
            rangeCall.execute().use { resp ->
                if (resp.code >= 400) {
                    throw HttpStatusException(resp.code, url)
                }
                if (resp.code == 206) {
                    val totalLen = parseTotalLengthFromContentRange(resp.header("Content-Range"))
                    ProbeResult(contentLength = totalLen, acceptRanges = totalLen > 0L)
                } else {
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
                    ProbeResult(contentLength = contentLength, acceptRanges = false)
                }
            }
        } finally {
            activeCalls.remove(rangeCall)
        }
    }

    private fun normalizeHeaders(headers: Map<String, String>): Map<String, String> {
        val result = LinkedHashMap<String, String>(headers)
        if (result.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            result["User-Agent"] = DEFAULT_USER_AGENT
        }
        return result
    }

    private fun buildRequest(url: String, headers: Map<String, String>): Request.Builder {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                builder.header(key, value)
            }
        }
        return builder
    }

    private fun safeDelete(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {}
    }
}
