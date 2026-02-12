package com.rabbit.downloader.data

import androidx.work.*
import com.rabbit.downloader.service.DownloadWorker
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.JsonRpcRequest
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class DownloadRepository(private val appDao: AppDao, private val context: android.content.Context) {

    companion object {
        // Cooldown for GIDs that were manually deleted to prevent them from being "discovered" as new remote tasks
        private val deletionCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun markAsDeleted(gid: String?) {
            if (gid == null) return
            deletionCooldown[gid] = System.currentTimeMillis()
        }

        fun isRecentlyDeleted(gid: String?): Boolean {
            if (gid == null) return false
            val timestamp = deletionCooldown[gid] ?: return false
            // 2 minute cooldown
            if (System.currentTimeMillis() - timestamp > 120000L) {
                deletionCooldown.remove(gid)
                return false
            }
            return true
        }
    }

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

    suspend fun updateStatus(gidOrUrl: String, status: String, progress: Float? = null, speed: String? = null, uploadSpeed: String? = null, eta: String? = null, timestamp: Long = 0, notify: Boolean = true) {
        var current = appDao.getDownloadByGid(gidOrUrl)
        val isGid = current != null
        if (current == null) {
            current = appDao.getDownloadByUrl(gidOrUrl)
        }
        
        if (current == null) {
            // If neither GID nor URL found, nothing to update
            return
        }

        val targetGid = current.gid
        val targetUrl = current.url

        if (progress != null) {
            // Safe Progress Logic: Only update if progress increased or reached 100%
            val currentProgress = current.progress
            val recentlyEdited = (System.currentTimeMillis() - current.lastManualAction) < 30000L
            val rawSignificantDrop = (currentProgress - progress) > 1f
            val isReset = (currentProgress >= 95f && progress < 10f) && !recentlyEdited
            val statusChanged = status != current.status
            
            // Safeguard: Prevent "status downgrading" from final states back to active states
            // This protects against various race conditions in progress parsing.
            // EXCEPTION: Allow it if timestamp > 0 (Manual Action from UI)
            val isFinalState = current.status == "Completed" || current.status == "Seeding"
            val isActiveState = status == "Downloading" || status == "Starting" || status == "Pending" || status.startsWith("Waiting")
            if (isFinalState && isActiveState && timestamp == 0L) {
                return
            }
            
            val shouldUpdateProgress = progress > currentProgress || progress >= 100f || isReset || statusChanged
            
            val finalProgress = if (shouldUpdateProgress) {
                if (rawSignificantDrop && recentlyEdited) currentProgress else progress
            } else {
                currentProgress
            }

            val finished = status == "Completed" || status == "Seeding"
            if (isGid && targetGid != null) {
                appDao.updateStatus(targetGid, status, finalProgress, speed ?: current.downloadSpeed, uploadSpeed ?: current.uploadSpeed, eta ?: current.eta, timestamp, forceUpdateTimestamp = finished)
            } else {
                appDao.updateStatusByUrl(targetUrl, status, finalProgress, speed ?: current.downloadSpeed, uploadSpeed ?: current.uploadSpeed, eta ?: current.eta, timestamp)
            }
        } else {
            // Safeguard repeat for status-only updates
            val isFinalState = current.status == "Completed" || current.status == "Seeding"
            val isActiveState = status == "Downloading" || status == "Starting" || status == "Pending" || status.startsWith("Waiting")
            if (isFinalState && isActiveState && timestamp == 0L) {
                return
            }

            if (isGid && targetGid != null) {
                appDao.updateStatus(targetGid, status, timestamp)
            } else {
                appDao.updateStatusByUrl(targetUrl, status, timestamp)
            }
        }
        if (notify) notifyWidget()
    }

    fun notifyWidget() {
        val intent = android.content.Intent("com.rabbit.downloader.REFRESH_WIDGET")
        intent.setComponent(android.content.ComponentName(context, "com.rabbit.downloader.widget.ActiveDownloadsWidget"))
        intent.addFlags(android.content.Intent.FLAG_RECEIVER_FOREGROUND)
        context.sendBroadcast(intent)
    }

    suspend fun pauseAllDownloads(notify: Boolean = true) {
        val activeStatuses = listOf("Downloading", "Starting", "Pending", "Waiting")
        appDao.updateStatusForStatuses(activeStatuses, "Paused", System.currentTimeMillis())
        if (notify) notifyWidget()
    }

    suspend fun resumeAllDownloads(notify: Boolean = true) {
        val pausedStatuses = listOf("Paused", "Error")
        appDao.updateStatusForStatuses(pausedStatuses, "Pending", System.currentTimeMillis())
        if (notify) notifyWidget()
    }

    suspend fun updateStatusForStatuses(statuses: List<String>, newStatus: String, notify: Boolean = true) {
        appDao.updateStatusForStatuses(statuses, newStatus)
        if (notify) notifyWidget()
    }

    @Suppress("unused")
    suspend fun updateSpeedAndEta(gid: String, downloadSpeed: String?, uploadSpeed: String?, eta: String?) {
        appDao.updateSpeedAndEta(gid, downloadSpeed, uploadSpeed, eta)
    }

    suspend fun updateTitle(gidOrUrl: String, title: String) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateTitle(current.gid, title)
            } else {
                appDao.updateTitleByUrl(current.url, title)
            }
            notifyWidget()
        }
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

    suspend fun updateMetadata(gidOrUrl: String, thumbnailUrl: String?, duration: String?, resolution: String?) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateMetadata(current.gid, thumbnailUrl, duration, resolution)
            } else {
                appDao.updateMetadataByUrl(current.url, thumbnailUrl, duration, resolution)
            }
        }
    }

    suspend fun updateFormatSelection(gidOrUrl: String, format: String, quality: String) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateFormatSelection(current.gid, format, quality)
            } else {
                appDao.updateFormatSelectionByUrl(current.url, format, quality)
            }
        }
    }

    suspend fun updateInfoHash(gid: String, infoHash: String) {
        appDao.updateInfoHash(gid, infoHash)
    }

    suspend fun updateSequential(gidOrUrl: String, isSequential: Boolean) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateSequential(current.gid, isSequential)
            } else {
                appDao.updateSequentialByUrl(current.url, isSequential)
            }
        }
    }

    suspend fun updateSpeedLimits(gidOrUrl: String, down: Long, up: Long) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateSpeedLimits(current.gid, down, up)
                applyOptionsToAria2(current.gid, down, up)
            } else {
                appDao.updateSpeedLimitsByUrl(current.url, down, up)
            }
        }
    }

    private suspend fun applyOptionsToAria2(gid: String, down: Long, up: Long) {
        try {
            val token = "token:${getRpcToken()}"
            val options = mutableMapOf<String, String>()
            options["max-download-limit"] = if (down > 0) down.toString() else "0"
            options["max-upload-limit"] = if (up > 0) up.toString() else "0"
            
            val request = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.changeOption",
                params = listOf(token, gid, options)
            )
            Aria2Client.service.changeOption(request)
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to apply speed options to $gid", e)
        }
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
            markAsDeleted(gid)
        }
        appDao.deleteDownload(gid)
        notifyWidget()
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
            markAsDeleted(download.gid)
        }
        appDao.deleteDownloadById(id)
        notifyWidget()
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
               
               // 3. Delete .torrent metadata files (for torrent downloads)
               if (download.engine == "aria2" && !download.infoHash.isNullOrBlank()) {
                   // Aria2 saves .torrent files using the info hash as filename
                   val torrentFile = java.io.File(targetDir, "${download.infoHash}.torrent")
                   if (torrentFile.exists()) {
                       android.util.Log.d("DownloadRepository", "Deleting .torrent file: ${torrentFile.name}")
                       torrentFile.delete()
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
            
            // 0. INSPECT BEFORE DELETION (Crucial for Magnet/Metadata cleaning)
            // We need to know if this GID has spawned children (followedBy) OR if it is a child of another task.
            var children: List<String>? = null
            
            try {
                val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = listOf(token, gid))
                val statusResp = Aria2Client.service.tellStatus(statusReq)
                val task = statusResp.body()?.result
                
                if (task != null) {
                    children = task.followedBy
                }
            } catch (e: Exception) {
                // Task might be gone or error, proceed to try removal anyway
            }

            // 1. Try to remove from active/waiting/paused list
            try {
                val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, gid))
                Aria2Client.service.executeStringResult(removeReq)
            } catch (_: Exception) {}
            
            // 2. Also try to remove from stopped/completed list (ignore errors if it wasn't there)
            try {
                val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, gid))
                Aria2Client.service.executeStringResult(removeResultReq)
            } catch (_: Exception) {}
            
            // 3. REMOVE CHILDREN (If we just deleted a metadata/magnet task)
            children?.forEach { childGid ->
                android.util.Log.i("DownloadRepository", "Replacing deleted parent $gid: Removing child task $childGid")
                // Recursively remove? Or just call remove on child. 
                // Using removeAria2Download recursively is safe as long as no cycles.
                // But simple removal is safer to avoid infinite loops if cycle exists.
                try {
                    val removeChildReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, childGid))
                    Aria2Client.service.executeStringResult(removeChildReq)
                    val removeChildResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, childGid))
                    Aria2Client.service.executeStringResult(removeChildResultReq)
                } catch (e: Exception) {
                     android.util.Log.e("DownloadRepository", "Failed to remove child $childGid", e)
                }
            }

            // 4. CLEANUP PARENT/METADATA TASK
            // If this download was spawned by a metadata task (magnet link), that metadata task might still be "Stopped" in history.
            // We search for any task that says it is "followedBy" THIS gid, and remove it.
            cleanupParentMetadata(gid, token)
            
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to remove download from Aria2: $gid", e)
        }
    }

    suspend fun updateTorrentData(gid: String, base64Data: String) {
        appDao.updateTorrentData(gid, base64Data)
    }

    suspend fun updateScheduledStartTime(gidOrUrl: String, startTime: Long?) {
        val current = appDao.getDownloadByGid(gidOrUrl) ?: appDao.getDownloadByUrl(gidOrUrl)
        if (current != null) {
            if (!current.gid.isNullOrBlank()) {
                appDao.updateScheduledStartTime(current.gid, startTime)
            } else {
                appDao.updateScheduledStartTimeByUrl(current.url, startTime)
            }
            
            // If setting a future schedule, update status to Waiting (Scheduled) immediately
            if (startTime != null && startTime > System.currentTimeMillis()) {
                updateStatus(current.gid ?: current.url, "Waiting (Scheduled)")
            } else if (startTime == null && current.status == "Waiting (Scheduled)") {
                // If cleared, move back to Pending to let worker resume it
                updateStatus(current.gid ?: current.url, "Pending")
            }
        }
    }

    suspend fun getAria2Options(download: Download): MutableMap<String, String> {
        val options = mutableMapOf<String, String>()
        if (download.isSequential) options["sequential-download"] = "true"
        options["allow-overwrite"] = "true"
        options["continue"] = "true"
        if (download.status == "Paused") options["pause"] = "true"
        
        if (download.maxDownloadSpeed > 0) {
            options["max-download-limit"] = download.maxDownloadSpeed.toString()
        }
        if (download.maxUploadSpeed > 0) {
            options["max-upload-limit"] = download.maxUploadSpeed.toString()
        }
        
        // Seeding Logic
        val seedRatio = getSetting("seed_ratio", "1.0") ?: "1.0"
        options["seed-ratio"] = seedRatio
        // If ratio is 0.0, it means seed forever. In aria2, seed-time=0 can also be used, 
        // but seed-ratio=0 is often interpreted as "don't seed" or "seed forever" depending on version.
        // For aria2, seed-ratio=0 means seed forever if it's set globally, but 
        // here we just pass whatever the user set.

        // Base download directory logic
        val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val rabbitDir = java.io.File(baseDir, "Rabbit")
        if (!rabbitDir.exists()) rabbitDir.mkdirs()

        // Auto-Categorization Logic
        val autoCat = getSetting("auto_category", "false")?.toBoolean() ?: false
        val targetDir = if (autoCat) {
            var category = "Other"
            if (!download.torrentData.isNullOrBlank() || download.url.startsWith("magnet:")) {
                category = "Torrent"
            } else {
                val lowerUrl = download.url.lowercase()
                if (lowerUrl.endsWith(".zip") || lowerUrl.endsWith(".rar") || lowerUrl.endsWith(".7z") || lowerUrl.endsWith(".tar") || lowerUrl.endsWith(".gz") || lowerUrl.endsWith(".iso")) {
                    category = "Compressed"
                } else if (lowerUrl.endsWith(".exe") || lowerUrl.endsWith(".apk") || lowerUrl.endsWith(".msi") || lowerUrl.endsWith(".deb") || lowerUrl.endsWith(".rpm")) {
                    category = "Software"
                } else if (lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg") || lowerUrl.endsWith(".png") || lowerUrl.endsWith(".gif") || lowerUrl.endsWith(".webp")) {
                    category = "Images"
                } else if (lowerUrl.endsWith(".pdf") || lowerUrl.endsWith(".doc") || lowerUrl.endsWith(".docx") || lowerUrl.endsWith(".xls") || lowerUrl.endsWith(".txt")) {
                    category = "Documents"
                } else if (lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".mkv") || lowerUrl.endsWith(".avi") || lowerUrl.endsWith(".mov")) {
                    category = "Video"
                } else if (lowerUrl.endsWith(".mp3") || lowerUrl.endsWith(".wav") || lowerUrl.endsWith(".flac") || lowerUrl.endsWith(".m4a")) {
                    category = "Music"
                }
            }
            val catDir = java.io.File(rabbitDir, category)
            if (!catDir.exists()) catDir.mkdirs()
            catDir
        } else {
            rabbitDir
        }

        options["dir"] = targetDir.absolutePath
        return options
    }

    suspend fun restartCompletedTorrent(gid: String, selectionOption: String) {
        val download = appDao.getDownloadByGid(gid) ?: return
        if (download.engine != "aria2") return
        
        try {
            val token = "token:${getRpcToken()}"
            
            // 1. Recover URI/InfoHash BEFORE removing the result
            var validUri = download.url
            var b64Data = download.torrentData
            var infoHashRecovered: String? = null
            var recoveredDir: String? = null
            var recoveredSelection: String? = null

            try {
                val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = listOf(token, gid))
                val statusResp = Aria2Client.service.tellStatus(statusReq)
                val task = statusResp.body()?.result

                if (task != null) {
                    infoHashRecovered = task.infoHash
                    recoveredDir = task.dir
                    if (selectionOption.isBlank()) {
                        recoveredSelection = task.files?.filter { it.selected == "true" }?.joinToString(",") { it.index }
                    }

                    if (validUri.isBlank() || (!validUri.startsWith("http") && !validUri.startsWith("magnet") && !validUri.startsWith("ftp"))) {
                        if (!task.infoHash.isNullOrBlank()) {
                            validUri = "magnet:?xt=urn:btih:${task.infoHash}"
                        } else if (!task.files.isNullOrEmpty()) {
                            validUri = task.files.firstOrNull()?.uris?.firstOrNull()?.uri ?: validUri
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("DownloadRepository", "Failed to probe task from engine before restart", e)
            }

            // Path Rescue/Robustness: If recoveredDir is null (task was removed from aria2 history),
            // try to derive it from the saved filePath in DB.
            if (recoveredDir.isNullOrBlank() && !download.filePath.isNullOrBlank()) {
                val f = java.io.File(download.filePath)
                // For torrents, aria2 "dir" is the parent of the folder/file.
                recoveredDir = if (f.isDirectory) f.parent else f.parent
                android.util.Log.i("DownloadRepository", "Recovered dir from DB filePath for restart: $recoveredDir")
            }

            // Disk-based Metadata Recovery if DB is empty
            if (b64Data.isNullOrBlank()) {
                val hashToSearch = infoHashRecovered ?: download.url.let { 
                    if (it.startsWith("magnet:?xt=urn:btih:")) it.substringAfter("btih:").substringBefore("&").lowercase() else null 
                }
                
                if (!hashToSearch.isNullOrBlank()) {
                    val rabbitOptions = getAria2Options(download)
                    val dirToSearch = recoveredDir ?: rabbitOptions["dir"]
                    val dir = dirToSearch?.let { java.io.File(it) }
                    if (dir != null) {
                        // Check both lowercase and uppercase hex filenames
                        val torrentFile = java.io.File(dir, "${hashToSearch.lowercase()}.torrent")
                        val altFile = java.io.File(dir, "${hashToSearch.uppercase()}.torrent")
                        val finalFile = if (torrentFile.exists()) torrentFile else if (altFile.exists()) altFile else null
                        
                        if (finalFile != null) {
                            try {
                                val bytes = finalFile.readBytes()
                                b64Data = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                                android.util.Log.i("DownloadRepository", "Recovered metadata from disk for restart: ${finalFile.name}")
                            } catch (e: Exception) {
                                android.util.Log.w("DownloadRepository", "Failed to read recovered metadata file", e)
                            }
                        }
                    }
                }
            }

            if (validUri.isBlank() && b64Data.isNullOrBlank()) {
                 android.util.Log.e("DownloadRepository", "Cannot restart torrent: No URI and no metadata")
                 return
            }

            // 2. Proactive Cleanup: Remove if ACTIVE (seeding) OR STOPPED (result)
            try {
                // Try stop first if active
                val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, gid))
                Aria2Client.service.executeStringResult(removeReq)
                android.util.Log.d("DownloadRepository", "Removed active task $gid before restart")
            } catch (_: Exception) {}

            try {
                // Then remove result
                val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, gid))
                Aria2Client.service.executeStringResult(removeResultReq)
                android.util.Log.d("DownloadRepository", "Removed stopped result $gid before restart")
            } catch (_: Exception) {}
            
            // 3. Prepare Options
            val options = getAria2Options(download)
            if (recoveredDir != null) {
                options["dir"] = recoveredDir
                // IMPORTANT: Force aria2 to check existing files when reseeding, 
                // especially since we just removed the .aria2 control file.
                options["check-integrity"] = "true"
            }
            
            val finalSelection = selectionOption.ifBlank { recoveredSelection }
            if (!finalSelection.isNullOrBlank()) {
                options["select-file"] = finalSelection
            }
            
            var newGid: String? = null
            
            // 4. Re-add
            if (!b64Data.isNullOrBlank()) {
                android.util.Log.i("DownloadRepository", "Restarting torrent using saved/recovered metadata (${b64Data.length} chars) in dir: ${options["dir"]}")
                val addTorrentReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.addTorrent",
                    params = listOf(token, b64Data, emptyList<String>(), options)
                )
                val resp = Aria2Client.service.executeStringResult(addTorrentReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
                else android.util.Log.e("DownloadRepository", "addTorrent failed: ${resp.code()} ${resp.errorBody()?.string()}")
            } else {
                android.util.Log.i("DownloadRepository", "Restarting torrent using URI: $validUri in dir: ${options["dir"]}")
                val addUriReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(), 
                    method = "aria2.addUri", 
                    params = listOf(token, listOf(validUri), options)
                )
                val resp = Aria2Client.service.executeStringResult(addUriReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
                else android.util.Log.e("DownloadRepository", "addUri failed: ${resp.code()} ${resp.errorBody()?.string()}")
            }
            
            // 4. Update DB
            if (newGid != null) {
                android.util.Log.i("DownloadRepository", "Restarted completed torrent. Old GID: $gid -> New GID: $newGid")
                appDao.updateGid(download.id, newGid)
                // Preserve the 100% progress and set lastManualAction to protect it from worker override during check
                updateStatus(newGid, "Starting", 100f, timestamp = System.currentTimeMillis()) 
                appDao.updateLastManualAction(newGid, System.currentTimeMillis())
                appDao.updateDownloadedSize(newGid, download.downloadedSize ?: "0 B")
                enqueueDownloadWork() // Trigger worker to handle the restarted task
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
            val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(token, 0, 300))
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

    fun getSettingFlow(key: String): Flow<String?> {
        return appDao.getSettingFlow(key)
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
