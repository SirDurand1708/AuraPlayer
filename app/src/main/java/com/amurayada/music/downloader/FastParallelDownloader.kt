package com.amurayada.music.downloader

import com.amurayada.music.data.newpipe.NewPipeDownloader
import com.amurayada.music.utils.SafeHttpUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * Descargador HTTP nativo ultrarrápido basado en OkHttp con soporte de rangos paralelos (multi-conexión),
 * escritura posicional segura mediante [RandomAccessFile.getChannel], progreso agregado con throttling
 * y cancelación inmediata de todas las llamadas activas.
 */
object FastParallelDownloader {

    internal const val DEFAULT_MIN_CHUNK_SIZE_BYTES = 2L * 1024L * 1024L
    internal const val DEFAULT_ROLLING_CHUNK_SIZE_BYTES = 8L * 1024L * 1024L
    private const val CHUNK_SIZE_4MB = 4L * 1024L * 1024L
    private const val CHUNK_SIZE_8MB = 8L * 1024L * 1024L
    private const val CHUNK_SIZE_16MB = 16L * 1024L * 1024L
    private const val THRESHOLD_50MB = 50L * 1024L * 1024L
    private const val THRESHOLD_250MB = 250L * 1024L * 1024L
    private const val THRESHOLD_1GB = 1024L * 1024L * 1024L
    private const val MAX_CHUNK_RETRIES = 3
    private const val MAX_URL_REFRESHES = 2
    private val RETRYABLE_HTTP_STATUS_CODES = setOf(429, 500, 502, 503, 504)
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

    data class ProbeResult(
        val contentLength: Long,
        val acceptRanges: Boolean
    )

    class HttpStatusException(
        val statusCode: Int,
        val url: String,
        message: String = "HTTP $statusCode al descargar $url"
    ) : IOException(message)

    class RangeNotSupportedException(
        val statusCode: Int,
        val url: String
    ) : IOException("El servidor no respetó Range (HTTP $statusCode) para $url")

    private val sharedClient: OkHttpClient by lazy {
        val downloadDispatcher = Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 16
        }
        val downloadPool = ConnectionPool(20, 5, TimeUnit.MINUTES)
        NewPipeDownloader.getClient().newBuilder()
            .dispatcher(downloadDispatcher)
            .connectionPool(downloadPool)
            .dns(com.amurayada.music.utils.SafeHttpUrlValidator.safeDns)
            // Forzar HTTP/1.1 para abrir sockets TCP reales independientes en paralelo hacia CDNs
            // (en HTTP/2 OkHttp multiplexa todas las peticiones Range en un único socket TCP).
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(
                com.amurayada.music.utils.SafeHttpUrlValidator.safeRedirectInterceptor(
                    maxRedirects = 6,
                    blockHttpsDowngrade = true,
                    allowHttp = true
                )
            )
            .build()
    }

    /**
     * Rastreador de velocidad instantánea mediante media móvil exponencial (EMA) sobre deltas
     * recientes, evitando que un inicio rápido oculte caídas o *throttling* en videos largos.
     */
    internal class RollingSpeedTracker(
        private val smoothingAlpha: Double = 0.35
    ) {
        private var lastTimestampMs: Long = 0L
        private var lastBytes: Long = 0L
        private var emaBytesPerSec: Double = 0.0

        @Synchronized
        fun update(currentBytes: Long, nowMs: Long): Long {
            val safeBytes = currentBytes.coerceAtLeast(0L)
            if (lastTimestampMs == 0L) {
                lastTimestampMs = nowMs
                lastBytes = safeBytes
                return emaBytesPerSec.toLong()
            }
            val deltaMs = nowMs - lastTimestampMs
            if (deltaMs < 150L) {
                return emaBytesPerSec.toLong()
            }
            val deltaBytes = safeBytes - lastBytes
            lastTimestampMs = nowMs
            lastBytes = safeBytes
            if (deltaBytes < 0L) {
                return emaBytesPerSec.toLong()
            }
            val instantRate = (deltaBytes * 1000.0) / deltaMs.toDouble()
            emaBytesPerSec = if (emaBytesPerSec <= 0.0) {
                instantRate
            } else {
                smoothingAlpha * instantRate + (1.0 - smoothingAlpha) * emaBytesPerSec
            }
            return emaBytesPerSec.toLong()
        }
    }

    /**
     * Divide [contentLength] en una cola de bloques rodantes acotados (8 MiB por defecto) para
     * disparar el *burst* inicial de YouTube en cada bloque, evitar *throttling* de rangos largos
     * y reintentar únicamente el bloque afectado ante un corte de red.
     */
    internal fun computeRollingChunkRanges(
        contentLength: Long,
        maxConnections: Int,
        maxChunkSizeBytes: Long = DEFAULT_ROLLING_CHUNK_SIZE_BYTES,
        minChunkSizeBytes: Long = DEFAULT_MIN_CHUNK_SIZE_BYTES
    ): List<ByteRange> {
        if (contentLength <= 0L) return emptyList()
        val safeMinChunk = minChunkSizeBytes.coerceAtLeast(1L)
        val safeMaxChunk = maxChunkSizeBytes.coerceAtLeast(safeMinChunk)
        if (maxConnections <= 1 || contentLength < safeMinChunk) {
            return listOf(ByteRange(0L, contentLength - 1L))
        }
        if (contentLength <= safeMaxChunk * maxConnections.toLong()) {
            return computeByteRanges(contentLength, maxConnections, safeMinChunk)
        }
        val chunkCount = ((contentLength - 1L) / safeMaxChunk + 1L).toInt()
        val ranges = ArrayList<ByteRange>(chunkCount)
        var offset = 0L
        while (offset < contentLength) {
            val end = minOf(contentLength - 1L, offset + safeMaxChunk - 1L)
            ranges.add(ByteRange(offset, end))
            offset = end + 1L
        }
        return ranges
    }

    /**
     * Escala la cantidad de conexiones HTTP/1.1 paralelas para la pista de video según el peso real
     * y si hay otra descarga activa concurrentemente.
     */
    internal fun computeRecommendedVideoConnections(videoBytes: Long, activeDownloads: Int): Int = when {
        activeDownloads > 1 -> 4
        videoBytes >= 200L * 1024L * 1024L -> 10
        videoBytes >= 50L * 1024L * 1024L -> 8
        else -> 6
    }

    /**
     * Calcula un tamaño mínimo de bloque adaptativo para evitar *throttling* de CDN y exceso de
     * solicitudes/I/O en archivos grandes (videos largos de varios cientos de MB o GB).
     */
    internal fun computeAdaptiveMinChunkSize(contentLength: Long): Long = when {
        contentLength >= THRESHOLD_1GB -> CHUNK_SIZE_16MB
        contentLength >= THRESHOLD_250MB -> CHUNK_SIZE_8MB
        contentLength >= THRESHOLD_50MB -> CHUNK_SIZE_4MB
        else -> DEFAULT_MIN_CHUNK_SIZE_BYTES
    }

    /**
     * Divide [contentLength] usando un tamaño mínimo de bloque adaptativo según el peso del archivo.
     */
    internal fun computeAdaptiveChunkRanges(
        contentLength: Long,
        maxConnections: Int
    ): List<ByteRange> = computeByteRanges(
        contentLength = contentLength,
        maxConnections = maxConnections,
        minChunkSizeBytes = computeAdaptiveMinChunkSize(contentLength)
    )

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
        val chunkCount = minOf(maxConnections.toLong(), maxOf(1L, contentLength / safeMinChunk)).toInt()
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

    internal suspend fun probe(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = sharedClient
    ): ProbeResult = withContext(Dispatchers.IO) {
        val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val normalizedHeaders = normalizeHeaders(headers)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                activeCalls.forEach { call ->
                    try { call.cancel() } catch (_: Exception) {}
                }
                activeCalls.clear()
            }
        }
        try {
            probeResource(url, normalizedHeaders, client, activeCalls)
        } finally {
            cancelHandle?.dispose()
            activeCalls.clear()
        }
    }

    suspend fun download(
        url: String,
        destinationFile: File,
        maxConnections: Int = 8,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = sharedClient,
        knownProbe: ProbeResult? = null,
        onUrlExpired: (suspend (expiredUrl: String) -> Pair<String, Map<String, String>>?)? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _, _ -> }
    ) = withContext(Dispatchers.IO) {
        val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val currentUrlRef = AtomicReference(url)
        val currentHeadersRef = AtomicReference(normalizeHeaders(headers))
        val refreshMutex = Mutex()
        val refreshGeneration = AtomicInteger(0)

        fun cancelAllActiveCalls() {
            activeCalls.forEach { call ->
                try {
                    call.cancel()
                } catch (_: Exception) {}
            }
            activeCalls.clear()
        }

        suspend fun tryRefreshExpiredUrl(failedUrl: String, observedGeneration: Int): Boolean {
            if (onUrlExpired == null) return false
            return refreshMutex.withLock {
                if (refreshGeneration.get() != observedGeneration) {
                    return@withLock true
                }
                if (refreshGeneration.get() >= MAX_URL_REFRESHES) {
                    return@withLock false
                }
                val refreshed = onUrlExpired(failedUrl) ?: return@withLock false
                if (refreshed.first.isBlank()) return@withLock false
                currentUrlRef.set(refreshed.first)
                currentHeadersRef.set(normalizeHeaders(refreshed.second.ifEmpty { headers }))
                // Incrementar la generación únicamente DESPUÉS de publicar URL y headers nuevos
                refreshGeneration.incrementAndGet()
                true
            }
        }

        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) cancelAllActiveCalls()
        }

        try {
            destinationFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }

            coroutineContext.ensureActive()
            val probe = knownProbe ?: try {
                probeResource(currentUrlRef.get(), currentHeadersRef.get(), client, activeCalls)
            } catch (hse: HttpStatusException) {
                val gen = refreshGeneration.get()
                if ((hse.statusCode == 403 || hse.statusCode == 410) &&
                    tryRefreshExpiredUrl(currentUrlRef.get(), gen)
                ) {
                    probeResource(currentUrlRef.get(), currentHeadersRef.get(), client, activeCalls)
                } else {
                    throw hse
                }
            }
            val totalBytes = probe.contentLength

            val downloadedBytes = AtomicLong(0L)
            val speedTracker = RollingSpeedTracker()
            speedTracker.update(0L, System.currentTimeMillis())
            val lastReportMs = AtomicLong(0L)

            fun reportProgress(force: Boolean) {
                val now = System.currentTimeMillis()
                val prev = lastReportMs.get()
                if (!force && now - prev < PROGRESS_THROTTLE_MS) return
                if (!force && !lastReportMs.compareAndSet(prev, now)) return
                if (force) lastReportMs.set(now)

                val done = downloadedBytes.get()
                val speed = speedTracker.update(done, now)
                onProgress(done, totalBytes, speed)
            }

            val useParallel = probe.acceptRanges &&
                totalBytes >= DEFAULT_MIN_CHUNK_SIZE_BYTES &&
                maxConnections > 1

            if (useParallel) {
                val ranges = computeRollingChunkRanges(totalBytes, maxConnections)
                if (destinationFile.exists()) destinationFile.delete()
                RandomAccessFile(destinationFile, "rw").use { raf ->
                    raf.setLength(totalBytes)
                    val channel = raf.channel
                    val nextRangeIndex = AtomicInteger(0)
                    val workerCount = minOf(maxConnections, ranges.size)

                    coroutineScope {
                        repeat(workerCount) {
                            launch(Dispatchers.IO) {
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val idx = nextRangeIndex.getAndIncrement()
                                    if (idx >= ranges.size) break
                                    val range = ranges[idx]
                                    var ioAttempt = 0
                                    var refreshAttempt = 0
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        var chunkBytesAdded = 0L
                                        val observedGen = refreshGeneration.get()
                                        val attemptUrl = currentUrlRef.get()
                                        val attemptHeaders = currentHeadersRef.get()
                                        val req = buildRequest(attemptUrl, attemptHeaders)
                                            .header("Range", "bytes=${range.start}-${range.endInclusive}")
                                            .build()
                                        val call = client.newCall(req)
                                        activeCalls.add(call)
                                        coroutineContext.ensureActive()
                                        try {
                                            call.execute().use { resp ->
                                                if (resp.code >= 400) {
                                                    throw HttpStatusException(resp.code, attemptUrl)
                                                }
                                                if (resp.code != 206) {
                                                    throw RangeNotSupportedException(resp.code, attemptUrl)
                                                }
                                                val contentRange = resp.header("Content-Range")
                                                if (contentRange.isNullOrBlank()) {
                                                    throw IOException(
                                                        "Falta encabezado Content-Range en respuesta HTTP 206 para bloque ${range.start}-${range.endInclusive}"
                                                    )
                                                }
                                                val expectedPrefix = "bytes ${range.start}-${range.endInclusive}/"
                                                if (!contentRange.startsWith(expectedPrefix, ignoreCase = true)) {
                                                    throw IOException(
                                                        "Content-Range inesperado ($contentRange) para bloque ${range.start}-${range.endInclusive}"
                                                    )
                                                }
                                                val rangeTotal = parseTotalLengthFromContentRange(contentRange)
                                                if (totalBytes > 0L && rangeTotal > 0L && rangeTotal != totalBytes) {
                                                    throw IOException(
                                                        "El tamaño total cambió tras Content-Range ($rangeTotal != $totalBytes)"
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
                                                        if (position + read > range.endInclusive + 1L) {
                                                            throw IOException(
                                                                "El servidor excedió el rango solicitado (${range.start}-${range.endInclusive})"
                                                            )
                                                        }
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
                                        } catch (rnse: RangeNotSupportedException) {
                                            cancelAllActiveCalls()
                                            throw rnse
                                        } catch (hse: HttpStatusException) {
                                            if (chunkBytesAdded > 0L) {
                                                downloadedBytes.addAndGet(-chunkBytesAdded)
                                            }
                                            val canRefresh = (hse.statusCode == 403 || hse.statusCode == 410) &&
                                                refreshAttempt < MAX_URL_REFRESHES &&
                                                tryRefreshExpiredUrl(attemptUrl, observedGen)
                                            if (canRefresh) {
                                                refreshAttempt++
                                                continue
                                            }
                                            if (hse.statusCode in RETRYABLE_HTTP_STATUS_CODES && ioAttempt < MAX_CHUNK_RETRIES) {
                                                ioAttempt++
                                                delay(500L * ioAttempt)
                                                continue
                                            }
                                            cancelAllActiveCalls()
                                            throw hse
                                        } catch (ioe: IOException) {
                                            coroutineContext.ensureActive()
                                            if (call.isCanceled()) {
                                                throw CancellationException("Petición paralela cancelada", ioe)
                                            }
                                            if (chunkBytesAdded > 0L) {
                                                downloadedBytes.addAndGet(-chunkBytesAdded)
                                            }
                                            if (isNoSpaceError(ioe)) {
                                                cancelAllActiveCalls()
                                                throw ioe
                                            }
                                            if (ioAttempt < MAX_CHUNK_RETRIES) {
                                                ioAttempt++
                                                delay(400L * ioAttempt)
                                                continue
                                            }
                                            cancelAllActiveCalls()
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
                var ioAttempt = 0
                var refreshAttempt = 0
                while (true) {
                    coroutineContext.ensureActive()
                    downloadedBytes.set(0L)
                    val observedGen = refreshGeneration.get()
                    val attemptUrl = currentUrlRef.get()
                    val attemptHeaders = currentHeadersRef.get()
                    val req = buildRequest(attemptUrl, attemptHeaders).build()
                    val call = client.newCall(req)
                    activeCalls.add(call)
                    coroutineContext.ensureActive()
                    try {
                        call.execute().use { resp ->
                            if (resp.code >= 400) {
                                throw HttpStatusException(resp.code, attemptUrl)
                            }
                            if (resp.code != 200) {
                                throw HttpStatusException(resp.code, attemptUrl, "HTTP inesperado (${resp.code}) en descarga directa")
                            }
                            val ct = resp.header("Content-Type")?.lowercase().orEmpty()
                            if (ct.contains("text/html")) {
                                throw IOException("La respuesta recibida es HTML, no un archivo multimedia")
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
                            if (totalBytes > 0L && downloadedBytes.get() != totalBytes) {
                                throw IOException(
                                    "Descarga single-stream truncada: esperados $totalBytes B, recibidos ${downloadedBytes.get()} B"
                                )
                            }
                        }
                        break
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (hse: HttpStatusException) {
                        val canRefresh = (hse.statusCode == 403 || hse.statusCode == 410) &&
                            refreshAttempt < MAX_URL_REFRESHES &&
                            tryRefreshExpiredUrl(attemptUrl, observedGen)
                        if (canRefresh) {
                            refreshAttempt++
                            continue
                        }
                        if (hse.statusCode in RETRYABLE_HTTP_STATUS_CODES && ioAttempt < MAX_CHUNK_RETRIES) {
                            ioAttempt++
                            delay(500L * ioAttempt)
                            continue
                        }
                        throw hse
                    } catch (ioe: IOException) {
                        coroutineContext.ensureActive()
                        if (call.isCanceled()) {
                            throw CancellationException("Descarga cancelada", ioe)
                        }
                        if (isNoSpaceError(ioe)) {
                            throw ioe
                        }
                        if (ioAttempt < MAX_CHUNK_RETRIES) {
                            ioAttempt++
                            delay(400L * ioAttempt)
                            continue
                        }
                        throw ioe
                    } finally {
                        activeCalls.remove(call)
                    }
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
                    resp.code == 200 -> {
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
        } catch (ioe: IOException) {
            if (headCall.isCanceled()) throw ioe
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
                } else if (resp.code == 200) {
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
                    ProbeResult(contentLength = contentLength, acceptRanges = false)
                } else {
                    throw HttpStatusException(resp.code, url, "HTTP inesperado (${resp.code}) al sondear $url")
                }
            }
        } finally {
            activeCalls.remove(rangeCall)
        }
    }

    private fun normalizeHeaders(headers: Map<String, String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        headers.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                val safeKey = SafeHttpUrlValidator.sanitizeHeaderValue(key)
                val safeValue = SafeHttpUrlValidator.sanitizeHeaderValue(value)
                if (safeKey.isNotEmpty() && safeValue.isNotEmpty()) {
                    result[safeKey] = safeValue
                }
            }
        }
        // Forzar identity explícito para impedir que OkHttp BridgeInterceptor inyecte gzip
        result["Accept-Encoding"] = "identity"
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

    internal fun safeDelete(file: File) {
        try {
            if (file.exists()) file.delete()
        } catch (_: Exception) {}
    }

    private fun isNoSpaceError(error: IOException): Boolean {
        var current: Throwable? = error
        while (current != null) {
            val msg = current.message
            if (msg != null && (msg.contains("ENOSPC", ignoreCase = true) ||
                    msg.contains("No space left", ignoreCase = true))
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
