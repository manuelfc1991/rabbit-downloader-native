package com.rabbit.downloader.util

object DownloadStatusTransition {
    private val terminalStatuses = setOf("Completed", "Seeding")
    private val activeStatuses = setOf("Downloading", "Starting", "Pending")

    fun isTerminal(status: String?): Boolean = status in terminalStatuses

    fun isActiveOrWaiting(status: String): Boolean {
        return status in activeStatuses || status.startsWith("Waiting")
    }

    fun canTransition(
        from: String?,
        to: String,
        recentlyEdited: Boolean,
        isReset: Boolean,
        progressDroppingWithStatusChange: Boolean
    ): Boolean {
        if (!isTerminal(from) || !isActiveOrWaiting(to)) return true
        return recentlyEdited || isReset || progressDroppingWithStatusChange
    }
}

