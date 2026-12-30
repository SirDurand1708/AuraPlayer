package com.amurayada.music.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class PlaylistSongRef(
    val id: Long,
    val path: String = "",
    val title: String = "",
    val artist: String = ""
)

@Immutable
data class Playlist(
    val id: Long,
    val name: String,
    val songIds: List<Long> = emptyList(),
    val dateCreated: Long = System.currentTimeMillis(),
    // Online / Extended properties
    val remoteId: String? = null, // BrowseId for online playlists
    val artworkUri: String? = null,
    val songCount: Int = 0,
    val author: String? = null,
    // Hierarchy (1-level: Folder -> Subplaylists of songs)
    val isFolder: Boolean = false,
    val parentId: Long? = null,
    // Song metadata refs for resilient re-matching after reinstall/rescan
    val songRefs: List<PlaylistSongRef> = emptyList(),
    // Per-song insertion timestamps (songId -> epochMillis) for true "Recently Added" ordering
    val songAddedAt: Map<Long, Long> = emptyMap(),
    // Explicit manual ordering within its scope (root or folder). -1L means legacy/unset.
    val manualOrder: Long = -1L
)
