package com.rabbit.downloader.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.ui.theme.RabbitDownloaderTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DownloadListUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun waitingDownloadCard_showsWaitingStatusAndPauseAction() {
        val download = Download(
            id = 1,
            gid = "gid-1",
            url = "magnet:?xt=urn:btih:abc",
            title = "Ubuntu Torrent",
            status = "Waiting for Wi-Fi",
            progress = 0f,
            engine = "aria2"
        )
        var clickedAction: String? = null

        composeRule.setContent {
            RabbitDownloaderTheme(dynamicColor = false) {
                DownloadItemCard(
                    download = download,
                    onActionClick = { clickedAction = it },
                    onClick = {}
                )
            }
        }

        composeRule.onNodeWithText("Waiting for Wi-Fi").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pause").assertIsDisplayed().performClick()
        assertEquals("Pause", clickedAction)
    }

    @Test
    fun pausedDownloadCard_showsResumeAction() {
        val download = Download(
            id = 2,
            gid = "gid-2",
            url = "https://example.com/file.zip",
            title = "file.zip",
            status = "Paused",
            progress = 12.5f,
            engine = "aria2"
        )
        var clickedAction: String? = null

        composeRule.setContent {
            RabbitDownloaderTheme(dynamicColor = false) {
                DownloadItemCard(
                    download = download,
                    onActionClick = { clickedAction = it },
                    onClick = {}
                )
            }
        }

        composeRule.onNodeWithContentDescription("Resume").assertIsDisplayed().performClick()
        assertEquals("Resume", clickedAction)
    }
}

