package com.rabbit.downloader.data

enum class DownloadStatus {
    PENDING,
    STARTING,
    DOWNLOADING,
    WAITING,
    WAITING_WIFI,
    WAITING_BATTERY,
    WAITING_SCHEDULED,
    PAUSED,
    SEEDING,
    COMPLETED,
    ERROR,
    UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): DownloadStatus = when (raw) {
            "Pending" -> PENDING
            "Starting" -> STARTING
            "Downloading" -> DOWNLOADING
            "Waiting" -> WAITING
            "Waiting for Wi-Fi" -> WAITING_WIFI
            "Waiting (Low Battery)" -> WAITING_BATTERY
            "Waiting (Scheduled)" -> WAITING_SCHEDULED
            "Paused", "Stopped" -> PAUSED
            "Seeding" -> SEEDING
            "Completed" -> COMPLETED
            "Error" -> ERROR
            else -> UNKNOWN
        }
    }
}

fun DownloadStatus.isWaiting(): Boolean {
    return this == DownloadStatus.WAITING ||
        this == DownloadStatus.WAITING_WIFI ||
        this == DownloadStatus.WAITING_BATTERY ||
        this == DownloadStatus.WAITING_SCHEDULED
}

