package com.amurayada.music.utils

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.amurayada.music.data.repository.PlaylistBackupCodec
import java.io.File

/**
 * Mantiene una copia espejo automática de playlists (carpeta SAF elegida por el usuario +
 * Documents/AuraPlayer/Backups) para sobrevivir actualizaciones, limpieza de caché o
 * reinstalaciones del APK. Mantiene retrocompatibilidad de lectura con Documents/OmniVault/Backups.
 */
object PlaylistBackupManager {
    private const val PREFS_NAME = "aura_playlist_backup_prefs"
    private const val KEY_BACKUP_TREE_URI = "backup_tree_uri"
    private const val KEY_LAST_BACKUP_TIMESTAMP = "last_backup_timestamp"
    private const val KEY_MEDIASTORE_BACKUP_URI = "mediastore_backup_uri"

    const val AUDIO_PLAYLISTS_FILE = "playlists.json"
    const val SAF_BACKUP_FILE_NAME = "aura_playlists_backup.json"

    private const val PRIMARY_BACKUP_SUBDIR = "AuraPlayer/Backups"
    private const val LEGACY_BACKUP_SUBDIR = "OmniVault/Backups"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun setBackupTreeUri(context: Context, uri: Uri?) {
        val editor = prefs(context).edit()
        if (uri == null) {
            editor.remove(KEY_BACKUP_TREE_URI)
        } else {
            editor.putString(KEY_BACKUP_TREE_URI, uri.toString())
        }
        editor.apply()
    }

    fun getBackupTreeUri(context: Context): Uri? {
        val raw = prefs(context).getString(KEY_BACKUP_TREE_URI, null)?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun getBackupTreeLabel(context: Context): String? {
        val uri = getBackupTreeUri(context) ?: return null
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val clean = docId.substringAfter(":", docId).trim('/')
            clean.ifBlank { uri.lastPathSegment ?: "Carpeta personalizada" }
        }.getOrNull()
    }

    fun getLastBackupTimestamp(context: Context): Long {
        return prefs(context).getLong(KEY_LAST_BACKUP_TIMESTAMP, 0L)
    }

    fun clearBackupTreeUri(context: Context) {
        val existing = getBackupTreeUri(context)
        if (existing != null) {
            try {
                context.contentResolver.releasePersistableUriPermission(
                    existing,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
        }
        prefs(context).edit().remove(KEY_BACKUP_TREE_URI).apply()
    }

    fun saveBackup(
        context: Context,
        fileName: String,
        jsonContent: String,
        allowEmpty: Boolean = false
    ): Boolean {
        val isAudioPlaylists = fileName == AUDIO_PLAYLISTS_FILE
        val isContentNonEmpty = PlaylistBackupCodec.isNonEmptyBackupJson(jsonContent)

        if (!allowEmpty && !isContentNonEmpty) {
            val existing = readBackup(context, fileName)
            if (PlaylistBackupCodec.isNonEmptyBackupJson(existing)) {
                // Protege un respaldo existente válido contra sobrescritura accidental vacía
                return false
            }
        }

        var savedAny = false

        // 1) Carpeta SAF elegida por el usuario (solo para playlists de audio)
        if (isAudioPlaylists) {
            val treeUri = getBackupTreeUri(context)
            if (treeUri != null && writeToSafTree(context, treeUri, SAF_BACKUP_FILE_NAME, jsonContent)) {
                savedAny = true
            }
        }

        // 2) Espejo automático en MediaStore: Documents/AuraPlayer/Backups/<fileName>
        if (writeToMediaStore(context, PRIMARY_BACKUP_SUBDIR, fileName, jsonContent)) {
            savedAny = true
        }

        if (savedAny && isAudioPlaylists) {
            prefs(context).edit()
                .putLong(KEY_LAST_BACKUP_TIMESTAMP, System.currentTimeMillis())
                .apply()
        }

        return savedAny
    }

    fun readBackup(context: Context, fileName: String): String? {
        // 1) Carpeta SAF (si está configurada y accesible)
        if (fileName == AUDIO_PLAYLISTS_FILE) {
            val treeUri = getBackupTreeUri(context)
            if (treeUri != null) {
                val safContent = readFromSafTree(context, treeUri, SAF_BACKUP_FILE_NAME)
                if (PlaylistBackupCodec.isNonEmptyBackupJson(safContent)) {
                    return safContent
                }
            }
        }

        // 2) MediaStore: Documents/AuraPlayer/Backups/<fileName>
        readBestBackupFromMediaStore(context, PRIMARY_BACKUP_SUBDIR, fileName)?.let { return it }

        // 3) Ruta legado retrocompatible: Documents/OmniVault/Backups/<fileName>
        readBestBackupFromMediaStore(context, LEGACY_BACKUP_SUBDIR, fileName)?.let { return it }

        return null
    }

    private fun writeToSafTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        content: String
    ): Boolean {
        return try {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val existingDocId = findChildDocumentId(context, treeUri, rootDocId, fileName)
            val bytes = content.toByteArray(Charsets.UTF_8)

            if (existingDocId != null) {
                val existingDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, existingDocId)
                try {
                    val out = resolver.openOutputStream(existingDocUri, "wt")
                        ?: error("Null output stream")
                    out.use {
                        it.write(bytes)
                        it.flush()
                    }
                    return true
                } catch (_: Exception) {
                    // Si no soporta truncado seguro ("wt"), borramos y recreamos antes de abortar
                    try {
                        DocumentsContract.deleteDocument(resolver, existingDocUri)
                    } catch (_: Exception) {
                        return false
                    }
                }
            }

            val createdUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                "application/json",
                fileName
            ) ?: return false

            val out = resolver.openOutputStream(createdUri, "wt") ?: return false
            out.use {
                it.write(bytes)
                it.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readFromSafTree(context: Context, treeUri: Uri, fileName: String): String? {
        return try {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val docId = findChildDocumentId(context, treeUri, rootDocId, fileName) ?: return null
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.openInputStream(docUri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            }?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun findChildDocumentId(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        displayName: String
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        return try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idIdx < 0 || nameIdx < 0) return null
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)
                    if (name == displayName) {
                        return cursor.getString(idIdx)
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeToMediaStore(
        context: Context,
        subdir: String,
        fileName: String,
        jsonContent: String
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Files.getContentUri("external")
                val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/$subdir"
                val bytes = jsonContent.toByteArray(Charsets.UTF_8)
                val isAudioPlaylists = fileName == AUDIO_PLAYLISTS_FILE

                // 1) Intentar primero el URI propio guardado por esta instalación
                if (isAudioPlaylists) {
                    val savedUriStr = prefs(context).getString(KEY_MEDIASTORE_BACKUP_URI, null)
                    val savedUri = savedUriStr?.takeIf { it.isNotBlank() }?.let {
                        runCatching { Uri.parse(it) }.getOrNull()
                    }
                    if (savedUri != null) {
                        try {
                            resolver.openOutputStream(savedUri, "wt")?.use { out ->
                                out.write(bytes)
                                out.flush()
                            } ?: error("Null output stream")
                            return true
                        } catch (_: Exception) {
                            prefs(context).edit().remove(KEY_MEDIASTORE_BACKUP_URI).apply()
                        }
                    }
                }

                // 2) Buscar entrada exacta existente en MediaStore
                val existingUri = findMediaStoreExactUri(context, subdir, fileName)
                if (existingUri != null) {
                    try {
                        resolver.openOutputStream(existingUri, "wt")?.use { out ->
                            out.write(bytes)
                            out.flush()
                        } ?: error("Null output stream")
                        if (isAudioPlaylists) {
                            prefs(context).edit().putString(KEY_MEDIASTORE_BACKUP_URI, existingUri.toString()).apply()
                        }
                        return true
                    } catch (_: Exception) {
                        // Si no se pudo sobrescribir (p. ej. tras reinstalación), recreamos el registro
                        try {
                            resolver.delete(existingUri, null, null)
                        } catch (_: Exception) {
                        }
                    }
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                }
                val newUri = resolver.insert(collection, values) ?: return false
                resolver.openOutputStream(newUri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: return false
                if (isAudioPlaylists) {
                    prefs(context).edit().putString(KEY_MEDIASTORE_BACKUP_URI, newUri.toString()).apply()
                }
                true
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    subdir
                )
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).writeText(jsonContent, Charsets.UTF_8)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun findMediaStoreExactUri(context: Context, subdir: String, fileName: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH
        )
        val expectedRel = "${Environment.DIRECTORY_DOCUMENTS}/$subdir".trimEnd('/')
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(fileName, "%$subdir%")
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        return try {
            context.contentResolver.query(collection, projection, selection, args, sortOrder)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val rel = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') ?: "" else ""
                    if (rel.equals(expectedRel, ignoreCase = true) || rel.endsWith(subdir, ignoreCase = true)) {
                        val id = cursor.getLong(idIdx)
                        return ContentUris.withAppendedId(collection, id)
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Iterates all matching candidates (including suffixed duplicates like `playlists (1).json`)
     * in the exact target folder, skipping empty/invalid backups, and picks the newest valid
     * non-empty file (breaking ties on identical timestamp by highest playlist/song count).
     */
    private fun readBestBackupFromMediaStore(
        context: Context,
        subdir: String,
        fileName: String
    ): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DATE_MODIFIED
                )
                val baseName = fileName.substringBeforeLast(".")
                val ext = fileName.substringAfterLast(".", "json")
                val expectedRel = "${Environment.DIRECTORY_DOCUMENTS}/$subdir".trimEnd('/')
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("${baseName}%.$ext", "%$subdir%")
                val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"

                var bestContent: String? = null
                var bestModified = -1L
                var bestScore = 0 to 0

                context.contentResolver.query(collection, projection, selection, args, sortOrder)?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)

                    while (cursor.moveToNext()) {
                        val rel = if (relIdx >= 0) cursor.getString(relIdx)?.trimEnd('/') ?: "" else ""
                        if (!rel.equals(expectedRel, ignoreCase = true) && !rel.endsWith(subdir, ignoreCase = true)) {
                            continue
                        }
                        val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "" else ""
                        // Match `playlists.json` or `playlists (1).json` etc.
                        if (!displayName.equals(fileName, ignoreCase = true) &&
                            !(displayName.startsWith("$baseName (", ignoreCase = true) && displayName.endsWith(".$ext", ignoreCase = true))
                        ) {
                            continue
                        }

                        val id = cursor.getLong(idIdx)
                        val modified = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                        val uri = ContentUris.withAppendedId(collection, id)
                        val text = try {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                input.bufferedReader(Charsets.UTF_8).readText()
                            }
                        } catch (_: Exception) {
                            null
                        }

                        if (!PlaylistBackupCodec.isNonEmptyBackupJson(text)) continue

                        val score = PlaylistBackupCodec.backupScore(text)
                        if (bestContent == null ||
                            modified > bestModified ||
                            (modified == bestModified && compareScore(score, bestScore) > 0)
                        ) {
                            bestContent = text
                            bestModified = modified
                            bestScore = score
                        }
                    }
                }
                bestContent
            } else {
                @Suppress("DEPRECATION")
                val file = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    "$subdir/$fileName"
                )
                if (file.exists()) {
                    file.readText(Charsets.UTF_8).takeIf { PlaylistBackupCodec.isNonEmptyBackupJson(it) }
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun compareScore(a: Pair<Int, Int>, b: Pair<Int, Int>): Int {
        return when {
            a.first != b.first -> a.first.compareTo(b.first)
            else -> a.second.compareTo(b.second)
        }
    }
}
