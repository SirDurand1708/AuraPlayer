package com.amurayada.music.ui.screens.music

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.amurayada.music.data.model.Playlist
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlaylistsFolderUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun playlistsContent_displaysFolderAndOpensSubplaylist() {
        var clickedSubplaylistId: Long? = null
        val folder = Playlist(
            id = 10L,
            name = "Rock",
            songIds = emptyList(),
            isFolder = true
        )
        val subplaylist = Playlist(
            id = 20L,
            name = "Queen",
            songIds = emptyList(),
            parentId = 10L
        )

        composeRule.setContent {
            MaterialTheme {
                PlaylistsContent(
                    playlists = listOf(folder, subplaylist),
                    allSongs = emptyList(),
                    onCreatePlaylist = {},
                    onPlaylistClick = { clickedSubplaylistId = it.id },
                    onRenamePlaylist = {},
                    onDeletePlaylist = {}
                )
            }
        }

        // Open the folder
        composeRule.onNodeWithText("Rock").assertIsDisplayed().performClick()

        // Subplaylist is now visible and clickable
        composeRule.onNodeWithText("Queen").assertIsDisplayed().performClick()
        assertEquals(20L, clickedSubplaylistId)
    }

    @Test
    fun playlistsContent_displaysStandalonePlaylistCount() {
        val standalone = Playlist(
            id = 1L,
            name = "Favorites Mix",
            songIds = emptyList()
        )

        composeRule.setContent {
            MaterialTheme {
                PlaylistsContent(
                    playlists = listOf(standalone),
                    allSongs = emptyList(),
                    onCreatePlaylist = {},
                    onPlaylistClick = {},
                    onRenamePlaylist = {},
                    onDeletePlaylist = {}
                )
            }
        }

        composeRule.onNodeWithText("Favorites Mix").assertIsDisplayed()
        composeRule.onNodeWithText("0 canciones").assertIsDisplayed()
    }
}
