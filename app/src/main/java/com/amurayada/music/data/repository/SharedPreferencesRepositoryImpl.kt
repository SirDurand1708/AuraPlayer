package com.amurayada.music.data.repository

import android.content.Context

class SharedPreferencesRepositoryImpl(context: Context) : PreferencesRepository {

    private val appContext = context.applicationContext
    private val musicPrefs = appContext.getSharedPreferences("music_settings", Context.MODE_PRIVATE)
    private val omniPrefs = appContext.getSharedPreferences("omnivault_prefs", Context.MODE_PRIVATE)
    private val playbackPrefs = appContext.getSharedPreferences("playback_data", Context.MODE_PRIVATE)
    private val appPrefs = appContext.getSharedPreferences("music_app_prefs", Context.MODE_PRIVATE)
    private val headphonePrefs = appContext.getSharedPreferences("headphone_usage_prefs", Context.MODE_PRIVATE)

    override fun getThemeMode(): String =
        musicPrefs.getString("theme_mode", "system") ?: "system"

    override fun setThemeMode(mode: String) {
        musicPrefs.edit().putString("theme_mode", mode).apply()
    }

    override fun getDynamicColors(): Boolean =
        musicPrefs.getBoolean("dynamic_colors", true)

    override fun setDynamicColors(enabled: Boolean) {
        musicPrefs.edit().putBoolean("dynamic_colors", enabled).apply()
    }

    override fun getSleepTimerMinutes(): Int =
        musicPrefs.getInt("sleep_timer", 0)

    override fun setSleepTimerMinutes(minutes: Int) {
        musicPrefs.edit().putInt("sleep_timer", minutes).apply()
    }

    override fun getAutoResumeDownloads(): Boolean =
        musicPrefs.getBoolean("auto_resume_downloads", false)

    override fun setAutoResumeDownloads(enabled: Boolean) {
        musicPrefs.edit().putBoolean("auto_resume_downloads", enabled).apply()
    }

    override fun getCustomPrimaryColor(): Int? =
        if (musicPrefs.contains("custom_primary_color")) musicPrefs.getInt("custom_primary_color", -1) else null

    override fun setCustomPrimaryColor(color: Int?) {
        musicPrefs.edit().apply {
            if (color != null) putInt("custom_primary_color", color) else remove("custom_primary_color")
        }.apply()
    }

    override fun getCustomBackgroundImageUri(): String? =
        musicPrefs.getString("custom_bg_uri", null)

    override fun setCustomBackgroundImageUri(uri: String?) {
        musicPrefs.edit().apply {
            if (uri != null) putString("custom_bg_uri", uri) else remove("custom_bg_uri")
        }.apply()
    }

    override fun getBackgroundImageOpacity(): Float {
        val raw = musicPrefs.getFloat("custom_bg_opacity", 0.35f)
        return (if (raw.isFinite()) raw else 0.35f).coerceIn(0.10f, 0.90f)
    }

    override fun setBackgroundImageOpacity(opacity: Float) {
        val safe = (if (opacity.isFinite()) opacity else 0.35f).coerceIn(0.10f, 0.90f)
        musicPrefs.edit().putFloat("custom_bg_opacity", safe).apply()
    }

    override fun getBackgroundImageBlur(): Float {
        val raw = musicPrefs.getFloat("custom_bg_blur", 0f)
        return (if (raw.isFinite()) raw else 0f).coerceIn(0f, 25f)
    }

    override fun setBackgroundImageBlur(blurDp: Float) {
        val safe = (if (blurDp.isFinite()) blurDp else 0f).coerceIn(0f, 25f)
        musicPrefs.edit().putFloat("custom_bg_blur", safe).apply()
    }

    override fun getPlayerBackgroundType(): String =
        musicPrefs.getString("player_bg_type", "auto") ?: "auto"

    override fun setPlayerBackgroundType(type: String) {
        musicPrefs.edit().putString("player_bg_type", type).apply()
    }

    override fun getPlayerBackgroundColor(): Int? =
        if (musicPrefs.contains("player_bg_color")) musicPrefs.getInt("player_bg_color", -1) else null

    override fun setPlayerBackgroundColor(color: Int?) {
        musicPrefs.edit().apply {
            if (color != null) putInt("player_bg_color", color) else remove("player_bg_color")
        }.apply()
    }

    override fun getPlayerAlbumArtScale(): Float {
        val raw = musicPrefs.getFloat("player_art_scale", 1.0f)
        return (if (raw.isFinite()) raw else 1.0f).coerceIn(0.6f, 1.4f)
    }

    override fun setPlayerAlbumArtScale(scale: Float) {
        val safe = (if (scale.isFinite()) scale else 1.0f).coerceIn(0.6f, 1.4f)
        musicPrefs.edit().putFloat("player_art_scale", safe).apply()
    }

    override fun getAmoledMode(): Boolean =
        musicPrefs.getBoolean("amoled_mode", false)

    override fun setAmoledMode(enabled: Boolean) {
        musicPrefs.edit().putBoolean("amoled_mode", enabled).apply()
    }

    override fun getOnlineMode(): Boolean =
        musicPrefs.getBoolean("online_mode", false)

    override fun setOnlineMode(enabled: Boolean) {
        musicPrefs.edit().putBoolean("online_mode", enabled).apply()
    }

    override fun getApplyBackgroundToPlayer(): Boolean =
        musicPrefs.getBoolean("apply_bg_to_player", false)

    override fun setApplyBackgroundToPlayer(enabled: Boolean) {
        musicPrefs.edit().putBoolean("apply_bg_to_player", enabled).apply()
    }

    override fun getIsCanvasEnabled(): Boolean =
        musicPrefs.getBoolean("is_canvas_enabled", false)

    override fun setIsCanvasEnabled(enabled: Boolean) {
        musicPrefs.edit().putBoolean("is_canvas_enabled", enabled).apply()
    }

    override fun getFilterShortAudio(): Boolean {
        return if (omniPrefs.contains("filter_short_audio")) {
            omniPrefs.getBoolean("filter_short_audio", false)
        } else {
            musicPrefs.getBoolean("filter_short_audio", true)
        }
    }

    override fun setFilterShortAudio(enabled: Boolean) {
        musicPrefs.edit().putBoolean("filter_short_audio", enabled).apply()
        omniPrefs.edit().putBoolean("filter_short_audio", enabled).apply()
    }

    override fun clearMusicSettings() {
        musicPrefs.edit().apply {
            remove("theme_mode")
            remove("dynamic_colors")
            remove("amoled_mode")
            remove("custom_primary_color")
            remove("custom_bg_uri")
            remove("custom_bg_opacity")
            remove("custom_bg_blur")
            remove("player_bg_type")
            remove("player_bg_color")
            remove("player_art_scale")
            remove("apply_bg_to_player")
            remove("is_canvas_enabled")
            remove("online_mode")
            remove("sleep_timer")
            remove("filter_short_audio")
            remove("auto_resume_downloads")
        }.apply()
        omniPrefs.edit().remove("filter_short_audio").apply()
    }

    override fun getClipboardMonitorEnabled(): Boolean =
        omniPrefs.getBoolean("clipboard_monitor_enabled", true)

    override fun setClipboardMonitorEnabled(enabled: Boolean) {
        omniPrefs.edit().putBoolean("clipboard_monitor_enabled", enabled).apply()
    }

    override fun getAllowCellularDownload(): Boolean =
        omniPrefs.getBoolean("allow_cellular_download", false)

    override fun setAllowCellularDownload(enabled: Boolean) {
        omniPrefs.edit().putBoolean("allow_cellular_download", enabled).apply()
    }

    override fun getPreferH264VideoCodec(): Boolean =
        omniPrefs.getBoolean("prefer_h264_codec", false)

    override fun setPreferH264VideoCodec(enabled: Boolean) {
        omniPrefs.edit().putBoolean("prefer_h264_codec", enabled).apply()
    }

    override fun getSponsorBlockEnabled(): Boolean =
        omniPrefs.getBoolean("sponsorblock_enabled", false)

    override fun setSponsorBlockEnabled(enabled: Boolean) {
        omniPrefs.edit().putBoolean("sponsorblock_enabled", enabled).apply()
    }

    override fun getDownloadSubtitlesEnabled(): Boolean =
        omniPrefs.getBoolean("download_subtitles_enabled", false)

    override fun setDownloadSubtitlesEnabled(enabled: Boolean) {
        omniPrefs.edit().putBoolean("download_subtitles_enabled", enabled).apply()
    }

    override fun getSubtitleLanguages(): String =
        omniPrefs.getString("subtitle_languages", "es.*,en.*,.*-orig")
            ?.takeIf { it.isNotBlank() }
            ?: "es.*,en.*,.*-orig"

    override fun setSubtitleLanguages(languages: String) {
        omniPrefs.edit().putString("subtitle_languages", languages.ifBlank { "es.*,en.*,.*-orig" }).apply()
    }

    override fun getEmbedSubtitles(): Boolean =
        omniPrefs.getBoolean("embed_subtitles", true)

    override fun setEmbedSubtitles(enabled: Boolean) {
        omniPrefs.edit().putBoolean("embed_subtitles", enabled).apply()
    }

    override fun getMusicSearchHistory(): List<String> =
        omniPrefs.getString("music_search_history", "")
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?: emptyList()

    override fun saveMusicSearchQuery(query: String): List<String> {
        val clean = query.trim()
        val current = getMusicSearchHistory()
        if (clean.length < 2) return current
        val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) }).take(5)
        omniPrefs.edit().putString("music_search_history", updated.joinToString("|")).apply()
        return updated
    }

    override fun getPlaylistSort(playlistId: Long, defaultName: String): String =
        omniPrefs.getString("playlist_sort_$playlistId", defaultName) ?: defaultName

    override fun setPlaylistSort(playlistId: Long, sortName: String) {
        omniPrefs.edit().putString("playlist_sort_$playlistId", sortName).apply()
    }

    override fun isSongsGridView(): Boolean =
        omniPrefs.getBoolean("songs_grid_view", false)

    override fun setSongsGridView(enabled: Boolean) {
        omniPrefs.edit().putBoolean("songs_grid_view", enabled).apply()
    }

    override fun isPlaylistSongsGridView(): Boolean =
        omniPrefs.getBoolean("playlist_songs_grid_view", false)

    override fun setPlaylistSongsGridView(enabled: Boolean) {
        omniPrefs.edit().putBoolean("playlist_songs_grid_view", enabled).apply()
    }

    override fun isPlaylistFoldersGridView(): Boolean =
        omniPrefs.getBoolean("playlist_folders_grid_view", false)

    override fun setPlaylistFoldersGridView(enabled: Boolean) {
        omniPrefs.edit().putBoolean("playlist_folders_grid_view", enabled).apply()
    }

    override fun getVideoGridView(): Boolean =
        omniPrefs.getBoolean("video_grid_view", false)

    override fun setVideoGridView(enabled: Boolean) {
        omniPrefs.edit().putBoolean("video_grid_view", enabled).apply()
    }

    override fun getVideoSortOrder(defaultKey: String): String =
        omniPrefs.getString("video_sort_order", defaultKey) ?: defaultKey

    override fun setVideoSortOrder(key: String) {
        omniPrefs.edit().putString("video_sort_order", key).apply()
    }

    override fun getHideShortVideos(): Boolean =
        omniPrefs.getBoolean("hide_short_videos", false)

    override fun setHideShortVideos(enabled: Boolean) {
        omniPrefs.edit().putBoolean("hide_short_videos", enabled).apply()
    }

    override fun getHideWhatsAppVideos(): Boolean =
        omniPrefs.getBoolean("hide_whatsapp_videos", true)

    override fun setHideWhatsAppVideos(enabled: Boolean) {
        omniPrefs.edit().putBoolean("hide_whatsapp_videos", enabled).apply()
    }

    override fun setDownloadLocation(mode: String, uri: String?) {
        musicPrefs.edit().apply {
            putString("download_path_mode", mode)
            putString("download_path_uri", uri)
            apply()
        }
    }

    override fun getSongSortOrder(defaultName: String): String =
        omniPrefs.getString("song_sort_order", defaultName) ?: defaultName

    override fun setSongSortOrder(name: String) {
        omniPrefs.edit().putString("song_sort_order", name).apply()
    }

    override fun getFilterCallRecordings(defaultValue: Boolean): Boolean =
        omniPrefs.getBoolean("filter_call_recordings", defaultValue)

    override fun setFilterCallRecordings(enabled: Boolean) {
        omniPrefs.edit().putBoolean("filter_call_recordings", enabled).apply()
    }

    override fun getHiddenSongIds(): Set<Long> =
        omniPrefs.getStringSet("hidden_song_ids", emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()

    override fun setHiddenSongIds(ids: Set<Long>) {
        omniPrefs.edit().putStringSet("hidden_song_ids", ids.map { it.toString() }.toHashSet()).apply()
    }

    override fun getDeletedSongPaths(): Set<String> =
        omniPrefs.getStringSet("deleted_song_paths", emptySet())?.toSet() ?: emptySet()

    override fun setDeletedSongPaths(paths: Set<String>) {
        omniPrefs.edit().putStringSet("deleted_song_paths", paths.toHashSet()).apply()
    }

    override fun getOnlineSearchHistory(): String =
        appPrefs.getString("search_history", "") ?: ""

    override fun setOnlineSearchHistory(history: String) {
        appPrefs.edit().putString("search_history", history).apply()
    }

    override fun getShuffleEnabled(): Boolean =
        playbackPrefs.getBoolean("shuffle_enabled", false)

    override fun setShuffleEnabled(enabled: Boolean) {
        playbackPrefs.edit().putBoolean("shuffle_enabled", enabled).apply()
    }

    override fun getRepeatModeName(defaultName: String): String =
        playbackPrefs.getString("repeat_mode", defaultName) ?: defaultName

    override fun setRepeatModeName(name: String) {
        playbackPrefs.edit().putString("repeat_mode", name).apply()
    }

    override fun getFavoritesJson(): String? =
        playbackPrefs.getString("favorites", null)

    override fun setFavoritesJson(json: String) {
        playbackPrefs.edit().putString("favorites", json).apply()
    }

    override fun getHistoryJson(): String? =
        playbackPrefs.getString("history", null)

    override fun setHistoryJson(json: String) {
        playbackPrefs.edit().putString("history", json).apply()
    }

    override fun getPlayCountsJson(): String? =
        playbackPrefs.getString("play_counts", null)

    override fun setPlayCountsJson(json: String) {
        playbackPrefs.edit().putString("play_counts", json).apply()
    }

    override fun savePlaybackQueue(queueJson: String, index: Int, positionMs: Long) {
        playbackPrefs.edit().apply {
            putString("current_queue", queueJson)
            putInt("current_index", index)
            putLong("current_position", positionMs)
            apply()
        }
    }

    override fun savePlaybackPosition(index: Int, positionMs: Long) {
        playbackPrefs.edit().apply {
            putInt("current_index", index)
            putLong("current_position", positionMs)
            apply()
        }
    }

    override fun getHeadphoneDailyCancels(): Int =
        headphonePrefs.getInt("daily_cancels", 0)

    override fun incrementHeadphoneDailyCancels(): Int {
        val next = getHeadphoneDailyCancels() + 1
        headphonePrefs.edit().putInt("daily_cancels", next).apply()
        return next
    }
}
