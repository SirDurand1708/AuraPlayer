package com.amurayada.music.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileUtils
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.amurayada.music.utils.AuraLogger
import com.amurayada.music.utils.LocalCrashLogger
import com.amurayada.music.utils.StorageHelper
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Exportador dedicado de archivos descargados hacia SAF (`DocumentFile`),
 * `MediaStore` (Android 10+) o almacenamiento legado (`StorageHelper`).
 * En Android 10+ soporta destinos `IS_PENDING = 1` con [ParcelFileDescriptor]
 * para muxing directo zero-copy y copia acelerada a nivel de kernel con [FileUtils.copy].
 */
internal object MediaExportHelper {

    internal data class PendingMediaStoreTarget(
        val uri: Uri,
        val pfd: ParcelFileDescriptor
    )

    internal fun isDefaultMediaStoreVideoMode(appContext: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val settingsPrefs = appContext.getSharedPreferences("music_settings", Context.MODE_PRIVATE)
        val downloadMode = settingsPrefs.getString("download_path_mode", "default")
        val customUriString = settingsPrefs.getString("download_path_uri", null)
        return !(downloadMode == "custom" && !customUriString.isNullOrBlank())
    }

    internal fun openPendingVideoTarget(
        appContext: Context,
        publicFolderName: String,
        displayName: String,
        mimeType: String
    ): PendingMediaStoreTarget? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$publicFolderName")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val insertedUri = try {
            appContext.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) {
            AuraLogger.w("MediaExportHelper", "openPendingVideoTarget insert failed: ${e.message}")
            null
        } ?: return null

        return try {
            val pfd = appContext.contentResolver.openFileDescriptor(insertedUri, "rw")
                ?: throw IOException("No se pudo abrir FileDescriptor en MediaStore")
            PendingMediaStoreTarget(uri = insertedUri, pfd = pfd)
        } catch (e: Exception) {
            abortPendingTarget(appContext, insertedUri)
            AuraLogger.w("MediaExportHelper", "openPendingVideoTarget openFileDescriptor failed: ${e.message}")
            null
        }
    }

    internal fun finalizePendingTarget(appContext: Context, uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val completeValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return appContext.contentResolver.update(uri, completeValues, null, null) > 0
    }

    internal fun abortPendingTarget(appContext: Context, uri: Uri) {
        try {
            appContext.contentResolver.delete(uri, null, null)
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

    private fun copyStreamFast(input: InputStream, output: OutputStream) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                FileUtils.copy(input, output)
                return
            } catch (e: IOException) {
                if (isNoSpaceError(e)) throw e
                AuraLogger.w("MediaExportHelper", "FileUtils.copy failed, falling back to buffered copy: ${e.message}")
            }
        }
        input.copyTo(output, bufferSize = 1_048_576)
    }

    fun exportToStorage(
        appContext: Context,
        publicFolderName: String,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isAudio: Boolean
    ): Triple<String, File?, Long> {
        val fileLength = sourceFile.length()

        val settingsPrefs = appContext.getSharedPreferences("music_settings", Context.MODE_PRIVATE)
        val downloadMode = settingsPrefs.getString("download_path_mode", "default")
        val customUriString = settingsPrefs.getString("download_path_uri", null)

        if (downloadMode == "custom" && !customUriString.isNullOrBlank()) {
            var targetDoc: DocumentFile? = null
            try {
                val treeUri = Uri.parse(customUriString)
                val treeDoc = DocumentFile.fromTreeUri(appContext, treeUri)
                if (treeDoc != null && treeDoc.canWrite()) {
                    treeDoc.findFile(displayName)?.delete()
                    targetDoc = treeDoc.createFile(mimeType, displayName)
                    if (targetDoc != null) {
                        val out = appContext.contentResolver.openOutputStream(targetDoc.uri)
                            ?: throw IOException("No se pudo abrir flujo SAF")
                        out.use { stream ->
                            sourceFile.inputStream().use { input ->
                                copyStreamFast(input, stream)
                            }
                        }
                        return Triple(targetDoc.uri.toString(), null, fileLength)
                    }
                }
            } catch (ce: CancellationException) {
                try { targetDoc?.delete() } catch (_: Exception) {}
                throw ce
            } catch (e: Exception) {
                try { targetDoc?.delete() } catch (_: Exception) {}
                AuraLogger.w("MediaExportHelper", "Custom DocumentFile export failed, using MediaStore: ${e.message}")
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val collectionUri = if (isAudio) {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                }
                val relativePath = if (isAudio) {
                    "${Environment.DIRECTORY_MUSIC}/$publicFolderName"
                } else {
                    "${Environment.DIRECTORY_MOVIES}/$publicFolderName"
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val insertedUri = appContext.contentResolver.insert(collectionUri, values)
                if (insertedUri != null) {
                    try {
                        val out = appContext.contentResolver.openOutputStream(insertedUri)
                            ?: throw IOException("No se pudo abrir flujo MediaStore")
                        out.use { stream ->
                            sourceFile.inputStream().use { input ->
                                copyStreamFast(input, stream)
                            }
                        }
                        val updated = finalizePendingTarget(appContext, insertedUri)
                        if (!updated) {
                            throw IOException("MediaStore no actualizó IS_PENDING=0 para $insertedUri")
                        }
                        return Triple(insertedUri.toString(), null, fileLength)
                    } catch (ce: CancellationException) {
                        abortPendingTarget(appContext, insertedUri)
                        throw ce
                    } catch (e: Exception) {
                        abortPendingTarget(appContext, insertedUri)
                        throw e
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AuraLogger.w("MediaExportHelper", "MediaStore export failed, falling back to StorageHelper: ${e.message}")
                LocalCrashLogger.logError("DownloadEngine", "MediaStore export failed", e)
            }
        }

        val savedFile = StorageHelper.saveMediaFile(
            context = appContext,
            sourceFile = sourceFile,
            displayName = displayName,
            isAudio = isAudio,
            mimeType = mimeType
        )
        return Triple(savedFile.absolutePath, savedFile, savedFile.length())
    }
}
