package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.data.DownloadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository
    
    private val _selectedTabIndex = MutableStateFlow(0)
    val selectedTabIndex: StateFlow<Int> = _selectedTabIndex

    val activeDownloads: StateFlow<List<Download>>
    val finishedDownloads: StateFlow<List<Download>>
    
    private val _advancedDashboardEnabled = MutableStateFlow(false)
    val advancedDashboardEnabled: StateFlow<Boolean> = _advancedDashboardEnabled
    
    private val _hapticEnabled = MutableStateFlow(true)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled

    private val _showDisclaimer = MutableStateFlow(false)
    val showDisclaimer: StateFlow<Boolean> = _showDisclaimer
    private val _customRetryPolicyDownloadIds = MutableStateFlow<Set<Int>>(emptySet())
    val customRetryPolicyDownloadIds: StateFlow<Set<Int>> = _customRetryPolicyDownloadIds

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        
        activeDownloads = repository.getDownloadsByStatus(listOf(
            "Pending", "Starting", "Downloading", "Seeding", "Waiting", "Paused", "Error",
            "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)"
        ))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        finishedDownloads = repository.getDownloadsByStatus(listOf("Completed"))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
            
        repository.enqueueDownloadWork()
        checkDisclaimer()
        observeFeatureSettings()
        observeRetryPolicyBadges()
    }
    
    private fun observeFeatureSettings() {
        viewModelScope.launch {
            repository.getSettingFlow("advanced_dashboard_enabled").collect { value ->
                _advancedDashboardEnabled.value = value?.toBoolean() ?: false
            }
        }
        viewModelScope.launch {
            repository.getSettingFlow("haptic_enabled").collect { value ->
                _hapticEnabled.value = value?.toBoolean() ?: true
            }
        }
    }
    
    private fun checkDisclaimer() {
        val prefs = getApplication<Application>().getSharedPreferences("rabbit_prefs", android.content.Context.MODE_PRIVATE)
        val accepted = prefs.getBoolean("disclaimer_accepted", false)
        _showDisclaimer.value = !accepted
    }

    private fun observeRetryPolicyBadges() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.allDownloads.collect { list ->
                val ids = mutableSetOf<Int>()
                list.forEach { download ->
                    if (repository.hasDownloadRetryPolicyOverride(download.id)) {
                        ids.add(download.id)
                    }
                }
                _customRetryPolicyDownloadIds.value = ids
            }
        }
    }

    fun acceptDisclaimer() {
        val prefs = getApplication<Application>().getSharedPreferences("rabbit_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit { putBoolean("disclaimer_accepted", true) }
        _showDisclaimer.value = false
    }

    fun onTabSelected(index: Int) {
        _selectedTabIndex.value = index
    }

    fun pauseDownload(gid: String) {
        viewModelScope.launch {
            repository.updateStatus(gid, "Paused", timestamp = System.currentTimeMillis())
            repository.enqueueDownloadWork()
        }
    }

    fun resumeDownload(gid: String) {
        viewModelScope.launch {
            repository.updateStatus(gid, "Pending", timestamp = System.currentTimeMillis())
            repository.enqueueDownloadWork()
        }
    }

    fun pauseAll() {
        viewModelScope.launch {
            repository.pauseAllDownloads()
            repository.enqueueDownloadWork()
        }
    }

    fun resumeAll() {
        viewModelScope.launch {
            repository.resumeAllDownloads()
            repository.enqueueDownloadWork()
        }
    }

    fun deleteDownload(download: Download, deleteFile: Boolean = false) {
        viewModelScope.launch {
            if (!download.gid.isNullOrBlank()) {
                repository.deleteDownload(download.gid, deleteFile)
            } else {
                repository.deleteDownloadById(download.id, deleteFile)
            }
            repository.enqueueDownloadWork()
        }
    }

    fun addTorrentFile(uri: Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val content = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { 
                        it.readBytes()
                    }
                } catch (e: Exception) {
                    null
                }
            }
            
            if (content != null) {
                // Check for duplicates based on content hash or similar
                val base64 = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                
                // Simple check: do we have a download with this exact torrentData?
                // Depending on DB schema, this might be heavy. 
                // Alternatively, we check if we recently added one? 
                // Better: Check if any existing "Pending" download has the same torrentData
                val pending = repository.getDownloadsByStatusSync(listOf("Pending", "Downloading", "Waiting", "Paused", "Completed"))
                val isDuplicate = pending.any { it.torrentData == base64 }

                if (isDuplicate) {
                    android.util.Log.d("DashboardViewModel", "Duplicate torrent file ignored")
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(getApplication(), "Download already exists", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                repository.insertDownload(
                    Download(
                        url = uri.toString(),
                        title = "Torrent File",
                        status = "Pending",
                        gid = null,
                        engine = "aria2",
                        torrentData = base64,
                        filePath = null
                    )
                )
                repository.enqueueDownloadWork()
            }
        }
    }


    fun refreshEngine() {
        viewModelScope.launch {
            // Signal a needed restart of background work
            repository.enqueueDownloadWork()
            
            // Log for debugging
            android.util.Log.d("DashboardViewModel", "Engine recovery triggered manually via refresh button")
            
            // Feedback to user
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(getApplication(), "Engine health check triggered", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }


    // Factory to ensure Application context is passed if not using Hilt
    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DashboardViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return DashboardViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
