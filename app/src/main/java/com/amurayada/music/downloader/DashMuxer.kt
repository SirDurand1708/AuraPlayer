package com.amurayada.music.downloader

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import androidx.annotation.RequiresApi
import com.amurayada.music.utils.AuraLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * Une pistas DASH de video y audio mediante *stream-copy* sin recodificar:
 * 1. Vía rápida nativa con [MediaMuxer] entrelazado por timestamp (a archivo o directo a [FileDescriptor] zero-copy).
 * 2. Respaldo con `libffmpeg.so -c copy` si el códec o los timestamps no son compatibles con [MediaMuxer].
 */
internal object DashMuxer {

    private const val TAG = "DashMuxer"
    private const val DEFAULT_SAMPLE_BUFFER_BYTES = 2 * 1024 * 1024
    private const val MAX_SAMPLE_BUFFER_BYTES = 8 * 1024 * 1024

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

    internal fun canMuxNatively(videoFile: File, audioFile: File): Boolean {
        if (!videoFile.exists() || videoFile.length() <= 0L) return false
        if (!audioFile.exists() || audioFile.length() <= 0L) return false

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIndex = findTrackIndex(videoExtractor, "video/") ?: return false
            val audioTrackIndex = findTrackIndex(audioExtractor, "audio/") ?: return false

            val videoMime = videoExtractor.getTrackFormat(videoTrackIndex).getString(MediaFormat.KEY_MIME)
            val audioMime = audioExtractor.getTrackFormat(audioTrackIndex).getString(MediaFormat.KEY_MIME)

            isNativeMuxerVideoMimeSupported(videoMime) && isNativeMuxerAudioMimeSupported(audioMime)
        } catch (e: Exception) {
            AuraLogger.w(TAG, "canMuxNatively probe failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            try { videoExtractor.release() } catch (_: Exception) {}
            try { audioExtractor.release() } catch (_: Exception) {}
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun muxToFileDescriptor(
        videoFile: File,
        audioFile: File,
        outputFd: FileDescriptor
    ): Boolean = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() <= 0L) return@withContext false
        if (!audioFile.exists() || audioFile.length() <= 0L) return@withContext false

        tryMuxWithMediaMuxerInternal(videoFile, audioFile) {
            MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }
    }

    suspend fun mux(
        appContext: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        skipNativeMuxer: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() <= 0L) return@withContext false
        if (!audioFile.exists() || audioFile.length() <= 0L) return@withContext false

        outputFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        FastParallelDownloader.safeDelete(outputFile)

        try {
            // 1. Camino ultrarrápido nativo: Android MediaMuxer entrelazado (stream-copy sin subproceso)
            if (!skipNativeMuxer) {
                val nativeSuccess = tryMuxWithMediaMuxer(videoFile, audioFile, outputFile)
                if (nativeSuccess && outputFile.exists() && outputFile.length() > 0L) {
                    return@withContext true
                }
                FastParallelDownloader.safeDelete(outputFile)
            }
            coroutineContext.ensureActive()

            // 2. Respaldo sin recodificar: libffmpeg.so -c copy
            val ffmpegSuccess = tryMuxWithFfmpegCopy(appContext, videoFile, audioFile, outputFile)
            if (ffmpegSuccess && outputFile.exists() && outputFile.length() > 0L) {
                return@withContext true
            }

            FastParallelDownloader.safeDelete(outputFile)
            false
        } catch (ce: CancellationException) {
            FastParallelDownloader.safeDelete(outputFile)
            throw ce
        }
    }

    private suspend fun tryMuxWithMediaMuxer(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean = tryMuxWithMediaMuxerInternal(videoFile, audioFile) {
        MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private suspend fun tryMuxWithMediaMuxerInternal(
        videoFile: File,
        audioFile: File,
        createMuxer: () -> MediaMuxer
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
                AuraLogger.i(TAG, "Skipping native MediaMuxer for mimes: video=$videoMime audio=$audioMime")
                return false
            }

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            muxer = createMuxer()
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
            AuraLogger.w(TAG, "MediaMuxer failed: ${e.javaClass.simpleName}: ${e.message}")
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
     * No altera/clampa PTS de B-frames para evitar tirones o desincronización A/V.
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

    private suspend fun tryMuxWithFfmpegCopy(
        appContext: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean {
        val ffmpegBin = File(appContext.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpegBin.exists()) {
            AuraLogger.w(TAG, "libffmpeg.so not found in nativeLibraryDir")
            return false
        }

        // Sin -movflags +faststart para evitar una segunda pasada completa sobre videos de varios GB.
        val cmd = listOf(
            ffmpegBin.absolutePath,
            "-y",
            "-loglevel", "error",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-map", "0:v:0",
            "-map", "1:a:0",
            "-c", "copy",
            outputFile.absolutePath
        )

        val processRef = AtomicReference<Process?>(null)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                try { processRef.get()?.destroyForcibly() } catch (_: Exception) {}
            }
        }
        return try {
            coroutineContext.ensureActive()
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            val env = pb.environment()
            val ffmpegLibDir = File(appContext.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            if (ffmpegLibDir.exists()) {
                val existing = env["LD_LIBRARY_PATH"].orEmpty()
                env["LD_LIBRARY_PATH"] = if (existing.isBlank()) {
                    ffmpegLibDir.absolutePath
                } else {
                    "${ffmpegLibDir.absolutePath}:$existing"
                }
            }
            val started = pb.start()
            processRef.set(started)
            coroutineContext.ensureActive()
            val outputTail = StringBuilder()
            started.inputStream.bufferedReader().use { reader ->
                val lineBuf = CharArray(512)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = reader.read(lineBuf)
                    if (n == -1) break
                    if (outputTail.length < 1024) {
                        outputTail.append(lineBuf, 0, minOf(n, 1024 - outputTail.length))
                    }
                }
            }
            val exitCode = started.waitFor()
            if (exitCode != 0) {
                AuraLogger.w(TAG, "FFmpeg copy exited with $exitCode: $outputTail")
                false
            } else {
                true
            }
        } catch (ce: CancellationException) {
            try { processRef.get()?.destroyForcibly() } catch (_: Exception) {}
            throw ce
        } catch (e: Exception) {
            AuraLogger.w(TAG, "FFmpeg copy failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        } finally {
            cancelHandle?.dispose()
            try { processRef.get()?.destroy() } catch (_: Exception) {}
        }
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
