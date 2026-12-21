package com.amurayada.music.service

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.amurayada.music.utils.AuraLogger
import com.amurayada.music.widget.MusicWidget
import com.amurayada.music.widget.MusicWidgetState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Actualizador dedicado del widget de pantalla de inicio (Glance)
 * extraído de [MusicPlaybackService].
 */
internal object PlaybackWidgetUpdater {

    suspend fun update(
        applicationContext: Context,
        cacheDir: File,
        title: String,
        artist: String,
        isPlaying: Boolean,
        artworkUri: String?,
        isFavorite: Boolean
    ) = withContext(Dispatchers.IO) {
        var finalArtworkUri = artworkUri
        if (artworkUri != null && (artworkUri.startsWith("http") || artworkUri.startsWith("https"))) {
            try {
                val bitmap = PlaybackServiceMediaHelper.downloadBitmap(artworkUri)
                if (bitmap != null) {
                    val fileName = "widget_cover_${System.currentTimeMillis()}.png"
                    val file = File(cacheDir, fileName)
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
                    }
                    cacheDir.listFiles { _, name ->
                        name.startsWith("widget_cover_") && name != fileName
                    }?.forEach { it.delete() }
                    finalArtworkUri = Uri.fromFile(file).toString()
                }
            } catch (e: Exception) {
                AuraLogger.w("PlaybackWidgetUpdater", e.message ?: "Error guardando carátula de widget", e)
            }
        }

        val manager = GlanceAppWidgetManager(applicationContext)
        val widget = MusicWidget()
        val glanceIds = manager.getGlanceIds(MusicWidget::class.java)
        AuraLogger.d("WidgetUpdate", "Found ${glanceIds.size} widgets to update")

        glanceIds.forEach { glanceId ->
            try {
                updateAppWidgetState(applicationContext, glanceId) { prefs ->
                    prefs[MusicWidgetState.titleKey] = title
                    prefs[MusicWidgetState.artistKey] = artist
                    prefs[MusicWidgetState.isPlayingKey] = isPlaying
                    if (finalArtworkUri != null) {
                        prefs[MusicWidgetState.coverUriKey] = finalArtworkUri
                    } else {
                        prefs.remove(MusicWidgetState.coverUriKey)
                    }
                    prefs[MusicWidgetState.isFavoriteKey] = isFavorite
                }
                widget.update(applicationContext, glanceId)
            } catch (e: Exception) {
                AuraLogger.e("WidgetUpdate", "Failed to update widget $glanceId", e)
            }
        }
    }
}
