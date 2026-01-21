package com.rabbit.downloader.data

import androidx.work.*
import com.rabbit.downloader.service.DownloadWorker
import kotlinx.coroutines.flow.Flow

class DownloadRepository(private val appDao: AppDao, private val context: android.content.Context) {

    fun enqueueDownloadWork() {
        android.util.Log.d("DownloadRepository", "enqueueDownloadWork() called")
        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .addTag("DownloadWork")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "DownloadWork",
            ExistingWorkPolicy.KEEP,
            workRequest
        )
    }

    @Suppress("unused")
    val allDownloads: Flow<List<Download>> = appDao.getAllDownloads()

    fun getDownloadsByStatus(statuses: List<String>): Flow<List<Download>> {
        return appDao.getDownloadsByStatus(statuses)
    }

    suspend fun getDownloadsByStatusSync(statuses: List<String>): List<Download> {
        return appDao.getDownloadsByStatusSync(statuses)
    }

    @Suppress("unused")
    suspend fun getPendingDownloads(): List<Download> {
        return appDao.getPendingDownloads()
    }

    suspend fun getDownloadByGid(gid: String): Download? {
        return appDao.getDownloadByGid(gid)
    }
    
    suspend fun getDownloadById(id: Int): Download? {
        return appDao.getDownloadById(id)
    }
    
    @Suppress("unused")
    suspend fun getDownloadByUrl(url: String): Download? {
        return appDao.getDownloadByUrl(url)
    }

    suspend fun insertDownload(download: Download): Long {
        return appDao.insertDownload(download)
    }

    suspend fun updateStatus(gid: String, status: String, progress: Float? = null, speed: String? = null, eta: String? = null) {
        val current = appDao.getDownloadByGid(gid)
        if (progress != null) {
            // Safe Progress Logic: Only update if progress increased or reached 100%
            // EXCEPT if we are resetting (progress near 0) or the download is starting over (status is Starting/Waiting)
            val currentProgress = current?.progress ?: 0f
            val isRestarting = (status == "Starting" || status == "Waiting" || status == "Pending") && progress < 1f
            val shouldUpdateProgress = progress > currentProgress || progress == 100f || isRestarting || progress == 0f
            
            appDao.updateStatus(
                gid, 
                status, 
                if (shouldUpdateProgress) progress else currentProgress, 
                speed ?: current?.downloadSpeed, 
                eta ?: current?.eta
            )
        } else {
            appDao.updateStatus(gid, status)
        }
    }

    suspend fun pauseAllDownloads() {
        val activeStatuses = listOf("Downloading", "Starting", "Pending", "Waiting")
        appDao.updateStatusForStatuses(activeStatuses, "Paused")
    }

    suspend fun resumeAllDownloads() {
        val pausedStatuses = listOf("Paused", "Error")
        appDao.updateStatusForStatuses(pausedStatuses, "Pending")
    }

    suspend fun updateStatusForStatuses(statuses: List<String>, newStatus: String) {
        appDao.updateStatusForStatuses(statuses, newStatus)
    }

    @Suppress("unused")
    suspend fun updateSpeedAndEta(gid: String, downloadSpeed: String?, uploadSpeed: String?, eta: String?) {
        appDao.updateSpeedAndEta(gid, downloadSpeed, uploadSpeed, eta)
    }

    suspend fun updateTitle(gid: String, title: String) {
        appDao.updateTitle(gid, title)
    }

    @Suppress("unused")
    suspend fun updateFilePath(gid: String, filePath: String) {
        appDao.updateFilePath(gid, filePath)
    }
    
    suspend fun updateGid(id: Int, newGid: String) {
        appDao.updateGid(id, newGid)
    }

    suspend fun updateFileSize(gid: String, size: String) {
        if (size.isNotBlank()) {
            appDao.updateFileSize(gid, size)
        }
    }

    suspend fun updateMetadata(gid: String, thumbnailUrl: String?, duration: String?, resolution: String?) {
        appDao.updateMetadata(gid, thumbnailUrl, duration, resolution)
    }

    suspend fun updateFormatSelection(gid: String, format: String, quality: String) {
        appDao.updateFormatSelection(gid, format, quality)
    }

    @Suppress("unused")
    suspend fun incrementRetryCount(gid: String) {
        appDao.incrementRetryCount(gid)
    }

    @Suppress("unused")
    suspend fun resetRetryCount(gid: String) {
        appDao.resetRetryCount(gid)
    }

    suspend fun updateDownloadedSize(gid: String, size: String) {
        if (size.isNotBlank()) {
            appDao.updateDownloadedSize(gid, size)
        }
    }

    suspend fun updateGidByOldGid(oldGid: String, newGid: String) {
        val existing = appDao.getDownloadByGid(newGid)
        if (existing != null && existing.gid != oldGid) {
            appDao.deleteDownload(newGid)
        }
        appDao.updateGidByOldGid(oldGid, newGid)
    }

    suspend fun deleteDownload(gid: String) {
        appDao.deleteDownload(gid)
    }

    suspend fun deleteDownloadById(id: Int) {
        appDao.deleteDownloadById(id)
    }

    suspend fun deleteAllDownloads() {
        appDao.deleteAllDownloads()
    }

    // Settings
    suspend fun getSetting(key: String, defaultValue: String?): String? {
        return appDao.getSetting(key) ?: defaultValue
    }

    suspend fun getAllSettings(): Map<String, String> {
        return appDao.getAllSettings().associate { it.key to (it.value ?: "") }
    }

    suspend fun setSetting(key: String, value: String) {
        appDao.setSetting(Setting(key, value))
    }
}
