package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.network.model.JsonRpcRequest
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
import java.util.UUID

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
    private val repository: DownloadRepository by lazy {
        val database = AppDatabase.getDatabase(application)
        DownloadRepository(database.appDao(), application)
    }

    private val _uiState = MutableStateFlow(DebugTasksUiState())
    val uiState: StateFlow<DebugTasksUiState> = _uiState.asStateFlow()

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

                val activeReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.tellActive",
                    params = listOf(token)
                )
                val waitingReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.tellWaiting",
                    params = listOf(token, 0, 300)
                )
                val stoppedReq = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.tellStopped",
                    params = listOf(token, 0, 300)
                )

                val active = try {
                    Aria2Client.service.tellActive(activeReq).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val waiting = try {
                    Aria2Client.service.tellWaiting(waitingReq).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val stopped = try {
                    Aria2Client.service.tellStopped(stoppedReq).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }

                val metadataDiscoveryOrphans = (active + waiting + stopped).filter { task ->
                    !isTaskRepresentedInDb(task, dbTasks, dbGids, dbInfoHashes, dbUrls) &&
                        task.bittorrent != null &&
                        task.bittorrent.info == null
                }
                val engineOnlyTasks = (active + waiting + stopped)
                    .distinctBy { it.gid }
                    .filter { !isTaskRepresentedInDb(it, dbTasks, dbGids, dbInfoHashes, dbUrls) }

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

                val active = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellActive",
                        params = listOf(token)
                    )
                    Aria2Client.service.tellActive(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val waiting = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellWaiting",
                        params = listOf(token, 0, 300)
                    )
                    Aria2Client.service.tellWaiting(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val stopped = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellStopped",
                        params = listOf(token, 0, 300)
                    )
                    Aria2Client.service.tellStopped(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }

                val engineOnly = (active + waiting + stopped)
                    .distinctBy { it.gid }
                    .filter { !isTaskRepresentedInDb(it, dbTasks, dbGids, dbInfoHashes, dbUrls) }
                val targetGids = engineOnly.map { it.gid }.toSet()
                val attemptNotes = LinkedHashMap<String, MutableList<String>>()

                engineOnly.forEach { task ->
                    val notes = attemptNotes.getOrPut(task.gid) { mutableListOf() }
                    try {
                        // Strong removal for active/waiting.
                        val forceRemoveReq = JsonRpcRequest(
                            id = UUID.randomUUID().toString(),
                            method = "aria2.forceRemove",
                            params = listOf(token, task.gid)
                        )
                        Aria2Client.service.executeStringResult(forceRemoveReq)
                        notes.add("forceRemove sent")
                    } catch (e: Exception) {
                        notes.add("forceRemove failed: ${e.message ?: "unknown"}")
                    }

                    try {
                        // Fallback remove call.
                        val removeReq = JsonRpcRequest(
                            id = UUID.randomUUID().toString(),
                            method = "aria2.remove",
                            params = listOf(token, task.gid)
                        )
                        Aria2Client.service.executeStringResult(removeReq)
                        notes.add("remove sent")
                    } catch (e: Exception) {
                        notes.add("remove failed: ${e.message ?: "unknown"}")
                    }

                    try {
                        // Also remove from stopped/result history.
                        val removeResultReq = JsonRpcRequest(
                            id = UUID.randomUUID().toString(),
                            method = "aria2.removeDownloadResult",
                            params = listOf(token, task.gid)
                        )
                        Aria2Client.service.executeStringResult(removeResultReq)
                        notes.add("removeDownloadResult sent")
                    } catch (e: Exception) {
                        notes.add("removeDownloadResult failed: ${e.message ?: "unknown"}")
                    }
                }

                // Verify which tasks still remain in engine after removal attempts.
                val activeAfter = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellActive",
                        params = listOf(token)
                    )
                    Aria2Client.service.tellActive(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val waitingAfter = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellWaiting",
                        params = listOf(token, 0, 300)
                    )
                    Aria2Client.service.tellWaiting(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val stoppedAfter = try {
                    val req = JsonRpcRequest(
                        id = UUID.randomUUID().toString(),
                        method = "aria2.tellStopped",
                        params = listOf(token, 0, 300)
                    )
                    Aria2Client.service.tellStopped(req).body()?.result ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }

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

    private fun isTaskRepresentedInDb(
        task: Aria2Task,
        dbTasks: List<Download>,
        dbGids: Set<String>,
        dbInfoHashes: Set<String>,
        dbUrls: Set<String>
    ): Boolean {
        // 1) Exact GID match (strongest signal)
        if (dbGids.contains(task.gid)) return true

        // 2) Torrent infoHash match (covers magnet pivots / gid changes)
        val infoHash = task.infoHash?.lowercase()
        if (!infoHash.isNullOrBlank() && dbInfoHashes.contains(infoHash)) return true

        // 3) Any task URI already exists as a DB URL
        val taskUris = task.files.orEmpty()
            .flatMap { it.uris.map { uri -> uri.uri.trim() } }
        if (taskUris.any { dbUrls.contains(it) }) return true

        // 4) Torrent/file title match fallback
        val engineName = task.bittorrent?.info?.name?.trim()
            ?: task.files?.firstOrNull()?.path?.substringAfterLast("\\")?.substringAfterLast("/")?.trim()
        if (!engineName.isNullOrBlank()) {
            if (dbTasks.any { (it.title ?: "").trim().equals(engineName, ignoreCase = true) }) return true
        }

        return false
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
