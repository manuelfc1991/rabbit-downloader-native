package com.rabbit.downloader.service.core

enum class WaitingTaskAction {
    KEEP_PAUSED,
    UNPAUSE_ENGINE,
    MARK_DB_PAUSED,
    MARK_DB_WAITING,
    NONE
}

object TaskReconciliationStrategy {
    fun resolveWaitingTask(
        rulesSatisfied: Boolean,
        engineStatus: String,
        dbStatus: String?,
        recentlyEdited: Boolean
    ): WaitingTaskAction {
        if (!rulesSatisfied) {
            return if (engineStatus != "paused") WaitingTaskAction.KEEP_PAUSED else WaitingTaskAction.NONE
        }

        val db = dbStatus ?: return WaitingTaskAction.NONE
        val isWaiting = db.startsWith("Waiting")
        val isRunnable = db == "Pending" || db == "Starting" || db == "Downloading" || isWaiting

        return when {
            engineStatus == "paused" && isWaiting -> WaitingTaskAction.UNPAUSE_ENGINE
            engineStatus == "paused" && isRunnable && !recentlyEdited -> WaitingTaskAction.MARK_DB_PAUSED
            engineStatus == "paused" && isRunnable && recentlyEdited -> WaitingTaskAction.UNPAUSE_ENGINE
            engineStatus != "paused" && db == "Paused" && !recentlyEdited -> WaitingTaskAction.MARK_DB_WAITING
            engineStatus != "paused" && db == "Paused" && recentlyEdited -> WaitingTaskAction.KEEP_PAUSED
            else -> WaitingTaskAction.NONE
        }
    }
}

