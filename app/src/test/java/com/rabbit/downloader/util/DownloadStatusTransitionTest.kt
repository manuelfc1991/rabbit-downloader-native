package com.rabbit.downloader.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStatusTransitionTest {

    @Test
    fun `terminal to active transition is blocked when not recently edited`() {
        val allowed = DownloadStatusTransition.canTransition(
            from = "Completed",
            to = "Downloading",
            recentlyEdited = false,
            isReset = false,
            progressDroppingWithStatusChange = false
        )

        assertFalse(allowed)
    }

    @Test
    fun `terminal to active transition is allowed when recently edited`() {
        val allowed = DownloadStatusTransition.canTransition(
            from = "Completed",
            to = "Downloading",
            recentlyEdited = true,
            isReset = false,
            progressDroppingWithStatusChange = false
        )

        assertTrue(allowed)
    }

    @Test
    fun `non-terminal transition is allowed`() {
        val allowed = DownloadStatusTransition.canTransition(
            from = "Pending",
            to = "Downloading",
            recentlyEdited = false,
            isReset = false,
            progressDroppingWithStatusChange = false
        )

        assertTrue(allowed)
    }
}

