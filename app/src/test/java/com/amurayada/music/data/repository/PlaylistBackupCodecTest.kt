package com.amurayada.music.data.repository

import com.amurayada.music.data.model.Playlist
import com.amurayada.music.data.model.PlaylistSongRef
import com.amurayada.music.data.model.Song
import com.amurayada.music.ui.screens.music.playlistRecentActivity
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
}
