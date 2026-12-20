package com.amurayada.music.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.amurayada.music.data.model.Song
import com.amurayada.music.utils.AuraLogger
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Utilidades de conversión de [Song] -> [MediaItem] y descarga acotada de carátulas
 * extraídas de [MusicPlaybackService].
 */
internal object PlaybackServiceMediaHelper {

    fun downloadBitmap(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                doInput = true
                connect()
            }
            val bytes = connection.inputStream.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 512 || bounds.outHeight / sampleSize > 512) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: Exception) {
            AuraLogger.w("MusicPlaybackService", "No se pudo descargar carátula remota", e)
            null
        } finally {
            try { connection?.disconnect() } catch (_: Exception) {}
        }
    }

    fun createMediaItemFromSong(song: Song): MediaItem {
        AuraLogger.d("MusicPlaybackService", "Creating MediaItem for: ${song.title} (ID: ${song.id})")

        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(song.albumArtUri)
            .build()

        val parsedUri = if (
            song.path.startsWith("content://") ||
            song.path.startsWith("http://") ||
            song.path.startsWith("https://") ||
            song.path.startsWith("file://")
        ) {
            Uri.parse(song.path)
        } else {
            Uri.fromFile(File(song.path))
        }

        val requestMetadata = MediaItem.RequestMetadata.Builder()
            .setMediaUri(parsedUri)
            .build()

        return MediaItem.Builder()
            .setUri(parsedUri)
            .setMediaMetadata(metadata)
            .setRequestMetadata(requestMetadata)
            .setMediaId(song.id.toString())
            .build()
    }
}
