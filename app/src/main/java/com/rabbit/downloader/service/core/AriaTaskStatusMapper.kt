package com.rabbit.downloader.service.core

object AriaTaskStatusMapper {
    fun mapActiveTaskStatus(
        progress: Float,
        isTorrent: Boolean,
        isMetadataTask: Boolean,
        seedingEnabled: Boolean
    ): String {
        return when {
            isMetadataTask -> "Starting"
            isTorrent && progress >= 100f && seedingEnabled -> "Seeding"
            progress >= 100f -> "Completed"
            progress > 0f -> "Downloading"
            else -> "Starting"
        }
    }

    fun mapWaitingTaskStatus(
        engineStatus: String,
        isCompletedTorrentWithSeedingDisabled: Boolean,
        currentDbStatus: String?
    ): String {
        return when (engineStatus) {
            "active" -> if (isCompletedTorrentWithSeedingDisabled) "Completed" else "Downloading"
            "waiting" -> "Waiting"
            "paused" -> if (isCompletedTorrentWithSeedingDisabled) "Completed" else "Paused"
            else -> currentDbStatus ?: "Waiting"
        }
    }
}

