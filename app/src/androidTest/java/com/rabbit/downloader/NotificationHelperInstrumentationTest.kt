package com.rabbit.downloader

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ForegroundInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationHelperInstrumentationTest {

    @Test
    fun waitingForegroundInfo_isIndeterminateWithReason() {
        val helper = NotificationHelper(ApplicationProvider.getApplicationContext())

        val info: ForegroundInfo = helper.getWaitingForegroundInfo(
            title = "1 download queued",
            reason = "Waiting for network"
        )

        val notification = info.notification
        assertEquals("1 download queued", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Waiting for network", notification.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test
    fun progressForegroundInfo_isDeterminateWithRoundedProgress() {
        val helper = NotificationHelper(ApplicationProvider.getApplicationContext())

        val info: ForegroundInfo = helper.getForegroundInfo(
            filename = "Ubuntu.iso",
            progress = 42.6f,
            speed = "1.2 MB/s",
            activeCount = 1
        )

        val notification = info.notification
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(43, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertTrue((notification.extras.getString(Notification.EXTRA_TITLE) ?: "").contains("42.6%"))
    }
}

