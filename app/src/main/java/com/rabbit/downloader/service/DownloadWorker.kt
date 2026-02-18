package com.rabbit.downloader.service

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.rabbit.downloader.Aria2ProcessManager
import com.rabbit.downloader.NotificationHelper
import com.rabbit.downloader.YoutubeDLManager
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.JsonRpcRequest
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.util.PolicyValidator
import com.rabbit.downloader.util.DownloadPolicyManager
import com.rabbit.downloader.util.NetworkProvider
import com.rabbit.downloader.util.BatteryProvider
import com.rabbit.downloader.util.TimeProvider
import com.rabbit.downloader.util.SettingsProvider
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.service.core.PolicyGateEvaluator
import com.rabbit.downloader.service.core.TaskReconciliationStrategy
import com.rabbit.downloader.service.core.WaitingTaskAction
import com.rabbit.downloader.service.core.AriaTaskStatusMapper
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.net.ConnectException
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.math.log10
import kotlin.math.pow
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

class DownloadWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {
    companion object {
        private const val ORPHAN_TORRENT_GRACE_MS = 120000L
        private const val LOCAL_ACTION_GRACE_MS = 15000L
        private const val MAGNET_PIVOT_GRACE_MS = 30000L
        private val TITLE_PLACEHOLDERS = setOf(
            "Torrent File",
            "Fetching Metadata...",
            "Magnet Download",
            "File Download",
            "Magnet Download: Fetching Metadata...",
            "Magnet Metadata",
            "Pending",
            "Starting"
        )
        private val QUEUED_STATUSES = listOf(
            "Pending", "Starting", "Waiting",
            "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)"
        )
        private val orphanTorrentFirstSeen = ConcurrentHashMap<String, Long>()
    }

    private val aria2Manager = Aria2ProcessManager(context)
    private val repository: DownloadRepository = DownloadRepository(AppDatabase.getDatabase(context).appDao(), context)
    private val notificationHelper = NotificationHelper(context)
    private val youtubeDLManager = YoutubeDLManager(context)
    
    private val activeYoutubeDLJobs = ConcurrentHashMap<String, Job>()
    private val activeYoutubeDLSpeedLimits = ConcurrentHashMap<String, String>()
    private var lastNotificationType: String? = null // "progress", "waiting", or "remote"
    private var lastActiveCount = -1
    private var lastRemoteEnabled: Boolean? = null
    private var lastNotificationIp: String? = null 
    private var lastNotificationProgressId: String? = null
    private var lastWidgetNotifyTime = 0L
    private var lastCompletedTitleForNotification: String? = null
    private var lastGlobalSettingsSyncAt = 0L
    private var lastPolicySettingsRefreshAt = 0L
    private var lastRulesSatisfiedState: Boolean? = null

    private var cachedWifiOnly = false
    private var cachedBatteryGuard = true
    private var cachedNightOwlEnabled = false
    private var cachedNightOwlStart = "00:00"
    private var cachedNightOwlEnd = "08:00"
    private var cachedDebugMode = false
    private var lastTrackerDebugLogAt = 0L

    private val policyManager: DownloadPolicyManager by lazy {
        DownloadPolicyManager(
            networkProvider = object : NetworkProvider {
                override fun isWifiConnected(): Boolean = this@DownloadWorker.isWifiConnected()
            },
            batteryProvider = object : BatteryProvider {
                override fun isBatteryLow(): Boolean = this@DownloadWorker.isBatteryLow()
            },
            timeProvider = object : TimeProvider {
                override fun getCurrentTime(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            },
            settingsProvider = object : SettingsProvider {
                override fun isWifiOnlyEnabled(): Boolean = cachedWifiOnly
                override fun isBatteryGuardEnabled(): Boolean = cachedBatteryGuard
                override fun isNightOwlEnabled(): Boolean = cachedNightOwlEnabled
                override fun getNightOwlRange(): Pair<String, String> = Pair(cachedNightOwlStart, cachedNightOwlEnd)
            }
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return notificationHelper.getForegroundInfo("Initializing Engines...", 0f, null, 0)
    }

    override suspend fun doWork(): Result = coroutineScope {
        Log.d("DownloadWorker", "Work started")
        
        // Android 12+ requires immediate foregrounding for background-started workers
        try {
            setForeground(getForegroundInfo())
        } catch (e: Exception) {
            Log.w("DownloadWorker", "Failed to set initial foreground info: ${e.message}")
        }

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
            activeYoutubeDLSpeedLimits.clear()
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
                val now = System.currentTimeMillis()
                refreshPolicySettingsIfNeeded(now)
                
                // A download is allowed only when policy rules are satisfied AND internet is available.
                val policyAllowed = policyManager.canDownload()
                val internetOk = isInternetConnected()
                val wifiOk = !cachedWifiOnly || isWifiConnected()
                val batteryOk = !cachedBatteryGuard || !isBatteryLow()
                val gateDecision = PolicyGateEvaluator.evaluate(
                    policyAllowed = policyAllowed,
                    internetOk = internetOk,
                    wifiOk = wifiOk,
                    batteryOk = batteryOk,
                    nightOwlEnabled = cachedNightOwlEnabled
                )
                val rulesSatisfied = gateDecision.rulesSatisfied
                
                Log.d("DownloadWorker", "Loop iteration: policyAllowed=$policyAllowed, internetOk=$internetOk, rulesSatisfied=$rulesSatisfied, activeYoutubeDLJobs=${activeYoutubeDLJobs.size}")
                
                if (rulesSatisfied) {
                    syncGlobalSettingsIfNeeded(now)
                    resumeActiveDownloads()
                    syncActiveYoutubeDLJobs()
                } else {
                    Log.d("DownloadWorker", "Rules not satisfied (Night Owl or Battery/WiFi), pausing downloads")
                    // Pause engine/processes only on transition to blocked state to avoid repeated heavy RPC calls.
                    if (lastRulesSatisfiedState != false) {
                        pauseAllIfRunning()
                        // Stop all yt-dlp jobs
                        activeYoutubeDLJobs.values.forEach { it.cancel() }
                        activeYoutubeDLJobs.clear()
                    }
                    
                    updateStatusForBlockedRules(gateDecision.blockedReason) // Inform user WHY it stopped (e.g. "Waiting for Wi-Fi")
                }
                lastRulesSatisfiedState = rulesSatisfied

                updateStatsAndNotifications(rulesSatisfied)
                
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val isInteractive = pm?.isInteractive ?: true
                
                // Logic: Notify on EVERY loop if interactive (screen on)
                // If screen is off, notify every 8 seconds to avoid system suppression
                if (isInteractive || (now - lastWidgetNotifyTime) >= 8000) {
                    repository.notifyWidget()
                    lastWidgetNotifyTime = now
                }

                val activeStatuses = listOf(
                    "Downloading", "Starting", "Waiting", "Pending", 
                    "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)"
                )
                val activeCount = repository.getDownloadsByStatusSync(activeStatuses).size
                val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false

                // Force RESTART engine if remote access setting changed
                if (lastRemoteEnabled != null && lastRemoteEnabled != remoteEnabled) {
                    Log.i("DownloadWorker", "Remote access setting changed. Syncing engine...")
                    aria2Manager.startAria2()
                    delay(500) // Brief pause for engine to bind
                }
                lastRemoteEnabled = remoteEnabled

                if (activeCount == 0 && activeYoutubeDLJobs.isEmpty() && !remoteEnabled) {
                    // Small grace period to ensure we aren't just transitioning states (e.g. metadata fetching)
                    delay(3000)
                    // One final sync before dying to ensure "Completed" status is persistent
                    updateStatsAndNotifications(rulesSatisfied)
                    repository.notifyWidget()
                    
                    val retryActiveCount = repository.getDownloadsByStatusSync(activeStatuses).size
                    if (retryActiveCount == 0 && activeYoutubeDLJobs.isEmpty()) {
                        Log.d("DownloadWorker", "No active downloads and remote access disabled, stopping worker")
                        break
                    }
                }

                delay(1500) // Slightly longer delay to reduce battery strain
            } catch (e: Exception) {
                Log.e("DownloadWorker", "Error in loop: ${e.message}")
                if (e is ConnectException || !aria2Manager.isAria2Running()) {
                    aria2Manager.startAria2()
                }
                delay(3000)
            }
        }
    }


    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val activeNetwork = cm.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun isInternetConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val activeNetwork = cm.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            activeNetwork.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isBatteryLow(): Boolean {
        val intentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batteryStatus = context.registerReceiver(null, intentFilter)
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = level * 100 / scale.toFloat()
        return batteryPct < 15
    }

    private suspend fun syncActiveYoutubeDLJobs() {
        val globalDownloadLimit = repository.getSetting("download_limit", "0") ?: "0"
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
                activeYoutubeDLSpeedLimits.remove(gid)
                continue
            }

            // yt-dlp speed limit is applied at process start; restart when limit changes.
            val desiredLimit = getYtDlpSpeedLimitK(globalDownloadLimit, download.maxDownloadSpeed)
            // A newly launched job may not have registered its applied limit yet.
            // Avoid false-positive restarts during that startup window.
            val appliedLimit = activeYoutubeDLSpeedLimits[gid] ?: continue
            if (appliedLimit != desiredLimit) {
                Log.i("DownloadWorker", "Restarting yt-dlp job $gid to apply new speed limit ($appliedLimit -> $desiredLimit)")
                youtubeDLManager.stopDownload(gid)
                job.cancel()
                iterator.remove()
                activeYoutubeDLSpeedLimits.remove(gid)
                repository.updateStatus(gid, "Pending", timestamp = System.currentTimeMillis(), notify = false)
            }
        }
    }

    private suspend fun pauseAllIfRunning() {
        val token = "token:${repository.getRpcToken()}"
        val req = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pauseAll", params = listOf(token))
        Aria2Client.service.executeStringResult(req)
        
        // Force save session to disk
        val saveReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.saveSession", params = listOf(token))
        Aria2Client.service.executeStringResult(saveReq)
    }

    private suspend fun updateStatusForBlockedRules(precomputedReason: String? = null) {
        val wifiOnly = cachedWifiOnly
        val batteryGuard = cachedBatteryGuard
        val nightOwl = cachedNightOwlEnabled
        
        val wifiOk = !wifiOnly || isWifiConnected()
        val internetOk = isInternetConnected()
        val batteryOk = !batteryGuard || !isBatteryLow()
        
        val reason = precomputedReason ?: when {
            !wifiOk -> "Waiting for Wi-Fi"
            !internetOk -> "Waiting"
            !batteryOk -> "Waiting (Low Battery)"
            nightOwl -> "Waiting (Scheduled)"
            else -> "Waiting"
        }

        val managedStatuses = listOf(
            "Pending", "Starting", "Downloading",
            "Waiting", "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)"
        )
        // Avoid redundant DB writes if everything is already in the target waiting reason.
        val needsUpdate = repository.getDownloadsByStatusSync(managedStatuses).any { it.status != reason }
        if (needsUpdate) {
            repository.updateStatusForStatuses(managedStatuses, reason)
        }
    }

    private suspend fun refreshPolicySettingsIfNeeded(now: Long, force: Boolean = false) {
        if (!force && (now - lastPolicySettingsRefreshAt) < 10_000L) return
        try {
            cachedWifiOnly = repository.getSetting("wifi_only", "false")?.toBoolean() ?: false
            cachedBatteryGuard = repository.getSetting("battery_guard", "true")?.toBoolean() ?: true
            cachedNightOwlEnabled = repository.getSetting("night_owl_enabled", "false")?.toBoolean() ?: false
            cachedNightOwlStart = repository.getSetting("night_owl_start", "00:00") ?: "00:00"
            cachedNightOwlEnd = repository.getSetting("night_owl_end", "08:00") ?: "08:00"
            cachedDebugMode = repository.getSetting("debug_mode", "false")?.toBoolean() ?: false
            lastPolicySettingsRefreshAt = now
        } catch (e: Exception) {
            Log.w("DownloadWorker", "Failed refreshing policy settings cache: ${e.message}")
        }
    }

    private suspend fun syncGlobalSettingsIfNeeded(now: Long, force: Boolean = false) {
        if (!force && (now - lastGlobalSettingsSyncAt) < 10_000L) return
        syncGlobalSettings()
        lastGlobalSettingsSyncAt = now
    }

    private suspend fun CoroutineScope.resumeActiveDownloads() {
        val maxConcurrent = repository.getSetting("max_concurrent_downloads", "3")?.toIntOrNull() ?: 3
        val token = "token:${repository.getRpcToken()}"

        // Get currently active count from Aria2
        val activeAria2Tasks = try {
            val activeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellActive", params = listOf(token))
            Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }
        
        var currentActiveTotal = activeAria2Tasks.size + activeYoutubeDLJobs.size

        val activeStatuses = listOf(
            "Pending", "Starting", "Downloading", "Waiting",
            "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)"
        )
        val active = repository.getDownloadsByStatusSync(activeStatuses)
        
        if (active.isNotEmpty()) {
            Log.d("DownloadWorker", "Resuming/Syncing ${active.size} downloads. Total active now: $currentActiveTotal, Max: $maxConcurrent")
        }

        active.forEach { download ->
            // 1. Individual Schedule Check
            if (!policyManager.canDownload(download.scheduledStartTime)) {
                if (download.status != "Waiting (Scheduled)") {
                    repository.updateStatus(download.gid ?: download.url, "Waiting (Scheduled)")
                }
                
                // CRITICAL: Stop the engine if it's currently running but shouldn't be
                val gid = download.gid
                if (gid != null) {
                    if (download.engine == "yt-dlp" && activeYoutubeDLJobs.containsKey(gid)) {
                        Log.i("DownloadWorker", "Stopping yt-dlp job $gid due to schedule")
                        youtubeDLManager.stopDownload(gid)
                        activeYoutubeDLJobs[gid]?.cancel()
                        activeYoutubeDLJobs.remove(gid)
                    } else if (download.engine == "aria2") {
                        // Check if it's actually running in aria2
                        try {
                            // Use the token defined in resumeActiveDownloads
                            val statusReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStatus", params = listOf(token, gid))
                            val taskStatus = Aria2Client.service.tellStatus(statusReq).body()?.result?.status
                            if (taskStatus == "active" || taskStatus == "waiting") {
                                Log.i("DownloadWorker", "Pausing aria2 task $gid due to schedule")
                                val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(token, gid))
                                Aria2Client.service.executeStringResult(pauseReq)
                            }
                        } catch (e: Exception) {
                            Log.e("DownloadWorker", "Failed to pause aria2 task $gid", e)
                        }
                    }
                }
                return@forEach
            }

            // 2. Final safety check for Play Store compliance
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
                            val task = statusResp.body()?.result
                            // If DB says runnable state but engine is paused, force unpause.
                            val shouldUnpause =
                                task?.status == "paused" &&
                                (download.status == "Pending" ||
                                    download.status == "Starting" ||
                                    download.status == "Downloading" ||
                                    download.status?.startsWith("Waiting") == true)
                            if (shouldUnpause) {
                                Log.d("DownloadWorker", "Enforcing local resume (unpause) on task $gid in resume loop")
                                val unpauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.unpause", params = listOf(token, gid))
                                Aria2Client.service.executeStringResult(unpauseReq)
                            }
                        } else {
                            // Only attempt recovery re-add if the engine explicitly says 'not found'
                            val error = statusResp.body()?.error
                            val errorMsg = error?.message ?: ""
                            if (errorMsg.contains("not found", ignoreCase = true)) {
                                Log.w("DownloadWorker", "Aria2 task $gid not found in engine, attempting recovery re-add")
                                if (download.status == "Pending" || download.status?.startsWith("Waiting") == true || download.status == "Downloading" || download.status == "Paused") {
                                    addAria2Download(download)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("DownloadWorker", "Error syncing aria2 task $gid", e)
                    }
                } else if ((download.status == "Pending" || download.status?.startsWith("Waiting") == true || download.status == "Downloading" || download.status == "Paused") && !download.status.startsWith("Error")) {
                    // Safety: Only re-add if it's not explicitly in an Error state
                    addAria2Download(download)
                }
            }
        }
    }

    private suspend fun addAria2Download(download: Download) {
        val token = "token:${repository.getRpcToken()}"
        val key = download.gid ?: download.url
        try {
            val options = repository.getAria2Options(download)

            // UNIVERSAL Pre-check for existing files to avoid Code 15 (Permission Denied)
            val fileName = download.title
            if (!fileName.isNullOrBlank() && !isPlaceholderTitle(fileName)) {
                
                // On modern Android, if a file exists that we don't own, Aria2 will hit "Permission Denied".
                val targetDir = options["dir"]?.let { File(it) } ?: File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Rabbit")
                val checkFile = File(targetDir, fileName)
                if (checkFile.exists() && checkFile.length() > 0) {
                     // Check if there is an .aria2 control file. If there is, we might be resuming.
                     // If NOT, then it's an "orphaned" file from a previous install/app.
                     val controlFile = File(targetDir, "$fileName.aria2")
                     if (!controlFile.exists()) {
                         Log.w("DownloadWorker", "Blocking download: File exists but no .aria2 control file found ($fileName)")
                         repository.updateStatus(
                             key,
                             "Error",
                             0f,
                             speed = null,
                             eta = "File already exists. Delete it or rename to start."
                         )
                         return
                     }
                }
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
                } else {
                    Log.e("DownloadWorker", "Aria2 add call succeeded but returned empty GID for ${download.url}")
                    repository.updateStatus(
                        key,
                        "Error",
                        0f,
                        speed = null,
                        eta = "Engine returned no task id. Please retry."
                    )
                }
            } else {
                val code = resp.code()
                val errorText = try { resp.errorBody()?.string() } catch (_: Exception) { null }
                Log.e("DownloadWorker", "Aria2 add failed for ${download.url}: HTTP $code $errorText")
                repository.updateStatus(
                    key,
                    "Error",
                    0f,
                    speed = null,
                    eta = "Failed to start download (HTTP $code)."
                )
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to add URI/Torrent", e)
            repository.updateStatus(
                key,
                "Error",
                0f,
                speed = null,
                eta = "Failed to start download: ${e.message ?: "Unknown error"}"
            )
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

                // Pre-check for existing files to avoid "Permission Denied" overwrite errors
                val checkTitle = repository.getDownloadByGid(gid)?.title ?: download.title
                if (!checkTitle.isNullOrBlank() && checkTitle != "Video Download (Pending)") {
                    // yt-dlp trims filenames to 80 chars and adds extensions or .part
                    val baseName = if (checkTitle.length > 80) checkTitle.take(80) else checkTitle
                    
                    val files = targetDir.listFiles()
                    val conflictFile = files?.find { f ->
                        val n = f.name
                        val lower = n.lowercase()
                        val isTempArtifact =
                            lower.endsWith(".part") ||
                            lower.endsWith(".aria2") ||
                            lower.endsWith(".ytdl") ||
                            lower.endsWith(".tmp") ||
                            lower.endsWith(".temp")

                        // Allow resume artifacts for the same task; only block likely final-file conflicts.
                        if (isTempArtifact) return@find false

                        // Check for exact final-name conflicts
                        n == baseName || 
                        n == "$baseName.mp4" || 
                        n == "$baseName.mkv" || 
                        n == "$baseName.webm"
                    }

                    if (conflictFile != null && conflictFile.length() > 0) {
                        Log.w("DownloadWorker", "Conflict detected for yt-dlp: ${conflictFile.name}")
                        repository.updateStatus(
                            gid,
                            "Error",
                            0f,
                            speed = null,
                            eta = "File exists. Delete file to start download."
                        )
                        return@launch
                    }
                }
                
                val format = download.format ?: "best"
                // Use 'b' instead of 'best' to avoid warning for pre-merged formats
                // or just remove -f to let it merge if we want best quality (requires ffmpeg)
                val formatToUse = if (format == "best") "b" else format
                
                val speedLimit = getYtDlpSpeedLimitK(
                    repository.getSetting("download_limit", "0") ?: "0",
                    download.maxDownloadSpeed
                )
                activeYoutubeDLSpeedLimits[gid] = speedLimit

                val response = youtubeDLManager.startDownload(
                    url = download.url, 
                    dir = targetDir,
                    format = formatToUse,
                    extractAudio = download.format == "bestaudio",
                    audioQuality = download.quality ?: "192k",
                    processId = gid,
                    speedLimit = speedLimit,
                    isSequential = download.isSequential
                ) { progress, eta, speed, totalSize, downloadedSize, phase ->
                    launch progressJob@ {
                        // Fix for race condition: Check if user paused the download
                        val current = repository.getDownloadByGid(gid)
                        if (current == null || current.status == "Paused" || current.status == "Completed" || current.status == "Error") return@progressJob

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
                            val etaWithPhase = encodeYtDlpPhaseEta(phase, etaText)
                            val status = if (progress > 0) "Downloading" else "Starting"
                            repository.updateStatus(gid, status, progress, speed, eta = etaWithPhase, notify = false)
                            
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
                    // Update filePath for the completion
                    val finalTitle = repository.getDownloadByGid(gid)?.title ?: download.title
                    if (!finalTitle.isNullOrBlank()) {
                        val rescuedFile = targetDir.listFiles()?.find { 
                            it.name.contains(finalTitle, ignoreCase = true) || (finalTitle.length > 5 && it.name.contains(finalTitle.take(10), ignoreCase = true))
                        }
                        if (rescuedFile != null) {
                             repository.updateFilePath(gid, rescuedFile.absolutePath)
                             // For DASH/merged yt-dlp jobs, parsed progress lines may end on audio-part size.
                             // Persist final on-disk file size to avoid showing segment size in UI.
                             val finalSize = formatSize(rescuedFile.length())
                             repository.updateFileSize(gid, finalSize)
                             repository.updateDownloadedSize(gid, finalSize)
                        }
                    }
                    
                    repository.updateStatus(
                        gid,
                        "Completed",
                        100f,
                        speed = null,
                        eta = encodeYtDlpPhaseEta("merged", "Merged")
                    ) // notify = true
                    val completedTitle = download.title ?: download.url
                    lastCompletedTitleForNotification = completedTitle
                    notificationHelper.showCompleted(completedTitle)
                    repository.enqueueDownloadWork() 
                } else if (!isStopped) {
                    // Only update to Error if we didn't pause it intentionally
                    val current = repository.getDownloadByGid(gid)
                    if (current?.status != "Paused") {
                        val errorMsg = response?.err ?: "Unknown engine error"
                        // Clean up error message (take last line if possible)
                        val cleanMsg = errorMsg.lines().lastOrNull { it.isNotBlank() } ?: errorMsg
                        repository.updateStatus(
                            gid,
                            "Error",
                            0f,
                            speed = null,
                            eta = cleanMsg
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("DownloadWorker", "YoutubeDL job failed", e)
                if (!isStopped) {
                    val current = repository.getDownloadByGid(gid)
                    if (current?.status != "Paused") {
                        val msg = e.message ?: "Download failed"
                        val userMsg = when {
                            msg.contains("Permission denied", ignoreCase = true) -> "Permission Denied: File exists or dir restricted."
                            msg.contains("HTTP Error 403", ignoreCase = true) -> "Error 403: Forbidden"
                            msg.contains("No such file or directory", ignoreCase = true) -> "Storage error: Directory not found"
                            else -> msg.lines().firstOrNull { it.contains("ERROR:") }?.removePrefix("ERROR:")?.trim() 
                                    ?: msg.lines().lastOrNull { it.isNotBlank() } ?: msg
                        }
                        repository.updateStatus(
                            gid,
                            "Error",
                            0f,
                            speed = null,
                            eta = userMsg
                        )
                    }
                }
            } finally {
                activeYoutubeDLJobs.remove(gid)
                activeYoutubeDLSpeedLimits.remove(gid)
            }
        }
        activeYoutubeDLJobs[gid] = job
    }

    private suspend fun syncGlobalSettings() {
        val token = "token:${repository.getRpcToken()}"
        try {
            // 1. Get current limits from DB
            val maxConcurrentRaw = repository.getSetting("max_concurrent_downloads", "3")
            val maxConcurrent = if (maxConcurrentRaw.isNullOrBlank()) "3" else maxConcurrentRaw
            
            val downloadLimitRaw = repository.getSetting("download_limit", "0")
            val downloadLimit = if (downloadLimitRaw.isNullOrBlank()) "0" else downloadLimitRaw
            
            val uploadLimitRaw = repository.getSetting("upload_limit", "0")
            val uploadLimit = if (uploadLimitRaw.isNullOrBlank()) "0" else uploadLimitRaw
            val seedingEnabled = repository.getSetting("seeding_enabled", "false")?.toBoolean() ?: false
            val seedRatio = repository.getSetting("seed_ratio", "1.0") ?: "1.0"

            val dlLimitStr = if (downloadLimit == "0") "0" else "${downloadLimit}K"
            val ulLimitStr = if (uploadLimit == "0") "0" else "${uploadLimit}K"
            val seedTimeStr = if (seedingEnabled) "525600" else "0"

            // 2. Fetch current global options from Aria2
            val getReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.getGlobalOption", params = listOf(token))
            val response = Aria2Client.service.getGlobalOption(getReq)
            
            if (response.isSuccessful) {
                val currentOptions = response.body()?.result ?: return
                val currentMax = currentOptions["max-concurrent-downloads"]
                val currentDL = currentOptions["max-overall-download-limit"]
                val currentUL = currentOptions["max-overall-upload-limit"]
                val currentSeedTime = currentOptions["seed-time"]
                val currentSeedRatio = currentOptions["seed-ratio"]
                
                // Aria2 sometimes converts "50K" to numeric bytes "51200" or back.
                // To avoid loop-sync spam, we check if the values are logically the same.
                fun areLimitsEqual(ariaVal: String?, dbVal: String?): Boolean {
                    if (ariaVal == dbVal) return true
                    if (ariaVal == null || dbVal == null) return false
                    // Try to parse both to bytes and compare
                    try {
                        val ariaBytes = if (ariaVal.endsWith("K", true)) ariaVal.dropLast(1).toLong() * 1024 else ariaVal.toLong()
                        val dbBytes = if (dbVal.endsWith("K", true)) dbVal.dropLast(1).toLong() * 1024 else dbVal.toLong()
                        return ariaBytes == dbBytes
                    } catch (_: Exception) { return false }
                }

                val updates = mutableMapOf<String, String>()
                if (currentMax != maxConcurrent) updates["max-concurrent-downloads"] = maxConcurrent
                if (!areLimitsEqual(currentDL, dlLimitStr)) updates["max-overall-download-limit"] = dlLimitStr
                if (!areLimitsEqual(currentUL, ulLimitStr)) updates["max-overall-upload-limit"] = ulLimitStr
                if (currentSeedTime != seedTimeStr) updates["seed-time"] = seedTimeStr
                if (currentSeedRatio != seedRatio) updates["seed-ratio"] = seedRatio

                if (updates.isNotEmpty()) {
                    Log.d("DownloadWorker", "Syncing global settings to Aria2: $updates (Current DL: $currentDL, DB DL: $dlLimitStr)")
                    val changeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.changeGlobalOption", params = listOf(token, updates))
                    Aria2Client.service.changeGlobalOption(changeReq)
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to sync global settings", e)
        }
    }

    private suspend fun updateStatsAndNotifications(rulesSatisfied: Boolean) {
        val rawToken = repository.getRpcToken()
        val rpcToken = "token:$rawToken"
        val seedingEnabled = repository.getSetting("seeding_enabled", "false")?.toBoolean() ?: false
        val remoteEnabledForReconcile = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
        val downloadCache = HashMap<String, Download?>()

        suspend fun getDownloadCached(gid: String): Download? {
            if (downloadCache.containsKey(gid)) return downloadCache[gid]
            val download = repository.getDownloadByGid(gid)
            downloadCache[gid] = download
            return download
        }
        
        // --- ARIA2 STATS ---
        val activeTasks = try {
            val activeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellActive", params = listOf(rpcToken))
            Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }
        
        val waitingTasks = try {
            val waitingReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellWaiting", params = listOf(rpcToken, 0, 50))
            Aria2Client.service.tellWaiting(waitingReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }

        val stoppedTasks = try {
            val stoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(rpcToken, 0, 50))
            Aria2Client.service.tellStopped(stoppedReq).body()?.result ?: emptyList()
        } catch (_: Exception) { emptyList() }

        maybeLogTrackerDebugSnapshot(activeTasks, waitingTasks, stoppedTasks)

        // GID Pivoting for Magnets (Follow-on downloads)
        (activeTasks + waitingTasks + stoppedTasks).forEach { task ->
            val download = getDownloadCached(task.gid)
            if (download != null && !task.followedBy.isNullOrEmpty()) {
                val nextGid = task.followedBy[0]
                Log.d("DownloadWorker", "Magnet pivoting: ${task.gid} -> $nextGid")
                repository.updateGid(download.id, nextGid)
                downloadCache.remove(task.gid)
                // Reset status to "Starting" for the new GID so it doesn't stay "Completed" (from metadata task)
                repository.updateStatus(nextGid, "Starting", notify = false)
            }
        }

        for (task in activeTasks) {
            var download = getDownloadCached(task.gid)
            
            // New Task Discovery
            if (download == null) {
                download = handleOrphanedTask(task)
                downloadCache[task.gid] = download
            }
            
            if (download == null) continue // Should not happen after discovery
            
            // Remote Sync Logic: We trust the engine's status if rules are satisfied
            if (rulesSatisfied) {
                val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
                
                // --- NEW: Local Action Protection ---
                // If the user just performed a local action (Pause/Resume) in the last 15 seconds,
                // we DON'T override the DB status with the engine status yet.
                // This prevents the "fighting" where the engine is still reporting old status.
                val recentlyEdited = isRecentlyEdited(download)
                
                if (download.status == "Paused") {
                    if (remoteEnabled && !recentlyEdited) {
                         // Task is active in engine but DB said it was paused -> Remote Resume
                        Log.i("DownloadWorker", "Remote resume detected for ${task.gid} (Engine: active, DB: Paused).")
                        repository.updateStatus(task.gid, "Downloading", notify = false)
                    } else if (!remoteEnabled || recentlyEdited) {
                        // Remote disabled or just paused locally: App UI is the source of truth. Enforce pause.
                        Log.d("DownloadWorker", "Enforcing local Pause on active task ${task.gid} (RecentlyEdited=$recentlyEdited)")
                        try {
                            val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(rpcToken, task.gid))
                            Aria2Client.service.executeStringResult(pauseReq)
                        } catch (_: Exception) {}
                    }
                } else if (download.status?.startsWith("Waiting") == true) {
                    // CRITICAL: Check individual schedule before auto-resuming from engine state
                    if (policyManager.canDownload(download.scheduledStartTime)) {
                         // If it was waiting (e.g. for WiFi) and is now running, we assume it's valid to resume
                        Log.i("DownloadWorker", "Auto-resume detected for ${task.gid}. Updating DB to Downloading.")
                        repository.updateStatus(task.gid, "Downloading", notify = false)
                    } else {
                        // Engine is active but it's not time yet. Enforce pause and keep Waiting status.
                        Log.d("DownloadWorker", "Enforcing schedule pause on active engine task ${task.gid}")
                        try {
                            val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(rpcToken, task.gid))
                            Aria2Client.service.executeStringResult(pauseReq)
                        } catch (_: Exception) {}
                    }
                }
            } else {
                // Rules NOT satisfied: Force the engine back to pause if it's active
                try {
                    val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(rpcToken, task.gid))
                    Aria2Client.service.executeStringResult(pauseReq)
                } catch (_: Exception) {}
                continue 
            }

            // Sync Filename/Title if missing
            val newTitle = getAria2TaskName(task)
            val title = download.title
            val isPlaceholder = title.isNullOrBlank() || isPlaceholderTitle(title) || title.startsWith("youtubedl_")
            
            if (!newTitle.isNullOrBlank() && (isPlaceholder || title != newTitle)) {
                repository.updateTitle(task.gid, newTitle)
            }

            val progress = calculateProgress(task)
            val downloadSpeed = formatSpeed(parseAriaLong(task.downloadSpeed))
            val uploadSpeed = formatSpeed(parseAriaLong(task.uploadSpeed))
            val eta = calculateEta(task)
            val isTorrentTask = task.bittorrent != null

            // Seeding disabled: actively stop any fully-downloaded torrent from continuing upload.
            if (!seedingEnabled && isTorrentTask && progress >= 100f && task.status == "active") {
                try {
                    val pauseReq = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.pause",
                        params = listOf(rpcToken, task.gid)
                    )
                    Aria2Client.service.executeStringResult(pauseReq)
                } catch (_: Exception) {}
            }
            
            // Calculate sizes based on selected files for torrents
            val (totalSize, completedSize) = calculateSelectedSizes(task)
            
            // IF rules are satisfied (including individual schedule), we can update status to Downloading/Starting
            // BUT we skip this if there was a recent manual pause to avoid UI flickering
            if (rulesSatisfied && policyManager.canDownload(download.scheduledStartTime)) {
                val recentlyEdited = isRecentlyEdited(download)
                val isActuallyPaused = download.status == "Paused" && recentlyEdited
                
                if (!isActuallyPaused) {
                    val isTorrent = isTorrentTask
                    // A task is a metadata task if it has bittorrent but no files or only a [METADATA] file
                    val isMetadataTask = isTorrent && (task.files.isNullOrEmpty() || task.files.any { it.path.contains("[METADATA]") })

                    val status = AriaTaskStatusMapper.mapActiveTaskStatus(
                        progress = progress,
                        isTorrent = isTorrent,
                        isMetadataTask = isMetadataTask,
                        seedingEnabled = seedingEnabled
                    )
                    val notify = status == "Completed" || status == "Seeding"
                    repository.updateStatus(task.gid, status, progress, downloadSpeed, uploadSpeed, eta, notify = notify)
                } else {
                    // Just update progress/speeds/eta but keep "Paused" status
                    repository.updateStatus(task.gid, "Paused", progress, downloadSpeed, uploadSpeed, eta, notify = false)
                }
            } else {
                // Just update progress/speeds/eta but not status
                repository.updateStatus(task.gid, download.status ?: "Waiting", progress, downloadSpeed, uploadSpeed, eta, notify = false)
            }
            
            repository.updateFileSize(task.gid, formatSize(totalSize))
            repository.updateDownloadedSize(task.gid, formatSize(completedSize))
            
            // Save infoHash for torrents (needed for .torrent file deletion)
            if (!task.infoHash.isNullOrBlank() && download.infoHash.isNullOrBlank()) {
                repository.updateInfoHash(task.gid, task.infoHash)
            }
            
            // Sync filePath for better recovery and "Open" functionality
            if (!task.dir.isNullOrBlank()) {
                val isTorrent = task.bittorrent != null
                val fileName = getAria2TaskName(task)
                val absolutePath = if (isTorrent && !fileName.isNullOrBlank()) {
                    File(task.dir, fileName).absolutePath
                } else {
                    task.files?.firstOrNull()?.path ?: task.dir
                }
                if (!absolutePath.isNullOrBlank()) {
                    repository.updateFilePath(task.gid, absolutePath)
                }
            }
        }

        for (task in waitingTasks) {
            var download = getDownloadCached(task.gid)
            
            // New Task Discovery
            if (download == null) {
                download = handleOrphanedTask(task)
                downloadCache[task.gid] = download
            }
            
            if (download == null) continue
            
            // Remote Sync Logic for Waiting/Paused tasks
            val recentlyEdited = isRecentlyEdited(download)
            val manualResumeInFlight =
                recentlyEdited &&
                task.status == "paused" &&
                (download.status == "Pending" || download.status == "Starting" || download.status == "Downloading")
            var resolvedTaskAction = WaitingTaskAction.NONE

            if (rulesSatisfied) {
                resolvedTaskAction = TaskReconciliationStrategy.resolveWaitingTask(
                    rulesSatisfied = true,
                    engineStatus = task.status,
                    dbStatus = download.status,
                    recentlyEdited = recentlyEdited
                )
                when (resolvedTaskAction) {
                    WaitingTaskAction.UNPAUSE_ENGINE -> {
                        Log.d("DownloadWorker", "Enforcing local resume (unpause) on engine task ${task.gid}")
                        try {
                            val unpauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.unpause", params = listOf(rpcToken, task.gid))
                            Aria2Client.service.executeStringResult(unpauseReq)
                        } catch (_: Exception) {}
                    }
                    WaitingTaskAction.MARK_DB_PAUSED -> {
                        if (!remoteEnabledForReconcile &&
                            (download.status == "Pending" ||
                                download.status == "Starting" ||
                                download.status == "Downloading" ||
                                download.status?.startsWith("Waiting") == true)
                        ) {
                            // With remote access OFF, paused engine state is often transient after tracker timeout.
                            // Keep retryable state and nudge engine to continue instead of hard-pausing DB.
                            Log.i("DownloadWorker", "Transient engine pause for ${task.gid}; keeping Waiting and retrying unpause.")
                            repository.updateStatus(task.gid, "Waiting", notify = false)
                            try {
                                val unpauseReq = JsonRpcRequest(
                                    id = UUID.randomUUID().toString(),
                                    method = "aria2.unpause",
                                    params = listOf(rpcToken, task.gid)
                                )
                                Aria2Client.service.executeStringResult(unpauseReq)
                            } catch (_: Exception) {}
                        } else {
                            Log.i("DownloadWorker", "Remote pause detected for ${task.gid}. Updating DB to Paused.")
                            repository.updateStatus(task.gid, "Paused", notify = false)
                        }
                    }
                    WaitingTaskAction.MARK_DB_WAITING -> {
                        if (policyManager.canDownload(download.scheduledStartTime)) {
                            Log.i("DownloadWorker", "Remote resume (waiting) detected for ${task.gid}. Updating DB to Waiting.")
                            repository.updateStatus(task.gid, "Waiting", notify = false)
                        }
                    }
                    WaitingTaskAction.KEEP_PAUSED -> {
                        Log.d("DownloadWorker", "Enforcing local pause on engine task ${task.gid} (RecentlyEdited=$recentlyEdited)")
                        try {
                            val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(rpcToken, task.gid))
                            Aria2Client.service.executeStringResult(pauseReq)
                        } catch (_: Exception) {}
                    }
                    WaitingTaskAction.NONE -> {}
                }
            } else {
                // Rules NOT satisfied: Ensure engine is paused if it's not
                if (task.status != "paused") {
                    try {
                        val pauseReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.pause", params = listOf(rpcToken, task.gid))
                        Aria2Client.service.executeStringResult(pauseReq)
                    } catch (_: Exception) {}
                    continue
                }
            }

            // Sync Filename/Title for waiting tasks too!
            val newTitle = getAria2TaskName(task)
            val isPlaceholder = download.title.isNullOrBlank() || isPlaceholderTitle(download.title)
            
            if (!newTitle.isNullOrBlank() && (isPlaceholder || download.title != newTitle)) {
                repository.updateTitle(task.gid, newTitle)
            }

            if (rulesSatisfied && policyManager.canDownload(download.scheduledStartTime)) {
                val isActuallyPaused = download.status == "Paused" && recentlyEdited
                val waitingProgress = calculateProgress(task)
                val isCompletedTorrentWithSeedingDisabled =
                    !seedingEnabled && task.bittorrent != null && waitingProgress >= 100f
                
                if (manualResumeInFlight) {
                    // User just pressed Resume and we already sent unpause.
                    // Keep DB in runnable state while engine catches up to avoid Pending -> Paused flip-flop.
                    repository.updateStatus(task.gid, download.status ?: "Pending", waitingProgress, notify = false)
                } else if (!isActuallyPaused) {
                    val dbStatus =
                        if (resolvedTaskAction == WaitingTaskAction.UNPAUSE_ENGINE &&
                            task.status == "paused" &&
                            download.status?.startsWith("Waiting") == true
                        ) {
                            // Retryable paused torrents should remain Waiting while unpause catches up.
                            "Waiting"
                        } else {
                            AriaTaskStatusMapper.mapWaitingTaskStatus(
                                engineStatus = task.status,
                                isCompletedTorrentWithSeedingDisabled = isCompletedTorrentWithSeedingDisabled,
                                currentDbStatus = download.status
                            )
                        }
                    repository.updateStatus(task.gid, dbStatus, waitingProgress, notify = false)
                } else {
                    repository.updateStatus(task.gid, "Paused", waitingProgress, notify = false)
                }
            } else {
                // Keep the "Waiting for..." status
                repository.updateStatus(task.gid, download.status ?: "Waiting", calculateProgress(task), notify = false)
            }
        }

        // Handle Completed/Stopped tasks to update DB
        try {
            for (task in stoppedTasks) {
                // Handle Magnet Link / Metadata transition
                if (!task.followedBy.isNullOrEmpty()) {
                    val download = getDownloadCached(task.gid)
                    if (download != null) {
                        val newGid = task.followedBy[0]
                        Log.d("DownloadWorker", "Magnet metadata downloaded. Transitioning GID: ${task.gid} -> $newGid")
                        
                        // Check if newGid is already tracked (e.g. from a duplicate add) which would cause PK collision
                        val existingCollision = getDownloadCached(newGid)
                        if (existingCollision != null) {
                             Log.d("DownloadWorker", "Collision detected for $newGid, deleting duplicate before transition.")
                             repository.deleteDownload(newGid)
                             downloadCache.remove(newGid)
                        }
                        
                        repository.updateGidByOldGid(task.gid, newGid)
                        downloadCache.remove(task.gid)
                        
                        // Immediately sync the clean title from the metadata
                        val cleanName = getAria2TaskName(task)?.replace("[METADATA]", "")?.trim()
                        if (!cleanName.isNullOrBlank()) repository.updateTitle(newGid, cleanName)
                        
                        // Preserve high progress (reseed) during pivot if it was a manual action
                        val recentlyEdited = isRecentlyEdited(download, MAGNET_PIVOT_GRACE_MS)
                        val initialProgress = if (recentlyEdited && download.progress >= 99f) 100f else 0f
                        repository.updateStatus(newGid, "Waiting", initialProgress, notify = false)

                        // --- NEW: Save Torrent Metadata to DB ---
                        try {
                            val infoHash = task.infoHash
                            if (!infoHash.isNullOrBlank()) {
                                Log.d("DownloadWorker", "Attempting to save metadata for $newGid (Hash: $infoHash)")
                                val dirPath = task.dir
                                val searchDirs = mutableListOf<File>()
                                if (!dirPath.isNullOrBlank()) searchDirs.add(File(dirPath))
                                
                                // Fallbacks for metadata search
                                searchDirs.add(File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Rabbit"))
                                context.getExternalFilesDir(null)?.let { searchDirs.add(it) }

                                var found = false
                                for (dir in searchDirs) {
                                    val torrentFile = File(dir, "${infoHash.lowercase()}.torrent")
                                    val altFile = File(dir, "${infoHash.uppercase()}.torrent")
                                    val finalFile = if (torrentFile.exists()) torrentFile else if (altFile.exists()) altFile else null

                                    if (finalFile != null) {
                                        val bytes = finalFile.readBytes()
                                        if (bytes.isNotEmpty()) {
                                            val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                                            repository.updateTorrentData(newGid, base64)
                                            Log.i("DownloadWorker", "Successfully saved torrent metadata to DB: ${finalFile.absolutePath} (${bytes.size} bytes)")
                                            found = true
                                            break
                                        }
                                    }
                                }
                                if (!found) {
                                    Log.w("DownloadWorker", "Could not find .torrent file for $infoHash in searched dirs: ${searchDirs.joinToString { it.absolutePath }}")
                                }
                            } else {
                                Log.w("DownloadWorker", "Metadata task $newGid has no infoHash - cannot save metadata")
                            }
                        } catch (e: Exception) {
                            Log.e("DownloadWorker", "Metadata save failed", e)
                        }
                    }
                    continue
                }

                // Try to update title one last time for stopped/error tasks
                val newTitle = getAria2TaskName(task)
                var existingDownload = getDownloadCached(task.gid)

                // New Task Discovery for stopped tasks (e.g. finished before we saw them)
                if (existingDownload == null) {
                    // Fix for Ghost Magnet Strings: Don't import metadata tasks that already spawned children.
                    // If we see a task here that is NOT in the DB, but HAS a child (followedBy), 
                    // it means the child transition was likely already handled (and maybe deleted), 
                    // or the metadata task is just lingering. We should ignore it and clean it up.
                    if (!task.followedBy.isNullOrEmpty()) {
                        Log.d("DownloadWorker", "Ignoring orphaned metadata task: ${task.gid} (Followed by ${task.followedBy[0]})")
                        try {
                            val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(rpcToken, task.gid))
                            Aria2Client.service.executeStringResult(removeResultReq)
                        } catch (_: Exception) {}
                        continue
                    }

                    existingDownload = handleOrphanedTask(task)
                    downloadCache[task.gid] = existingDownload
                }

                if (existingDownload == null) continue

                val isPlaceholder = existingDownload.title.isNullOrBlank() || isPlaceholderTitle(existingDownload.title)

                if (!newTitle.isNullOrBlank() && (isPlaceholder || existingDownload.title != newTitle)) {
                    repository.updateTitle(task.gid, newTitle)
                }

                // Ensure final sizes are persisted even for very fast downloads that skip active polling.
                val (stoppedTotalSize, stoppedCompletedSize) = calculateSelectedSizes(task)
                repository.updateFileSize(task.gid, formatSize(stoppedTotalSize))
                repository.updateDownloadedSize(task.gid, formatSize(stoppedCompletedSize))

                val status = when(task.status) {
                    "complete" -> "Completed"
                    "error" -> {
                        Log.e("DownloadWorker", "Task ${task.gid} error. Code: ${task.errorCode}, Msg: ${task.errorMessage}")
                        when (task.errorCode) {
                            "12" -> {
                                // InfoHash already registered - this is a duplicate or we lost track of the real GID.
                                val infoHash = task.infoHash ?: task.errorMessage?.let { msg ->
                                    // Fallback: try to extract from error message if possible
                                    if (msg.contains("InfoHash ")) {
                                        msg.substringAfter("InfoHash ").substringBefore(" ")
                                    } else null
                                }
                                
                                Log.w("DownloadWorker", "Duplicate task detected: ${task.gid} (InfoHash: $infoHash)")
                                
                                // 1. Search for a healthy version of this download in Aria 2
                                val fullStoppedReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.tellStopped", params = listOf(rpcToken, 0, 50))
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
                                    repository.updateStatus(
                                        task.gid,
                                        "Error",
                                        0f,
                                        speed = null,
                                        eta = "Already registered in engine",
                                        notify = false
                                    )
                                }
                                "Error"
                            }
                            "15" -> {
                                // Permission Denied / File already exists common on Android Scoped Storage
                                repository.updateStatus(
                                    task.gid,
                                    "Error",
                                    0f,
                                    speed = null,
                                    eta = "Permission Denied: File already exists or dir restricted.",
                                    notify = false
                                )
                                "Error"
                            }
                            "2", "1" -> {
                                // Retryable tracker/network timeout/connection failure.
                                // Do not hard-fail torrent; clear result and retry via waiting flow.
                                try {
                                    val removeResultReq = JsonRpcRequest(
                                        id = UUID.randomUUID().toString(),
                                        method = "aria2.removeDownloadResult",
                                        params = listOf(rpcToken, task.gid)
                                    )
                                    Aria2Client.service.executeStringResult(removeResultReq)
                                } catch (_: Exception) {}
                                repository.updateStatus(
                                    task.gid,
                                    "Waiting",
                                    calculateProgress(task),
                                    speed = null,
                                    eta = "Tracker/network timeout. Retrying...",
                                    notify = false
                                )
                                "Waiting"
                            }
                            "19" -> {
                                // DNS/host resolution failures are usually transient network issues.
                                // Keep task retryable instead of hard-failing.
                                try {
                                    val removeResultReq = JsonRpcRequest(
                                        id = UUID.randomUUID().toString(),
                                        method = "aria2.removeDownloadResult",
                                        params = listOf(rpcToken, task.gid)
                                    )
                                    Aria2Client.service.executeStringResult(removeResultReq)
                                } catch (_: Exception) {}
                                repository.updateStatus(
                                    task.gid,
                                    "Waiting",
                                    calculateProgress(task),
                                    speed = null,
                                    eta = "DNS/network issue. Retrying...",
                                    notify = false
                                )
                                "Waiting"
                            }
                            else -> "Error"
                        }
                    }
                    "removed" -> {
                        // Aria can temporarily move torrents to "removed" on tracker/network failures.
                        // Keep user-intended pauses as Paused; otherwise retry through Waiting state.
                        val wasManualAction = isRecentlyEdited(existingDownload)
                        val wasExplicitlyPaused = existingDownload.status == "Paused"
                        val wasAutoRunnable = existingDownload.status == "Downloading" ||
                                existingDownload.status == "Starting" ||
                                existingDownload.status == "Pending" ||
                                existingDownload.status?.startsWith("Waiting") == true

                        if (!wasManualAction && !wasExplicitlyPaused && wasAutoRunnable) {
                            repository.updateStatus(
                                task.gid,
                                "Waiting",
                                calculateProgress(task),
                                speed = null,
                                eta = "Connection lost. Retrying...",
                                notify = false
                            )
                            "Waiting"
                        } else {
                            "Paused"
                        }
                    } // Handle manual removals as paused; transient drops become waiting
                    else -> null
                }
                if (status != null && existingDownload.status != status && existingDownload.status != "Completed") {
                     val finalProgress = if (status == "Completed") 100f else calculateProgress(task)
                     repository.updateStatus(task.gid, status, finalProgress)
                     if (status == "Completed") {
                         val completedTitle = existingDownload.title ?: "A download"
                         lastCompletedTitleForNotification = completedTitle
                         notificationHelper.showCompleted(completedTitle)
                     }
                }
            }
        } catch (_: Exception) {}

        // --- YoutubeDL STATS ---
        val youtubeDLActive = repository.getDownloadsByStatusSync(listOf("Downloading", "Starting"))
            .filter { it.engine == "yt-dlp" }

        // --- NOTIFICATION ---
        val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
        val ip = getLocalIpAddress()
        // Filter tasks to only include those tracked in our database to avoid "ghost" notifications of deleted tasks.
        // Cache lookups to avoid repeated DB calls for the same GID in this notification cycle.
        val activeTitlesByGid = HashMap<String, String?>()
        val trackedActiveAria2 = activeTasks.filter { task ->
            val download = downloadCache[task.gid] ?: run {
                val d = repository.getDownloadByGid(task.gid)
                downloadCache[task.gid] = d
                d
            }
            if (download != null) {
                activeTitlesByGid[task.gid] = download.title
                true
            } else {
                false
            }
        }
        val currentActiveCount = trackedActiveAria2.size + youtubeDLActive.size
        val queuedDownloads = repository.getDownloadsByStatusSync(QUEUED_STATUSES)
        val queuedOrWaitingCount = queuedDownloads.size
        
        if (currentActiveCount > 0) {
            val aria2Speed = trackedActiveAria2.sumOf { parseAriaLong(it.downloadSpeed) }
            val lines = mutableListOf<String>()
            trackedActiveAria2.forEach { task ->
                val name = activeTitlesByGid[task.gid] ?: task.gid
                lines.add("$name: ${String.format(Locale.US, "%.1f", calculateProgress(task))}% • ${formatSpeed(parseAriaLong(task.downloadSpeed))}")
            }
            youtubeDLActive.forEach { download ->
                lines.add("${download.title ?: "Video"}: ${String.format(Locale.US, "%.1f", download.progress)}% • ${download.downloadSpeed ?: "Starting"}")
            }

            val totalProgress = (trackedActiveAria2.map { calculateProgress(it) } + youtubeDLActive.map { it.progress }).average().toFloat()
            val mainTitle = if (currentActiveCount == 1) {
                trackedActiveAria2.firstOrNull()?.let { activeTitlesByGid[it.gid] } ?: youtubeDLActive.firstOrNull()?.title ?: "Downloading..."
            } else {
                "$currentActiveCount downloads"
            }

            val currentIdText = "$mainTitle-$totalProgress-$aria2Speed-${lines.size}"
            if (lastNotificationType != "progress" || lastActiveCount != currentActiveCount || lastNotificationProgressId != currentIdText) {
                setForeground(notificationHelper.getForegroundInfo(
                    filename = mainTitle,
                    progress = totalProgress,
                    speed = if (aria2Speed > 0) formatSpeed(aria2Speed) else null,
                    activeCount = currentActiveCount,
                    lines = lines
                ))
            }
            
            // Show remote as secondary regular notification if enabled
            if (remoteEnabled) {
                notificationHelper.showRemoteAccessNotification(ip, rawToken)
            } else {
                notificationHelper.cancelRemoteAccessNotification()
            }
            
            lastNotificationType = "progress"
            lastActiveCount = currentActiveCount
            lastNotificationProgressId = currentIdText
        } else if (queuedOrWaitingCount > 0) {
            val waitingReason = resolveWaitingReason(queuedDownloads)
            val waitingTitle = if (queuedOrWaitingCount == 1) {
                queuedDownloads.firstOrNull()?.title ?: "1 download queued"
            } else {
                "$queuedOrWaitingCount downloads queued"
            }
            val waitingNotificationId = "$waitingTitle-$waitingReason-$queuedOrWaitingCount"

            if (lastNotificationType != "waiting" || lastNotificationProgressId != waitingNotificationId) {
                setForeground(
                    notificationHelper.getWaitingForegroundInfo(
                        title = waitingTitle,
                        reason = waitingReason
                    )
                )
            }

            if (remoteEnabled) {
                notificationHelper.showRemoteAccessNotification(ip, rawToken)
            } else {
                notificationHelper.cancelRemoteAccessNotification()
            }

            lastNotificationType = "waiting"
            lastActiveCount = 0
            lastNotificationProgressId = waitingNotificationId
        } else if (remoteEnabled) {
            if (lastNotificationType != "remote" || lastNotificationIp != ip) {
                setForeground(notificationHelper.getRemoteAccessForegroundInfo(ip, rawToken))
                notificationHelper.cancelProgress()
            }
            
            lastNotificationType = "remote"
            lastNotificationIp = ip
        } else {
            if (lastNotificationType != null) {
                // Surface a terminal 100% state only for real completion, not for queued/waiting transitions.
                val shouldShowTerminalComplete =
                    lastNotificationType == "progress" &&
                    !remoteEnabled &&
                    !lastCompletedTitleForNotification.isNullOrBlank() &&
                    queuedOrWaitingCount == 0

                if (shouldShowTerminalComplete) {
                    val terminalTitle = lastCompletedTitleForNotification ?: "Download Complete"
                    setForeground(
                        notificationHelper.getForegroundInfo(
                            filename = terminalTitle,
                            progress = 100f,
                            speed = null,
                            activeCount = 0
                        )
                    )
                    delay(600)
                }
                notificationHelper.cancelProgress()
                notificationHelper.cancelRemoteAccessNotification()
                lastNotificationType = null
                lastNotificationProgressId = null
                lastCompletedTitleForNotification = null
            }
        }
    }

    private suspend fun handleOrphanedTask(task: Aria2Task): Download? {
        val rpcToken = repository.getRpcToken()
        val token = "token:$rpcToken"

        // Check if this task was recently deleted manually in the App
        if (DownloadRepository.isRecentlyDeleted(task.gid)) {
            orphanTorrentFirstSeen.remove(task.gid)
            Log.w("DownloadWorker", "COOLDOWN: Task ${task.gid} was recently deleted. Forcing removal from engine.")
            try {
                // Force Remove & Clear Result
                val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, task.gid))
                Aria2Client.service.executeStringResult(removeReq)
                val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, task.gid))
                Aria2Client.service.executeStringResult(removeResultReq)
            } catch (_: Exception) {}
            return null
        }

        // If Remote Access is enabled, assume unknown tasks are new additions from the Web UI
        val remoteEnabled = repository.getSetting("remote_enabled", "false")?.toBoolean() ?: false
        if (remoteEnabled) {
            orphanTorrentFirstSeen.remove(task.gid)
            Log.d("DownloadWorker", "DISCOVERY: Detected new remote task ${task.gid}. Importing...")
            val url = task.files?.firstOrNull()?.uris?.firstOrNull()?.uri 
                      ?: task.bittorrent?.info?.name 
                      ?: "Remote Download"
            
            val newDownload = Download(
                gid = task.gid,
                url = url,
                title = getAria2TaskName(task) ?: "Remote Download",
                engine = "aria2",
                status = "Waiting",
                source = "Remote",
                timestamp = System.currentTimeMillis()
            )
            
            repository.insertDownload(newDownload)
            return repository.getDownloadByGid(task.gid)
        }

        // If Remote Access is OFF, then an unknown task is likely a "zombie" from a deleted download
        // BUT: Check if it's a discovery task from the Add Download screen
        val isMetadataDiscovery = task.bittorrent != null && task.bittorrent.info == null
        if (isMetadataDiscovery) {
             Log.d("DownloadWorker", "Ignoring orphaned task ${task.gid} as it appears to be a metadata discovery task.")
             return null
        }

        // Grace window for unknown torrent tasks to avoid racing against AddDownload metadata flow.
        if (task.bittorrent != null) {
            val now = System.currentTimeMillis()
            val firstSeen = orphanTorrentFirstSeen.putIfAbsent(task.gid, now) ?: now
            val age = now - firstSeen
            if (age < ORPHAN_TORRENT_GRACE_MS) {
                Log.d(
                    "DownloadWorker",
                    "Deferring orphan cleanup for torrent task ${task.gid} during grace window (${age}ms/${ORPHAN_TORRENT_GRACE_MS}ms)."
                )
                return null
            }
            orphanTorrentFirstSeen.remove(task.gid)
        }

        Log.w("DownloadWorker", "ORPHAN DETECTED: Task ${task.gid} is not in DB and Remote Access is OFF. Removing...")
        
        try {
            // 1. Force Remove/Stop
            val removeReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.remove", params = listOf(token, task.gid))
            Aria2Client.service.executeStringResult(removeReq)
            
            // 2. Clear Result from memory
            val removeResultReq = JsonRpcRequest(id = UUID.randomUUID().toString(), method = "aria2.removeDownloadResult", params = listOf(token, task.gid))
            Aria2Client.service.executeStringResult(removeResultReq)
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to remove orphaned task ${task.gid}", e)
        }
        
        return null
    }

    private fun maybeLogTrackerDebugSnapshot(
        activeTasks: List<Aria2Task>,
        waitingTasks: List<Aria2Task>,
        stoppedTasks: List<Aria2Task>
    ) {
        if (!cachedDebugMode) return
        val now = System.currentTimeMillis()
        if ((now - lastTrackerDebugLogAt) < 10_000L) return
        lastTrackerDebugLogAt = now

        val tracked = (activeTasks + waitingTasks + stoppedTasks)
            .filter { it.bittorrent != null || !it.infoHash.isNullOrBlank() }

        tracked.forEach { task ->
            val trackers = task.bittorrent?.announceList.orEmpty().flatten().filter { it.isNotBlank() }.distinct()
            val trackerPreview = trackers.take(4).joinToString(", ")
            Log.d(
                "DownloadWorker",
                "TRACKER_DEBUG gid=${task.gid} status=${task.status} infoHash=${task.infoHash ?: "-"} " +
                    "conn=${task.connections ?: "0"} seeders=${task.numSeeders ?: "0"} " +
                    "dl=${task.downloadSpeed}B/s trackers=${trackers.size} " +
                    "preview=[$trackerPreview] errCode=${task.errorCode ?: "-"} errMsg=${task.errorMessage ?: "-"}"
            )
        }
    }

    private fun isRecentlyEdited(download: Download, windowMs: Long = LOCAL_ACTION_GRACE_MS): Boolean {
        return (System.currentTimeMillis() - download.lastManualAction) < windowMs
    }

    private fun isPlaceholderTitle(title: String?): Boolean {
        if (title.isNullOrBlank()) return true
        return TITLE_PLACEHOLDERS.contains(title)
    }

    private fun calculateSelectedSizes(task: Aria2Task): Pair<Long, Long> {
        val files = task.files.orEmpty()
        if (files.isEmpty()) {
            return Pair(parseAriaLong(task.totalLength), parseAriaLong(task.completedLength))
        }

        val selectedFiles = files.filter { it.selected == "true" }
        if (selectedFiles.isEmpty()) {
            return Pair(parseAriaLong(task.totalLength), parseAriaLong(task.completedLength))
        }

        var total = 0L
        var completed = 0L
        selectedFiles.forEach { file ->
            total += file.length.toLongOrNull() ?: 0L
            completed += file.completedLength.toLongOrNull() ?: 0L
        }
        return Pair(total, completed)
    }

    private fun resolveWaitingReason(queuedDownloads: List<Download>): String {
        return when {
            queuedDownloads.any { it.status == "Waiting for Wi-Fi" } -> "Waiting for network (Wi-Fi required)"
            queuedDownloads.any { it.status == "Waiting" } -> "Waiting for network"
            queuedDownloads.any { it.status == "Waiting (Low Battery)" } -> "Waiting for battery level"
            queuedDownloads.any { it.status == "Waiting (Scheduled)" } -> "Waiting for scheduled start time"
            else -> "Queued and waiting to start"
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
            // Priority: Wi-Fi (wlan) > Ethernet (eth) > Other Mobile/LTE (rmnet/p2p)
            val sortedIntfs = interfaces.sortedBy { intf ->
                when {
                    intf.name.contains("wlan", ignoreCase = true) -> 0
                    intf.name.contains("eth", ignoreCase = true) -> 1
                    else -> 2
                }
            }

            for (intf in sortedIntfs) {
                if (!intf.isUp || intf.isLoopback) continue
                val addresses = intf.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Failed to detect IP", e)
        }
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

    private fun calculateEta(task: Aria2Task): String {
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

    private fun calculateProgress(task: Aria2Task): Float {
        if (task.status == "complete") return 100f
        
        return try {
            // For torrents with file selection, we need to calculate based on SELECTED files only
            if (!task.files.isNullOrEmpty()) {
                val selectedFiles = task.files.filter { it.selected == "true" }
                
                if (selectedFiles.isEmpty()) {
                    // No files selected - shouldn't happen but handle gracefully
                    return 0f
                }
                
                var totalSelected = 0L
                var completedSelected = 0L
                
                selectedFiles.forEach { file ->
                    totalSelected += file.length.toLongOrNull() ?: 0L
                    completedSelected += file.completedLength.toLongOrNull() ?: 0L
                }
                
                if (totalSelected > 0) {
                    ((completedSelected.toDouble() / totalSelected.toDouble()) * 100).toFloat()
                } else {
                    0f
                }
            } else {
                // Single file download - use task totals
                val completed = task.completedLength.toDouble()
                val total = task.totalLength.toDouble()
                if (total > 0) {
                    ((completed / total) * 100).toFloat()
                } else 0f
            }
        } catch (e: Exception) { 
            Log.e("DownloadWorker", "Error calculating progress", e)
            0f 
        }
    }

    private fun getAria2TaskName(task: Aria2Task): String? {
        // 1. Torrent Name
        val torrentName = task.bittorrent?.info?.name?.replace("[METADATA]", "")?.trim()
        if (!torrentName.isNullOrBlank()) {
            // Ignore hex hashes as names
            if (!torrentName.matches(Regex("^[a-fA-F0-9]{40}$"))) {
                return torrentName
            }
        }
        
        // 2. Filename from first file
        task.files?.firstOrNull()?.let { file ->
            if (file.path.isNotBlank()) {
                val f = File(file.path)
                val fileName = f.name.replace("[METADATA]", "").trim()
                if (fileName.isNotBlank()) return fileName
            }
        }
        
        // 3. Fallback for metadata stage
        if (task.bittorrent != null) return "Magnet Metadata"

        return null
    }

    private fun parseAriaLong(value: String?): Long {
        return value?.toLongOrNull() ?: 0L
    }

    private fun encodeYtDlpPhaseEta(phase: String?, eta: String?): String {
        val finalEta = if (eta.isNullOrBlank()) "--" else eta
        val normalized = when (phase?.lowercase()) {
            "video", "audio", "merging", "merged" -> phase.lowercase()
            else -> "video"
        }
        return "[ytphase:$normalized]$finalEta"
    }

    // yt-dlp -r and external downloader limit are passed as "...K", so the value here must be KB/s.
    private fun getYtDlpSpeedLimitK(globalLimitK: String, perDownloadBytes: Long): String {
        if (perDownloadBytes > 0L) {
            return (perDownloadBytes / 1024L).coerceAtLeast(1L).toString()
        }
        return globalLimitK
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
