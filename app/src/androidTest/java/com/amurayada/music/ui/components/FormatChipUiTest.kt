package com.amurayada.music.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.amurayada.music.ui.screens.downloads.FormatChip
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FormatChipUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun formatChip_displaysLabelAndHandlesClick() {
        var clicked = false
        composeRule.setContent {
            MaterialTheme {
                FormatChip(
                    label = "1080p",
                    selected = true,
                    onClick = { clicked = true }
                )
            }
        }

        composeRule.onNodeWithText("1080p").assertIsDisplayed().performClick()
        assertTrue(clicked)
    }
}
