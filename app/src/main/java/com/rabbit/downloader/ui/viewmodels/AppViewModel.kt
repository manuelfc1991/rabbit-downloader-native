package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.DownloadRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository

    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _useSystemTheme = MutableStateFlow(false)
    val useSystemTheme: StateFlow<Boolean> = _useSystemTheme.asStateFlow()

    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()

    private val _pendingDownloadId = MutableStateFlow<Int?>(null)
    val pendingDownloadId: StateFlow<Int?> = _pendingDownloadId.asStateFlow()

    private val _onboardingCompleted = MutableStateFlow(true) // Default to true until checked
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        loadThemeSettings()
        checkOnboardingStatus()
        startNightOwlMonitoring()
        startThemeUpdateMonitoring()
    }

    fun setPendingUrl(url: String?) {
        _pendingUrl.value = url
    }

    fun clearPendingUrl() {
        _pendingUrl.value = null
    }

    fun setPendingDownloadId(id: Int?) {
        _pendingDownloadId.value = id
    }

    fun clearPendingDownloadId() {
        _pendingDownloadId.value = null
    }

    fun addTorrentFile(uri: android.net.Uri) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val content = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { 
                        it.readBytes()
                    }
                } catch (e: Exception) {
                    android.util.Log.e("AppViewModel", "Failed to read torrent file: ${e.message}")
                    null
                }
            }
            
            if (content != null) {
                val base64 = android.util.Base64.encodeToString(content, android.util.Base64.NO_WRAP)
                
                val isDuplicate = repository.findDuplicateDownload(
                    url = uri.toString(),
                    title = "Torrent File",
                    torrentData = base64
                ) != null

                if (isDuplicate) {
                    android.util.Log.d("AppViewModel", "Duplicate torrent file ignored")
                    return@launch
                }

                repository.insertDownload(
                    com.rabbit.downloader.data.Download(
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
                android.util.Log.d("AppViewModel", "Torrent file added from intent: $uri")
                
                // Optional: Notify user
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Torrent added successfully", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun enqueueDownloadWork() {
        repository.enqueueDownloadWork()
    }

    private fun checkOnboardingStatus() {
        viewModelScope.launch {
            val completed = (repository.getSetting("onboarding_completed", "false") ?: "false").toBoolean()
            _onboardingCompleted.value = completed
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.setSetting("onboarding_completed", "true")
            repository.setSetting("show_advanced_settings", "false")
            _onboardingCompleted.value = true
        }
    }

    private fun loadThemeSettings() {
        viewModelScope.launch {
            val darkMode = (repository.getSetting("dark_mode", "false") ?: "false").toBoolean()
            _isDarkMode.value = darkMode
        }
    }

    private fun startThemeUpdateMonitoring() {
        viewModelScope.launch {
            var lastTimestamp = repository.getSetting("theme_update_timestamp", "0") ?: "0"
            while (true) {
                kotlinx.coroutines.delay(1000) // Check every second
                val currentTimestamp = repository.getSetting("theme_update_timestamp", "0") ?: "0"
                if (currentTimestamp != lastTimestamp) {
                    lastTimestamp = currentTimestamp
                    checkNightOwlMode()
                }
            }
        }
    }

    private fun startNightOwlMonitoring() {
        viewModelScope.launch {
            while (true) {
                checkNightOwlMode()
                kotlinx.coroutines.delay(60000) // Check every minute
            }
        }
    }

    private suspend fun checkNightOwlMode() {
        val nightOwlEnabled = (repository.getSetting("night_owl_enabled", "false") ?: "false").toBoolean()
        val autoTheme = (repository.getSetting("auto_theme", "true") ?: "true").toBoolean()
        
        if (nightOwlEnabled) {
            // Night Owl Mode: Enforce Dark Mode at night, but respect manual setting during day
            _useSystemTheme.value = false
            val start = repository.getSetting("night_owl_start", "22:00") ?: "22:00"
            val end = repository.getSetting("night_owl_end", "06:00") ?: "06:00"
            val isNightTime = isWithinTimeRange(start, end)
            
            if (isNightTime) {
                // Force Dark Mode active during the schedule
                if (!_isDarkMode.value) _isDarkMode.value = true
            } else {
                // During day, revert to manual setting
                val manualDarkMode = (repository.getSetting("dark_mode", "false") ?: "false").toBoolean()
                if (_isDarkMode.value != manualDarkMode) {
                    _isDarkMode.value = manualDarkMode
                }
            }
        } else if (autoTheme) {
            // Auto Theme: Follow system theme
            _useSystemTheme.value = true
        } else {
            // Manual Theme: Use user's dark mode preference
            _useSystemTheme.value = false
            val darkMode = (repository.getSetting("dark_mode", "false") ?: "false").toBoolean()
            // Only update if different to avoid unnecessary recomposition
            if (_isDarkMode.value != darkMode) {
                _isDarkMode.value = darkMode
            }
        }
    }

    private fun isWithinTimeRange(start: String, end: String): Boolean {
        return try {
            val sdf = SimpleDateFormat("HH:mm", Locale.US)
            val now = sdf.format(Date())
            val currentTime = sdf.parse(now)
            val startTime = sdf.parse(start)
            val endTime = sdf.parse(end)

            if (currentTime == null || startTime == null || endTime == null) return true

            if (startTime.before(endTime)) {
                currentTime.after(startTime) && currentTime.before(endTime)
            } else {
                currentTime.after(startTime) || currentTime.before(endTime)
            }
        } catch (e: Exception) {
            true
        }
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(AppViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return AppViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
