package com.amurayada.music.service

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import com.amurayada.music.data.database.DownloadDatabase
import com.amurayada.music.data.repository.MediaRepository
import com.amurayada.music.utils.AuraLogger

/**
 * Recuperación de URIs rotas (SAF / rutas absolutas tras reinicio) y auto-limpieza
 * de descargas fantasma extraída de [MusicPlaybackService].
 */
internal object PlaybackSessionRecovery {

    suspend fun repairMediaItemIfBroken(context: Context, mediaItem: MediaItem?): MediaItem? {
        if (mediaItem == null) return null
        val uri = mediaItem.localConfiguration?.uri ?: return mediaItem
        val path = uri.toString()

        val isSaf = path.startsWith("content://com.android.externalstorage.documents")
        val isAbsolute = !path.startsWith("content://") &&
            !path.startsWith("http://") &&
            !path.startsWith("https://")

        if (isSaf || isAbsolute) {
            val title = mediaItem.mediaMetadata.title?.toString() ?: ""
            val artist = mediaItem.mediaMetadata.artist?.toString() ?: ""

            var filename: String? = null
            if (isSaf) {
                try {
                    val decodedPath = Uri.decode(path)
                    filename = decodedPath.substringAfterLast("/").takeIf { it.isNotEmpty() }
                } catch (_: Exception) {
                    AuraLogger.w("PlaybackSessionRecovery", "Fallo al extraer nombre de archivo de URI SAF: $path")
                }
            }

            if (title.isNotEmpty() || filename != null) {
                try {
                    AuraLogger.d("PlaybackSessionRecovery", "Intentando reparar URI rota (Título: $title, Archivo: $filename)")
                    val mediaRepository = MediaRepository(context)
                    var newUri: Uri? = null

                    if (filename != null) {
                        newUri = mediaRepository.findSongUriInMediaStoreByFilename(filename)
                    }
                    if (newUri == null && title.isNotEmpty()) {
                        newUri = mediaRepository.findSongUriInMediaStore(title, artist)
                    }

                    if (newUri != null && newUri != uri) {
                        return mediaItem.buildUpon().setUri(newUri).build()
                    } else if (newUri == null) {
                        AuraLogger.w("PlaybackSessionRecovery", "Reparación fallida para '$title' ($filename)")
                        val songIdString = mediaItem.mediaId
                        if (songIdString.isNotEmpty() && songIdString.all { it.isDigit() }) {
                            try {
                                val songId = songIdString.toLong()
                                AuraLogger.i("PlaybackSessionRecovery", "Auto-limpiando descarga fantasma: $title (ID: $songId)")
                                DownloadDatabase.getDatabase(context).downloadDao().deleteDownloadById(songId)
                            } catch (e: Exception) {
                                AuraLogger.e("PlaybackSessionRecovery", "Fallo al auto-limpiar descarga fantasma", e)
                            }
                        }
                    }
                } catch (e: Exception) {
                    AuraLogger.e("PlaybackSessionRecovery", "Error durante reparación de URI", e)
                }
            }
        }
        return mediaItem
    }
}
