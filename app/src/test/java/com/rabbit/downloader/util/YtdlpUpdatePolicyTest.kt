package com.rabbit.downloader.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtdlpUpdatePolicyTest {

    @Test
    fun `startup auto update disabled when setting is off`() {
        val shouldUpdate = YtdlpUpdatePolicy.shouldRunStartupAutoUpdate(
            autoUpdateEnabled = false,
            lastUpdateAtMs = 0L,
            nowMs = YtdlpUpdatePolicy.DEFAULT_AUTO_UPDATE_INTERVAL_MS + 1L
        )

        assertFalse(shouldUpdate)
    }

    @Test
    fun `startup auto update disabled before min interval`() {
        val now = 10_000L
        val shouldUpdate = YtdlpUpdatePolicy.shouldRunStartupAutoUpdate(
            autoUpdateEnabled = true,
            lastUpdateAtMs = now - 1_000L,
            nowMs = now,
            minIntervalMs = 5_000L
        )

        assertFalse(shouldUpdate)
    }

    @Test
    fun `startup auto update enabled when interval exceeded`() {
        val shouldUpdate = YtdlpUpdatePolicy.shouldRunStartupAutoUpdate(
            autoUpdateEnabled = true,
            lastUpdateAtMs = 0L,
            nowMs = YtdlpUpdatePolicy.DEFAULT_AUTO_UPDATE_INTERVAL_MS + 1L
        )

        assertTrue(shouldUpdate)
    }

    @Test
    fun `automatic recovery update follows auto update setting`() {
        assertTrue(YtdlpUpdatePolicy.shouldRunAutomaticRecoveryUpdate(true))
        assertFalse(YtdlpUpdatePolicy.shouldRunAutomaticRecoveryUpdate(false))
    }

    @Test
    fun `manual update is always allowed`() {
        assertTrue(YtdlpUpdatePolicy.shouldRunManualUpdate())
    }
}

