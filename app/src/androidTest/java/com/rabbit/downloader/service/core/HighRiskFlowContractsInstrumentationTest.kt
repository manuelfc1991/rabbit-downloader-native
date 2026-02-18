package com.rabbit.downloader.service.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HighRiskFlowContractsInstrumentationTest {

    @Test
    fun offlineAddTorrent_mapsToWaitingGate() {
        val decision = PolicyGateEvaluator.evaluate(
            policyAllowed = true,
            internetOk = false,
            wifiOk = true,
            batteryOk = true,
            nightOwlEnabled = false
        )

        assertFalse(decision.rulesSatisfied)
        assertEquals("Waiting", decision.blockedReason)
    }

    @Test
    fun networkRecovery_waitingAndPausedEngine_requestsUnpause() {
        val action = TaskReconciliationStrategy.resolveWaitingTask(
            rulesSatisfied = true,
            engineStatus = "paused",
            dbStatus = "Waiting",
            recentlyEdited = false
        )

        assertEquals(WaitingTaskAction.UNPAUSE_ENGINE, action)
    }

    @Test
    fun waitingForegroundNotification_contractStaysIndeterminate() {
        val status = AriaTaskStatusMapper.mapWaitingTaskStatus(
            engineStatus = "waiting",
            isCompletedTorrentWithSeedingDisabled = false,
            currentDbStatus = "Starting"
        )

        assertTrue(status.startsWith("Waiting"))
    }
}

