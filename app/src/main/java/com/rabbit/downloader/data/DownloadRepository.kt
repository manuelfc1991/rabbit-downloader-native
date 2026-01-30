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
            // Allow reset if we are transitioning (current is high, new is low) or significant drop (file selection change)
            val isReset = (currentProgress >= 95f && progress < 10f)
            val isSignificantDrop = (currentProgress - progress) > 5f
            val shouldUpdateProgress = progress > currentProgress || progress >= 100f || isReset || isSignificantDrop
            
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

    suspend fun deleteDownload(gid: String, deleteFile: Boolean = false) {
        val download = appDao.getDownloadByGid(gid)
        if (download != null) {
            if (download.engine == "aria2") {
                removeAria2Download(gid)
            }
            if (deleteFile) {
                performFileDeletion(download)
            }
        }
        appDao.deleteDownload(gid)
    }

    suspend fun deleteDownloadById(id: Int, deleteFile: Boolean = false) {
        val download = appDao.getDownloadById(id)
        if (download != null) {
            if (!download.gid.isNullOrBlank() && download.engine == "aria2") {
                removeAria2Download(download.gid)
            }
            if (deleteFile) {
                performFileDeletion(download)
            }
        }
        appDao.deleteDownloadById(id)
    }

    private fun performFileDeletion(download: Download) {
        try {
            // 1. Try explicit path
            if (!download.filePath.isNullOrBlank()) {
                val file = java.io.File(download.filePath)
                if (file.exists()) {
                    if (file.isDirectory) {
                        file.deleteRecursively()
                    } else {
                        file.delete()
                        // Try deleting potential partials/aria2 files too
                        val ariaFile = java.io.File("${download.filePath}.aria2")
                        if (ariaFile.exists()) ariaFile.delete()
                    }
                }
            } 
            
            // 2. Try inferred path/folder if explicit failed or was null
            // This is crucial for Torrents where the "Title" is often the Folder Name
            val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val targetDir = java.io.File(dir, "Rabbit")
            
            val title = download.title
            if (!title.isNullOrBlank()) {
               // Try to find file or directory by name in Rabbit root and subfolders
               val likelyMatches = targetDir.walkTopDown().maxDepth(2).filter { 
                   it.name.startsWith(title.take(30)) // Match start of title
               }.toList()
               
               likelyMatches.forEach { f ->
                   // Double check exact match or known extensions
                    if (f.name == title || f.name.startsWith("$title.")) {
                        if (f.isDirectory) {
                             f.deleteRecursively()
                        } else {
                             f.delete()
                             // Delete .aria2 control file
                             val af = java.io.File("${f.absolutePath}.aria2")
                             if (af.exists()) af.delete()
                        }
                    }
               }
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to delete file", e)
        }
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
            
            // 3. CLEANUP PARENT/METADATA TASK
            // If this download was spawned by a metadata task (magnet link), that metadata task might still be "Stopped" in history.
            // We search for any task that says it is "followedBy" THIS gid, and remove it.
            cleanupParentMetadata(gid, token)
            
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to remove download from Aria2: $gid", e)
        }
    }

    suspend fun restartCompletedTorrent(gid: String, selectionOption: String) {
        val download = appDao.getDownloadByGid(gid) ?: return
        if (download.engine != "aria2") return
        
        try {
            val token = "token:${getRpcToken()}"
            
            // 0. Recover URI/InfoHash BEFORE removing the result
            // 'download.url' might be "Discovered Task" which is invalid.
            // We need to get the real Magnet/InfoHash from the engine if possible.
            var validUri = download.url
            if (validUri.isNullOrBlank() || (!validUri.startsWith("http") && !validUri.startsWith("magnet") && !validUri.startsWith("ftp"))) {
                // Try to recover from engine
                try {
                    val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = listOf(token, gid))
                    val statusResp = Aria2Client.service.tellStatus(statusReq)
                    val task = statusResp.body()?.result
                    
                    if (task?.infoHash != null) {
                        validUri = "magnet:?xt=urn:btih:${task.infoHash}"
                        android.util.Log.i("DownloadRepository", "Recovered magnet URI from engine: $validUri")
                    } else if (!task?.files.isNullOrEmpty()) {
                         // Try to get URI from first file? usually empty for magnets
                         validUri = task?.files?.firstOrNull()?.uris?.firstOrNull()?.uri ?: validUri
                    }
                } catch(e: Exception) {
                    android.util.Log.w("DownloadRepository", "Failed to recover InfoHash from engine before restart", e)
                }
            }
            
            // If still invalid, we can't restart
            if (validUri.isNullOrBlank() || (!validUri.startsWith("http") && !validUri.startsWith("magnet") && !validUri.startsWith("ftp"))) {
                 android.util.Log.e("DownloadRepository", "Cannot restart torrent: Invalid URI '$validUri'")
                 return
            }

            // 1. Remove the old result (It's completed/stopped)
            val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, gid))
            Aria2Client.service.executeStringResult(removeResultReq)
            
            // 2. Prepare Options
            val options = mutableMapOf<String, String>()
            if (selectionOption.isNotBlank()) {
                options["select-file"] = selectionOption
            }
            
            var newGid: String? = null
            
            // 3. Re-add
            if (!download.torrentData.isNullOrBlank()) {
                // It was a .torrent file
                val addTorrentReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.addTorrent",
                    params = listOf(token, download.torrentData, emptyList<String>(), options)
                )
                val resp = Aria2Client.service.executeStringResult(addTorrentReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
            } else {
                // Magnet or URL
                val addUriReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(), 
                    method = "aria2.addUri", 
                    params = listOf(token, listOf(validUri), options)
                )
                val resp = Aria2Client.service.executeStringResult(addUriReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
            }
            
            // 4. Update DB
            if (newGid != null) {
                android.util.Log.i("DownloadRepository", "Restarted completed torrent. Old GID: $gid -> New GID: $newGid")
                // Update GID and Status
                appDao.updateGid(download.id, newGid)
                // Use repository's updateStatus to handle logic and types
                updateStatus(newGid, "Starting", 0f) 
                appDao.updateDownloadedSize(newGid, download.downloadedSize ?: "0 B") // Keep old size visual until update
                
                // Also update the URL in DB if we recovered a better one
                if (validUri != download.url) {
                     // We don't have a direct method for this exposed in Repo yet, let's skip for now or add one.
                     // But at least the download is running now.
                }
            } else {
                android.util.Log.e("DownloadRepository", "Failed to get new GID when restarting torrent")
            }
        } catch (e: Exception) {
             android.util.Log.e("DownloadRepository", "Failed to restart torrent", e)
        }
    }
    
    private suspend fun cleanupParentMetadata(childGid: String, token: String) {
        try {
            // Fetch recent stopped tasks (Metadata usually finishes and stays in stopped)
            // Fetching 50 should be enough for recent history.
            val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(token, 0, 50))
            val response = Aria2Client.service.tellStopped(stoppedReq)
            
            if (response.isSuccessful) {
                val stoppedTasks = response.body()?.result ?: emptyList()
                val parentTask = stoppedTasks.find { it.followedBy?.contains(childGid) == true }
                
                if (parentTask != null) {
                    android.util.Log.i("DownloadRepository", "Found parent metadata task ${parentTask.gid} for child $childGid. Deleting parent...")
                    val removeParentReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, parentTask.gid))
                    Aria2Client.service.executeStringResult(removeParentReq)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to cleanup parent metadata", e)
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
