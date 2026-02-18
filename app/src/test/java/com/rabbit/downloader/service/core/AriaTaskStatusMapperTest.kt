package com.rabbit.downloader.service.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AriaTaskStatusMapperTest {

    @Test
    fun `active metadata task maps to starting`() {
        val status = AriaTaskStatusMapper.mapActiveTaskStatus(
            progress = 0f,
            isTorrent = true,
            isMetadataTask = true,
            seedingEnabled = true
        )
        assertEquals("Starting", status)
    }

    @Test
    fun `active complete torrent maps to seeding when seeding enabled`() {
        val status = AriaTaskStatusMapper.mapActiveTaskStatus(
            progress = 100f,
            isTorrent = true,
            isMetadataTask = false,
            seedingEnabled = true
        )
        assertEquals("Seeding", status)
    }

    @Test
    fun `waiting paused maps to completed when complete with seeding disabled`() {
        val status = AriaTaskStatusMapper.mapWaitingTaskStatus(
            engineStatus = "paused",
            isCompletedTorrentWithSeedingDisabled = true,
            currentDbStatus = "Waiting"
        )
        assertEquals("Completed", status)
    }
}

