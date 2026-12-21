package com.amurayada.music.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.amurayada.music.utils.AuraLogger
import com.amurayada.music.utils.LocalCrashLogger
import com.amurayada.music.utils.StorageHelper
import java.io.File
import java.io.IOException

/**
 * Exportador dedicado de archivos descargados hacia SAF (`DocumentFile`),
 * `MediaStore` (Android 10+) o almacenamiento legado (`StorageHelper`).
 */
internal object MediaExportHelper {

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
            try {
                val treeUri = Uri.parse(customUriString)
                val treeDoc = DocumentFile.fromTreeUri(appContext, treeUri)
                if (treeDoc != null && treeDoc.canWrite()) {
                    treeDoc.findFile(displayName)?.delete()
                    val targetDoc = treeDoc.createFile(mimeType, displayName)
                    if (targetDoc != null) {
                        val out = appContext.contentResolver.openOutputStream(targetDoc.uri)
                            ?: throw IOException("No se pudo abrir flujo SAF")
                        out.use { stream ->
                            sourceFile.inputStream().use { input ->
                                input.copyTo(stream, bufferSize = 262_144)
                            }
                        }
                        return Triple(targetDoc.uri.toString(), null, fileLength)
                    }
                }
            } catch (e: Exception) {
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
                                input.copyTo(stream, bufferSize = 262_144)
                            }
                        }
                        val completeValues = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        appContext.contentResolver.update(insertedUri, completeValues, null, null)
                        return Triple(insertedUri.toString(), null, fileLength)
                    } catch (e: Exception) {
                        try { appContext.contentResolver.delete(insertedUri, null, null) } catch (_: Exception) {}
                        throw e
                    }
                }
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
