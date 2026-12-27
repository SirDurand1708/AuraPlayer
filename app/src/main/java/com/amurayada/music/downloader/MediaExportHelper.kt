package com.amurayada.music.downloader

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.FileUtils
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.amurayada.music.utils.AuraLogger
import com.amurayada.music.utils.LocalCrashLogger
import com.amurayada.music.utils.StorageHelper
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Exportador dedicado de archivos descargados hacia SAF (`DocumentFile`),
 * `MediaStore` (Android 10+) o almacenamiento legado (`StorageHelper`).
 * Usa copia acelerada a nivel de kernel con [FileUtils.copy] en Android 10+
 * y, si falla por peculiaridad OEM/SAF, reabre el origen y recrea/trunca el destino
 * antes de copiar con buffer de 1 MiB (cero riesgo de corrupción por streams avanzados).
 */
internal object MediaExportHelper {

    private fun finalizePendingTarget(appContext: Context, uri: Uri): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val completeValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return appContext.contentResolver.update(uri, completeValues, null, null) > 0
    }

    private fun abortPendingTarget(appContext: Context, uri: Uri) {
        try {
            appContext.contentResolver.delete(uri, null, null)
        } catch (_: Exception) {}
    }

    private fun isNoSpaceError(error: Throwable): Boolean {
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

    /**
     * Copia [sourceFile] usando [FileUtils.copy] (API 29+) en un flujo fresco; si falla por
     * un error no-`ENOSPC`, cierra todo, invoca [openTruncatedOutput] para obtener un destino limpio
     * desde el byte 0 y reintenta con buffer de 1 MiB desde [sourceFile] recién abierto.
     */
    private fun copyFileFreshWithFallback(
        sourceFile: File,
        openOutput: () -> OutputStream,
        openTruncatedOutput: () -> OutputStream
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                openOutput().use { out ->
                    sourceFile.inputStream().use { input ->
                        FileUtils.copy(input, out)
                    }
                }
                return
            } catch (e: IOException) {
                if (isNoSpaceError(e)) throw e
                AuraLogger.w("MediaExportHelper", "FileUtils.copy failed, retrying clean buffered copy: ${e.message}")
            }
        }
        openTruncatedOutput().use { out ->
            sourceFile.inputStream().use { input ->
                input.copyTo(out, bufferSize = 1_048_576)
            }
        }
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
                        val activeDoc = targetDoc
                        copyFileFreshWithFallback(
                            sourceFile = sourceFile,
                            openOutput = {
                                appContext.contentResolver.openOutputStream(activeDoc.uri, "wt")
                                    ?: throw IOException("No se pudo abrir flujo SAF")
                            },
                            openTruncatedOutput = {
                                appContext.contentResolver.openOutputStream(activeDoc.uri, "wt")
                                    ?: throw IOException("No se pudo reabrir flujo SAF truncado")
                            }
                        )
                        return Triple(activeDoc.uri.toString(), null, fileLength)
                    }
                }
            } catch (ce: CancellationException) {
                try { targetDoc?.delete() } catch (_: Exception) {}
                throw ce
            } catch (e: Exception) {
                try { targetDoc?.delete() } catch (_: Exception) {}
                if (isNoSpaceError(e)) throw e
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
                        copyFileFreshWithFallback(
                            sourceFile = sourceFile,
                            openOutput = {
                                appContext.contentResolver.openOutputStream(insertedUri, "wt")
                                    ?: throw IOException("No se pudo abrir flujo MediaStore")
                            },
                            openTruncatedOutput = {
                                appContext.contentResolver.openOutputStream(insertedUri, "wt")
                                    ?: throw IOException("No se pudo reabrir flujo MediaStore truncado")
                            }
                        )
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
                if (isNoSpaceError(e)) throw e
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
