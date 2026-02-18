package com.rabbit.downloader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStatusTest {

    @Test
    fun `maps waiting variants correctly`() {
        assertEquals(DownloadStatus.WAITING, DownloadStatus.fromRaw("Waiting"))
        assertEquals(DownloadStatus.WAITING_WIFI, DownloadStatus.fromRaw("Waiting for Wi-Fi"))
        assertEquals(DownloadStatus.WAITING_BATTERY, DownloadStatus.fromRaw("Waiting (Low Battery)"))
        assertEquals(DownloadStatus.WAITING_SCHEDULED, DownloadStatus.fromRaw("Waiting (Scheduled)"))
    }

    @Test
    fun `isWaiting true for waiting variants`() {
        assertTrue(DownloadStatus.fromRaw("Waiting").isWaiting())
        assertTrue(DownloadStatus.fromRaw("Waiting for Wi-Fi").isWaiting())
    }
}

