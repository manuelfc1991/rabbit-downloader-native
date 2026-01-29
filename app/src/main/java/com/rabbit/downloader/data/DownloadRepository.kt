package com.rabbit.downloader.data

import androidx.work.*
import com.rabbit.downloader.service.DownloadWorker
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.JsonRpcRequest
import kotlinx.coroutines.flow.Flow
import java.util.UUID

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

    suspend fun updateStatus(gid: String, status: String, progress: Float? = null, speed: String? = null, eta: String? = null, timestamp: Long = 0) {
        val current = appDao.getDownloadByGid(gid)
        if (progress != null) {
            // Safe Progress Logic: Only update if progress increased or reached 100%
            // SPECIAL CASE: Allow reset to 0% if current is 100% (e.g. Magnet Metadata transition)
            val currentProgress = current?.progress ?: 0f
            // Allow reset if we are transitioning (current is high, new is low)
            val isReset = currentProgress >= 95f && progress < 10f
            val shouldUpdateProgress = progress > currentProgress || progress >= 100f || isReset
            
            appDao.updateStatus(
                gid, 
                status, 
                if (shouldUpdateProgress) progress else currentProgress, 
                speed ?: current?.downloadSpeed, 
                eta ?: current?.eta,
                timestamp
            )
        } else {
            appDao.updateStatus(gid, status, timestamp)
        }
    }

    suspend fun pauseAllDownloads() {
        val activeStatuses = listOf("Downloading", "Starting", "Pending", "Waiting")
        appDao.updateStatusForStatuses(activeStatuses, "Paused", System.currentTimeMillis())
    }

    suspend fun resumeAllDownloads() {
        val pausedStatuses = listOf("Paused", "Error")
        appDao.updateStatusForStatuses(pausedStatuses, "Pending", System.currentTimeMillis())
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

    suspend fun updateSequential(gid: String, isSequential: Boolean) {
        appDao.updateSequential(gid, isSequential)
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
            deleteDownload(newGid)
        }
        appDao.updateGidByOldGid(oldGid, newGid)
    }

    suspend fun deleteDownload(gid: String) {
        val download = appDao.getDownloadByGid(gid)
        if (download != null && download.engine == "aria2") {
            removeAria2Download(gid)
        }
        appDao.deleteDownload(gid)
    }

    suspend fun deleteDownloadById(id: Int) {
        val download = appDao.getDownloadById(id)
        if (download != null && !download.gid.isNullOrBlank() && download.engine == "aria2") {
            removeAria2Download(download.gid)
        }
        appDao.deleteDownloadById(id)
    }

    private suspend fun removeAria2Download(gid: String) {
        try {
            val token = "token:${getRpcToken()}"
            // 1. Try to remove from active/waiting/paused list
            val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, gid))
            Aria2Client.service.executeStringResult(removeReq)
            
            // 2. Also try to remove from stopped/completed list (ignore errors if it wasn't there)
            val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, gid))
            Aria2Client.service.executeStringResult(removeResultReq)
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to remove download from Aria2: $gid", e)
        }
    }

    suspend fun deleteAllDownloads() {
        val all = appDao.getDownloadsByStatusSync(
            listOf("Pending", "Downloading", "Waiting", "Paused", "Error", "Completed", "Starting")
        )
        all.forEach { download ->
            val gid = download.gid
            if (download.engine == "aria2" && !gid.isNullOrBlank()) {
                removeAria2Download(gid)
            }
        }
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

    suspend fun getRpcToken(): String {
        val existing = appDao.getSetting("rpc_token")
        if (!existing.isNullOrBlank()) return existing
        
        // Generate once and store
        val newToken = "rabbit_" + UUID.randomUUID().toString().take(8)
        appDao.setSetting(Setting("rpc_token", newToken))
        return newToken
    }
}
