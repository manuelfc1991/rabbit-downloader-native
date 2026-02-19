package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.AppDao
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.network.AriaRpcService
import com.rabbit.downloader.network.AriaTaskSnapshotService
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.service.core.EngineTaskMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale

data class DebugRemovalResult(
    val gid: String,
    val removed: Boolean,
    val detail: String
)

data class DebugTasksUiState(
    val isLoading: Boolean = false,
    val dbTasks: List<Download> = emptyList(),
    val engineActive: List<Aria2Task> = emptyList(),
    val engineWaiting: List<Aria2Task> = emptyList(),
    val engineStopped: List<Aria2Task> = emptyList(),
    val engineOnlyTasks: List<Aria2Task> = emptyList(),
    val metadataDiscoveryOrphans: List<Aria2Task> = emptyList(),
    val lastRemovalResults: List<DebugRemovalResult> = emptyList(),
    val lastUpdated: String = "",
    val errorMessage: String? = null
)

class DebugTasksViewModel(application: Application) : AndroidViewModel(application) {
    private val appDao: AppDao by lazy {
        AppDatabase.getDatabase(application).appDao()
    }

    private val repository: DownloadRepository by lazy {
        DownloadRepository(appDao, application)
    }

    private val _uiState = MutableStateFlow(DebugTasksUiState())
    val uiState: StateFlow<DebugTasksUiState> = _uiState.asStateFlow()
    private val ariaRpc = AriaRpcService()
    private val ariaSnapshot = AriaTaskSnapshotService(ariaRpc)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val dbTasks = repository.getAllDownloadsSync()
                val dbGids = dbTasks.mapNotNull { it.gid }.toSet()
                val dbInfoHashes = dbTasks.mapNotNull { it.infoHash?.lowercase() }.toSet()
                val dbUrls = dbTasks.map { it.url.trim() }.toSet()
                val token = "token:${repository.getRpcToken()}"

                val snapshot = ariaSnapshot.fetch(token, waitingLimit = 300, stoppedLimit = 300)
                val active = snapshot.active
                val waiting = snapshot.waiting
                val stopped = snapshot.stopped

                val metadataDiscoveryOrphans = (active + waiting + stopped).filter { task ->
                    !EngineTaskMatcher.isRepresentedInDb(task, dbTasks, dbGids, dbInfoHashes, dbUrls) &&
                        task.bittorrent != null &&
                        task.bittorrent.info == null
                }
                val engineOnlyTasks = (active + waiting + stopped)
                    .distinctBy { it.gid }
                    .filter { !EngineTaskMatcher.isRepresentedInDb(it, dbTasks, dbGids, dbInfoHashes, dbUrls) }

                val now = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

                _uiState.value = DebugTasksUiState(
                    isLoading = false,
                    dbTasks = dbTasks,
                    engineActive = active,
                    engineWaiting = waiting,
                    engineStopped = stopped,
                    engineOnlyTasks = engineOnlyTasks,
                    metadataDiscoveryOrphans = metadataDiscoveryOrphans,
                    lastRemovalResults = _uiState.value.lastRemovalResults,
                    lastUpdated = now,
                    errorMessage = null
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Failed to load debug tasks"
                )
            }
        }
    }

    fun removeEngineOnlyTasks() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val dbTasks = repository.getAllDownloadsSync()
                val dbGids = dbTasks.mapNotNull { it.gid }.toSet()
                val dbInfoHashes = dbTasks.mapNotNull { it.infoHash?.lowercase() }.toSet()
                val dbUrls = dbTasks.map { it.url.trim() }.toSet()
                val token = "token:${repository.getRpcToken()}"

                val snapshot = ariaSnapshot.fetch(token, waitingLimit = 300, stoppedLimit = 300)
                val active = snapshot.active
                val waiting = snapshot.waiting
                val stopped = snapshot.stopped

                val engineOnly = (active + waiting + stopped)
                    .distinctBy { it.gid }
                    .filter { !EngineTaskMatcher.isRepresentedInDb(it, dbTasks, dbGids, dbInfoHashes, dbUrls) }
                val targetGids = engineOnly.map { it.gid }.toSet()
                val attemptNotes = LinkedHashMap<String, MutableList<String>>()

                engineOnly.forEach { task ->
                    val notes = attemptNotes.getOrPut(task.gid) { mutableListOf() }
                    try {
                        // Strong removal for active/waiting.
                        ariaRpc.executeString("aria2.forceRemove", token, task.gid)
                        notes.add("forceRemove sent")
                    } catch (e: Exception) {
                        notes.add("forceRemove failed: ${e.message ?: "unknown"}")
                    }

                    try {
                        // Fallback remove call.
                        ariaRpc.executeString("aria2.remove", token, task.gid)
                        notes.add("remove sent")
                    } catch (e: Exception) {
                        notes.add("remove failed: ${e.message ?: "unknown"}")
                    }

                    try {
                        // Also remove from stopped/result history.
                        ariaRpc.executeString("aria2.removeDownloadResult", token, task.gid)
                        notes.add("removeDownloadResult sent")
                    } catch (e: Exception) {
                        notes.add("removeDownloadResult failed: ${e.message ?: "unknown"}")
                    }
                }

                // Verify which tasks still remain in engine after removal attempts.
                val snapshotAfter = ariaSnapshot.fetch(token, waitingLimit = 300, stoppedLimit = 300)
                val activeAfter = snapshotAfter.active
                val waitingAfter = snapshotAfter.waiting
                val stoppedAfter = snapshotAfter.stopped

                val remainingTargetCount = (activeAfter + waitingAfter + stoppedAfter)
                    .map { it.gid }
                    .distinct()
                    .count { targetGids.contains(it) }
                val removed = targetGids.size - remainingTargetCount
                val remainingSet = (activeAfter + waitingAfter + stoppedAfter).map { it.gid }.toSet()
                val removalResults = targetGids.map { gid ->
                    val isRemoved = !remainingSet.contains(gid)
                    val notes = attemptNotes[gid].orEmpty().joinToString(" | ")
                    DebugRemovalResult(
                        gid = gid,
                        removed = isRemoved,
                        detail = if (isRemoved) {
                            "Removed${if (notes.isNotBlank()) ". $notes" else ""}"
                        } else {
                            "Still present in engine${if (notes.isNotBlank()) ". $notes" else ""}"
                        }
                    )
                }
                _uiState.value = _uiState.value.copy(lastRemovalResults = removalResults)

                // Refresh UI list after operation.
                refresh()
                withContext(Dispatchers.Main) {
                    val msg = if (remainingTargetCount == 0) {
                        "Removed $removed engine-only task(s)"
                    } else {
                        "Removed $removed task(s), $remainingTargetCount still remain"
                    }
                    Toast.makeText(getApplication(), msg, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Failed to remove engine-only tasks"
                )
            }
        }
    }

    fun generateDemoData() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                clearDemoDataInternal()
                val now = System.currentTimeMillis()
                val demoRows = listOf(
                    Download(
                        url = "https://example.com/ubuntu-24.04.iso",
                        title = "Ubuntu-24.04-desktop-amd64.iso",
                        status = "Downloading",
                        progress = 43.6f,
                        engine = "yt-dlp",
                        downloadSpeed = "12.4 MB/s",
                        uploadSpeed = "0 KB/s",
                        eta = "00:08:21",
                        fileSize = "5.6 GB",
                        downloadedSize = "2.4 GB",
                        source = "Demo",
                        timestamp = now - 1_000
                    ),
                    Download(
                        url = "https://example.com/sample-video-1080p.mp4",
                        title = "Sample.Video.1080p.mp4",
                        status = "Paused",
                        progress = 62.2f,
                        engine = "yt-dlp",
                        downloadSpeed = "0 KB/s",
                        uploadSpeed = "0 KB/s",
                        eta = "--",
                        fileSize = "1.2 GB",
                        downloadedSize = "746 MB",
                        source = "Demo",
                        timestamp = now - 2_000
                    ),
                    Download(
                        url = "magnet:?xt=urn:btih:1111111111111111111111111111111111111111",
                        title = "Open.Film.Sample.1080p.x264",
                        status = "Waiting",
                        progress = 0f,
                        engine = "yt-dlp",
                        downloadSpeed = "0 KB/s",
                        uploadSpeed = "0 KB/s",
                        eta = "--",
                        fileSize = "8.4 GB",
                        downloadedSize = "0 B",
                        source = "Demo",
                        timestamp = now - 3_000
                    ),
                    Download(
                        url = "https://example.com/flutter-course.zip",
                        title = "Flutter.Course.Archive.zip",
                        status = "Error",
                        progress = 12.1f,
                        engine = "yt-dlp",
                        downloadSpeed = "0 KB/s",
                        uploadSpeed = "0 KB/s",
                        eta = "Network timeout",
                        fileSize = "3.1 GB",
                        downloadedSize = "375 MB",
                        source = "Demo",
                        timestamp = now - 4_000
                    ),
                    Download(
                        url = "https://example.com/sample-clip-4k.mp4",
                        title = "Sample.Clip.4K.HEVC.mp4",
                        status = "Completed",
                        progress = 100f,
                        engine = "yt-dlp",
                        downloadSpeed = "0 KB/s",
                        uploadSpeed = "0 KB/s",
                        eta = "Done",
                        fileSize = "2.0 GB",
                        downloadedSize = "2.0 GB",
                        source = "Demo",
                        timestamp = now - 5_000
                    ),
                    Download(
                        url = "magnet:?xt=urn:btih:2222222222222222222222222222222222222222",
                        title = "Fedora.Workstation.41.iso",
                        status = "Seeding",
                        progress = 100f,
                        engine = "yt-dlp",
                        downloadSpeed = "0 KB/s",
                        uploadSpeed = "2.3 MB/s",
                        eta = "Seeding",
                        fileSize = "2.3 GB",
                        downloadedSize = "2.3 GB",
                        source = "Demo",
                        timestamp = now - 6_000
                    )
                )

                demoRows.forEach { appDao.insertDownload(it) }
                repository.notifyWidget()
                refresh()
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Demo data generated", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Failed to generate demo data"
                )
            }
        }
    }

    fun clearDemoData() {
        if (_uiState.value.isLoading) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val removed = clearDemoDataInternal()
                repository.notifyWidget()
                refresh()
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Cleared $removed demo item(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Failed to clear demo data"
                )
            }
        }
    }

    private suspend fun clearDemoDataInternal(): Int {
        val demoItems = appDao.getAllDownloadsSync().filter { it.source == "Demo" }
        demoItems.forEach { appDao.deleteDownloadById(it.id) }
        return demoItems.size
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DebugTasksViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return DebugTasksViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}

