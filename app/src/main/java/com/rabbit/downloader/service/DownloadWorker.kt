package com.rabbit.downloader.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.rabbit.downloader.Aria2ProcessManager
import com.rabbit.downloader.NotificationHelper
import com.rabbit.downloader.YoutubeDLManager
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.util.PolicyValidator
import com.rabbit.downloader.data.Download
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.net.ConnectException
import kotlin.math.log10
import kotlin.math.pow
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

class DownloadWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val aria2Manager = Aria2ProcessManager(context)
    private val repository: DownloadRepository
    private val notificationHelper = NotificationHelper(context)
    private val youtubeDLManager = YoutubeDLManager(context)
    
    private val activeYoutubeDLJobs = ConcurrentHashMap<String, Job>()
    private var lastNotificationType: String? = null // "progress" or "remote"
    private var lastRemoteIp: String? = null
    private var lastActiveCount = -1

    init {
        val db = AppDatabase.getDatabase(context)
        repository = DownloadRepository(db.appDao(), context)
    }

    override suspend fun doWork(): Result = coroutineScope {
        Log.d("DownloadWorker", "Work started")
        
        try {
            val success = aria2Manager.startAria2()
            if (!success) {
                Log.e("DownloadWorker", "Failed to start Aria2")
                return@coroutineScope Result.retry()
            }

            startPollingLoop()
            Result.success()
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Worker failed: ${e.message}")
            Result.failure()
        } finally {
            Log.d("DownloadWorker", "Work finished")
            // Cleanup YoutubeDL processes on worker stop
            activeYoutubeDLJobs.keys.forEach { gid ->
                youtubeDLManager.stopDownload(gid)
            }
            activeYoutubeDLJobs.clear()
            notificationHelper.cancelProgress()
        }
    }

    private suspend fun CoroutineScope.startPollingLoop() {
        Log.d("DownloadWorker", "Starting polling loop...")
        var firstIteration = true
        while (isActive) {
            try {
                if (firstIteration) {
                    delay(200) // Stability delay
                    firstIteration = false
                }
                val rulesSatisfied = checkBackgroundRules()
                Log.d("DownloadWorker", "Loop iteration: rulesSatisfied=$rulesSatisfied, activeYoutubeDLJobs=${activeYoutubeDLJobs.size}")
                
                if (rulesSatisfied) {
                    syncGlobalSettings() // Apply limits BEFORE resuming
                    resumeActiveDownloads()
                    syncActiveYoutubeDLJobs()
                } else {
                    Log.d("DownloadWorker", "Rules not satisfied (Night Owl or Battery/WiFi), pausing downloads")
                    pauseAllIfRunning()
                    // Stop all yt-dlp jobs
                    activeYoutubeDLJobs.values.forEach { it.cancel() }
                    activeYoutubeDLJobs.clear()
                    
                    updateStatusForBlockedRules() // Inform user WHY it stopped (e.g. "Waiting for Wi-Fi")
                }

                updateStatsAndNotifications(rulesSatisfied)
                syncGlobalSettings()

                val activeStatuses = listOf(
                    "Downloading", "Starting", "Waiting", "Pending", 
                    "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Schedule)"
                )
                val activeCount = repository.getDownloadsByStatusSync(activeStatuses).size
                val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false

                if (activeCount == 0 && activeYoutubeDLJobs.isEmpty() && !remoteEnabled) {
                    // Small grace period to ensure we aren't just transitioning states (e.g. metadata fetching)
                    delay(3000)
                    val retryActiveCount = repository.getDownloadsByStatusSync(activeStatuses).size
                    if (retryActiveCount == 0 && activeYoutubeDLJobs.isEmpty() && !remoteEnabled) {
                        Log.d("DownloadWorker", "No active downloads and remote access disabled, stopping worker")
                        break
                    }
                }

                delay(1000)
            } catch (e: Exception) {
                Log.e("DownloadWorker", "Error in loop: ${e.message}")
                if (e is ConnectException || !aria2Manager.isAria2Running()) {
                    aria2Manager.startAria2()
                }
                delay(5000)
            }
        }
    }

    private suspend fun checkBackgroundRules(): Boolean {
        val wifiOnly = repository.getSetting("wifi_only", "false")?.toBoolean() ?: false
        if (wifiOnly && !isWifiConnected()) return false

        val batteryGuard = repository.getSetting("battery_guard", "true")?.toBoolean() ?: true
        if (batteryGuard && isBatteryLow()) return false

        val nightOwl = repository.getSetting("night_owl_enabled", "false")?.toBoolean() ?: false
        if (nightOwl) {
            val start = repository.getSetting("night_owl_start", "00:00") ?: "00:00"
            val end = repository.getSetting("night_owl_end", "08:00") ?: "08:00"
            if (!isWithinTimeRange(start, end)) return false
        }
        return true
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val activeNetwork = cm.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isBatteryLow(): Boolean {
        val intentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batteryStatus = context.registerReceiver(null, intentFilter)
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = level * 100 / scale.toFloat()
        return batteryPct < 15
    }

    private fun isWithinTimeRange(start: String, end: String): Boolean {
        try {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val now = sdf.format(Date())
            val currentTime = sdf.parse(now)
            val startTime = sdf.parse(start)
            val endTime = sdf.parse(end)
            if (currentTime == null || startTime == null || endTime == null) return true
            return if (startTime.before(endTime)) {
                !currentTime.before(startTime) && !currentTime.after(endTime)
            } else {
                !currentTime.before(startTime) || !currentTime.after(endTime)
            }
        } catch (_: Exception) { return true }
    }

    private suspend fun syncActiveYoutubeDLJobs() {
        val iterator = activeYoutubeDLJobs.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val gid = entry.key
            val job = entry.value
            val download = repository.getDownloadByGid(gid)
            if (download == null || download.status == "Paused" || download.status == "Error") {
                Log.d("DownloadWorker", "Cancelling YoutubeDL job $gid because status is ${download?.status ?: "Deleted"}")
                youtubeDLManager.stopDownload(gid)
                job.cancel()
                iterator.remove()
            }
        }
    }

    private suspend fun pauseAllIfRunning() {
        val token = "token:rabbitD626835"
        val req = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pauseAll", params = listOf(token))
        Aria2Client.service.executeStringResult(req)
        
        // Force save session to disk
        val saveReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.saveSession", params = listOf(token))
        Aria2Client.service.executeStringResult(saveReq)
    }

    private suspend fun updateStatusForBlockedRules() {
        val wifiOnly = repository.getSetting("wifi_only", "false")?.toBoolean() ?: false
        val batteryGuard = repository.getSetting("battery_guard", "true")?.toBoolean() ?: true
        val nightOwl = repository.getSetting("night_owl_enabled", "false")?.toBoolean() ?: false
        
        val wifiOk = !wifiOnly || isWifiConnected()
        val batteryOk = !batteryGuard || !isBatteryLow()
        
        val reason = when {
            !wifiOk -> "Waiting for Wi-Fi"
            !batteryOk -> "Waiting (Low Battery)"
            nightOwl -> "Waiting (Schedule)"
            else -> "Waiting"
        }

        // Use the DAO method to update all affected downloads at once, including those without a GID yet
        repository.updateStatusForStatuses(listOf("Pending", "Starting", "Downloading"), reason)
    }

    private suspend fun CoroutineScope.resumeActiveDownloads() {
        val maxConcurrent = repository.getSetting("max_concurrent_downloads", "3")?.toIntOrNull() ?: 3
        val token = "token:rabbitD626835"

        // Get currently active count from Aria2
        val activeAria2Tasks = try {
            val activeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellActive", params = listOf(token))
            Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }
        
        var currentActiveTotal = activeAria2Tasks.size + activeYoutubeDLJobs.size

        val activeStatuses = listOf(
            "Pending", "Starting", "Downloading", "Waiting",
            "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Schedule)"
        )
        val active = repository.getDownloadsByStatusSync(activeStatuses)
        
        if (active.isNotEmpty()) {
            Log.d("DownloadWorker", "Resuming/Syncing ${active.size} downloads. Total active now: $currentActiveTotal, Max: $maxConcurrent")
        }

        active.forEach { download ->
            // Final safety check for Play Store compliance
            if (PolicyValidator.isRestricted(download.url)) {
                Log.w("DownloadWorker", "Blocking restricted download in worker: ${download.url}")
                repository.updateStatus(download.gid ?: "", "Error")
                return@forEach
            }
            
            if (download.engine == "yt-dlp") {
                val gid = download.gid ?: return@forEach
                if (!activeYoutubeDLJobs.containsKey(gid)) {
                    // Only start if we have slots
                    if (currentActiveTotal < maxConcurrent) {
                        Log.d("DownloadWorker", "Starting YoutubeDL for $gid (Slot available)")
                        startYoutubeDLDownload(download, this)
                        currentActiveTotal++
                    } else if (download.status != "Waiting") {
                        Log.d("DownloadWorker", "Marking yt-dlp $gid as Waiting (Max concurrency reached)")
                        repository.updateStatus(gid, "Waiting")
                    }
                }
            } else if (download.engine == "aria2") {
                val gid = download.gid
                if (gid != null) {
                    try {
                        val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = listOf(token, gid))
                        val statusResp = Aria2Client.service.tellStatus(statusReq)
                        
                        if (statusResp.isSuccessful && statusResp.body()?.result != null) {
                            val engineStatus = statusResp.body()?.result?.status
                            // ONLY unpause if the task is actually paused or removed
                            if (engineStatus == "paused" || engineStatus == "removed") {
                                Log.d("DownloadWorker", "Aria2 task $gid is $engineStatus, unpausing...")
                                val unpauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.unpause", params = listOf(token, gid))
                                Aria2Client.service.executeStringResult(unpauseReq)
                            }
                        } else {
                            // Only attempt recovery re-add if the engine explicitly says 'not found'
                            val error = statusResp.body()?.error
                            val errorMsg = error?.message ?: ""
                            if (errorMsg.contains("not found", ignoreCase = true)) {
                                Log.w("DownloadWorker", "Aria2 task $gid not found in engine, attempting recovery re-add")
                                if (download.status == "Pending" || download.status?.startsWith("Waiting") == true || download.status == "Downloading") {
                                    addAria2Download(download)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("DownloadWorker", "Error syncing aria2 task $gid", e)
                    }
                }
 else if (download.status == "Pending" || download.status?.startsWith("Waiting") == true) {
                    addAria2Download(download)
                }
            }
        }
    }

    private suspend fun addAria2Download(download: Download) {
        val token = "token:rabbitD626835"
        try {
            val options = mutableMapOf<String, String>()
            if (download.isSequential) options["sequential-download"] = "true"
            options["allow-overwrite"] = "true"
            options["continue"] = "true"

            // Auto-Categorization Logic
            val autoCat = repository.getSetting("auto_category", "false")?.toBoolean() ?: false
            if (autoCat) {
                val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                var category = "Other"

                // 1. Check if it is a Torrent/Magnet
                if (!download.torrentData.isNullOrBlank() || download.url.startsWith("magnet:")) {
                    category = "Torrent"
                } else {
                    // 2. Check File Extension from URL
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

                val targetDir = File(File(baseDir, "Rabbit"), category)
                if (!targetDir.exists()) targetDir.mkdirs()
                options["dir"] = targetDir.absolutePath
            }

            val resp = if (!download.torrentData.isNullOrBlank()) {
                val params = listOf(token, download.torrentData, emptyList<String>(), options)
                val req = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.addTorrent", params = params)
                Aria2Client.service.executeStringResult(req)
            } else {
                val params = listOf(token, listOf(download.url), options)
                val req = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.addUri", params = params)
                Aria2Client.service.executeStringResult(req)
            }

            if (resp.isSuccessful) {
                val gid = resp.body()?.result
                if (gid != null) {
                    Log.d("DownloadWorker", "Added aria2 download: $gid")
                    repository.updateGid(download.id, gid)
                    repository.updateStatus(gid, "Waiting")
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to add URI/Torrent", e)
        }
    }

    @Suppress("SpellCheckingInspection")
    private fun startYoutubeDLDownload(download: Download, scope: CoroutineScope) {
        val gid = download.gid ?: return
        val job = scope.launch(Dispatchers.IO) {
            try {
                // Double check status before starting
                val startupCheck = repository.getDownloadByGid(gid)
                if (startupCheck == null || startupCheck.status == "Paused") return@launch

                repository.updateStatus(gid, "Starting")
                
                val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                var targetDir = File(baseDir, "Rabbit")
                
                // Auto-Categorization Logic for YT-DLP
                val autoCat = repository.getSetting("auto_category", "false")?.toBoolean() ?: false
                if (autoCat) {
                    val isAudio = download.format == "bestaudio"
                    // If regular expression match for "Audio" in title? No, safer to rely on format.
                    val subFolder = if (isAudio) "Music" else "Video" 
                    targetDir = File(targetDir, subFolder)
                }
                
                if (!targetDir.exists()) targetDir.mkdirs()

                // If started too early, title might be generic. Try to fetch real title/metadata if missing.
                if (download.title == "Video Download (Pending)" || download.title.isNullOrBlank() || download.thumbnailUrl.isNullOrBlank()) {
                    try {
                        Log.d("DownloadWorker", "Fetching missing metadata for $gid before start...")
                        val meta = youtubeDLManager.getMetadata(download.url)
                        if (meta != null) {
                            repository.updateTitle(gid, meta.title ?: "Video Download")
                            repository.updateMetadata(gid, meta.thumbnail, meta.duration?.toString(), null)
                        }
                    } catch (e: Exception) {
                        Log.e("DownloadWorker", "Metadata fetch failed for $gid", e)
                    }
                }
                
                val response = youtubeDLManager.startDownload(
                    url = download.url, 
                    dir = targetDir,
                    format = download.format ?: "best",
                    extractAudio = download.format == "bestaudio",
                    audioQuality = download.quality ?: "192k",
                    processId = gid,
                    speedLimit = repository.getSetting("download_limit", "0") ?: "0"
                ) { progress, eta, speed, totalSize, downloadedSize ->
                    launch progressJob@ {
                        // Fix for race condition: Check if user paused the download
                        val current = repository.getDownloadByGid(gid)
                        if (current == null || current.status == "Paused") return@progressJob

                        if (progress >= 0) {
                            val totalBytes = totalSize?.let { parseSizeToBytes(it) } ?: 0L
                            val speedBytes = speed?.let { parseSizeToBytes(it) } ?: 0L
                            
                            // High-accuracy ETA calculation to fix the yt-dlp unit-mismatch bug
                            // This ensures that a 3GB file at 500KB/s shows ~1h 53m instead of 1m 53s
                            val correctedEta = if (totalBytes > 0 && speedBytes > 0) {
                                val remainingBytes = (totalBytes * (100.0 - progress) / 100.0).toLong()
                                remainingBytes / speedBytes
                            } else {
                                eta
                            }

                            val etaText = formatEta(correctedEta)
                            val status = if (progress > 0) "Downloading" else "Starting"
                            repository.updateStatus(gid, status, progress, speed, etaText)
                            
                            if (!totalSize.isNullOrBlank()) {
                                repository.updateFileSize(gid, totalSize)
                            }
                            
                            if (!downloadedSize.isNullOrBlank()) {
                                repository.updateDownloadedSize(gid, downloadedSize)
                            } else if (!totalSize.isNullOrBlank()) {
                                // Estimate downloaded size if not explicitly provided in logs
                                try {
                                    if (totalBytes > 0) {
                                        val estimated = (totalBytes * progress) / 100.0
                                        val estimatedStr = formatSize(estimated.toLong())
                                        Log.d("DownloadWorker", "Estimated size for $gid: $estimatedStr ($progress%)")
                                        repository.updateDownloadedSize(gid, estimatedStr)
                                    }
                                } catch (_: Exception) {}
                            }
                        }
                    }
                }
                
                if (response != null && response.exitCode == 0) {
                    repository.updateStatus(gid, "Completed", 100f)
                    notificationHelper.showCompleted(download.title ?: download.url)
                    repository.enqueueDownloadWork() 
                } else if (!isStopped) {
                    // Only update to Error if we didn't pause it intentionally
                    val current = repository.getDownloadByGid(gid)
                    if (current?.status != "Paused") {
                        repository.updateStatus(gid, "Error")
                    }
                }
            } catch (e: Exception) {
                Log.e("DownloadWorker", "YoutubeDL job failed", e)
                if (!isStopped) {
                    val current = repository.getDownloadByGid(gid)
                    if (current?.status != "Paused") repository.updateStatus(gid, "Error")
                }
            } finally {
                activeYoutubeDLJobs.remove(gid)
            }
        }
        activeYoutubeDLJobs[gid] = job
    }

    private suspend fun syncGlobalSettings() {
        val token = "token:rabbitD626835"
        try {
            // 1. Get current limits from DB
            val maxConcurrentRaw = repository.getSetting("max_concurrent_downloads", "3")
            val maxConcurrent = if (maxConcurrentRaw.isNullOrBlank()) "3" else maxConcurrentRaw
            
            val downloadLimitRaw = repository.getSetting("download_limit", "0")
            val downloadLimit = if (downloadLimitRaw.isNullOrBlank()) "0" else downloadLimitRaw
            
            val uploadLimitRaw = repository.getSetting("upload_limit", "0")
            val uploadLimit = if (uploadLimitRaw.isNullOrBlank()) "0" else uploadLimitRaw

            val dlLimitStr = if (downloadLimit == "0") "0" else "${downloadLimit}K"
            val ulLimitStr = if (uploadLimit == "0") "0" else "${uploadLimit}K"

            // 2. Fetch current global options from Aria2
            val getReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.getGlobalOption", params = listOf(token))
            val response = Aria2Client.service.getGlobalOption(getReq)
            
            if (response.isSuccessful) {
                val currentOptions = response.body()?.result ?: return
                val currentMax = currentOptions["max-concurrent-downloads"]
                val currentDL = currentOptions["max-overall-download-limit"]
                val currentUL = currentOptions["max-overall-upload-limit"]

                // 3. Compare and Update if needed
                val updates = mutableMapOf<String, String>()
                if (currentMax != maxConcurrent) updates["max-concurrent-downloads"] = maxConcurrent
                if (currentDL != dlLimitStr) updates["max-overall-download-limit"] = dlLimitStr
                if (currentUL != ulLimitStr) updates["max-overall-upload-limit"] = ulLimitStr

                if (updates.isNotEmpty()) {
                    Log.d("DownloadWorker", "Syncing global settings to Aria2: $updates")
                    val changeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.changeGlobalOption", params = listOf(token, updates))
                    Aria2Client.service.changeGlobalOption(changeReq)
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to sync global settings", e)
        }
    }

    private suspend fun updateStatsAndNotifications(rulesSatisfied: Boolean) {
        val token = "token:rabbitD626835"
        
        // --- ARIA2 STATS ---
        val activeTasks = try {
            val activeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellActive", params = listOf(token))
            Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }
        
        val waitingTasks = try {
            val waitingReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellWaiting", params = listOf(token, 0, 50))
            Aria2Client.service.tellWaiting(waitingReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }

        // val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(token, 0, 50))
        // Aria2Client.service.tellStopped(stoppedReq)
        // stoppedTasks is not used currently, we just trigger the call to let aria2 process it if needed

        for (task in activeTasks) {
            val download = repository.getDownloadByGid(task.gid)
            
            // Respect Manual Pause: If DB says Paused, force Aria2 to pause and don't update status
            if (download?.status == "Paused") {
                try {
                    val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(token, task.gid))
                    Aria2Client.service.executeStringResult(pauseReq)
                } catch (_: Exception) {}
                continue 
            }

            // Sync Filename/Title if missing
            val newTitle = getAria2TaskName(task)
            if (download != null && !newTitle.isNullOrBlank() && 
                (download.title.isNullOrBlank() || download.title == "Torrent File" || download.title == "Fetching Metadata..." || download.title == "Magnet Download" || download.title == "File Download")) {
                repository.updateTitle(task.gid, newTitle)
            }

            val progress = calculateProgress(task)
            val speed = formatSpeed(task.downloadSpeed.toLong())
            val eta = calculateEta(task)
            
            // IF rules are satisfied, we can update status to Downloading/Starting
            // IF NOT satisfied, we keep the "Waiting for..." status set by updateStatusForBlockedRules
            if (rulesSatisfied) {
                val status = if (progress > 0) "Downloading" else "Starting"
                repository.updateStatus(task.gid, status, progress, speed, eta)
            } else {
                // Just update progress/speed/eta but not status
                repository.updateStatus(task.gid, download?.status ?: "Waiting", progress, speed, eta)
            }
            
            repository.updateFileSize(task.gid, formatSize(task.totalLength.toLong()))
            repository.updateDownloadedSize(task.gid, formatSize(task.completedLength.toLong()))
        }

        for (task in waitingTasks) {
            val download = repository.getDownloadByGid(task.gid)
            
            // Respect Manual Pause
            if (download?.status == "Paused" && task.status != "paused") {
                try {
                    val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(token, task.gid))
                    Aria2Client.service.executeStringResult(pauseReq)
                } catch (_: Exception) {}
                continue
            }
            
            // Resume if DB says Downloading but Aria2 is paused
            if (download?.status == "Downloading" && task.status == "paused" && rulesSatisfied) {
                try {
                    val unpauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.unpause", params = listOf(token, task.gid))
                    Aria2Client.service.executeStringResult(unpauseReq)
                } catch (_: Exception) {}
            }

            // Sync Filename/Title for waiting tasks too!
            val newTitle = getAria2TaskName(task)
            if (download != null && !newTitle.isNullOrBlank() && 
                (download.title.isNullOrBlank() || download.title == "Torrent File" || download.title == "Fetching Metadata..." || download.title == "Magnet Download" || download.title == "File Download")) {
                repository.updateTitle(task.gid, newTitle)
            }

            if (rulesSatisfied) {
                val status = if (task.status == "waiting") "Waiting" else "Paused"
                repository.updateStatus(task.gid, status, calculateProgress(task))
            } else {
                // Keep the "Waiting for..." status
                repository.updateStatus(task.gid, download?.status ?: "Waiting", calculateProgress(task))
            }
        }

        // Handle Completed/Stopped tasks to update DB
        try {
            val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(token, 0, 10))
            val stoppedTasks = Aria2Client.service.tellStopped(stoppedReq).body()?.result ?: emptyList()
            for (task in stoppedTasks) {
                // Handle Magnet Link / Metadata transition
                if (!task.followedBy.isNullOrEmpty()) {
                    val download = repository.getDownloadByGid(task.gid)
                    if (download != null) {
                        val newGid = task.followedBy[0]
                        Log.d("DownloadWorker", "Magnet metadata downloaded. Transitioning GID: ${task.gid} -> $newGid")
                        
                        // Check if newGid is already tracked (e.g. from a duplicate add) which would cause PK collision
                        val existingCollision = repository.getDownloadByGid(newGid)
                        if (existingCollision != null) {
                             Log.d("DownloadWorker", "Collision detected for $newGid, deleting duplicate before transition.")
                             repository.deleteDownload(newGid)
                        }
                        
                        repository.updateGidByOldGid(task.gid, newGid)
                        
                        // Explicitly reset status and progress for the new task
                        val cleanName = getAria2TaskName(task)?.replace("[METADATA]", "")?.trim()
                        if (!cleanName.isNullOrBlank()) repository.updateTitle(newGid, cleanName)
                        repository.updateStatus(newGid, "Waiting", 0f) 
                    }
                    continue
                }

                // Try to update title one last time for stopped/error tasks
                val newTitle = getAria2TaskName(task)
                val existingDownload = repository.getDownloadByGid(task.gid)
                if (existingDownload != null && !newTitle.isNullOrBlank() && 
                    (existingDownload.title.isNullOrBlank() || existingDownload.title == "Torrent File" || existingDownload.title == "Magnet Download" || existingDownload.title == "File Download")) {
                    repository.updateTitle(task.gid, newTitle)
                }

                val status = when(task.status) {
                    "complete" -> "Completed"
                    "error" -> {
                        Log.e("DownloadWorker", "Task ${task.gid} error. Code: ${task.errorCode}, Msg: ${task.errorMessage}")
                        if (task.errorCode == "12") {
                            // InfoHash already registered - this is a duplicate or we lost track of the real GID.
                            val infoHash = task.infoHash ?: task.errorMessage?.let { msg ->
                                // Fallback: try to extract from error message if possible
                                if (msg.contains("InfoHash ")) {
                                    msg.substringAfter("InfoHash ").substringBefore(" ")
                                } else null
                            }
                            
                            Log.w("DownloadWorker", "Duplicate task detected: ${task.gid} (InfoHash: $infoHash)")
                            
                            // 1. Search for a healthy version of this download in Aria 2
                            val fullStoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(token, 0, 50))
                            val fullStoppedTasks = try { Aria2Client.service.tellStopped(fullStoppedReq).body()?.result ?: emptyList() } catch (_: Exception) { emptyList() }
                            
                            val allTasks = activeTasks + waitingTasks + fullStoppedTasks
                            val existingTask = allTasks.find { it.infoHash == infoHash && it.gid != task.gid }
                            
                            if (existingTask != null) {
                                // We found the "live" version. Transition our DB entry to this GID.
                                Log.i("DownloadWorker", "Rescuing task: transitioning ${task.gid} -> ${existingTask.gid}")
                                repository.updateGidByOldGid(task.gid, existingTask.gid)
                            } else {
                                // If we STILL can't find it, it's safer to keep the entry in Rabbit DB 
                                // but mark it as Error or Paused rather than flat-out deleting it, 
                                // so the user at least sees SOMETHING on the list.
                                Log.w("DownloadWorker", "No counterpart found for duplicate InfoHash. Keeping it for visibility.")
                                repository.updateStatus(task.gid, "Error", 0f, null, "Already registered in engine")
                            }
                            null 
                        } else {
                            "Error"
                        }
                    }
                    "removed" -> "Paused" // Handle manual removals as paused in DB if not deleted
                    else -> null
                }
                if (status != null) {
                    val downloadToUpdate = repository.getDownloadByGid(task.gid)
                    if (downloadToUpdate != null && downloadToUpdate.status != status && downloadToUpdate.status != "Completed") {
                         val finalProgress = if (status == "Completed") 100f else calculateProgress(task)
                         repository.updateStatus(task.gid, status, finalProgress)
                         if (status == "Completed") {
                             notificationHelper.showCompleted(downloadToUpdate.title ?: "A download")
                         }
                    }
                }
            }
        } catch (_: Exception) {}

        // --- YoutubeDL STATS ---
        val youtubeDLActive = repository.getDownloadsByStatusSync(listOf("Downloading", "Starting"))
            .filter { it.engine == "yt-dlp" }

        // --- NOTIFICATION ---
        val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
        val currentActiveCount = activeTasks.size + youtubeDLActive.size
        
        if (currentActiveCount > 0) {
            val aria2Speed = activeTasks.sumOf { it.downloadSpeed.toLong() }
            
            val lines = mutableListOf<String>()
            
            // Add Aria2 lines
            activeTasks.forEach { task ->
                val name = repository.getDownloadByGid(task.gid)?.title ?: task.gid
                lines.add("$name: ${String.format(Locale.US, "%.1f", calculateProgress(task))}% • ${formatSpeed(task.downloadSpeed.toLong())}")
            }
            
            // Add YoutubeDL lines
            youtubeDLActive.forEach { download ->
                lines.add("${download.title ?: "Video"}: ${String.format(Locale.US, "%.1f", download.progress)}% • ${download.downloadSpeed ?: "Starting"}")
            }

            val totalProgress = (activeTasks.map { calculateProgress(it) } + youtubeDLActive.map { it.progress }).average().toFloat()

            val mainTitle = when {
                currentActiveCount == 1 -> {
                    activeTasks.firstOrNull()?.let { repository.getDownloadByGid(it.gid)?.title }
                        ?: youtubeDLActive.firstOrNull()?.title
                        ?: "Downloading..."
                }
                else -> "$currentActiveCount downloads"
            }

            setForeground(notificationHelper.getForegroundInfo(
                filename = mainTitle,
                progress = totalProgress,
                speed = if (aria2Speed > 0) formatSpeed(aria2Speed) else null,
                activeCount = currentActiveCount,
                lines = lines
            ))
            lastNotificationType = "progress"
            lastActiveCount = currentActiveCount
        } else if (remoteEnabled) {
            val ip = getLocalIpAddress()
            // Only update if type changed or IP changed
            if (lastNotificationType != "remote" || lastRemoteIp != ip) {
                Log.d("DownloadWorker", "Updating Remote Access notification (IP: $ip)")
                setForeground(notificationHelper.getRemoteAccessForegroundInfo(ip))
                lastNotificationType = "remote"
                lastRemoteIp = ip
            }
        } else {
            if (lastNotificationType != null) {
                notificationHelper.cancelProgress()
                lastNotificationType = null
            }
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            val en = java.net.NetworkInterface.getNetworkInterfaces()
            while (en.hasMoreElements()) {
                val intf = en.nextElement()
                val enumIpAddr = intf.inetAddresses
                while (enumIpAddr.hasMoreElements()) {
                    val inetAddress = enumIpAddr.nextElement()
                    if (!inetAddress.isLoopbackAddress && inetAddress is java.net.Inet4Address) {
                        return inetAddress.hostAddress ?: "Unknown"
                    }
                }
            }
        } catch (_: Exception) {}
        return "Unknown"
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return if (bytesPerSec > 1024 * 1024) String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
        else String.format(Locale.US, "%d KB/s", bytesPerSec / 1024)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0.0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
        return String.format(Locale.US, "%.2f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
    }

    private fun calculateEta(task: com.rabbit.downloader.network.model.Aria2Task): String {
        return try {
            val total = task.totalLength.toLong()
            val completed = task.completedLength.toLong()
            val remaining = total - completed
            val speed = task.downloadSpeed.toLong()
            if (speed > 0 && remaining > 0) {
                formatEta(remaining / speed)
            } else "--"
        } catch (_: Exception) { "--" }
    }

    private fun formatEta(seconds: Long): String {
        if (seconds < 0) return "--"
        if (seconds == 0L) return "0s"
        if (seconds > 86400 * 365) return "> 1 year"

        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60

        return when {
            h > 0 -> String.format(Locale.US, "%dh %02dm %02ds", h, m, s)
            m > 0 -> String.format(Locale.US, "%dm %02ds", m, s)
            else -> String.format(Locale.US, "%ds", s)
        }
    }

    private fun calculateProgress(task: com.rabbit.downloader.network.model.Aria2Task): Float {
        return try {
            val completed = task.completedLength.toDouble()
            val total = task.totalLength.toDouble()
            if (total > 0) {
                ((completed / total) * 100).toFloat()
            } else 0f
        } catch (_: Exception) { 0f }
    }

    private fun getAria2TaskName(task: com.rabbit.downloader.network.model.Aria2Task): String? {
        // 1. Torrent Name
        task.bittorrent?.info?.name?.let { if (it.isNotBlank()) return it.replace("[METADATA]", "").trim() }
        
        // 2. Filename from first file
        task.files?.firstOrNull()?.let { file ->
            if (file.path.isNotBlank()) {
                val f = File(file.path)
                if (f.name.isNotBlank()) return f.name.replace("[METADATA]", "").trim()
            }
        }
        
        // 3. Fallback to GID
        return null
    }

    private fun parseSizeToBytes(sizeStr: String): Long {
        try {
            val cleaned = sizeStr.replace(",", "").trim()
            val numericMatch = "([\\d.]+)".toRegex().find(cleaned) ?: return 0L
            val value = numericMatch.groupValues[1].toDouble()
            
            // Extract unit (everything after the number)
            val unit = cleaned.substring(numericMatch.range.last + 1).trim().uppercase()
            
            val multiplier = when {
                unit.contains("T") -> 1024L * 1024 * 1024 * 1024
                unit.contains("G") -> 1024L * 1024 * 1024
                unit.contains("M") -> 1024L * 1024
                unit.contains("K") -> 1024L
                else -> 1L
            }
            return (value * multiplier).toLong()
        } catch (_: Exception) { return 0L }
    }
}
