package com.amurayada.music.ui.utils

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import com.amurayada.music.data.model.Song
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.File

data class SongArtModel(
    val songId: Long,
    val path: String,
    val fallbackUri: Uri?,
    val versionKey: Long = 0L
)

fun toArtModel(song: Song): Any? {
    val isLocalFile = song.path.isNotBlank() &&
        !song.path.startsWith("http://", ignoreCase = true) &&
        !song.path.startsWith("https://", ignoreCase = true)
    return if (isLocalFile && (song.id > 0L || song.path.startsWith("/"))) {
        val artHash = song.albumArtUri?.toString()?.hashCode()?.toLong() ?: 0L
        SongArtModel(
            songId = song.id,
            path = song.path,
            fallbackUri = song.albumArtUri,
            versionKey = song.dateAdded xor song.fileSize xor artHash
        )
    } else {
        song.albumArtUri
    }
}

class SongArtKeyer : Keyer<SongArtModel> {
    override fun key(data: SongArtModel, options: Options): String {
        val w = options.size.width.pxOrElse { 0 }
        val h = options.size.height.pxOrElse { 0 }
        val fallbackHash = data.fallbackUri?.toString()?.hashCode() ?: 0
        return "song_art_${data.songId}_${data.path.hashCode()}_${data.versionKey}_${fallbackHash}_${w}x${h}"
    }
}

class SongArtFetcher(
    private val context: Context,
    private val data: SongArtModel,
    private val options: Options
) : Fetcher {

    companion object {
        // Limita extracciones nativas simultáneas durante scroll rápido
        private val artSemaphore = Semaphore(3)

        private val safeHttpClient: okhttp3.OkHttpClient by lazy {
            okhttp3.OkHttpClient.Builder()
                .dns(com.amurayada.music.utils.SafeHttpUrlValidator.safeDns)
                .followRedirects(false)
                .followSslRedirects(false)
                .addInterceptor(com.amurayada.music.utils.SafeHttpUrlValidator.safeRedirectInterceptor())
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        }
    }

    override suspend fun fetch(): FetchResult? {
        // Priorizar siempre la portada personalizada guardada en /song_covers/ sobre la carátula incrustada
        val fallback = data.fallbackUri
        val coversDirCanonical = try {
            File(context.filesDir, "song_covers").canonicalPath + File.separator
        } catch (_: Exception) {
            ""
        }
        val customCoverFile = if (fallback != null && fallback.scheme.equals("file", ignoreCase = true) && coversDirCanonical.isNotEmpty()) {
            fallback.path?.let { rawPath ->
                try {
                    val f = File(rawPath).canonicalFile
                    if (f.path.startsWith(coversDirCanonical) && f.isFile) f else null
                } catch (_: Exception) {
                    null
                }
            }
        } else null
        if (customCoverFile != null) {
            try {
                val customBytes = customCoverFile
                    .takeIf { it.length() in 1L..com.amurayada.music.utils.SafeHttpUrlValidator.DEFAULT_MAX_COVER_BYTES }
                    ?.readBytes()
                if (customBytes != null && customBytes.isNotEmpty()) {
                    val downsampled = downsampleIfNeeded(customBytes)
                    return SourceFetchResult(
                        source = ImageSource(Buffer().write(downsampled), options.fileSystem),
                        mimeType = "image/jpeg",
                        dataSource = DataSource.DISK
                    )
                }
            } catch (_: Exception) {}
        }

        val embedded = artSemaphore.withPermit {
            extractEmbeddedArt()
        }
        if (embedded != null && embedded.isNotEmpty()) {
            val downsampled = downsampleIfNeeded(embedded)
            return SourceFetchResult(
                source = ImageSource(Buffer().write(downsampled), options.fileSystem),
                mimeType = "image/jpeg",
                dataSource = DataSource.DISK
            )
        }

        if (fallback == null) return null
        return try {
            val scheme = fallback.scheme?.lowercase()
            val (bytes, sourceType) = if (scheme == "http" || scheme == "https") {
                val urlStr = fallback.toString()
                if (!com.amurayada.music.utils.SafeHttpUrlValidator.isSafeHttpUrl(urlStr)) {
                    return null
                }
                val req = okhttp3.Request.Builder().url(urlStr).build()
                val downloaded = safeHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (contentType.isNotEmpty() && !contentType.startsWith("image/")) return@use null
                    com.amurayada.music.utils.SafeHttpUrlValidator.readBoundedBytes(
                        resp.body,
                        com.amurayada.music.utils.SafeHttpUrlValidator.DEFAULT_MAX_COVER_BYTES
                    )
                }
                downloaded to DataSource.NETWORK
            } else {
                val localBytes = context.contentResolver.openInputStream(fallback)?.use { input ->
                    val maxBytes = com.amurayada.music.utils.SafeHttpUrlValidator.DEFAULT_MAX_COVER_BYTES
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > maxBytes) return null
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                }
                localBytes to DataSource.DISK
            }
            if (bytes != null && bytes.isNotEmpty()) {
                val downsampled = downsampleIfNeeded(bytes)
                SourceFetchResult(
                    source = ImageSource(Buffer().write(downsampled), options.fileSystem),
                    mimeType = if (sourceType == DataSource.NETWORK) "image/jpeg" else (context.contentResolver.getType(fallback) ?: "image/jpeg"),
                    dataSource = sourceType
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downsampleIfNeeded(rawBytes: ByteArray): ByteArray {
        val targetW = options.size.width.pxOrElse { 512 }.coerceIn(64, 1024)
        val targetH = options.size.height.pxOrElse { 512 }.coerceIn(64, 1024)
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0 || (srcW <= targetW * 2 && srcH <= targetH * 2)) {
                return rawBytes
            }
            var sampleSize = 1
            while ((srcW / (sampleSize * 2)) >= targetW && (srcH / (sampleSize * 2)) >= targetH) {
                sampleSize *= 2
            }
            if (sampleSize <= 1) return rawBytes
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return rawBytes
            try {
                ByteArrayOutputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    out.toByteArray()
                }
            } finally {
                bmp.recycle()
            }
        } catch (_: Exception) {
            rawBytes
        }
    }

    private fun extractEmbeddedArt(): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            val file = if (!data.path.startsWith("content://")) File(data.path) else null
            when {
                data.path.startsWith("content://") -> {
                    retriever.setDataSource(context, Uri.parse(data.path))
                }
                file != null && file.exists() && file.canRead() -> {
                    retriever.setDataSource(file.absolutePath)
                }
                data.songId > 0L -> {
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        data.songId
                    )
                    retriever.setDataSource(context, contentUri)
                }
                else -> return null
            }
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }

    class Factory(private val context: Context) : Fetcher.Factory<SongArtModel> {
        override fun create(data: SongArtModel, options: Options, imageLoader: ImageLoader): Fetcher {
            return SongArtFetcher(context.applicationContext, data, options)
        }
    }
}
