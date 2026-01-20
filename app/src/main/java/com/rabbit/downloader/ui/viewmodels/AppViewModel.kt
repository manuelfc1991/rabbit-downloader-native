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
import java.text.SimpleDateFormat
import java.util.*

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: DownloadRepository

    private val _isDarkMode = MutableStateFlow(true)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _useSystemTheme = MutableStateFlow(false)
    val useSystemTheme: StateFlow<Boolean> = _useSystemTheme.asStateFlow()

    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl: StateFlow<String?> = _pendingUrl.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.appDao(), application)
        loadThemeSettings()
        startNightOwlMonitoring()
        startThemeUpdateMonitoring()
    }

    fun setPendingUrl(url: String?) {
        _pendingUrl.value = url
    }

    fun clearPendingUrl() {
        _pendingUrl.value = null
    }

    fun enqueueDownloadWork() {
        repository.enqueueDownloadWork()
    }

    private fun loadThemeSettings() {
        viewModelScope.launch {
            val darkMode = (repository.getSetting("dark_mode", "true") ?: "true").toBoolean()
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
        val autoTheme = (repository.getSetting("auto_theme", "false") ?: "false").toBoolean()
        
        if (nightOwlEnabled) {
            // Night Owl Mode: Enforce Dark Mode at night, but respect manual setting during day
            _useSystemTheme.value = false
            val start = repository.getSetting("night_owl_start", "00:00") ?: "00:00"
            val end = repository.getSetting("night_owl_end", "08:00") ?: "08:00"
            val isNightTime = isWithinTimeRange(start, end)
            
            if (isNightTime) {
                // Force Dark Mode active during the schedule
                if (!_isDarkMode.value) _isDarkMode.value = true
            } else {
                // During day, revert to manual setting
                val manualDarkMode = (repository.getSetting("dark_mode", "true") ?: "true").toBoolean()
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
            val darkMode = (repository.getSetting("dark_mode", "true") ?: "true").toBoolean()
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
