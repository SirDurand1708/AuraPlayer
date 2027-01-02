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
        openTruncatedOutput: () -> OutputStream,
        isCancelled: () -> Boolean = { false }
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                openOutput().use { out ->
                    sourceFile.inputStream().use { input ->
                        val signal = android.os.CancellationSignal()
                        if (isCancelled()) {
                            signal.cancel()
                            throw CancellationException("Exportación cancelada")
                        }
                        FileUtils.copy(input, out, signal, null) { _ ->
                            if (isCancelled()) signal.cancel()
                        }
                    }
                }
                if (isCancelled()) throw CancellationException("Exportación cancelada")
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (oe: android.os.OperationCanceledException) {
                throw CancellationException("Exportación cancelada", oe)
            } catch (e: IOException) {
                if (isNoSpaceError(e)) throw e
                AuraLogger.w("MediaExportHelper", "FileUtils.copy failed, retrying clean buffered copy: ${e.message}")
            }
        }
        openTruncatedOutput().use { out ->
            sourceFile.inputStream().use { input ->
                val buf = ByteArray(1_048_576)
                while (true) {
                    if (isCancelled()) throw CancellationException("Exportación cancelada")
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
                out.flush()
            }
        }
    }

    fun exportToStorage(
        appContext: Context,
        publicFolderName: String,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isAudio: Boolean,
        isSubtitle: Boolean = false,
        isCancelled: () -> Boolean = { false }
    ): Triple<String, File?, Long> {
        val fileLength = sourceFile.length()
        if (fileLength <= 0L) {
            throw IOException("El archivo de origen está vacío: ${sourceFile.name}")
        }

        val settingsPrefs = appContext.getSharedPreferences("music_settings", Context.MODE_PRIVATE)
        val downloadMode = settingsPrefs.getString("download_path_mode", "default")
        val customUriString = settingsPrefs.getString("download_path_uri", null)

        if (downloadMode == "custom" && !customUriString.isNullOrBlank()) {
            var targetDoc: DocumentFile? = null
            var existingDocToReplace: DocumentFile? = null
            try {
                val treeUri = Uri.parse(customUriString)
                val treeDoc = DocumentFile.fromTreeUri(appContext, treeUri)
                if (treeDoc != null && treeDoc.canWrite()) {
                    // Evitar borrar el archivo previo antes de asegurar la escritura del nuevo
                    existingDocToReplace = treeDoc.findFile(displayName)
                    val tempName = if (existingDocToReplace != null) ".tmp_${System.currentTimeMillis()}_$displayName" else displayName
                    targetDoc = treeDoc.createFile(mimeType, tempName)
                    if (targetDoc != null) {
                        val activeDoc = targetDoc
                        copyFileFreshWithFallback(
                            sourceFile = sourceFile,
                            openOutput = {
                                appContext.contentResolver.openOutputStream(activeDoc.uri, "wt")
                                    ?: appContext.contentResolver.openOutputStream(activeDoc.uri, "w")
                                    ?: throw IOException("No se pudo abrir flujo SAF")
                            },
                            openTruncatedOutput = {
                                appContext.contentResolver.openOutputStream(activeDoc.uri, "wt")
                                    ?: appContext.contentResolver.openOutputStream(activeDoc.uri, "w")
                                    ?: throw IOException("No se pudo reabrir flujo SAF")
                            },
                            isCancelled = isCancelled
                        )
                        if (existingDocToReplace != null) {
                            val backupName = ".bak_${System.currentTimeMillis()}_$displayName"
                            val oldRenamed = runCatching { existingDocToReplace.renameTo(backupName) }.getOrDefault(false)
                            if (oldRenamed) {
                                val newRenamed = runCatching { activeDoc.renameTo(displayName) }.getOrDefault(false)
                                if (newRenamed) {
                                    runCatching { existingDocToReplace.delete() }
                                } else {
                                    runCatching { existingDocToReplace.renameTo(displayName) }
                                }
                            } else {
                                // Si el proveedor SAF no soporta renombrar el previo, intentar borrar solo tras escritura completa
                                runCatching { existingDocToReplace.delete() }
                                runCatching { activeDoc.renameTo(displayName) }
                            }
                        }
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
                val collectionUri = when {
                    isSubtitle -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }
                val relativePath = when {
                    isSubtitle -> "${Environment.DIRECTORY_DOWNLOADS}/$publicFolderName"
                    isAudio -> "${Environment.DIRECTORY_MUSIC}/$publicFolderName"
                    else -> "${Environment.DIRECTORY_MOVIES}/$publicFolderName"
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
                                    ?: appContext.contentResolver.openOutputStream(insertedUri, "w")
                                    ?: throw IOException("No se pudo abrir flujo MediaStore")
                            },
                            openTruncatedOutput = {
                                appContext.contentResolver.openOutputStream(insertedUri, "wt")
                                    ?: appContext.contentResolver.openOutputStream(insertedUri, "w")
                                    ?: throw IOException("No se pudo reabrir flujo MediaStore truncado")
                            },
                            isCancelled = isCancelled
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
            isAudio = isAudio && !isSubtitle,
            mimeType = mimeType
        )
        return Triple(savedFile.absolutePath, savedFile, savedFile.length())
    }
}
