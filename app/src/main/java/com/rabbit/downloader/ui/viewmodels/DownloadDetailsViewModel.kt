package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.YoutubeDLManager
import com.rabbit.downloader.VideoMetadata
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.Aria2File
import com.rabbit.downloader.network.model.Aria2Uri
import com.rabbit.downloader.network.model.JsonRpcParams
import com.rabbit.downloader.network.model.JsonRpcRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DownloadDetailsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository
    private val youtubeDLManager: YoutubeDLManager

    private val _download = MutableStateFlow<Download?>(null)
    val download: StateFlow<Download?> = _download.asStateFlow()

    private val _metadata = MutableStateFlow<VideoMetadata?>(null)
    val metadata: StateFlow<VideoMetadata?> = _metadata.asStateFlow()

    private val _aria2Task = MutableStateFlow<Aria2Task?>(null)
    val aria2Task: StateFlow<Aria2Task?> = _aria2Task.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _hideQualityPreview = MutableStateFlow(false)
    val hideQualityPreview: StateFlow<Boolean> = _hideQualityPreview.asStateFlow()

    private val _hapticEnabled = MutableStateFlow(true)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()

    private val _useAria2ForYtdlp = MutableStateFlow(true)
    val useAria2ForYtdlp: StateFlow<Boolean> = _useAria2ForYtdlp.asStateFlow()
    private val _taskPriority = MutableStateFlow("Normal")
    val taskPriority: StateFlow<String> = _taskPriority.asStateFlow()
    private val _retryBackoffMinutes = MutableStateFlow("3,5,10")
    val retryBackoffMinutes: StateFlow<String> = _retryBackoffMinutes.asStateFlow()
    private val _retryMaxAttempts = MutableStateFlow("3")
    val retryMaxAttempts: StateFlow<String> = _retryMaxAttempts.asStateFlow()
    private val _hasCustomRetryPolicy = MutableStateFlow(false)
    val hasCustomRetryPolicy: StateFlow<Boolean> = _hasCustomRetryPolicy.asStateFlow()
    private val _trackerList = MutableStateFlow<List<String>>(emptyList())
    val trackerList: StateFlow<List<String>> = _trackerList.asStateFlow()
    private val _fallbackFiles = MutableStateFlow<List<Aria2File>>(emptyList())
    private var observeDownloadJob: Job? = null

    // Staged UI state for file selections: gid_fileIndex -> isSelected
    private val stagedSelections = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    
    private val _stagedDownloadSpeed = MutableStateFlow<Long?>(null)
    private val _stagedUploadSpeed = MutableStateFlow<Long?>(null)

    val hasStagedChanges = combine(stagedSelections, _stagedDownloadSpeed, _stagedUploadSpeed) { staged, dl, ul ->
        staged.isNotEmpty() || dl != null || ul != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        youtubeDLManager = YoutubeDLManager(application)
        
        viewModelScope.launch {
            _hideQualityPreview.value = repository.getSetting("hide_quality_preview", "false").toBoolean()
            _hapticEnabled.value = repository.getSetting("haptic_enabled", "true").toBoolean()
            _useAria2ForYtdlp.value = repository.getSetting("use_aria2_for_ytdlp", "true").toBoolean()
        }
    }

    fun loadDownload(id: Int) {
        observeDownloadJob?.cancel()

        viewModelScope.launch {
            _isLoading.value = true
            
            // Proactively ensure the engine is running whenever we view details
            repository.enqueueDownloadWork()
            
            val d = repository.getDownloadById(id)
            _download.value = d
            
            if (d != null) {
                if (d.engine == "aria2") {
                    loadFallbackFilesFromStorage(d)
                } else {
                    _trackerList.value = emptyList()
                }
                _taskPriority.value = repository.getTaskPriority(d.id)
                _retryBackoffMinutes.value =
                    repository.getDownloadRetryBackoffMinutes(d.id)
                        ?: (repository.getSetting("retry_backoff_minutes", "3,5,10") ?: "3,5,10")
                _retryMaxAttempts.value =
                    (repository.getDownloadRetryMaxAttempts(d.id)?.toString())
                        ?: (repository.getSetting("retry_max_attempts", "3") ?: "3")
                _hasCustomRetryPolicy.value = repository.hasDownloadRetryPolicyOverride(d.id)
                if (d.engine == "yt-dlp") {
                    launch { fetchVideoMetadata(d) }
                } else if (d.engine == "aria2") {
                    val gid = d.gid
                    if (gid != null) {
                        launch { fetchAria2Details(gid) }
                    }
                }
            }
            _isLoading.value = false
        }

        // Start observing this specific download for updates in a separate coroutine
        // This ensures progress updates (from repository) are never blocked by metadata fetching
        observeDownloadJob = viewModelScope.launch {
            repository.allDownloads
                .map { list -> list.find { it.id == id } }
                .distinctUntilChanged()
                .collect { updated ->
                    if (updated != null) {
                        val oldGid = _download.value?.gid
                        _download.value = updated
                        if (updated.engine == "aria2" && isTerminalKeepDataStatus(updated.status)) {
                            loadFallbackFilesFromStorage(updated)
                        }

                        if (updated.gid != null && updated.engine == "aria2") {
                            // For aria2, we also poll for individual file progress
                            if (updated.gid != oldGid || updated.status == "Downloading" || updated.status == "Starting") {
                                fetchAria2Details(updated.gid)
                            }
                        }
                    }
                }
        }
        
        viewModelScope.launch {
            _hideQualityPreview.value = repository.getSetting("hide_quality_preview", "false").toBoolean()
            _hapticEnabled.value = repository.getSetting("haptic_enabled", "true").toBoolean()
        }
    }

    private suspend fun fetchVideoMetadata(d: Download) {
        val meta = youtubeDLManager.getMetadata(d.url)
        if (meta != null) {
            _metadata.value = meta
            
            val durationStr = meta.duration?.let { 
                val h = it / 3600
                val m = (it % 3600) / 60
                val s = it % 60
                if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%d:%02d", m, s)
            }
            
            repository.updateMetadata(
                d.gid ?: "", 
                meta.thumbnail, 
                durationStr, 
                meta.formats.firstOrNull { it.formatId == d.format }?.resolution
            )
            
            if (d.title?.contains("Pending") == true || d.title?.isBlank() == true) {
                repository.updateTitle(d.gid ?: "", meta.title ?: d.title)
            }
            
            _download.value = repository.getDownloadByGid(d.gid ?: "")
        } else {
            _errorMessage.value = "Failed to fetch video metadata"
        }
    }

    private suspend fun fetchAria2Details(gid: String) {
        if (gid.startsWith("youtubedl_")) {
            _errorMessage.value = "Invalid configuration: ID mismatch"
            return
        }
    
        try {
            val token = "token:${repository.getRpcToken()}"
            val request = JsonRpcRequest(
                id = UUID.randomUUID().toString(),
                method = "aria2.tellStatus",
                params = JsonRpcParams.tokenWith(token, gid)
            )
            val response = Aria2Client.service.tellStatus(request)
            if (response.isSuccessful) {
                val task = response.body()?.result
                _errorMessage.value = null
                
                // Clear persistent staged selections that have been confirmed/synced by the engine
                if (task?.files != null) {
                    val currentStaged = stagedSelections.value.toMutableMap()
                    var changed = false
                    task.files.forEach { file ->
                        val key = "${gid}_${file.index}"
                        if (currentStaged[key] == (file.selected == "true")) {
                            currentStaged.remove(key)
                            changed = true
                        }
                    }
                    if (changed) {
                        stagedSelections.value = currentStaged
                    }
                }
                
                
                _aria2Task.value = task
                _trackerList.value = task?.bittorrent?.announceList
                    .orEmpty()
                    .flatten()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                if (!task?.files.isNullOrEmpty()) {
                    _fallbackFiles.value = emptyList()
                }
                
                // SYNC FIX: Update local download object with FRESH progress from this live task
                // This prevents the "Main Bar vs Content List" mismatch caused by DB lag.
                if (task != null) {
                    val currentDl = _download.value
                    if (currentDl != null) {
                         try {
                            // Calculate progress based on SELECTED files for torrents
                            val freshProgress = if (!task.files.isNullOrEmpty()) {
                                val selectedFiles = task.files.filter { it.selected == "true" }
                                if (selectedFiles.isEmpty()) {
                                    0f
                                } else {
                                    var totalSelected = 0L
                                    var completedSelected = 0L
                                    selectedFiles.forEach { file ->
                                        totalSelected += file.length.toLongOrNull() ?: 0L
                                        completedSelected += file.completedLength.toLongOrNull() ?: 0L
                                    }
                                    if (totalSelected > 0) {
                                        ((completedSelected.toDouble() / totalSelected.toDouble()) * 100).toFloat()
                                    } else 0f
                                }
                            } else {
                                // Single file - use task totals
                                val total = task.totalLength.toDouble()
                                val completed = task.completedLength.toDouble()
                                if (total > 0) ((completed / total) * 100).toFloat() else 0f
                            }
                            
                            // Only update if significantly different to avoid jitter
                            if (java.lang.Math.abs(freshProgress - currentDl.progress) > 0.1) {
                                _download.value = currentDl.copy(
                                    progress = freshProgress,
                                    downloadedSize = formatBytes(task.completedLength.toLong())
                                )
                            }
                         } catch (e: Exception) {
                             Log.e("DetailsVM", "Error syncing live progress", e)
                         }
                    }
                }


            } else {
                Log.e("DetailsVM", "Failed to fetch aria2 status: ${response.code()} for GID: $gid")
                val current = _download.value
                val hasFallback = current != null &&
                    current.engine == "aria2" &&
                    isTerminalKeepDataStatus(current.status) &&
                    loadFallbackFilesFromStorage(current)
                if (response.code() == 400) {
                     // 400 often means GID is unknown to current session.
                     _errorMessage.value = if (hasFallback) null else "Syncing with engine... This may take a moment."
                     
                     // Trigger worker to perform recovery (re-add download if missing)
                     repository.enqueueDownloadWork()
                } else {
                    _errorMessage.value = if (hasFallback) null else "Engine error (${response.code()}). Please try again."
                }
                response.errorBody()?.close()
            }
        } catch (e: Exception) {
            Log.e("DetailsVM", "Error fetching aria2 status", e)
            val current = _download.value
            val hasFallback = current != null &&
                current.engine == "aria2" &&
                isTerminalKeepDataStatus(current.status) &&
                loadFallbackFilesFromStorage(current)
            _errorMessage.value = if (hasFallback) null else "Connecting to download engine..."
            // Auto-trigger engine start if we hit a connection error
            repository.enqueueDownloadWork()
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0.0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (kotlin.math.log10(bytes.toDouble()) / kotlin.math.log10(1024.0)).toInt()
        val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
        return String.format(java.util.Locale.US, "%.2f %s", value, units[digitGroups])
    }

    // Export a derived files list that accounts for staged selections
    val files: StateFlow<List<com.rabbit.downloader.network.model.Aria2File>> = 
        combine(_aria2Task, _fallbackFiles, stagedSelections) { task, fallbackFiles, staged ->
            val taskFiles = task?.files
            val actualFiles = if (!taskFiles.isNullOrEmpty()) taskFiles else fallbackFiles
            if (staged.isEmpty()) return@combine actualFiles
            if (task == null || taskFiles.isNullOrEmpty()) return@combine actualFiles
            
            actualFiles.map { file ->
                val stagedState = staged["${task.gid}_${file.index}"]
                if (stagedState != null) {
                    file.copy(selected = if (stagedState) "true" else "false")
                } else {
                    file
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun isTerminalKeepDataStatus(status: String?): Boolean {
        return status == "Completed" || status == "Seeding"
    }

    private suspend fun loadFallbackFilesFromStorage(download: Download): Boolean {
        val list = withContext(Dispatchers.IO) {
            val rootPath = download.filePath ?: return@withContext emptyList()
            val root = File(rootPath)
            if (!root.exists()) return@withContext emptyList()

            if (root.isFile) {
                listOf(
                    Aria2File(
                        index = "1",
                        path = root.absolutePath,
                        length = root.length().toString(),
                        completedLength = root.length().toString(),
                        selected = "true",
                        uris = emptyList<Aria2Uri>()
                    )
                )
            } else {
                root.walkTopDown()
                    .filter { it.isFile }
                    .filterNot {
                        val n = it.name.lowercase()
                        n.endsWith(".aria2") || n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".temp")
                    }
                    .sortedBy { it.absolutePath.lowercase() }
                    .mapIndexed { idx, file ->
                        val size = file.length().coerceAtLeast(0L)
                        Aria2File(
                            index = (idx + 1).toString(),
                            path = file.absolutePath,
                            length = size.toString(),
                            completedLength = size.toString(),
                            selected = "true",
                            uris = emptyList<Aria2Uri>()
                        )
                    }
                    .toList()
            }
        }

        _fallbackFiles.value = list
        return list.isNotEmpty()
    }

    val stagedDownloadSpeed: StateFlow<Long?> = _stagedDownloadSpeed.asStateFlow()
    val stagedUploadSpeed: StateFlow<Long?> = _stagedUploadSpeed.asStateFlow()

    fun setStagedDownloadSpeed(speed: Long) {
        val current = _download.value?.maxDownloadSpeed ?: 0L
        _stagedDownloadSpeed.value = if (speed == current) null else speed
    }

    fun setStagedUploadSpeed(speed: Long) {
        val current = _download.value?.maxUploadSpeed ?: 0L
        _stagedUploadSpeed.value = if (speed == current) null else speed
    }

    fun updateFormatSelection(gid: String, formatId: String, quality: String) {
        viewModelScope.launch {
            repository.updateFormatSelection(gid, formatId, quality)
            _download.value = repository.getDownloadByGid(gid)
        }
    }

    fun startDownload(gid: String) {
        viewModelScope.launch {
            // Set to Pending so Worker picks it up
            repository.updateStatus(gid, "Pending", 0f, timestamp = System.currentTimeMillis())
            repository.enqueueDownloadWork()
            _download.value = repository.getDownloadByGid(gid)
        }
    }
    
    fun startDownloadWithFormat(formatId: String, gid: String) {
        viewModelScope.launch {
            repository.updateFormatSelection(gid, formatId, formatId)
            repository.updateStatus(gid, "Pending", 0f, timestamp = System.currentTimeMillis())
            repository.enqueueDownloadWork()
            _download.value = repository.getDownloadByGid(gid)
        }
    }

    fun togglePauseResume(gid: String) {
        viewModelScope.launch {
            val d = repository.getDownloadByGid(gid) ?: return@launch
            val isPaused = d.status == "Paused" || d.status == "Error" || d.status == "Removed"
            
            // If resuming, set to Pending so worker picks it up efficiently with rules
            // If pausing, set to Paused directly
            // If seeding and user hits pause, it becomes Paused
            val newStatus = if (isPaused) "Pending" else "Paused" 
            
            repository.updateStatus(gid, newStatus, timestamp = System.currentTimeMillis())
            
            if (isPaused) {
                repository.enqueueDownloadWork()
            }
            
            _download.value = repository.getDownloadByGid(gid)
        }
    }

    fun reseed(gid: String) {
        viewModelScope.launch {
            _isLoading.value = true
            repository.restartCompletedTorrent(gid, "")
            _download.value = repository.getDownloadByGid(gid)
            _isLoading.value = false
        }
    }

    fun toggleFileSelection(gid: String, fileIndex: String, isSelected: Boolean) {
        val currentTask = _aria2Task.value ?: return
        
        // Update Staged UI locally - NO ENGINE ACTIONS UNTIL APPLY
        val key = "${gid}_${fileIndex}"
        val newStaged = stagedSelections.value.toMutableMap()
        
        // If the toggled state matches the current engine state, remove from staged
        val engineSelected = currentTask.files?.find { it.index == fileIndex }?.selected == "true"
        if (isSelected == engineSelected) {
            newStaged.remove(key)
        } else {
            newStaged[key] = isSelected
        }
        
        stagedSelections.value = newStaged
    }

    fun updateTaskPriority(priority: String) {
        val current = _download.value ?: return
        viewModelScope.launch {
            repository.setTaskPriority(current.id, priority)
            _taskPriority.value = priority
        }
    }

    fun updateRetryBackoffMinutes(value: String) {
        _retryBackoffMinutes.value = value
    }

    fun updateRetryMaxAttempts(value: String) {
        _retryMaxAttempts.value = value
    }

    fun saveRetryPolicy() {
        val current = _download.value ?: return
        viewModelScope.launch {
            val backoff = _retryBackoffMinutes.value.trim().ifBlank { null }
            val attempts = _retryMaxAttempts.value.trim().toIntOrNull()
            repository.setDownloadRetryPolicy(current.id, backoff, attempts)
            _hasCustomRetryPolicy.value = repository.hasDownloadRetryPolicyOverride(current.id)
            repository.enqueueDownloadWork()
        }
    }

    fun addTracker(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isBlank()) return
        _trackerList.value = (_trackerList.value + url).distinct()
    }

    fun removeTracker(url: String) {
        _trackerList.value = _trackerList.value.filterNot { it == url }
    }

    fun applyTrackers() {
        val gid = _download.value?.gid ?: return
        viewModelScope.launch {
            try {
                val token = "token:${repository.getRpcToken()}"
                val trackerCsv = _trackerList.value.joinToString(",")
                val req = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.changeOption",
                    params = JsonRpcParams.tokenWith(token, gid, mapOf("bt-tracker" to trackerCsv))
                )
                val resp = Aria2Client.service.changeOption(req)
                if (resp.isSuccessful) {
                    fetchAria2Details(gid)
                } else {
                    _errorMessage.value = "Failed to update trackers (${resp.code()})"
                    resp.errorBody()?.close()
                }
            } catch (e: Exception) {
                Log.e("DetailsVM", "Failed to apply trackers", e)
                _errorMessage.value = "Failed to update trackers"
            }
        }
    }

    fun reannounceTrackers() {
        val gid = _download.value?.gid ?: return
        viewModelScope.launch {
            try {
                val token = "token:${repository.getRpcToken()}"
                val trackerCsv = _trackerList.value.joinToString(",")
                val optionReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.changeOption",
                    params = JsonRpcParams.tokenWith(token, gid, mapOf("bt-tracker" to trackerCsv))
                )
                Aria2Client.service.changeOption(optionReq)
                val pauseReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.pause",
                    params = JsonRpcParams.tokenWith(token, gid)
                )
                Aria2Client.service.executeStringResult(pauseReq)
                val unpauseReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.unpause",
                    params = JsonRpcParams.tokenWith(token, gid)
                )
                Aria2Client.service.executeStringResult(unpauseReq)
                fetchAria2Details(gid)
            } catch (e: Exception) {
                Log.e("DetailsVM", "Failed to reannounce trackers", e)
                _errorMessage.value = "Failed to reannounce trackers"
            }
        }
    }
    fun selectAllTorrentFiles(gid: String) {
        val currentTask = _aria2Task.value ?: return
        val currentFiles = currentTask.files ?: return
        val newStaged = stagedSelections.value.toMutableMap()

        currentFiles.forEach { file ->
            val key = "${gid}_${file.index}"
            val engineSelected = file.selected == "true"
            if (engineSelected) {
                newStaged.remove(key)
            } else {
                newStaged[key] = true
            }
        }

        stagedSelections.value = newStaged
    }

    fun clearAllTorrentFiles(gid: String) {
        val currentTask = _aria2Task.value ?: return
        val currentFiles = currentTask.files ?: return
        val newStaged = stagedSelections.value.toMutableMap()

        currentFiles.forEach { file ->
            val key = "${gid}_${file.index}"
            val engineSelected = file.selected == "true"
            if (!engineSelected) {
                newStaged.remove(key)
            } else {
                newStaged[key] = false
            }
        }

        stagedSelections.value = newStaged
    }

    fun applyChanges() {
        val download = _download.value ?: return
        val gid = download.gid ?: return
        val staged = stagedSelections.value

        viewModelScope.launch {
            try {
                // 1. Handle File Selections (Aria2 only)
                if (staged.isNotEmpty()) {
                    val currentTask = _aria2Task.value
                    if (currentTask != null) {
                        val currentFiles = currentTask.files ?: emptyList()
                        val selectedIndices = currentFiles.map { file ->
                            staged["${gid}_${file.index}"] ?: (file.selected == "true")
                        }.mapIndexed { index, isSelected ->
                            if (isSelected) currentFiles[index].index else null
                        }.filterNotNull()

                        if (selectedIndices.isEmpty()) {
                            android.widget.Toast.makeText(getApplication(), "At least one file must be selected", android.widget.Toast.LENGTH_SHORT).show()
                            return@launch
                        }

                        val newSelectionString = selectedIndices.joinToString(",")
                        val currentStatus = download.status
                        if (currentStatus == "Completed") {
                            Log.d("DetailsVM", "Applying changes to completed torrent. Restarting...")
                            repository.restartCompletedTorrent(gid, newSelectionString)
                        } else {
                            val token = "token:${repository.getRpcToken()}"
                            val request = JsonRpcRequest(
                                id = UUID.randomUUID().toString(),
                                method = "aria2.changeOption",
                                params = JsonRpcParams.tokenWith(token, gid, mapOf("select-file" to newSelectionString))
                            )
                            val response = Aria2Client.service.changeOption(request)
                            if (response.isSuccessful) {
                                fetchAria2Details(gid)
                            } else {
                                Log.e("DetailsVM", "Aria2 changeOption failed: ${response.code()}")
                                android.widget.Toast.makeText(getApplication(), "Failed to apply changes", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                
                // 2. Handle Speed Limits (Both engines)
                if (_stagedDownloadSpeed.value != null || _stagedUploadSpeed.value != null) {
                    val finalDl = _stagedDownloadSpeed.value ?: download.maxDownloadSpeed
                    val finalUl = _stagedUploadSpeed.value ?: download.maxUploadSpeed
                    repository.updateSpeedLimits(gid, finalDl, finalUl)
                }

                // 3. Cleanup and Refresh
                stagedSelections.value = emptyMap()
                _stagedDownloadSpeed.value = null
                _stagedUploadSpeed.value = null
                
                // Refresh local download state to reflect DB updates
                _download.value = repository.getDownloadByGid(gid)
            } catch (e: Exception) {
                Log.e("DetailsVM", "Error applying changes", e)
                android.widget.Toast.makeText(getApplication(), "Error: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun discardChanges() {
        stagedSelections.value = emptyMap()
        _stagedDownloadSpeed.value = null
        _stagedUploadSpeed.value = null
    }

    fun toggleSequential(gid: String, enabled: Boolean) {
        viewModelScope.launch {
            try {
                // 1. Update DB immediately for snappier UI
                repository.updateSequential(gid, enabled)
                
                // 2. If it's an aria2 task, sync to engine
                if (!gid.startsWith("youtubedl_")) {
                    val token = "token:${repository.getRpcToken()}"
                    val value = if (enabled) "true" else "false"
                    val request = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.changeOption",
                        params = JsonRpcParams.tokenWith(token, gid, mapOf("sequential-download" to value))
                    )
                    val response = Aria2Client.service.changeOption(request)
                    if (!response.isSuccessful) {
                        Log.e("DetailsVM", "Failed to update sequential option in engine")
                    }
                }
                
                // 3. Refresh local state
                _download.value = repository.getDownloadByGid(gid)
            } catch (e: Exception) {
                Log.e("DetailsVM", "Error toggling sequential", e)
            }
        }
    }

    fun updateScheduledStartTime(gidOrUrl: String, startTime: Long?) {
        viewModelScope.launch {
            repository.updateScheduledStartTime(gidOrUrl, startTime)
            _download.value = repository.getDownloadByGid(gidOrUrl) ?: repository.getDownloadByUrl(gidOrUrl)
        }
    }

    fun deleteDownload(gid: String, deleteFile: Boolean = false) {
        viewModelScope.launch {
            repository.deleteDownload(gid, deleteFile)
        }
    }

    fun deleteDownloadById(id: Int, deleteFile: Boolean = false) {
        viewModelScope.launch {
            repository.deleteDownloadById(id, deleteFile)
        }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DownloadDetailsViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return DownloadDetailsViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}


