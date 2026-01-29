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
import com.rabbit.downloader.network.model.JsonRpcRequest
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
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

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        youtubeDLManager = YoutubeDLManager(application)
    }

    fun loadDownload(id: Int) {
        viewModelScope.launch {
            _isLoading.value = true
            val d = repository.getDownloadById(id)
            _download.value = d
            
            if (d != null) {
                if (d.engine == "yt-dlp") {
                    fetchVideoMetadata(d)
                } else if (d.engine == "aria2") {
                    val gid = d.gid
                    if (gid != null) {
                        fetchAria2Details(gid)
                    }
                }
            }
            _isLoading.value = false
            
            // Start observing this specific download for updates
            repository.allDownloads.collect { list ->
                val updated = list.find { it.id == id }
                if (updated != null) {
                    val oldGid = _download.value?.gid
                    _download.value = updated
                    
                    // If GID changed (due to worker re-adding it), refresh details
                    if (updated.gid != null && updated.gid != oldGid) {
                        fetchAria2Details(updated.gid)
                    }
                }
            }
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
                params = listOf(token, gid)
            )
            val response = Aria2Client.service.tellStatus(request)
            if (response.isSuccessful) {
                _aria2Task.value = response.body()?.result
            } else {
                Log.e("DetailsVM", "Failed to fetch aria2 status: ${response.code()} for GID: $gid")
                if (response.code() == 400) {
                     _errorMessage.value = "Session lost. Please retry."
                     repository.updateStatus(gid, "Error")
                } else {
                    _errorMessage.value = "Failed to fetch torrent details"
                }
                response.errorBody()?.close()
            }
        } catch (e: Exception) {
            Log.e("DetailsVM", "Error fetching aria2 status", e)
            _errorMessage.value = "Connect error: ensure engine is running"
        }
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

    fun toggleFileSelection(gid: String, fileIndex: String, isSelected: Boolean) {
        val currentTask = _aria2Task.value ?: return
        val currentFiles = currentTask.files ?: return

        // Calculate new selection string
        val selectedIndices = currentFiles.filter {
            if (it.index == fileIndex) isSelected else it.selected == "true"
        }.map { it.index }

        if (selectedIndices.isEmpty() && isSelected) {
            // Should not happen if logic is correct
            return 
        }

        val newSelectionString = selectedIndices.joinToString(",")

        viewModelScope.launch {
            try {
                val token = "token:${repository.getRpcToken()}"
                val request = JsonRpcRequest(
                    id = UUID.randomUUID().toString(),
                    method = "aria2.changeOption",
                    params = listOf(token, gid, mapOf("select-file" to newSelectionString))
                )
                val response = Aria2Client.service.changeOption(request)
                if (response.isSuccessful) {
                    // Refresh details to reflect changes
                    fetchAria2Details(gid)
                } else {
                    _errorMessage.value = "Failed to update file selection"
                }
            } catch (e: Exception) {
                Log.e("DetailsVM", "Error changing file selection", e)
                _errorMessage.value = "Connection error"
            }
        }
    }

    fun deleteDownload(gid: String) {
        viewModelScope.launch {
            repository.deleteDownload(gid)
        }
    }

    fun deleteDownloadById(id: Int) {
        viewModelScope.launch {
            repository.deleteDownloadById(id)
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
