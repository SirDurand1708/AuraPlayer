package com.amurayada.music.data.repository

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.screens.music.playlistRecentActivity
import com.amurayada.music.ui.screens.music.sortPlaylists
import com.amurayada.music.ui.screens.playlist.PlaylistSort
import com.amurayada.music.ui.screens.playlist.sortPlaylistSongs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistBackupCodecTest {

    @Test
    fun `encodeV2 and decode preserve folders subplaylists songIds and songRefs`() {
        val folder = Playlist(
            id = 100L,
            name = "Rock",
            dateCreated = 1_700_000_000_000L,
            isFolder = true
        )
        val sub = Playlist(
            id = 200L,
            name = "Queen",
            songIds = listOf(10L, 20L),
            dateCreated = 1_700_000_001_000L,
            artworkUri = "file:///cover.jpg",
            isFolder = false,
            parentId = 100L,
            songRefs = listOf(
                PlaylistSongRef(10L, "/storage/Music/bohemian.mp3", "Bohemian Rhapsody", "Queen"),
                PlaylistSongRef(20L, "/storage/Music/killer.mp3", "Killer Queen", "Queen")
            )
        )

        val json = PlaylistBackupCodec.encodeV2(listOf(folder, sub), updatedAt = 1_735_000_000_000L)
        assertTrue(json.contains("\"version\":2"))
        assertTrue(json.contains("\"updatedAt\":1735000000000"))

        val parsed = PlaylistBackupCodec.decode(json)
        assertEquals(2, parsed.version)
        assertEquals(1_735_000_000_000L, parsed.updatedAt)
        assertEquals(2, parsed.playlists.size)

        val parsedFolder = parsed.playlists[0]
        assertEquals(100L, parsedFolder.id)
        assertEquals("Rock", parsedFolder.name)
        assertTrue(parsedFolder.isFolder)
        assertNull(parsedFolder.parentId)
        assertTrue(parsedFolder.songIds.isEmpty())

        val parsedSub = parsed.playlists[1]
        assertEquals(200L, parsedSub.id)
        assertEquals("Queen", parsedSub.name)
        assertFalse(parsedSub.isFolder)
        assertEquals(100L, parsedSub.parentId)
        assertEquals(listOf(10L, 20L), parsedSub.songIds)
        assertEquals(2, parsedSub.songRefs.size)
        assertEquals("/storage/Music/bohemian.mp3", parsedSub.songRefs[0].path)
        assertEquals("Killer Queen", parsedSub.songRefs[1].title)
    }

    @Test
    fun `decode supports legacy v1 flat JSON array`() {
        val v1Json = """
            [
              {
                "id": 1,
                "name": "Favoritas",
                "dateCreated": 123456,
                "songIds": [11, 22]
              },
              {
                "id": 2,
                "name": "Gym",
                "isFolder": true,
                "songIds": []
              }
            ]
        """.trimIndent()

        val parsed = PlaylistBackupCodec.decode(v1Json)
        assertEquals(1, parsed.version)
        assertEquals(2, parsed.playlists.size)
        assertEquals(listOf(11L, 22L), parsed.playlists[0].songIds)
        assertTrue(parsed.playlists[0].songRefs.isEmpty())
        assertTrue(parsed.playlists[1].isFolder)
    }

    @Test
    fun `reconcileSongIds remaps missing IDs by normalized path and then by title plus artist`() {
        val playlists = listOf(
            Playlist(
                id = 1L,
                name = "Viaje",
                songIds = listOf(100L, 200L, 300L, 400L),
                songRefs = listOf(
                    PlaylistSongRef(100L, "/storage/emulated/0/Music/A.mp3", "Song A", "Artist A"),
                    PlaylistSongRef(200L, "/OLD/PATH/B.mp3", "  Song B ", "Artist B"),
                    PlaylistSongRef(300L, "/storage/emulated/0/Music/Deleted.mp3", "Gone", "Nobody"),
                    PlaylistSongRef(400L, "/storage/emulated/0/Music/Same.mp3", "Same", "SameArtist")
                )
            )
        )

        val newCatalog = listOf(
            PlaylistSongRef(901L, "\\storage\\emulated\\0\\music\\a.mp3/", "Song A Renamed", "Artist A"),
            PlaylistSongRef(902L, "/new/folder/b.flac", "song b", " artist b "),
            PlaylistSongRef(400L, "/storage/emulated/0/Music/Same.mp3", "Same", "SameArtist")
        )

        val result = PlaylistBackupCodec.reconcileSongIds(playlists, newCatalog, pruneUnmatched = true)
        assertTrue(result.changed)
        assertEquals(2, result.remappedCount)
        assertEquals(1, result.prunedCount)
        assertEquals(listOf(901L, 902L, 400L), result.playlists[0].songIds)
        assertEquals(3, result.playlists[0].songRefs.size)
        assertEquals(901L, result.playlists[0].songRefs[0].id)
        assertEquals(902L, result.playlists[0].songRefs[1].id)
    }

    @Test
    fun `reconcileSongIds reports changed false when playlists already match catalog`() {
        val ref = PlaylistSongRef(10L, "/Music/x.mp3", "X", "Y")
        val playlists = listOf(
            Playlist(
                id = 1L,
                name = "Clean",
                songIds = listOf(10L),
                songRefs = listOf(ref)
            )
        )

        val result = PlaylistBackupCodec.reconcileSongIds(playlists, listOf(ref), pruneUnmatched = true)
        assertFalse(result.changed)
        assertEquals(0, result.remappedCount)
        assertEquals(0, result.prunedCount)
    }

    @Test
    fun `isNonEmptyBackupJson detects empty and invalid payloads`() {
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson(null))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson(""))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson("   "))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson("[]"))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson("""{"version":2,"playlists":[]}"""))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson("{not valid json"))
        assertFalse(PlaylistBackupCodec.isNonEmptyBackupJson("""{"hello":"world"}"""))

        assertTrue(PlaylistBackupCodec.isNonEmptyBackupJson("""[{"id":1,"name":"A","songIds":[]}]"""))
        assertTrue(
            PlaylistBackupCodec.isNonEmptyBackupJson(
                """{"version":2,"updatedAt":1,"playlists":[{"id":1,"name":"A","songIds":[5]}]}"""
            )
        )
    }

    @Test
    fun `encodeV2 and decode preserve songAddedAt and remain compatible with v1 without songAddedAt`() {
        val playlist = Playlist(
            id = 55L,
            name = "Recientes",
            songIds = listOf(10L, 20L, 30L),
            dateCreated = 1_700_000_000_000L,
            songAddedAt = mapOf(10L to 1_735_000_002L, 20L to 1_735_000_001L, 30L to 1_735_000_000L)
        )

        val json = PlaylistBackupCodec.encodeV2(listOf(playlist), updatedAt = 1_735_000_010L)
        assertTrue(json.contains("\"songAddedAt\""))

        val parsed = PlaylistBackupCodec.decode(json)
        assertEquals(1, parsed.playlists.size)
        assertEquals(
            mapOf(10L to 1_735_000_002L, 20L to 1_735_000_001L, 30L to 1_735_000_000L),
            parsed.playlists[0].songAddedAt
        )

        val v1Json = """[{"id":1,"name":"Old","dateCreated":100,"songIds":[1,2]}]"""
        val parsedV1 = PlaylistBackupCodec.decode(v1Json)
        assertTrue(parsedV1.playlists[0].songAddedAt.isEmpty())
    }

    @Test
    fun `reconcileSongIds migrates songAddedAt when songId is remapped and drops pruned entries`() {
        val playlists = listOf(
            Playlist(
                id = 1L,
                name = "Viaje",
                songIds = listOf(100L, 200L, 300L),
                songRefs = listOf(
                    PlaylistSongRef(100L, "/storage/emulated/0/Music/A.mp3", "Song A", "Artist A"),
                    PlaylistSongRef(200L, "/storage/emulated/0/Music/B.mp3", "Song B", "Artist B"),
                    PlaylistSongRef(300L, "/storage/emulated/0/Music/Deleted.mp3", "Gone", "Nobody")
                ),
                songAddedAt = mapOf(
                    100L to 5_000L,
                    200L to 6_000L,
                    300L to 7_000L
                )
            )
        )

        val newCatalog = listOf(
            PlaylistSongRef(901L, "/storage/emulated/0/Music/A.mp3", "Song A", "Artist A"),
            PlaylistSongRef(200L, "/storage/emulated/0/Music/B.mp3", "Song B", "Artist B")
        )

        val result = PlaylistBackupCodec.reconcileSongIds(playlists, newCatalog, pruneUnmatched = true)
        assertTrue(result.changed)
        assertEquals(listOf(901L, 200L), result.playlists[0].songIds)
        assertEquals(
            mapOf(901L to 5_000L, 200L to 6_000L),
            result.playlists[0].songAddedAt
        )
    }

    @Test
    fun `batch addition ABC followed by D orders RECENTLY_ADDED as D A B C and manual reorder does not alter it`() {
        val songA = Song(id = 1L, title = "A", artist = "Art", album = "Alb", duration = 1000L, albumArtUri = null, path = "/a.mp3", dateAdded = 300L)
        val songB = Song(id = 2L, title = "B", artist = "Art", album = "Alb", duration = 1000L, albumArtUri = null, path = "/b.mp3", dateAdded = 200L)
        val songC = Song(id = 3L, title = "C", artist = "Art", album = "Alb", duration = 1000L, albumArtUri = null, path = "/c.mp3", dateAdded = 100L)
        val songD = Song(id = 4L, title = "D", artist = "Art", album = "Alb", duration = 1000L, albumArtUri = null, path = "/d.mp3", dateAdded = 50L)

        // Batch [A, B, C] added at t=1000 -> A=1002, B=1001, C=1000
        val afterBatch = PlaylistRepository.assignAddedTimestamps(
            existingAddedAt = emptyMap(),
            newSongIds = listOf(songA.id, songB.id, songC.id),
            now = 1_000L
        )
        // Single song D added at same millisecond t=1000 -> D=1003
        val afterD = PlaylistRepository.assignAddedTimestamps(
            existingAddedAt = afterBatch,
            newSongIds = listOf(songD.id),
            now = 1_000L
        )

        val songsInStorageOrder = listOf(songA, songB, songC, songD)
        val recentOrder = sortPlaylistSongs(songsInStorageOrder, afterD, PlaylistSort.RECENTLY_ADDED)
        assertEquals(listOf(songD.id, songA.id, songB.id, songC.id), recentOrder.map { it.id })

        // Simulate manual reorder of playlist.songIds to [C, D, B, A] without touching songAddedAt
        val manuallyReordered = listOf(songC, songD, songB, songA)
        val manualOrder = sortPlaylistSongs(manuallyReordered, afterD, PlaylistSort.MANUAL)
        assertEquals(listOf(songC.id, songD.id, songB.id, songA.id), manualOrder.map { it.id })

        val recentOrderAfterManualMove = sortPlaylistSongs(manuallyReordered, afterD, PlaylistSort.RECENTLY_ADDED)
        assertEquals(listOf(songD.id, songA.id, songB.id, songC.id), recentOrderAfterManualMove.map { it.id })

        // Legacy playlist without songAddedAt sorts by song.dateAdded desc (not reversed!)
        val legacyOrder = sortPlaylistSongs(listOf(songA, songB, songC), emptyMap(), PlaylistSort.RECENTLY_ADDED)
        assertEquals(listOf(songA.id, songB.id, songC.id), legacyOrder.map { it.id })

        // Folder recent activity reflects most recent child songAddedAt
        val folder = Playlist(id = 10L, name = "Folder", dateCreated = 500L, isFolder = true)
        val child = Playlist(id = 11L, name = "Sub", dateCreated = 600L, parentId = 10L, songAddedAt = afterD)
        assertEquals(1_003L, playlistRecentActivity(folder, listOf(child)))
    }

    @Test
    fun `encodeV2 and decode preserve manualOrder and remain compatible with v1 and v2 without manualOrder`() {
        val folder = Playlist(id = 10L, name = "Gym", isFolder = true, manualOrder = 2L)
        val plZero = Playlist(id = 11L, name = "Intro", songIds = listOf(1L), manualOrder = 0L)
        val plLegacy = Playlist(id = 12L, name = "Old", songIds = listOf(2L), manualOrder = -1L)

        val json = PlaylistBackupCodec.encodeV2(listOf(folder, plZero, plLegacy), updatedAt = 1_735_000_020L)
        assertTrue(json.contains("\"manualOrder\":2"))
        assertTrue(json.contains("\"manualOrder\":0"))

        val parsed = PlaylistBackupCodec.decode(json)
        assertEquals(2L, parsed.playlists[0].manualOrder)
        assertEquals(0L, parsed.playlists[1].manualOrder)
        assertEquals(-1L, parsed.playlists[2].manualOrder)

        val v1Json = """[{"id":1,"name":"LegacyV1","dateCreated":100,"songIds":[1,2]}]"""
        assertEquals(-1L, PlaylistBackupCodec.decode(v1Json).playlists[0].manualOrder)

        val v2WithoutOrder = """{"version":2,"updatedAt":1,"playlists":[{"id":2,"name":"LegacyV2","dateCreated":200,"songIds":[]}]}"""
        assertEquals(-1L, PlaylistBackupCodec.decode(v2WithoutOrder).playlists[0].manualOrder)
    }

    @Test
    fun `new items always append at the end in explicit and legacy scopes`() {
        val explicitScope = listOf(
            Playlist(id = 1L, name = "Folder", isFolder = true, dateCreated = 100L, manualOrder = 0L),
            Playlist(id = 2L, name = "RootPl", dateCreated = 200L, manualOrder = 1L),
            Playlist(id = 3L, name = "SubInFolder", parentId = 1L, dateCreated = 300L, manualOrder = 5L)
        )
        val (sameList, nextRootOrder) = PlaylistRepository.normalizeScopeForAppend(explicitScope, targetParentId = null)
        assertEquals(2L, nextRootOrder)
        assertEquals(explicitScope, sameList)

        val (_, nextFolderOrder) = PlaylistRepository.normalizeScopeForAppend(explicitScope, targetParentId = 1L)
        assertEquals(6L, nextFolderOrder)

        // Legacy scope: normalize existing siblings by dateCreated ascending so new item lands strictly at the end
        val legacyScope = listOf(
            Playlist(id = 10L, name = "B", dateCreated = 200L, manualOrder = -1L),
            Playlist(id = 11L, name = "A", dateCreated = 100L, manualOrder = -1L),
            Playlist(id = 12L, name = "C", dateCreated = 300L, manualOrder = -1L)
        )
        val (normalized, nextLegacyOrder) = PlaylistRepository.normalizeScopeForAppend(legacyScope, targetParentId = null)
        assertEquals(3L, nextLegacyOrder)
        assertEquals(1L, normalized.first { it.id == 10L }.manualOrder)
        assertEquals(0L, normalized.first { it.id == 11L }.manualOrder)
        assertEquals(2L, normalized.first { it.id == 12L }.manualOrder)
        val withNew = normalized + Playlist(id = 13L, name = "D", dateCreated = 400L, manualOrder = nextLegacyOrder)
        val sorted = sortPlaylists(withNew, sortMode = 0, childMap = emptyMap(), validSongIds = emptySet())
        assertEquals(listOf("A", "B", "C", "D"), sorted.map { it.name })
    }

    @Test
    fun `manual root order freely interleaves folders and loose playlists`() {
        val looseFirst = Playlist(id = 1L, name = "LooseFirst", dateCreated = 300L, manualOrder = 0L)
        val folderMiddle = Playlist(id = 2L, name = "FolderMiddle", isFolder = true, dateCreated = 100L, manualOrder = 1L)
        val looseLast = Playlist(id = 3L, name = "LooseLast", dateCreated = 200L, manualOrder = 2L)

        val manualSorted = sortPlaylists(
            playlists = listOf(looseLast, folderMiddle, looseFirst),
            sortMode = 0,
            childMap = emptyMap(),
            validSongIds = emptySet()
        )
        assertEquals(listOf("LooseFirst", "FolderMiddle", "LooseLast"), manualSorted.map { it.name })

        // Recent mode (3) keeps folders prioritized by recent activity
        val recentSorted = sortPlaylists(
            playlists = listOf(looseLast, looseFirst, folderMiddle),
            sortMode = 3,
            childMap = emptyMap(),
            validSongIds = emptySet()
        )
        assertEquals(listOf("FolderMiddle", "LooseFirst", "LooseLast"), recentSorted.map { it.name })
    }

    @Test
    fun `reorderPlaylistSongs logic deduplicates preserves missing IDs and keeps songAddedAt intact`() {
        val currentSongIds = listOf(10L, 20L, 30L, 40L)
        val originalAddedAt = mapOf(10L to 1000L, 20L to 2000L, 30L to 3000L, 40L to 4000L)
        val playlist = Playlist(id = 1L, name = "Mix", songIds = currentSongIds, songAddedAt = originalAddedAt)

        // Incoming order has duplicate 30L, foreign 999L, and omits 20L
        val reordered = PlaylistRepository.applyManualSongOrder(playlist.songIds, listOf(30L, 999L, 30L, 40L, 10L))
        assertEquals(listOf(30L, 40L, 10L, 20L), reordered)

        val updatedPlaylist = playlist.copy(songIds = reordered)
        assertEquals(originalAddedAt, updatedPlaylist.songAddedAt)

        // Default PlaylistSort must be MANUAL
        assertEquals(PlaylistSort.MANUAL, PlaylistSort.fromName(null))
        assertEquals(PlaylistSort.MANUAL, PlaylistSort.fromName("UNKNOWN"))
    }

    @Test
    fun `deleteFolder with deleteChildren false appends released subplaylists to root end`() {
        val list = listOf(
            Playlist(id = 1L, name = "RootA", dateCreated = 100L, manualOrder = 0L),
            Playlist(id = 2L, name = "Folder", isFolder = true, dateCreated = 200L, manualOrder = 1L),
            Playlist(id = 3L, name = "RootB", dateCreated = 300L, manualOrder = 2L),
            Playlist(id = 10L, name = "Child1", parentId = 2L, dateCreated = 50L, manualOrder = 0L),
            Playlist(id = 11L, name = "Child2", parentId = 2L, dateCreated = 60L, manualOrder = 1L)
        )

        val result = PlaylistRepository.releaseFolderChildrenToRootEnd(list, folderId = 2L)
        assertTrue(result.none { it.id == 2L })
        assertTrue(result.all { it.parentId == null })

        val sorted = sortPlaylists(result, sortMode = 0, childMap = emptyMap(), validSongIds = emptySet())
        assertEquals(listOf("RootA", "RootB", "Child1", "Child2"), sorted.map { it.name })
        assertEquals(3L, sorted.first { it.name == "Child1" }.manualOrder)
        assertEquals(4L, sorted.first { it.name == "Child2" }.manualOrder)
    }

    @Test
    fun `appendImportedPlaylistsToRootEnd keeps imported root items strictly after existing ones`() {
        val existing = listOf(
            Playlist(id = 1L, name = "ExistA", dateCreated = 100L, manualOrder = 0L),
            Playlist(id = 2L, name = "ExistB", dateCreated = 200L, manualOrder = 1L)
        )
        val imported = listOf(
            Playlist(id = 100L, name = "ImpFolder", isFolder = true, dateCreated = 10L, manualOrder = 1L),
            Playlist(id = 101L, name = "ImpRoot", dateCreated = 20L, manualOrder = 0L),
            Playlist(id = 102L, name = "ImpSub", parentId = 100L, dateCreated = 30L, manualOrder = 0L)
        )

        val merged = PlaylistRepository.appendImportedPlaylistsToRootEnd(existing, imported)
        val rootSorted = sortPlaylists(
            merged.filter { it.isFolder || it.parentId == null },
            sortMode = 0,
            childMap = emptyMap(),
            validSongIds = emptySet()
        )
        assertEquals(listOf("ExistA", "ExistB", "ImpRoot", "ImpFolder"), rootSorted.map { it.name })
        assertEquals(2L, rootSorted.first { it.name == "ImpRoot" }.manualOrder)
        assertEquals(3L, rootSorted.first { it.name == "ImpFolder" }.manualOrder)
        // Subplaylist keeps its internal manualOrder relative to its imported folder
        assertEquals(0L, merged.first { it.id == 102L }.manualOrder)
    }
}
