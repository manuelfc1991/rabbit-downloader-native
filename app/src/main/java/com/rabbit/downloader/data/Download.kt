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
    val gid: String?, // aria2 GID or yt-dlp internal ID
    val url: String,
    val title: String?,
    val status: String?, // Pending, Downloading, Paused, Completed, Error
    val progress: Float = 0f,
    val filePath: String?, // mapped from file_path
    val engine: String?, // 'aria2' or 'yt-dlp'
    val format: String? = "video",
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
    val retryCount: Int = 0,
    val timestamp: Long = System.currentTimeMillis()
)
