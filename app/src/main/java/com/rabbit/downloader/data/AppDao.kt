package com.rabbit.downloader.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // --- Downloads ---

    @Query("SELECT * FROM downloads ORDER BY timestamp DESC")
    fun getAllDownloads(): Flow<List<Download>>

    @Query("SELECT * FROM downloads WHERE status IN (:statuses) ORDER BY timestamp DESC")
    fun getDownloadsByStatus(statuses: List<String>): Flow<List<Download>>

    @Query("SELECT * FROM downloads WHERE status IN (:statuses) ORDER BY timestamp DESC")
    suspend fun getDownloadsByStatusSync(statuses: List<String>): List<Download>

    @Query("SELECT * FROM downloads WHERE status = 'Pending'")
    suspend fun getPendingDownloads(): List<Download>

    @Query("SELECT * FROM downloads WHERE gid = :gid LIMIT 1")
    suspend fun getDownloadByGid(gid: String): Download?

    @Query("SELECT * FROM downloads WHERE url = :url LIMIT 1")
    suspend fun getDownloadByUrl(url: String): Download?

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getDownloadById(id: Int): Download?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(download: Download): Long

    @Query("UPDATE downloads SET status = :status, progress = :progress, downloadSpeed = :speed, uploadSpeed = :uploadSpeed, eta = :eta, timestamp = CASE WHEN :forceUpdateTimestamp THEN :currentTime ELSE timestamp END, lastManualAction = CASE WHEN :manualTimestamp > 0 THEN :manualTimestamp ELSE lastManualAction END WHERE gid = :gid")
    suspend fun updateStatus(gid: String, status: String, progress: Float, speed: String?, uploadSpeed: String?, eta: String?, manualTimestamp: Long = 0, currentTime: Long = System.currentTimeMillis(), forceUpdateTimestamp: Boolean = false)

    @Query("UPDATE downloads SET status = :status, lastManualAction = CASE WHEN :timestamp > 0 THEN :timestamp ELSE lastManualAction END WHERE gid = :gid")
    suspend fun updateStatus(gid: String, status: String, timestamp: Long = 0)

    @Query("UPDATE downloads SET status = :status, progress = :progress, downloadSpeed = :speed, uploadSpeed = :uploadSpeed, eta = :eta, lastManualAction = CASE WHEN :timestamp > 0 THEN :timestamp ELSE lastManualAction END WHERE url = :url")
    suspend fun updateStatusByUrl(url: String, status: String, progress: Float, speed: String?, uploadSpeed: String?, eta: String?, timestamp: Long = 0)

    @Query("UPDATE downloads SET status = :status, lastManualAction = CASE WHEN :timestamp > 0 THEN :timestamp ELSE lastManualAction END WHERE url = :url")
    suspend fun updateStatusByUrl(url: String, status: String, timestamp: Long = 0)

    @Query("UPDATE downloads SET status = :newStatus, lastManualAction = CASE WHEN :timestamp > 0 THEN :timestamp ELSE lastManualAction END WHERE status IN (:currentStatuses)")
    suspend fun updateStatusForStatuses(currentStatuses: List<String>, newStatus: String, timestamp: Long = 0)

    @Query("UPDATE downloads SET downloadSpeed = :downloadSpeed, uploadSpeed = :uploadSpeed, eta = :eta WHERE gid = :gid")
    suspend fun updateSpeedAndEta(gid: String, downloadSpeed: String?, uploadSpeed: String?, eta: String?)

    @Query("UPDATE downloads SET title = :title WHERE gid = :gid")
    suspend fun updateTitle(gid: String, title: String)

    @Query("UPDATE downloads SET title = :title WHERE url = :url")
    suspend fun updateTitleByUrl(url: String, title: String)

    @Query("UPDATE downloads SET filePath = :filePath WHERE gid = :gid")
    suspend fun updateFilePath(gid: String, filePath: String)
    
    @Query("UPDATE downloads SET gid = :newGid WHERE id = :id")
    suspend fun updateGid(id: Int, newGid: String)

    @Query("UPDATE downloads SET gid = :newGid WHERE gid = :oldGid")
    suspend fun updateGidByOldGid(oldGid: String, newGid: String)
    
    @Query("UPDATE downloads SET lastManualAction = :timestamp WHERE gid = :gid")
    suspend fun updateLastManualAction(gid: String, timestamp: Long)

    @Query("UPDATE downloads SET fileSize = :size WHERE gid = :gid")
    suspend fun updateFileSize(gid: String, size: String)

    @Query("UPDATE downloads SET downloadedSize = :size WHERE gid = :gid")
    suspend fun updateDownloadedSize(gid: String, size: String)

    @Query("UPDATE downloads SET thumbnailUrl = :thumbnailUrl, duration = :duration, resolution = :resolution WHERE gid = :gid")
    suspend fun updateMetadata(gid: String, thumbnailUrl: String?, duration: String?, resolution: String?)

    @Query("UPDATE downloads SET thumbnailUrl = :thumbnailUrl, duration = :duration, resolution = :resolution WHERE url = :url")
    suspend fun updateMetadataByUrl(url: String, thumbnailUrl: String?, duration: String?, resolution: String?)

    @Query("UPDATE downloads SET format = :format, quality = :quality WHERE gid = :gid")
    suspend fun updateFormatSelection(gid: String, format: String, quality: String)

    @Query("UPDATE downloads SET format = :format, quality = :quality WHERE url = :url")
    suspend fun updateFormatSelectionByUrl(url: String, format: String, quality: String)

    @Query("UPDATE downloads SET isSequential = :isSequential WHERE gid = :gid")
    suspend fun updateSequential(gid: String, isSequential: Boolean)

    @Query("UPDATE downloads SET isSequential = :isSequential WHERE url = :url")
    suspend fun updateSequentialByUrl(url: String, isSequential: Boolean)

    @Query("UPDATE downloads SET infoHash = :infoHash WHERE gid = :gid")
    suspend fun updateInfoHash(gid: String, infoHash: String)
    
    @Query("UPDATE downloads SET maxDownloadSpeed = :down, maxUploadSpeed = :up WHERE gid = :gid")
    suspend fun updateSpeedLimits(gid: String, down: Long, up: Long)

    @Query("UPDATE downloads SET maxDownloadSpeed = :down, maxUploadSpeed = :up WHERE url = :url")
    suspend fun updateSpeedLimitsByUrl(url: String, down: Long, up: Long)

    @Query("UPDATE downloads SET torrentData = :base64Data WHERE gid = :gid")
    suspend fun updateTorrentData(gid: String, base64Data: String)

    @Query("UPDATE downloads SET scheduledStartTime = :startTime WHERE gid = :gid")
    suspend fun updateScheduledStartTime(gid: String, startTime: Long?)

    @Query("UPDATE downloads SET scheduledStartTime = :startTime WHERE url = :url")
    suspend fun updateScheduledStartTimeByUrl(url: String, startTime: Long?)

    @Query("UPDATE downloads SET retryCount = retryCount + 1 WHERE gid = :gid")
    suspend fun incrementRetryCount(gid: String)

    @Query("UPDATE downloads SET retryCount = 0 WHERE gid = :gid")
    suspend fun resetRetryCount(gid: String)

    // Using a transaction for the "update gid by old gid" logic or doing it in the Repo
    @Query("DELETE FROM downloads WHERE gid = :gid")
    suspend fun deleteDownload(gid: String)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownloadById(id: Int)

    @Query("DELETE FROM downloads")
    suspend fun deleteAllDownloads()

    // --- Settings ---

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun getSetting(key: String): String?

    @Query("SELECT value FROM settings WHERE `key` = :key")
    fun getSettingFlow(key: String): Flow<String?>

    @Query("SELECT * FROM settings")
    suspend fun getAllSettings(): List<Setting>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setSetting(setting: Setting)
}
