package com.amurayada.music.downloader

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.amurayada.music.utils.AuraLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * Une pistas DASH de video y audio mediante *stream-copy* sin recodificar sobre `cacheDir` (`ext4`/`f2fs`):
 * 1. Motor principal en C nativo: `libffmpeg.so -c copy` con progreso en vivo (`-progress pipe:1`),
 *    evitando la penalización de ~960k llamadas JNI + FUSE de `MediaStore`.
 * 2. Respaldo nativo con [MediaMuxer] entrelazado en `cacheDir` si `libffmpeg.so` no está disponible o falla.
 */
internal object DashMuxer {

    private const val TAG = "DashMuxer"
    private const val DEFAULT_SAMPLE_BUFFER_BYTES = 2 * 1024 * 1024
    private const val MAX_SAMPLE_BUFFER_BYTES = 8 * 1024 * 1024
    private const val PROGRESS_THROTTLE_MS = 200L

    private val PROGRESS_KEY_PREFIXES = listOf(
        "frame=", "fps=", "stream_", "bitrate=", "total_size=",
        "out_time_us=", "out_time_ms=", "out_time=",
        "dup_frames=", "drop_frames=", "speed=", "progress="
    )

    internal fun parseFfmpegProgressFraction(line: String, totalDurationMs: Long): Float? {
        val trimmed = line.trim()
        if (trimmed == "progress=end") return 1f
        if (totalDurationMs <= 0L) return null
        val timeUs = when {
            trimmed.startsWith("out_time_us=") -> trimmed.removePrefix("out_time_us=").toLongOrNull()
            // Peculiaridad conocida de FFmpeg -progress: out_time_ms realmente reporta microsegundos (µs).
            trimmed.startsWith("out_time_ms=") -> trimmed.removePrefix("out_time_ms=").toLongOrNull()
            else -> null
        } ?: return null
        if (timeUs < 0L) return null
        val totalUs = totalDurationMs * 1000L
        return (timeUs.toDouble() / totalUs.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }

    private fun isProgressLine(line: String): Boolean {
        val trimmed = line.trim()
        return PROGRESS_KEY_PREFIXES.any { trimmed.startsWith(it) }
    }

    private fun destroyProcessCompat(process: Process?) {
        if (process == null) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                process.destroyForcibly()
            } else {
                process.destroy()
            }
        } catch (_: Exception) {}
    }

    internal fun isNativeMuxerVideoMimeSupported(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        return when (mime.lowercase()) {
            MediaFormat.MIMETYPE_VIDEO_AVC,
            MediaFormat.MIMETYPE_VIDEO_MPEG4 -> true
            MediaFormat.MIMETYPE_VIDEO_HEVC -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                mime.equals("video/av01", ignoreCase = true)
        }
    }

    internal fun isNativeMuxerAudioMimeSupported(mime: String?): Boolean {
        if (mime.isNullOrBlank()) return false
        return mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true)
    }

    suspend fun mux(
        appContext: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        totalDurationMs: Long = 0L,
        onProgress: (Float) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() <= 0L) return@withContext false
        if (!audioFile.exists() || audioFile.length() <= 0L) return@withContext false

        outputFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        FastParallelDownloader.safeDelete(outputFile)

        try {
            // 1. Motor principal ultrarrápido en C nativo sobre cacheDir (sin FUSE ni JNI por muestra)
            val ffmpegSuccess = tryMuxWithFfmpegCopy(
                appContext = appContext,
                videoFile = videoFile,
                audioFile = audioFile,
                outputFile = outputFile,
                totalDurationMs = totalDurationMs,
                onProgress = onProgress
            )
            if (ffmpegSuccess && outputFile.exists() && outputFile.length() > 0L) {
                return@withContext true
            }

            FastParallelDownloader.safeDelete(outputFile)
            coroutineContext.ensureActive()

            // Resetear porcentaje congelado de FFmpeg antes de entrar al respaldo MediaMuxer.
            onProgress(0f)

            // 2. Respaldo nativo con MediaMuxer entrelazado en cacheDir (nunca sobre FUSE)
            val nativeSuccess = tryMuxWithMediaMuxer(videoFile, audioFile, outputFile)
            if (nativeSuccess && outputFile.exists() && outputFile.length() > 0L) {
                return@withContext true
            }

            FastParallelDownloader.safeDelete(outputFile)
            false
        } catch (ce: CancellationException) {
            FastParallelDownloader.safeDelete(outputFile)
            throw ce
        }
    }

    private suspend fun tryMuxWithFfmpegCopy(
        appContext: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        totalDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val ffmpegBin = File(appContext.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBin.exists()) {
            AuraLogger.w(TAG, "libffmpeg.so not found in nativeLibraryDir")
            return false
        }

        // -nostdin evita bloqueos interactivos; -protocol_whitelist file restringe acceso a archivos locales;
        // sin -movflags +faststart para evitar una segunda pasada completa sobre videos de varios GB.
        val cmd = listOf(
            ffmpegBin.absolutePath,
            "-y",
            "-nostdin",
            "-hide_banner",
            "-nostats",
            "-loglevel", "error",
            "-progress", "pipe:1",
            "-protocol_whitelist", "file",
            "-i", videoFile.absolutePath,
            "-protocol_whitelist", "file",
            "-i", audioFile.absolutePath,
            "-map", "0:v:0",
            "-map", "1:a:0",
            "-c", "copy",
            "-max_muxing_queue_size", "4096",
            outputFile.absolutePath
        )

        val processRef = AtomicReference<Process?>(null)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                destroyProcessCompat(processRef.get())
            }
        }
        return try {
            coroutineContext.ensureActive()
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            val env = pb.environment()
            val packagesRoot = File(appContext.noBackupFilesDir, "youtubedl-android/packages")
            val libDirs = listOf("ffmpeg/usr/lib", "python/usr/lib", "aria2c/usr/lib")
                .map { File(packagesRoot, it) }
                .filter { it.isDirectory }
                .map { it.absolutePath }
            if (libDirs.isNotEmpty()) {
                val existing = env["LD_LIBRARY_PATH"].orEmpty()
                val joined = libDirs.joinToString(":")
                env["LD_LIBRARY_PATH"] = if (existing.isBlank()) joined else "$joined:$existing"
            } else {
                AuraLogger.w(TAG, "No youtubedl-android lib directories found under ${packagesRoot.absolutePath}")
            }
            val started = pb.start()
            processRef.set(started)
            try { started.outputStream.close() } catch (_: Exception) {}
            coroutineContext.ensureActive()

            val errorTail = StringBuilder()
            val errorLock = Any()
            val readerThread = Thread({
                try {
                    var lastReportMs = 0L
                    started.inputStream.bufferedReader().use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val fraction = parseFfmpegProgressFraction(line, totalDurationMs)
                            if (fraction != null) {
                                val now = System.currentTimeMillis()
                                if (fraction >= 1f || now - lastReportMs >= PROGRESS_THROTTLE_MS) {
                                    lastReportMs = now
                                    onProgress(fraction)
                                }
                            } else if (!isProgressLine(line) && line.isNotBlank()) {
                                synchronized(errorLock) {
                                    if (errorTail.length < 1024) {
                                        if (errorTail.isNotEmpty()) errorTail.append('\n')
                                        val remaining = 1024 - errorTail.length
                                        errorTail.append(line.take(remaining))
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }, "dash-mux-ffmpeg-reader").apply {
                isDaemon = true
                start()
            }

            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(90L)
            var timedOut = false
            while (true) {
                coroutineContext.ensureActive()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (started.waitFor(250L, TimeUnit.MILLISECONDS)) break
                } else {
                    val alive = try {
                        started.exitValue()
                        false
                    } catch (_: IllegalThreadStateException) {
                        true
                    }
                    if (!alive) break
                    Thread.sleep(250L)
                }
                if (System.nanoTime() >= deadlineNanos) {
                    timedOut = true
                    break
                }
            }
            val exitCode = if (timedOut) {
                AuraLogger.w(TAG, "FFmpeg copy timed out after 90s; terminating")
                destroyProcessCompat(started)
                -1
            } else {
                started.exitValue()
            }
            try { readerThread.join(1000L) } catch (_: Exception) {}
            coroutineContext.ensureActive()
            val errSummary = synchronized(errorLock) { errorTail.toString() }
            if (exitCode != 0) {
                AuraLogger.w(TAG, "FFmpeg copy exited with $exitCode: $errSummary")
                false
            } else {
                true
            }
        } catch (ce: CancellationException) {
            destroyProcessCompat(processRef.get())
            throw ce
        } catch (e: Exception) {
            AuraLogger.w(TAG, "FFmpeg copy failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            cancelHandle?.dispose()
            processRef.get()?.let { proc ->
                try {
                    proc.destroy()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        if (!proc.waitFor(1, TimeUnit.SECONDS)) {
                            proc.destroyForcibly()
                        }
                    }
                } catch (_: Exception) {
                    destroyProcessCompat(proc)
                }
            }
        }
    }

    private suspend fun tryMuxWithMediaMuxer(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIndex = findTrackIndex(videoExtractor, "video/") ?: return false
            val audioTrackIndex = findTrackIndex(audioExtractor, "audio/") ?: return false

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME)
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME)

            if (!isNativeMuxerVideoMimeSupported(videoMime) ||
                !isNativeMuxerAudioMimeSupported(audioMime)
            ) {
                AuraLogger.i(TAG, "Skipping native MediaMuxer fallback for mimes: video=$videoMime audio=$audioMime")
                return false
            }

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION)) }
            }
            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferCapacity = maxOf(
                DEFAULT_SAMPLE_BUFFER_BYTES,
                readMaxInputSize(videoFormat),
                readMaxInputSize(audioFormat)
            ).coerceAtMost(MAX_SAMPLE_BUFFER_BYTES)

            val buffer = ByteBuffer.allocateDirect(bufferCapacity)
            val bufferInfo = MediaCodec.BufferInfo()

            val (videoSamples, audioSamples) = copyInterleavedSamples(
                videoExtractor = videoExtractor,
                audioExtractor = audioExtractor,
                muxer = muxer,
                muxVideoTrack = muxVideoTrack,
                muxAudioTrack = muxAudioTrack,
                buffer = buffer,
                bufferInfo = bufferInfo
            )

            if (videoSamples <= 0L || audioSamples <= 0L) {
                AuraLogger.w(
                    TAG,
                    "MediaMuxer produced empty track (videoSamples=$videoSamples, audioSamples=$audioSamples)"
                )
                return false
            }

            muxer.stop()
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AuraLogger.w(TAG, "MediaMuxer fallback failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            // No invocar muxer.stop() ante cancelación o error: bloquea escribiendo un moov inútil o lanza ISE.
            try {
                muxer?.release()
            } catch (_: Exception) {}
            try {
                videoExtractor.release()
            } catch (_: Exception) {}
            try {
                audioExtractor.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * Entrelaza muestras de video y audio según su `sampleTime` más temprano para generar un MP4
     * bien ordenado para reproducción y búsqueda rápida (seek) en archivos grandes.
     */
    private suspend fun copyInterleavedSamples(
        videoExtractor: MediaExtractor,
        audioExtractor: MediaExtractor,
        muxer: MediaMuxer,
        muxVideoTrack: Int,
        muxAudioTrack: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ): Pair<Long, Long> {
        var videoSamples = 0L
        var audioSamples = 0L
        var totalSamples = 0L
        var videoDone = videoExtractor.sampleTrackIndex < 0
        var audioDone = audioExtractor.sampleTrackIndex < 0

        while (!videoDone || !audioDone) {
            if ((totalSamples and 255L) == 0L) {
                coroutineContext.ensureActive()
            }

            val writeVideo = when {
                videoDone -> false
                audioDone -> true
                else -> videoExtractor.sampleTime <= audioExtractor.sampleTime
            }

            val extractor = if (writeVideo) videoExtractor else audioExtractor
            val muxTrack = if (writeVideo) muxVideoTrack else muxAudioTrack

            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) {
                if (writeVideo) videoDone = true else audioDone = true
                continue
            }

            val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
            val extractorFlags = extractor.sampleFlags
            var codecFlags = 0
            if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = ptsUs
            bufferInfo.flags = codecFlags

            buffer.position(0)
            buffer.limit(sampleSize)
            muxer.writeSampleData(muxTrack, buffer, bufferInfo)
            extractor.advance()

            if (writeVideo) videoSamples++ else audioSamples++
            totalSamples++
        }

        return videoSamples to audioSamples
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix, ignoreCase = true)) {
                return i
            }
        }
        return null
    }

    private fun readMaxInputSize(format: MediaFormat): Int = try {
        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(0)
        } else {
            0
        }
    } catch (_: Exception) {
        0
    }
}
