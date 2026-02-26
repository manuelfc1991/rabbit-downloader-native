package com.rabbit.downloader.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.storage.StorageManager
import androidx.work.*
import com.rabbit.downloader.service.DownloadWorker
import com.rabbit.downloader.network.AriaRpcService
import com.rabbit.downloader.network.model.JsonRpcParams
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.security.SecureSettingsStore
import com.rabbit.downloader.util.DownloadStatusTransition
import com.rabbit.downloader.util.TorrentNetworkDefaults
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

class DownloadRepository(private val appDao: AppDao, private val context: android.content.Context) {
    private val ariaRpc = AriaRpcService()
    private val secureStore = SecureSettingsStore(context)
    private data class TorrentCleanupSnapshot(
        val filePaths: Set<String> = emptySet(),
        val infoHashes: Set<String> = emptySet(),
        val dirPath: String? = null,
        val torrentName: String? = null
    )

    companion object {
        // Cooldown for GIDs that were manually deleted to prevent them from being "discovered" as new remote tasks
        private val deletionCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()
        // Short-lived reservations for local magnet metadata discovery sessions.
        // While reserved, orphan import should not label tasks as "Remote".
        private val localDiscoveryReservation = java.util.concurrent.ConcurrentHashMap<String, Long>()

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

        fun markDiscoveryReserved(gid: String?) {
            if (gid.isNullOrBlank()) return
            localDiscoveryReservation[gid] = System.currentTimeMillis()
        }

        fun clearDiscoveryReserved(gid: String?) {
            if (gid.isNullOrBlank()) return
            localDiscoveryReservation.remove(gid)
        }

        fun isDiscoveryReserved(gid: String?): Boolean {
            if (gid.isNullOrBlank()) return false
            val ts = localDiscoveryReservation[gid] ?: return false
            // Reservation expires quickly so true remote tasks are still importable.
            if (System.currentTimeMillis() - ts > 180000L) {
                localDiscoveryReservation.remove(gid)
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

    suspend fun getAllDownloadsSync(): List<Download> {
        return appDao.getAllDownloadsSync()
    }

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

    suspend fun findDuplicateDownload(
        url: String,
        title: String? = null,
        torrentData: String? = null
    ): Download? {
        val all = appDao.getAllDownloadsSync()
        val normalizedUrl = normalizeUrl(url)
        val normalizedTitle = title?.trim()?.lowercase().orEmpty()
        return all.firstOrNull { existing ->
            if (!torrentData.isNullOrBlank() && !existing.torrentData.isNullOrBlank() && existing.torrentData == torrentData) {
                return@firstOrNull true
            }
            val sameUrl = normalizeUrl(existing.url) == normalizedUrl
            if (sameUrl && existing.status != "Error") {
                return@firstOrNull true
            }
            if (normalizedTitle.isNotBlank() && !existing.title.isNullOrBlank()) {
                val sameTitle = existing.title.trim().lowercase() == normalizedTitle
                if (sameTitle && existing.status != "Error") {
                    return@firstOrNull true
                }
            }
            false
        }
    }

    suspend fun estimateFreeStorageBytes(): Long {
        val dir = getRabbitDir()
        if (!dir.exists()) dir.mkdirs()
        return estimateAvailableBytes(dir)
    }

    private fun estimateAvailableBytes(dir: File): Long {
        val fallbackBytes = dir.usableSpace.coerceAtLeast(0L)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return fallbackBytes
        return try {
            val storageManager = context.getSystemService(StorageManager::class.java) ?: return fallbackBytes
            val allocatableBytes = storageManager.getAllocatableBytes(storageManager.getUuidForPath(dir))
            allocatableBytes.coerceAtLeast(fallbackBytes)
        } catch (_: Exception) {
            fallbackBytes
        }
    }

    suspend fun estimateDownloadBytes(download: Download): Long {
        val parsed = parseSizeStringToBytes(download.fileSize)
        if (parsed > 0L) return parsed
        return when (download.engine) {
            "yt-dlp" -> 200L * 1024 * 1024
            "aria2" -> 100L * 1024 * 1024
            else -> 80L * 1024 * 1024
        }
    }

    suspend fun listCleanupCandidates(
        oldCompletedDays: Int = 7
    ): Triple<Int, Int, Int> {
        val now = System.currentTimeMillis()
        val cutoff = now - oldCompletedDays.coerceAtLeast(1) * 24L * 60L * 60L * 1000L
        val failedCount = appDao.getDownloadsByStatusSync(listOf("Error")).size
        val oldCompletedCount = appDao.getDownloadsByStatusSync(listOf("Completed"))
            .count { it.timestamp in 1 until cutoff }
        val partialsCount = scanPartialArtifacts().size
        return Triple(partialsCount, failedCount, oldCompletedCount)
    }

    suspend fun cleanupFailedDownloads(deleteFile: Boolean = true): Int {
        val failed = appDao.getDownloadsByStatusSync(listOf("Error"))
        failed.forEach { download ->
            if (!download.gid.isNullOrBlank()) {
                deleteDownload(download.gid, deleteFile)
            } else {
                deleteDownloadById(download.id, deleteFile)
            }
        }
        return failed.size
    }

    suspend fun cleanupOldCompletedDownloads(
        days: Int = 7,
        deleteFile: Boolean = true
    ): Int {
        val now = System.currentTimeMillis()
        val cutoff = now - days.coerceAtLeast(1) * 24L * 60L * 60L * 1000L
        val oldCompleted = appDao.getDownloadsByStatusSync(listOf("Completed"))
            .filter { it.timestamp in 1 until cutoff }
        oldCompleted.forEach { download ->
            if (!download.gid.isNullOrBlank()) {
                deleteDownload(download.gid, deleteFile)
            } else {
                deleteDownloadById(download.id, deleteFile)
            }
        }
        return oldCompleted.size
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
        val recentlyEdited = (System.currentTimeMillis() - current.lastManualAction) < 30000L
        val isFinalState = DownloadStatusTransition.isTerminal(current.status)
        val isActiveState = DownloadStatusTransition.isActiveOrWaiting(status)

        if (progress != null) {
            // Safe Progress Logic: Only update if progress increased or reached 100%
            val currentProgress = current.progress
            val rawSignificantDrop = (currentProgress - progress) > 1f
            val isReset = (currentProgress >= 95f && progress < 10f) && !recentlyEdited
            val statusChanged = status != current.status
            
            // Safeguard: Prevent "status downgrading" from final states back to active states
            // This protects against various race conditions in progress parsing.
            // Exception: allow a manual/intentional restart (recently edited, reset, or explicit progress drop with status change).
            val allowFinalToActive = DownloadStatusTransition.canTransition(
                from = current.status,
                to = status,
                recentlyEdited = recentlyEdited,
                isReset = isReset,
                progressDroppingWithStatusChange = progress < 100f && statusChanged
            )
            if (isFinalState && isActiveState && !allowFinalToActive) {
                return
            }
            
            val allowDecrease = allowFinalToActive || isReset
            val shouldUpdateProgress = progress > currentProgress || progress >= 100f || statusChanged || allowDecrease
            
            val finalProgress = if (shouldUpdateProgress) {
                if (rawSignificantDrop && recentlyEdited && !allowDecrease) currentProgress else progress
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
            if (isFinalState && isActiveState && !recentlyEdited) {
                return
            }

            if (isGid && targetGid != null) {
                appDao.updateStatus(targetGid, status, timestamp)
            } else {
                appDao.updateStatusByUrl(targetUrl, status, timestamp)
            }
        }
        val finished = status == "Completed" || status == "Seeding"
        if (notify && !finished) notifyWidget()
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

    suspend fun updateTitle(gid: String, title: String) {
        appDao.updateTitle(gid, title)
        notifyWidget()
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

    suspend fun updateInfoHash(gid: String, infoHash: String) {
        appDao.updateInfoHash(gid, infoHash)
    }

    suspend fun updateSequential(gid: String, isSequential: Boolean) {
        appDao.updateSequential(gid, isSequential)
    }

    suspend fun updateSpeedLimits(gid: String, down: Long, up: Long) {
        appDao.updateSpeedLimits(gid, down, up)
        applyOptionsToAria2(gid, down, up)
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
                params = JsonRpcParams.tokenWith(token, gid, options)
            )
            ariaRpc.changeOption(request)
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
            val shouldAutoCleanupCancelledTorrent =
                download.engine == "aria2" &&
                    isTorrentLike(download) &&
                    !isTerminalKeepDataStatus(download.status) &&
                    !deleteFile
            val cleanupSnapshot = if (shouldAutoCleanupCancelledTorrent && !download.gid.isNullOrBlank()) {
                captureTorrentCleanupSnapshot(download.gid)
            } else null

            if (download.engine == "aria2") {
                removeAria2Download(gid)
                purgeAria2TasksByInfoHash(download)
                cleanupTorrentMetadataFiles(download)
            }
            if (shouldAutoCleanupCancelledTorrent) {
                cleanupCancelledTorrentArtifacts(download, cleanupSnapshot)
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
            val shouldAutoCleanupCancelledTorrent =
                download.engine == "aria2" &&
                    isTorrentLike(download) &&
                    !isTerminalKeepDataStatus(download.status) &&
                    !deleteFile
            val cleanupSnapshot = if (shouldAutoCleanupCancelledTorrent && !download.gid.isNullOrBlank()) {
                captureTorrentCleanupSnapshot(download.gid)
            } else null

            if (!download.gid.isNullOrBlank() && download.engine == "aria2") {
                removeAria2Download(download.gid)
            }
            if (download.engine == "aria2") {
                purgeAria2TasksByInfoHash(download)
                cleanupTorrentMetadataFiles(download)
            }
            if (shouldAutoCleanupCancelledTorrent) {
                cleanupCancelledTorrentArtifacts(download, cleanupSnapshot)
            }
            if (deleteFile) {
                performFileDeletion(download)
            }
            markAsDeleted(download.gid)
        }
        appDao.deleteDownloadById(id)
        notifyWidget()
    }

    private suspend fun purgeAria2TasksByInfoHash(download: Download) {
        if (!isTorrentLike(download)) return

        val targetHashes = extractKnownInfoHashes(download)
        if (targetHashes.isEmpty()) return

        // Safety: if another DB item still references this hash, do not hard-purge engine tasks.
        val hasSiblingReference = appDao.getAllDownloadsSync()
            .asSequence()
            .filter { it.id != download.id }
            .flatMap { extractKnownInfoHashes(it).asSequence() }
            .any { it in targetHashes }
        if (hasSiblingReference) return

        try {
            val token = "token:${getRpcToken()}"
            val candidates = linkedSetOf<String>()

            val activeReq = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellActive",
                params = JsonRpcParams.token(token)
            )
            ariaRpc.tellActive(activeReq).body()?.result.orEmpty().forEach { task ->
                val hash = task.infoHash?.trim()?.lowercase()
                if (!hash.isNullOrBlank() && hash in targetHashes) candidates += task.gid
            }

            val waitingReq = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellWaiting",
                params = JsonRpcParams.tokenOffsetLimit(token, 0, 1000)
            )
            ariaRpc.tellWaiting(waitingReq).body()?.result.orEmpty().forEach { task ->
                val hash = task.infoHash?.trim()?.lowercase()
                if (!hash.isNullOrBlank() && hash in targetHashes) candidates += task.gid
            }

            val stoppedReq = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellStopped",
                params = JsonRpcParams.tokenOffsetLimit(token, 0, 1000)
            )
            ariaRpc.tellStopped(stoppedReq).body()?.result.orEmpty().forEach { task ->
                val hash = task.infoHash?.trim()?.lowercase()
                if (!hash.isNullOrBlank() && hash in targetHashes) candidates += task.gid
            }

            candidates.forEach { taskGid ->
                if (!taskGid.equals(download.gid, ignoreCase = true)) {
                    removeAria2Download(taskGid)
                    markAsDeleted(taskGid)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed purging aria2 tasks by infoHash", e)
        }
    }

    private fun extractKnownInfoHashes(download: Download): Set<String> {
        val hashes = linkedSetOf<String>()
        val info = download.infoHash?.trim()?.takeIf { it.isNotBlank() }
        if (info != null) hashes += info.lowercase()

        if (download.url.startsWith("magnet:", ignoreCase = true)) {
            val raw = download.url.substringAfter("btih:", "").substringBefore("&").trim()
            if (raw.isNotBlank()) hashes += raw.lowercase()
        }
        return hashes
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
                        // Try deleting potential partials/aria2/yt-dlp part files too
                        java.io.File("${download.filePath}.aria2").also { if (it.exists()) it.delete() }
                        java.io.File("${download.filePath}.part").also { if (it.exists()) it.delete() }
                        // Some yt-dlp formats use .ytdl or multi-part suffixes
                        java.io.File("${download.filePath}.ytdl").also { if (it.exists()) it.delete() }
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
                             // Delete control/partial files
                             java.io.File("${f.absolutePath}.aria2").also { if (it.exists()) it.delete() }
                             java.io.File("${f.absolutePath}.part").also { if (it.exists()) it.delete() }
                             java.io.File("${f.absolutePath}.ytdl").also { if (it.exists()) it.delete() }
                        }
                    }
                    // Specifically catch .part files that don't match the final filename exactly
                    // (e.g. Title.mp4.part when Title haven't reached mp4 yet)
                    if (f.name.contains(title.take(30)) && f.name.endsWith(".part")) {
                        f.delete()
                    }
               }
               
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to delete file", e)
        }
    }

    private fun getRabbitDir(): File {
        val base = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        return File(base, "Rabbit")
    }

    private fun scanPartialArtifacts(): List<File> {
        val root = getRabbitDir()
        if (!root.exists()) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile }
            .filter { file ->
                val n = file.name.lowercase()
                n.endsWith(".aria2") ||
                    n.endsWith(".part") ||
                    n.endsWith(".tmp") ||
                    n.endsWith(".temp") ||
                    n.endsWith(".ytdl")
            }
            .toList()
    }

    private fun parseSizeStringToBytes(size: String?): Long {
        if (size.isNullOrBlank()) return 0L
        return try {
            val cleaned = size.replace(",", "").trim()
            val match = "([\\d.]+)\\s*([A-Za-z]*)".toRegex().find(cleaned) ?: return 0L
            val number = match.groupValues[1].toDoubleOrNull() ?: return 0L
            val unit = match.groupValues[2].uppercase()
            val multiplier = when {
                unit.contains("TB") || unit == "T" -> 1024L * 1024 * 1024 * 1024
                unit.contains("GB") || unit == "G" -> 1024L * 1024 * 1024
                unit.contains("MB") || unit == "M" -> 1024L * 1024
                unit.contains("KB") || unit == "K" -> 1024L
                else -> 1L
            }
            (number * multiplier).toLong()
        } catch (_: Exception) {
            0L
        }
    }

    private fun normalizeUrl(url: String): String {
        return url.trim()
            .lowercase()
            .substringBefore('#')
            .removeSuffix("/")
    }

    private suspend fun cleanupTorrentMetadataFiles(download: Download) {
        try {
            val isTorrentLike =
                !download.infoHash.isNullOrBlank() ||
                !download.torrentData.isNullOrBlank() ||
                download.url.startsWith("magnet:", ignoreCase = true) ||
                download.url.contains(".torrent", ignoreCase = true)
            if (!isTorrentLike && download.engine != "aria2") return

            val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val rabbitDir = java.io.File(baseDir, "Rabbit")
            if (!rabbitDir.exists()) return

            val hashFromUrl = if (download.url.startsWith("magnet:", ignoreCase = true)) {
                download.url.substringAfter("btih:", "").substringBefore("&").ifBlank { null }
            } else null
            val hashes = listOfNotNull(download.infoHash, hashFromUrl)
                .flatMap { listOf(it.lowercase(), it.uppercase()) }
                .toSet()
            val hex40Regex = Regex("^[a-fA-F0-9]{40}$")
            val stillReferencedHashes = appDao
                .getDownloadsByStatusSync(listOf("Pending", "Starting", "Downloading", "Waiting", "Paused", "Error", "Completed", "Seeding"))
                .asSequence()
                .filter { it.id != download.id }
                .mapNotNull { it.infoHash }
                .flatMap { sequenceOf(it.lowercase(), it.uppercase()) }
                .toSet()

            rabbitDir.walkTopDown().maxDepth(3).forEach { file ->
                if (!file.isFile || !file.name.endsWith(".torrent", ignoreCase = true)) return@forEach
                val baseName = file.nameWithoutExtension
                val matchesHash = hashes.contains(baseName)
                val matchesTitle = !download.title.isNullOrBlank() && file.name.contains(download.title, ignoreCase = true)
                val isUnreferencedHashFile = download.engine == "aria2" &&
                    baseName.matches(hex40Regex) &&
                    !stillReferencedHashes.contains(baseName)
                if (matchesHash || matchesTitle || isUnreferencedHashFile) {
                    android.util.Log.d("DownloadRepository", "Deleting torrent metadata file: ${file.absolutePath}")
                    file.delete()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to cleanup torrent metadata files", e)
        }
    }

    private fun isTorrentLike(download: Download): Boolean {
        return !download.infoHash.isNullOrBlank() ||
            !download.torrentData.isNullOrBlank() ||
            download.url.startsWith("magnet:", ignoreCase = true) ||
            download.url.contains(".torrent", ignoreCase = true)
    }

    private fun isTerminalKeepDataStatus(status: String?): Boolean {
        return status == "Completed" || status == "Seeding"
    }

    private suspend fun captureTorrentCleanupSnapshot(gid: String): TorrentCleanupSnapshot? {
        return try {
            val token = "token:${getRpcToken()}"
            val req = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellStatus",
                params = JsonRpcParams.tokenWith(token, gid)
            )
            val task = ariaRpc.tellStatus(req).body()?.result ?: return null
            TorrentCleanupSnapshot(
                filePaths = task.files.orEmpty().map { it.path }.filter { it.isNotBlank() }.toSet(),
                infoHashes = listOfNotNull(task.infoHash).toSet(),
                dirPath = task.dir,
                torrentName = task.bittorrent?.info?.name
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanupCancelledTorrentArtifacts(download: Download, snapshot: TorrentCleanupSnapshot?) {
        try {
            val candidatePaths = linkedSetOf<String>()
            snapshot?.filePaths?.forEach { candidatePaths.add(it) }
            if (!download.filePath.isNullOrBlank()) {
                candidatePaths.add(download.filePath)
            }

            candidatePaths.forEach { path ->
                val f = java.io.File(path)
                if (!f.exists()) return@forEach
                if (f.isDirectory) {
                    f.deleteRecursively()
                } else {
                    f.delete()
                    java.io.File("${f.absolutePath}.aria2").also { if (it.exists()) it.delete() }
                }
            }

            val hashFromMagnet = if (download.url.startsWith("magnet:", ignoreCase = true)) {
                download.url.substringAfter("btih:", "").substringBefore("&").ifBlank { null }
            } else {
                null
            }
            val knownHashes = linkedSetOf<String>()
            listOfNotNull(download.infoHash, hashFromMagnet).forEach { hash ->
                knownHashes.add(hash.lowercase())
                knownHashes.add(hash.uppercase())
            }
            snapshot?.infoHashes?.forEach { hash ->
                knownHashes.add(hash.lowercase())
                knownHashes.add(hash.uppercase())
            }

            val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val rabbitDir = java.io.File(baseDir, "Rabbit")
            if (rabbitDir.exists()) {
                knownHashes.forEach { hash ->
                    val torrentFile = java.io.File(rabbitDir, "$hash.torrent")
                    if (torrentFile.exists()) torrentFile.delete()
                }
            }

            val dirPath = snapshot?.dirPath
            val torrentName = snapshot?.torrentName ?: download.title
            if (!dirPath.isNullOrBlank() && !torrentName.isNullOrBlank()) {
                val root = java.io.File(dirPath, torrentName)
                if (root.exists()) {
                    if (root.isDirectory) root.deleteRecursively() else root.delete()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DownloadRepository", "Failed to cleanup cancelled torrent artifacts", e)
        }
    }

    private suspend fun removeAria2Download(gid: String) {
        try {
            val token = "token:${getRpcToken()}"
            
            // 0. INSPECT BEFORE DELETION (Crucial for Magnet/Metadata cleaning)
            // We need to know if this GID has spawned children (followedBy) OR if it is a child of another task.
            var children: List<String>? = null
            
            try {
                val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = JsonRpcParams.tokenWith(token, gid))
                val statusResp = ariaRpc.tellStatus(statusReq)
                val task = statusResp.body()?.result
                
                if (task != null) {
                    children = task.followedBy
                }
            } catch (e: Exception) {
                // Task might be gone or error, proceed to try removal anyway
            }

            // 1. Try to remove from active/waiting/paused list
            try {
                val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = JsonRpcParams.tokenWith(token, gid))
                ariaRpc.executeStringResult(removeReq)
            } catch (_: Exception) {}
            
            // 2. Also try to remove from stopped/completed list (ignore errors if it wasn't there)
            try {
                val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = JsonRpcParams.tokenWith(token, gid))
                ariaRpc.executeStringResult(removeResultReq)
            } catch (_: Exception) {}
            
            // 3. REMOVE CHILDREN (If we just deleted a metadata/magnet task)
            children?.forEach { childGid ->
                android.util.Log.i("DownloadRepository", "Replacing deleted parent $gid: Removing child task $childGid")
                // Recursively remove? Or just call remove on child. 
                // Using removeAria2Download recursively is safe as long as no cycles.
                // But simple removal is safer to avoid infinite loops if cycle exists.
                try {
                    val removeChildReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = JsonRpcParams.tokenWith(token, childGid))
                    ariaRpc.executeStringResult(removeChildReq)
                    val removeChildResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = JsonRpcParams.tokenWith(token, childGid))
                    ariaRpc.executeStringResult(removeChildResultReq)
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

        // Persisted torrent selection uses quality="torrent_select:<indexes>" to avoid schema changes.
        val selectionMarker = "torrent_select:"
        val selectionValue = download.quality?.takeIf { it.startsWith(selectionMarker) }?.removePrefix(selectionMarker)
        if (!selectionValue.isNullOrBlank()) {
            options["select-file"] = selectionValue
        }

        // Seeding Logic
        val seedingEnabled = getSetting("seeding_enabled", "false")?.toBoolean() ?: false
        val seedRatio = getSetting("seed_ratio", "1.0") ?: "1.0"
        options["seed-ratio"] = seedRatio
        options["seed-time"] = if (seedingEnabled) "525600" else "0"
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

        val isTorrentLike = !download.torrentData.isNullOrBlank() ||
            download.url.startsWith("magnet:", ignoreCase = true) ||
            download.url.contains(".torrent", ignoreCase = true)
        if (isTorrentLike) {
            val mobileCompat = (getSetting("mobile_torrent_compat_mode", "false") ?: "false").toBoolean()
            if (mobileCompat && isCellularNetworkActive()) {
                TorrentNetworkDefaults.applyMobileCompatTo(options)
            } else {
                TorrentNetworkDefaults.applyTo(options)
            }
        }

        return options
    }

    private fun isCellularNetworkActive(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        } catch (_: Exception) {
            false
        }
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
                val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = JsonRpcParams.tokenWith(token, gid))
                val statusResp = ariaRpc.tellStatus(statusReq)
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
                val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = JsonRpcParams.tokenWith(token, gid))
                ariaRpc.executeStringResult(removeReq)
                android.util.Log.d("DownloadRepository", "Removed active task $gid before restart")
            } catch (_: Exception) {}

            try {
                // Then remove result
                val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = JsonRpcParams.tokenWith(token, gid))
                ariaRpc.executeStringResult(removeResultReq)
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
                    params = JsonRpcParams.tokenWith(token, b64Data, emptyList<String>(), options)
                )
                val resp = ariaRpc.executeStringResult(addTorrentReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
                else android.util.Log.e("DownloadRepository", "addTorrent failed: ${resp.code()} ${resp.errorBody()?.string()}")
            } else {
                android.util.Log.i("DownloadRepository", "Restarting torrent using URI: $validUri in dir: ${options["dir"]}")
                val addUriReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(), 
                    method = "aria2.addUri", 
                    params = JsonRpcParams.tokenWith(token, listOf(validUri), options)
                )
                val resp = ariaRpc.executeStringResult(addUriReq)
                if (resp.isSuccessful) newGid = resp.body()?.result
                else android.util.Log.e("DownloadRepository", "addUri failed: ${resp.code()} ${resp.errorBody()?.string()}")
            }
            
            // 4. Update DB
            if (newGid != null) {
                android.util.Log.i("DownloadRepository", "Restarted completed torrent. Old GID: $gid -> New GID: $newGid")
                appDao.updateGid(download.id, newGid)
                val now = System.currentTimeMillis()
                // If file selection changed, this is a new download phase and must not remain visually pinned at 100%.
                val initialProgress = if (selectionOption.isBlank()) 100f else 0f
                updateStatus(newGid, "Starting", initialProgress, timestamp = now)
                appDao.updateLastManualAction(newGid, now)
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
            val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = JsonRpcParams.tokenWith(token, 0, 300))
            val response = ariaRpc.tellStopped(stoppedReq)
            
            if (response.isSuccessful) {
                val stoppedTasks = response.body()?.result ?: emptyList()
                val parentTask = stoppedTasks.find { it.followedBy?.contains(childGid) == true }
                
                if (parentTask != null) {
                    android.util.Log.i("DownloadRepository", "Found parent metadata task ${parentTask.gid} for child $childGid. Deleting parent...")
                    val removeParentReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = JsonRpcParams.tokenWith(token, parentTask.gid))
                    ariaRpc.executeStringResult(removeParentReq)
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

    private fun taskPriorityKey(downloadId: Int): String = "task_priority_id_$downloadId"
    private fun retryBackoffKey(downloadId: Int): String = "retry_backoff_id_$downloadId"
    private fun retryMaxAttemptsKey(downloadId: Int): String = "retry_max_attempts_id_$downloadId"

    suspend fun getTaskPriority(downloadId: Int): String {
        return appDao.getSetting(taskPriorityKey(downloadId)) ?: "Normal"
    }

    suspend fun setTaskPriority(downloadId: Int, priority: String) {
        appDao.setSetting(Setting(taskPriorityKey(downloadId), priority))
    }

    suspend fun getDownloadRetryBackoffMinutes(downloadId: Int): String? {
        return appDao.getSetting(retryBackoffKey(downloadId))
    }

    suspend fun getDownloadRetryMaxAttempts(downloadId: Int): Int? {
        return appDao.getSetting(retryMaxAttemptsKey(downloadId))?.toIntOrNull()
    }

    suspend fun setDownloadRetryPolicy(downloadId: Int, backoffMinutesCsv: String?, maxAttempts: Int?) {
        val cleanBackoff = backoffMinutesCsv?.trim().orEmpty()
        val cleanAttempts = maxAttempts?.coerceIn(0, 20)

        if (cleanBackoff.isBlank()) {
            appDao.setSetting(Setting(retryBackoffKey(downloadId), ""))
        } else {
            appDao.setSetting(Setting(retryBackoffKey(downloadId), cleanBackoff))
        }

        if (cleanAttempts == null) {
            appDao.setSetting(Setting(retryMaxAttemptsKey(downloadId), ""))
        } else {
            appDao.setSetting(Setting(retryMaxAttemptsKey(downloadId), cleanAttempts.toString()))
        }
    }

    suspend fun hasDownloadRetryPolicyOverride(downloadId: Int): Boolean {
        val backoff = appDao.getSetting(retryBackoffKey(downloadId))
        val attempts = appDao.getSetting(retryMaxAttemptsKey(downloadId))
        return !backoff.isNullOrBlank() || !attempts.isNullOrBlank()
    }

    suspend fun getRpcToken(): String {
        val secureToken = secureStore.getRpcToken()
        if (!secureToken.isNullOrBlank()) return secureToken

        val legacyToken = appDao.getSetting("rpc_token")
        if (!legacyToken.isNullOrBlank()) {
            secureStore.setRpcToken(legacyToken)
            return legacyToken
        }

        val newToken = "rabbit_" + UUID.randomUUID().toString().take(8)
        secureStore.setRpcToken(newToken)
        return newToken
    }

    suspend fun setRpcToken(value: String) {
        secureStore.setRpcToken(value.trim())
        // Remove legacy plaintext token from DB if it exists.
        appDao.setSetting(Setting("rpc_token", ""))
    }
}



