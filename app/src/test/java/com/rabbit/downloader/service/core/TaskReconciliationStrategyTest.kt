package com.rabbit.downloader.service.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskReconciliationStrategyTest {

    @Test
    fun `waiting db plus paused engine unpauses engine`() {
        val action = TaskReconciliationStrategy.resolveWaitingTask(
            rulesSatisfied = true,
            engineStatus = "paused",
            dbStatus = "Waiting",
            recentlyEdited = false
        )
        assertEquals(WaitingTaskAction.UNPAUSE_ENGINE, action)
    }

    @Test
    fun `runnable db plus paused engine marks paused when not recently edited`() {
        val action = TaskReconciliationStrategy.resolveWaitingTask(
            rulesSatisfied = true,
            engineStatus = "paused",
            dbStatus = "Downloading",
            recentlyEdited = false
        )
        assertEquals(WaitingTaskAction.MARK_DB_PAUSED, action)
    }
}

