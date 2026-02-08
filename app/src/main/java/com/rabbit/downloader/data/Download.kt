package com.rabbit.downloader.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["gid"], unique = true),
        Index(value = ["status"]),
        Index(value = ["timestamp"])
    ]
)
data class Download(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val gid: String? = null, // aria2 GID or yt-dlp internal ID
    val url: String,
    val title: String? = null,
    val status: String? = null, // Pending, Downloading, Paused, Completed, Error
    val progress: Float = 0f,
    val filePath: String? = null, // mapped from file_path
    val engine: String? = null, // 'aria2' or 'yt-dlp'
    val format: String? = "best",
    val quality: String? = "best",
    val downloadSpeed: String? = null,
    val uploadSpeed: String? = null,
    val eta: String? = null,
    val thumbnailUrl: String? = null,
    val duration: String? = null,
    val resolution: String? = null,
    val torrentData: String? = null, // Base64 encoded torrent file
    val fileSize: String? = null,
    val downloadedSize: String? = null,
    val isSequential: Boolean = false,
    val maxDownloadSpeed: Long = 0, // 0 = unlimited
    val maxUploadSpeed: Long = 0, // 0 = unlimited
    val retryCount: Int = 0,
    val lastManualAction: Long = 0, 
    val scheduledStartTime: Long? = null,
    val source: String? = "App", // 'App' or 'Remote'
    val infoHash: String? = null, // Torrent info hash (used for .torrent file name)
    val timestamp: Long = System.currentTimeMillis()
)
