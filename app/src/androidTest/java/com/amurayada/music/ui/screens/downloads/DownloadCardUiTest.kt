package com.amurayada.music.ui.screens.downloads

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.amurayada.music.downloader.UniversalDownloadState
import com.amurayada.music.model.DownloadStatus
import com.amurayada.music.model.MediaFormat
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DownloadCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun activeDownloadCard_displaysTitleProgressSpeedAndCancels() {
        var cancelled = false
        val state = UniversalDownloadState(
            processId = "dl_test_1",
            url = "https://youtube.com/watch?v=test",
            title = "Aura Test Track",
            artist = "Test Artist",
            format = MediaFormat.MP3_320,
            status = DownloadStatus.DOWNLOADING,
            progress = 0.5f,
            speedText = "2.4 MB/s",
            etaInSeconds = 12L
        )

        composeRule.setContent {
            MaterialTheme {
                UniversalActiveDownloadCard(
                    state = state,
                    onCancel = { cancelled = true }
                )
            }
        }

        composeRule.onNodeWithText("Aura Test Track").assertIsDisplayed()
        composeRule.onNodeWithText("Test Artist").assertIsDisplayed()
        composeRule.onNodeWithText("50% • 2.4 MB/s • ~12s").assertIsDisplayed()
        composeRule.onNodeWithText(MediaFormat.MP3_320.label).assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Cancelar descarga").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun activeDownloadCard_showsPreparingStageWhenFetchingMetadata() {
        val state = UniversalDownloadState(
            processId = "dl_test_2",
            url = "https://youtube.com/watch?v=test2",
            title = "Preparing Track",
            format = MediaFormat.MP4_1080,
            status = DownloadStatus.FETCHING_METADATA,
            progress = 0f,
            speedText = "Extrayendo información…"
        )

        composeRule.setContent {
            MaterialTheme {
                UniversalActiveDownloadCard(
                    state = state,
                    onCancel = {}
                )
            }
        }

        composeRule.onNodeWithText("Preparing Track").assertIsDisplayed()
        composeRule.onNodeWithText("Extrayendo información…").assertIsDisplayed()
    }
}
