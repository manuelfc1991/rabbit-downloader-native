package com.rabbit.downloader.ui.viewmodels

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.rabbit.downloader.network.AriaRpcService
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

data class SelfTestResult(
    val title: String,
    val passed: Boolean,
    val detail: String
)

enum class SettingsProfile {
    BALANCED,
    SPEED,
    BATTERY
}

enum class SettingsSection {
    APPEARANCE,
    MEDIA_METADATA,
    SMART_SCHEDULING,
    NETWORK_BATTERY,
    PERFORMANCE,
    REMOTE_ACCESS
}

data class SettingsUiState(
    val maxConcurrentDownloads: String = "3",
    val downloadLimit: String = "0",
    val uploadLimit: String = "0",
    val remoteEnabled: Boolean = false,
    val darkMode: Boolean = false,
    val autoTheme: Boolean = true,
    val wifiOnly: Boolean = false,
    val mobileTorrentCompatMode: Boolean = false,
    val autoTorrentFallbackMode: Boolean = true,
    val retryBackoffMinutes: String = "3,5,10",
    val retryMaxAttempts: String = "3",
    val autoResumeOnNetworkChange: Boolean = true,
    val categorySchedulerEnabled: Boolean = false,
    val categoryRuleTorrent: String = "",
    val categoryRuleVideo: String = "",
    val categoryRuleMusic: String = "",
    val categoryRuleOther: String = "",
    val batteryGuard: Boolean = true,
    val nightOwlEnabled: Boolean = false,
    val nightOwlStart: String = "22:00",
    val nightOwlEnd: String = "06:00",
    val autoCategory: Boolean = false,
    val hideQualityPreview: Boolean = false,
    val useBuiltinVideoPlayer: Boolean = true,
    val seedRatio: String = "1.0",
    val localIp: String = "Detecting...",
    val rpcToken: String = "Loading...",
    val ytdlpAutoUpdate: Boolean = true,
    val isUpdatingEngine: Boolean = false,
    val ytdlpVersion: String = "Loading...",
    val ytdlpLatestVersion: String? = null,
    val aria2Version: String = "Loading...",
    val isCheckingUpdates: Boolean = false,
    val userAgent: String = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
    val seedingEnabled: Boolean = false,
    val rabbitMagicEnabled: Boolean = false,
    val advancedDashboardEnabled: Boolean = false,
    val debugMode: Boolean = false,
    val showAdvancedSettings: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appLockTimeoutSeconds: String = "60",
    val hapticEnabled: Boolean = true,
    val useAria2ForYtdlp: Boolean = true,
    val forceCleanStart: Boolean = false,
    val lowStorageGuardEnabled: Boolean = true,
    val lowStorageReserveMb: String = "512",
    val cleanupPartialsCount: Int = 0,
    val cleanupFailedCount: Int = 0,
    val cleanupOldCompletedCount: Int = 0,
    val selfTestRunning: Boolean = false,
    val selfTestSummary: String = "",
    val selfTestResults: List<SelfTestResult> = emptyList()
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    // Lazy init to avoid blocking main thread in init
    private val repository: DownloadRepository by lazy {
        val database = AppDatabase.getDatabase(application)
        DownloadRepository(database.appDao(), application)
    }


    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()
    private val ariaRpc = AriaRpcService()

    // Maintenance Dialogs
    private val _showClearPartialsDialog = MutableStateFlow(false)
    val showClearPartialsDialog: StateFlow<Boolean> = _showClearPartialsDialog.asStateFlow()

    private val _showNukeDialog = MutableStateFlow(false)
    val showNukeDialog: StateFlow<Boolean> = _showNukeDialog.asStateFlow()

    init {
        loadSettings()
        fetchEngineVersions()
        checkRabbitMagicStatus()
        refreshCleanupAssistant()
    }

    fun checkRabbitMagicStatus() {
        val isEnabled = com.rabbit.downloader.util.AccessibilityUtils.isAccessibilityServiceEnabled(getApplication())
        _uiState.value = _uiState.value.copy(rabbitMagicEnabled = isEnabled)
    }

    private fun loadSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            // Repository access here triggers lazy init on IO thread
            val settings = repository.getAllSettings()

            // Dynamic RPC Token Initialization
            val rpcToken = repository.getRpcToken()
            
            val newState = _uiState.value.copy(
                maxConcurrentDownloads = settings["max_concurrent_downloads"] ?: "3",
                downloadLimit = settings["download_limit"] ?: "0",
                uploadLimit = settings["upload_limit"] ?: "0",
                remoteEnabled = (settings["remote_enabled"] ?: "false").toBoolean(),
                darkMode = (settings["dark_mode"] ?: "false").toBoolean(),
                autoTheme = (settings["auto_theme"] ?: "true").toBoolean(),
                wifiOnly = (settings["wifi_only"] ?: "false").toBoolean(),
                mobileTorrentCompatMode = (settings["mobile_torrent_compat_mode"] ?: "false").toBoolean(),
                autoTorrentFallbackMode = (settings["auto_torrent_fallback_mode"] ?: "true").toBoolean(),
                retryBackoffMinutes = settings["retry_backoff_minutes"] ?: "3,5,10",
                retryMaxAttempts = settings["retry_max_attempts"] ?: "3",
                autoResumeOnNetworkChange = (settings["auto_resume_on_network_change"] ?: "true").toBoolean(),
                categorySchedulerEnabled = (settings["category_scheduler_enabled"] ?: "false").toBoolean(),
                categoryRuleTorrent = settings["category_rule_torrent"] ?: "",
                categoryRuleVideo = settings["category_rule_video"] ?: "",
                categoryRuleMusic = settings["category_rule_music"] ?: "",
                categoryRuleOther = settings["category_rule_other"] ?: "",
                batteryGuard = (settings["battery_guard"] ?: "true").toBoolean(),
                nightOwlEnabled = (settings["night_owl_enabled"] ?: "false").toBoolean(),
                nightOwlStart = settings["night_owl_start"] ?: "22:00",
                nightOwlEnd = settings["night_owl_end"] ?: "06:00",
                autoCategory = (settings["auto_category"] ?: "false").toBoolean(),
                hideQualityPreview = (settings["hide_quality_preview"] ?: "false").toBoolean(),
                useBuiltinVideoPlayer = (settings["use_builtin_video_player"] ?: "true").toBoolean(),
                seedRatio = settings["seed_ratio"] ?: "1.0",
                rpcToken = rpcToken,
                ytdlpAutoUpdate = (settings["ytdlp_auto_update"] ?: "true").toBoolean(),
                userAgent = settings["user_agent"] ?: SettingsUiState().userAgent,
                seedingEnabled = (settings["seeding_enabled"] ?: "false").toBoolean(),
                advancedDashboardEnabled = (settings["advanced_dashboard_enabled"] ?: "false").toBoolean(),
                debugMode = (settings["debug_mode"] ?: "false").toBoolean(),
                showAdvancedSettings = (settings["show_advanced_settings"] ?: "false").toBoolean(),
                appLockEnabled = (settings["app_lock_enabled"] ?: "false").toBoolean(),
                appLockTimeoutSeconds = settings["app_lock_timeout_seconds"] ?: "60",
                hapticEnabled = (settings["haptic_enabled"] ?: "true").toBoolean(),
                useAria2ForYtdlp = (settings["use_aria2_for_ytdlp"] ?: "true").toBoolean(),
                forceCleanStart = (settings["force_clean_start"] ?: "false").toBoolean()
                ,
                lowStorageGuardEnabled = (settings["low_storage_guard_enabled"] ?: "true").toBoolean(),
                lowStorageReserveMb = settings["low_storage_reserve_mb"] ?: "512"
            )
            
            withContext(Dispatchers.Main) {
                _uiState.value = newState
            }

            // Load IP in same background scope
            val ip = getLocalIpAddress()
            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(localIp = ip)
            }
        }
    }

    fun updateMaxConcurrent(value: String) {
        _uiState.value = _uiState.value.copy(maxConcurrentDownloads = value)
        saveSetting("max_concurrent_downloads", value)
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateDownloadLimit(value: String) {
        _uiState.value = _uiState.value.copy(downloadLimit = value)
        saveSetting("download_limit", value)
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateUploadLimit(value: String) {
        _uiState.value = _uiState.value.copy(uploadLimit = value)
        saveSetting("upload_limit", value)
    }
    
    fun updateRemoteEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(remoteEnabled = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            // Persist first, then enqueue worker so Aria2 restarts with correct rpc-listen-all state.
            repository.setSetting("remote_enabled", enabled.toString())
            repository.enqueueDownloadWork()
            val ip = getLocalIpAddress()
            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(localIp = ip)
            }
        }
    }

    fun updateDarkMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(darkMode = enabled)
        viewModelScope.launch {
            repository.setSetting("dark_mode", enabled.toString())
            repository.setSetting("theme_update_timestamp", System.currentTimeMillis().toString())
        }
    }

    fun updateAutoTheme(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoTheme = enabled)
        viewModelScope.launch {
            repository.setSetting("auto_theme", enabled.toString())
            repository.setSetting("theme_update_timestamp", System.currentTimeMillis().toString())
        }
    }

    fun updateWifiOnly(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(wifiOnly = enabled)
        saveSetting("wifi_only", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateMobileTorrentCompatMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(mobileTorrentCompatMode = enabled)
        saveSetting("mobile_torrent_compat_mode", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateAutoTorrentFallbackMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoTorrentFallbackMode = enabled)
        saveSetting("auto_torrent_fallback_mode", enabled.toString())
    }

    fun updateRetryBackoffMinutes(value: String) {
        _uiState.value = _uiState.value.copy(retryBackoffMinutes = value)
        saveSetting("retry_backoff_minutes", value)
    }

    fun updateRetryMaxAttempts(value: String) {
        _uiState.value = _uiState.value.copy(retryMaxAttempts = value)
        saveSetting("retry_max_attempts", value)
    }

    fun updateAutoResumeOnNetworkChange(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoResumeOnNetworkChange = enabled)
        saveSetting("auto_resume_on_network_change", enabled.toString())
    }

    fun updateCategorySchedulerEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(categorySchedulerEnabled = enabled)
        saveSetting("category_scheduler_enabled", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateCategoryRuleTorrent(value: String) {
        _uiState.value = _uiState.value.copy(categoryRuleTorrent = value)
        saveSetting("category_rule_torrent", value)
    }

    fun updateCategoryRuleVideo(value: String) {
        _uiState.value = _uiState.value.copy(categoryRuleVideo = value)
        saveSetting("category_rule_video", value)
    }

    fun updateCategoryRuleMusic(value: String) {
        _uiState.value = _uiState.value.copy(categoryRuleMusic = value)
        saveSetting("category_rule_music", value)
    }

    fun updateCategoryRuleOther(value: String) {
        _uiState.value = _uiState.value.copy(categoryRuleOther = value)
        saveSetting("category_rule_other", value)
    }

    fun updateBatteryGuard(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(batteryGuard = enabled)
        saveSetting("battery_guard", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateNightOwlEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(nightOwlEnabled = enabled)
        viewModelScope.launch {
            repository.setSetting("night_owl_enabled", enabled.toString())
            repository.setSetting("theme_update_timestamp", System.currentTimeMillis().toString())
            repository.enqueueDownloadWork()
        }
    }

    fun updateNightOwlStart(value: String) {
        _uiState.value = _uiState.value.copy(nightOwlStart = value)
        viewModelScope.launch {
            repository.setSetting("night_owl_start", value)
            repository.setSetting("theme_update_timestamp", System.currentTimeMillis().toString())
            repository.enqueueDownloadWork()
        }
    }

    fun updateNightOwlEnd(value: String) {
        _uiState.value = _uiState.value.copy(nightOwlEnd = value)
        viewModelScope.launch {
            repository.setSetting("night_owl_end", value)
            repository.setSetting("theme_update_timestamp", System.currentTimeMillis().toString())
            repository.enqueueDownloadWork()
        }
    }

    fun updateAutoCategory(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoCategory = enabled)
        saveSetting("auto_category", enabled.toString())
    }

    fun updateHideQualityPreview(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(hideQualityPreview = enabled)
        saveSetting("hide_quality_preview", enabled.toString())
    }

    fun updateUseBuiltinVideoPlayer(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(useBuiltinVideoPlayer = enabled)
        saveSetting("use_builtin_video_player", enabled.toString())
    }

    fun updateSeedRatio(value: String) {
        _uiState.value = _uiState.value.copy(seedRatio = value)
        saveSetting("seed_ratio", value)
    }

    fun updateRpcToken(value: String) {
        val normalized = value.trim()
        _uiState.value = _uiState.value.copy(rpcToken = normalized)
        viewModelScope.launch(Dispatchers.IO) {
            repository.setRpcToken(normalized)
        }
    }

    fun updateUserAgent(value: String) {
        _uiState.value = _uiState.value.copy(userAgent = value)
        saveSetting("user_agent", value)
        Toast.makeText(getApplication(), "User-Agent updated. Restart app to apply to Aria2.", Toast.LENGTH_SHORT).show()
    }

    fun updateSeedingEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(seedingEnabled = enabled)
        saveSetting("seeding_enabled", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateAdvancedDashboardEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(advancedDashboardEnabled = enabled)
        saveSetting("advanced_dashboard_enabled", enabled.toString())
    }

    fun updateDebugMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(debugMode = enabled)
        saveSetting("debug_mode", enabled.toString())
    }

    fun updateShowAdvancedSettings(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(showAdvancedSettings = enabled)
        saveSetting("show_advanced_settings", enabled.toString())
    }

    fun updateAppLockEnabled(enabled: Boolean) {
        if (enabled) {
            val keyguardManager = getApplication<Application>().getSystemService(KeyguardManager::class.java)
            val secure = keyguardManager?.isDeviceSecure == true
            if (!secure) {
                Toast.makeText(getApplication(), "Set a device PIN/Pattern/Password first to use App Lock.", Toast.LENGTH_LONG).show()
                try {
                    val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    getApplication<Application>().startActivity(intent)
                } catch (_: Exception) {
                    // Ignore; settings screen not always available on custom ROMs.
                }
                _uiState.value = _uiState.value.copy(appLockEnabled = false)
                saveSetting("app_lock_enabled", "false")
                return
            }
        }
        _uiState.value = _uiState.value.copy(appLockEnabled = enabled)
        saveSetting("app_lock_enabled", enabled.toString())
    }

    fun updateAppLockTimeoutSeconds(value: String) {
        val seconds = value.trim().toLongOrNull()?.coerceAtLeast(0L) ?: return
        val persisted = seconds.toString()
        _uiState.value = _uiState.value.copy(appLockTimeoutSeconds = persisted)
        saveSetting("app_lock_timeout_seconds", persisted)
    }

    fun updateHapticEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(hapticEnabled = enabled)
        saveSetting("haptic_enabled", enabled.toString())
    }

    fun updateUseAria2ForYtdlp(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(useAria2ForYtdlp = enabled)
        saveSetting("use_aria2_for_ytdlp", enabled.toString())
    }

    fun updateForceCleanStart(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(forceCleanStart = enabled)
        saveSetting("force_clean_start", enabled.toString())
    }

    fun updateLowStorageGuardEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(lowStorageGuardEnabled = enabled)
        saveSetting("low_storage_guard_enabled", enabled.toString())
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun updateLowStorageReserveMb(value: String) {
        if (!value.all { it.isDigit() }) return
        _uiState.value = _uiState.value.copy(lowStorageReserveMb = value)
        saveSetting("low_storage_reserve_mb", value.ifBlank { "512" })
        viewModelScope.launch { repository.enqueueDownloadWork() }
    }

    fun applyProfile(profile: SettingsProfile) {
        val updatedState = when (profile) {
            SettingsProfile.BALANCED -> _uiState.value.copy(
                maxConcurrentDownloads = "3",
                downloadLimit = "0",
                uploadLimit = "0",
                wifiOnly = false,
                batteryGuard = true,
                nightOwlEnabled = false,
                useAria2ForYtdlp = true,
                autoResumeOnNetworkChange = true,
                mobileTorrentCompatMode = false
            )
            SettingsProfile.SPEED -> _uiState.value.copy(
                maxConcurrentDownloads = "6",
                downloadLimit = "0",
                uploadLimit = "0",
                wifiOnly = false,
                batteryGuard = false,
                nightOwlEnabled = false,
                useAria2ForYtdlp = true,
                autoResumeOnNetworkChange = true,
                mobileTorrentCompatMode = true
            )
            SettingsProfile.BATTERY -> _uiState.value.copy(
                maxConcurrentDownloads = "1",
                downloadLimit = "1024",
                uploadLimit = "128",
                wifiOnly = true,
                batteryGuard = true,
                nightOwlEnabled = true,
                nightOwlStart = "22:00",
                nightOwlEnd = "06:00",
                useAria2ForYtdlp = true,
                autoResumeOnNetworkChange = false,
                mobileTorrentCompatMode = true
            )
        }
        _uiState.value = updatedState
        persistSettings(
            mapOf(
                "max_concurrent_downloads" to updatedState.maxConcurrentDownloads,
                "download_limit" to updatedState.downloadLimit,
                "upload_limit" to updatedState.uploadLimit,
                "wifi_only" to updatedState.wifiOnly.toString(),
                "battery_guard" to updatedState.batteryGuard.toString(),
                "night_owl_enabled" to updatedState.nightOwlEnabled.toString(),
                "night_owl_start" to updatedState.nightOwlStart,
                "night_owl_end" to updatedState.nightOwlEnd,
                "use_aria2_for_ytdlp" to updatedState.useAria2ForYtdlp.toString(),
                "auto_resume_on_network_change" to updatedState.autoResumeOnNetworkChange.toString(),
                "mobile_torrent_compat_mode" to updatedState.mobileTorrentCompatMode.toString()
            ),
            enqueueDownloadWork = true
        )
    }

    fun resetSection(section: SettingsSection) {
        val defaults = SettingsUiState()
        val updatedState = when (section) {
            SettingsSection.APPEARANCE -> _uiState.value.copy(
                autoTheme = defaults.autoTheme,
                darkMode = defaults.darkMode,
                hapticEnabled = defaults.hapticEnabled
            )
            SettingsSection.MEDIA_METADATA -> _uiState.value.copy(
                autoCategory = defaults.autoCategory,
                hideQualityPreview = defaults.hideQualityPreview,
                useBuiltinVideoPlayer = defaults.useBuiltinVideoPlayer
            )
            SettingsSection.SMART_SCHEDULING -> _uiState.value.copy(
                nightOwlEnabled = defaults.nightOwlEnabled,
                nightOwlStart = defaults.nightOwlStart,
                nightOwlEnd = defaults.nightOwlEnd
            )
            SettingsSection.NETWORK_BATTERY -> _uiState.value.copy(
                wifiOnly = defaults.wifiOnly,
                mobileTorrentCompatMode = defaults.mobileTorrentCompatMode,
                autoTorrentFallbackMode = defaults.autoTorrentFallbackMode,
                retryBackoffMinutes = defaults.retryBackoffMinutes,
                retryMaxAttempts = defaults.retryMaxAttempts,
                autoResumeOnNetworkChange = defaults.autoResumeOnNetworkChange,
                categorySchedulerEnabled = defaults.categorySchedulerEnabled,
                categoryRuleTorrent = defaults.categoryRuleTorrent,
                categoryRuleVideo = defaults.categoryRuleVideo,
                categoryRuleMusic = defaults.categoryRuleMusic,
                categoryRuleOther = defaults.categoryRuleOther,
                batteryGuard = defaults.batteryGuard,
                userAgent = defaults.userAgent
            )
            SettingsSection.PERFORMANCE -> _uiState.value.copy(
                useAria2ForYtdlp = defaults.useAria2ForYtdlp,
                forceCleanStart = defaults.forceCleanStart,
                maxConcurrentDownloads = defaults.maxConcurrentDownloads,
                downloadLimit = defaults.downloadLimit,
                uploadLimit = defaults.uploadLimit,
                seedingEnabled = defaults.seedingEnabled,
                seedRatio = defaults.seedRatio
            )
            SettingsSection.REMOTE_ACCESS -> _uiState.value.copy(
                advancedDashboardEnabled = defaults.advancedDashboardEnabled,
                remoteEnabled = defaults.remoteEnabled
            )
        }
        _uiState.value = updatedState
        val settings = when (section) {
            SettingsSection.APPEARANCE -> mapOf(
                "auto_theme" to updatedState.autoTheme.toString(),
                "dark_mode" to updatedState.darkMode.toString(),
                "haptic_enabled" to updatedState.hapticEnabled.toString()
            )
            SettingsSection.MEDIA_METADATA -> mapOf(
                "auto_category" to updatedState.autoCategory.toString(),
                "hide_quality_preview" to updatedState.hideQualityPreview.toString(),
                "use_builtin_video_player" to updatedState.useBuiltinVideoPlayer.toString()
            )
            SettingsSection.SMART_SCHEDULING -> mapOf(
                "night_owl_enabled" to updatedState.nightOwlEnabled.toString(),
                "night_owl_start" to updatedState.nightOwlStart,
                "night_owl_end" to updatedState.nightOwlEnd
            )
            SettingsSection.NETWORK_BATTERY -> mapOf(
                "wifi_only" to updatedState.wifiOnly.toString(),
                "mobile_torrent_compat_mode" to updatedState.mobileTorrentCompatMode.toString(),
                "auto_torrent_fallback_mode" to updatedState.autoTorrentFallbackMode.toString(),
                "retry_backoff_minutes" to updatedState.retryBackoffMinutes,
                "retry_max_attempts" to updatedState.retryMaxAttempts,
                "auto_resume_on_network_change" to updatedState.autoResumeOnNetworkChange.toString(),
                "category_scheduler_enabled" to updatedState.categorySchedulerEnabled.toString(),
                "category_rule_torrent" to updatedState.categoryRuleTorrent,
                "category_rule_video" to updatedState.categoryRuleVideo,
                "category_rule_music" to updatedState.categoryRuleMusic,
                "category_rule_other" to updatedState.categoryRuleOther,
                "battery_guard" to updatedState.batteryGuard.toString(),
                "user_agent" to updatedState.userAgent
            )
            SettingsSection.PERFORMANCE -> mapOf(
                "use_aria2_for_ytdlp" to updatedState.useAria2ForYtdlp.toString(),
                "force_clean_start" to updatedState.forceCleanStart.toString(),
                "max_concurrent_downloads" to updatedState.maxConcurrentDownloads,
                "download_limit" to updatedState.downloadLimit,
                "upload_limit" to updatedState.uploadLimit,
                "seeding_enabled" to updatedState.seedingEnabled.toString(),
                "seed_ratio" to updatedState.seedRatio
            )
            SettingsSection.REMOTE_ACCESS -> mapOf(
                "advanced_dashboard_enabled" to updatedState.advancedDashboardEnabled.toString(),
                "remote_enabled" to updatedState.remoteEnabled.toString()
            )
        }
        val shouldEnqueueWork = section in setOf(
            SettingsSection.SMART_SCHEDULING,
            SettingsSection.NETWORK_BATTERY,
            SettingsSection.PERFORMANCE,
            SettingsSection.REMOTE_ACCESS
        )
        persistSettings(settings, enqueueDownloadWork = shouldEnqueueWork)
    }

    fun isSectionModified(section: SettingsSection, state: SettingsUiState = _uiState.value): Boolean {
        val defaults = SettingsUiState()
        return when (section) {
            SettingsSection.APPEARANCE ->
                state.autoTheme != defaults.autoTheme ||
                    state.darkMode != defaults.darkMode ||
                    state.hapticEnabled != defaults.hapticEnabled
            SettingsSection.MEDIA_METADATA ->
                state.autoCategory != defaults.autoCategory ||
                    state.hideQualityPreview != defaults.hideQualityPreview ||
                    state.useBuiltinVideoPlayer != defaults.useBuiltinVideoPlayer
            SettingsSection.SMART_SCHEDULING ->
                state.nightOwlEnabled != defaults.nightOwlEnabled ||
                    state.nightOwlStart != defaults.nightOwlStart ||
                    state.nightOwlEnd != defaults.nightOwlEnd
            SettingsSection.NETWORK_BATTERY ->
                state.wifiOnly != defaults.wifiOnly ||
                    state.mobileTorrentCompatMode != defaults.mobileTorrentCompatMode ||
                    state.autoTorrentFallbackMode != defaults.autoTorrentFallbackMode ||
                    state.retryBackoffMinutes != defaults.retryBackoffMinutes ||
                    state.retryMaxAttempts != defaults.retryMaxAttempts ||
                    state.autoResumeOnNetworkChange != defaults.autoResumeOnNetworkChange ||
                    state.categorySchedulerEnabled != defaults.categorySchedulerEnabled ||
                    state.categoryRuleTorrent != defaults.categoryRuleTorrent ||
                    state.categoryRuleVideo != defaults.categoryRuleVideo ||
                    state.categoryRuleMusic != defaults.categoryRuleMusic ||
                    state.categoryRuleOther != defaults.categoryRuleOther ||
                    state.batteryGuard != defaults.batteryGuard ||
                    state.userAgent != defaults.userAgent
            SettingsSection.PERFORMANCE ->
                state.useAria2ForYtdlp != defaults.useAria2ForYtdlp ||
                    state.forceCleanStart != defaults.forceCleanStart ||
                    state.maxConcurrentDownloads != defaults.maxConcurrentDownloads ||
                    state.downloadLimit != defaults.downloadLimit ||
                    state.uploadLimit != defaults.uploadLimit ||
                    state.seedingEnabled != defaults.seedingEnabled ||
                    state.seedRatio != defaults.seedRatio
            SettingsSection.REMOTE_ACCESS ->
                state.advancedDashboardEnabled != defaults.advancedDashboardEnabled ||
                    state.remoteEnabled != defaults.remoteEnabled
        }
    }

    fun updateYtdlpAutoUpdate(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(ytdlpAutoUpdate = enabled)
        saveSetting("ytdlp_auto_update", enabled.toString())
        
        if (!enabled) {
            // If disabled, we offer to "roll back" by deleting the updated binary
            // so the next run uses the bundled version.
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val ytdlpDir = File(getApplication<Application>().filesDir, "youtubedl-android")
                    if (ytdlpDir.exists()) {
                        ytdlpDir.deleteRecursively()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(getApplication(), "Engine rolled back to the stable bundled version.", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (e: Exception) {
                    Log.e("SettingsVM", "Failed to clear ytdlp updates", e)
                }
            }
        }
    }

    fun openAccessibilitySettings() {
        val intent = android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        }
        getApplication<Application>().startActivity(intent)
        Toast.makeText(getApplication(), "Please enable 'Auto-Link Detection' service", Toast.LENGTH_LONG).show()
    }

    fun runSelfTest() {
        if (_uiState.value.selfTestRunning) return
        _uiState.value = _uiState.value.copy(
            selfTestRunning = true,
            selfTestSummary = "Running checks...",
            selfTestResults = emptyList()
        )

        viewModelScope.launch(Dispatchers.IO) {
            val results = mutableListOf<SelfTestResult>()

            // 1) Internet connectivity (validated)
            val internetOk = isInternetValidated()
            results.add(
                SelfTestResult(
                    title = "Internet Connectivity",
                    passed = internetOk,
                    detail = if (internetOk) "Validated internet available" else "No validated internet connection"
                )
            )

            // 2) Notification permission
            val notificationOk = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                true
            } else {
                ContextCompat.checkSelfPermission(
                    getApplication(),
                    Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            results.add(
                SelfTestResult(
                    title = "Notification Permission",
                    passed = notificationOk,
                    detail = if (notificationOk) "Permission granted" else "Permission not granted"
                )
            )

            // 3) Storage read/write on Rabbit folder
            val storageOk = try {
                val dir = getRabbitDir()
                if (!dir.exists()) dir.mkdirs()
                val testFile = File(dir, ".rabbit_self_test.tmp")
                testFile.writeText("ok")
                val ok = testFile.exists() && testFile.readText() == "ok"
                testFile.delete()
                ok
            } catch (_: Exception) {
                false
            }
            results.add(
                SelfTestResult(
                    title = "Storage Access",
                    passed = storageOk,
                    detail = if (storageOk) "Read/write check passed" else "Read/write check failed"
                )
            )

            // 4) Database access
            val dbOk = try {
                repository.getAllSettings()
                true
            } catch (_: Exception) {
                false
            }
            results.add(
                SelfTestResult(
                    title = "Database Access",
                    passed = dbOk,
                    detail = if (dbOk) "Settings DB reachable" else "DB access failed"
                )
            )

            // 5) Aria2 RPC reachability
            val ariaOk = try {
                val token = "token:${repository.getRpcToken()}"
                val resp = ariaRpc.getVersion(token)
                resp.isSuccessful && resp.body()?.result != null
            } catch (_: Exception) {
                false
            }
            results.add(
                SelfTestResult(
                    title = "Aria2 Engine RPC",
                    passed = ariaOk,
                    detail = if (ariaOk) "Engine responded to getVersion" else "Engine not reachable"
                )
            )

            val passCount = results.count { it.passed }
            val summary = "Self Test: $passCount/${results.size} checks passed"

            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(
                    selfTestRunning = false,
                    selfTestSummary = summary,
                    selfTestResults = results
                )
                Toast.makeText(getApplication(), summary, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun forceUpdateEngine() {
        if (_uiState.value.isUpdatingEngine) return
        
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUpdatingEngine = true)
            val success = withContext(Dispatchers.IO) {
                try {
                    Log.d("SettingsVM", "Starting manual engine update...")
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().updateYoutubeDL(getApplication())
                    true
                } catch (e: Exception) {
                    Log.e("SettingsVM", "Manual update failed", e)
                    false
                }
            }
            
            _uiState.value = _uiState.value.copy(isUpdatingEngine = false)
            if (success) {
                Toast.makeText(getApplication(), "Engine updated to latest version!", Toast.LENGTH_SHORT).show()
                val prefs = getApplication<Application>().getSharedPreferences("app_prefs", Application.MODE_PRIVATE)
                prefs.edit { putLong("youtube_dl_last_update", System.currentTimeMillis()) }
                // Refresh versions after update
                fetchEngineVersions()
            } else {
                Toast.makeText(getApplication(), "Failed to update engine. Check connection.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun fetchEngineVersions() {
        viewModelScope.launch(Dispatchers.IO) {
            // 1. Fetch yt-dlp version
            val ytdlpVer = try {
                com.yausername.youtubedl_android.YoutubeDL.getInstance().version(getApplication()) ?: "Unknown"
            } catch (e: Exception) { "Error" }

            // 2. Fetch aria2 version
            val aria2Ver = try {
                val token = "token:${repository.getRpcToken()}"
                val resp = ariaRpc.getVersion(token)
                if (resp.isSuccessful) {
                    resp.body()?.result?.version ?: "1.36.0" // Fallback if binary is running but RPC call fails
                } else "1.36.0"
            } catch (e: Exception) { "1.36.0" }

            withContext(Dispatchers.Main) {
                _uiState.value = _uiState.value.copy(
                    ytdlpVersion = ytdlpVer,
                    aria2Version = aria2Ver
                )
            }

            // 3. Check for yt-dlp updates from GitHub
            checkForYtdlpUpdates()
        }
    }

    private suspend fun checkForYtdlpUpdates() {
        withContext(Dispatchers.IO) {
            try {
                _uiState.value = _uiState.value.copy(isCheckingUpdates = true)
                
                val url = java.net.URL("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                if (connection.responseCode == 200) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    // Simple regex to extract tag_name since we don't have a JSON parser here easily accessible
                    val match = "\"tag_name\"\\s*:\\s*\"([^\"]+)\"".toRegex().find(response)
                    val latestVer = match?.groupValues?.get(1) ?: ""
                    
                    withContext(Dispatchers.Main) {
                        _uiState.value = _uiState.value.copy(
                            ytdlpLatestVersion = latestVer,
                            isCheckingUpdates = false
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        _uiState.value = _uiState.value.copy(isCheckingUpdates = false)
                    }
                }
            } catch (e: Exception) {
                Log.e("SettingsVM", "Failed to check for updates", e)
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(isCheckingUpdates = false)
                }
            }
        }
    }

    private fun getRabbitDir(): File {
        val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        return File(baseDir, "Rabbit")
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
            val sorted = interfaces.sortedBy { intf ->
                when {
                    intf.name.contains("wlan", ignoreCase = true) -> 0
                    intf.name.contains("eth", ignoreCase = true) -> 1
                    else -> 2
                }
            }
            for (intf in sorted) {
                if (!intf.isUp || intf.isLoopback) continue
                val addresses = intf.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank()) return host
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
        return "Unknown"
    }

    private fun isInternetValidated(): Boolean {
        return try {
            val cm = getApplication<Application>()
                .getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    private fun saveSetting(key: String, value: String) {
        viewModelScope.launch {
            repository.setSetting(key, value)
        }
    }

    private fun persistSettings(settings: Map<String, String>, enqueueDownloadWork: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            settings.forEach { (key, value) ->
                repository.setSetting(key, value)
            }
            if (enqueueDownloadWork) {
                repository.enqueueDownloadWork()
            }
        }
    }

    // Maintenance Functions
    fun showClearPartialsDialog() {
        _showClearPartialsDialog.value = true
    }

    fun dismissClearPartialsDialog() {
        _showClearPartialsDialog.value = false
    }

    fun showNukeDialog() {
        _showNukeDialog.value = true
    }

    fun dismissNukeDialog() {
        _showNukeDialog.value = false
    }

    fun clearPartialDownloads() {
        dismissClearPartialsDialog()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Log.d("SettingsVM", "CLEANUP: Scanning for orphaned partials...")
                val token = "token:${repository.getRpcToken()}"
                
                // Get all known GIDs from Aria2
                val knownFiles = mutableSetOf<String>()
                try {
                    val activeResp = ariaRpc.tellActive(token)
                    val waitingResp = ariaRpc.tellWaiting(token, 0, 1000)
                    val stoppedResp = ariaRpc.tellStopped(token, 0, 1000)
                    
                    val allTasks = (activeResp.body()?.result ?: emptyList()) +
                                   (waitingResp.body()?.result ?: emptyList()) +
                                   (stoppedResp.body()?.result ?: emptyList())
                    
                    allTasks.forEach { task ->
                        task.files?.forEach { fileInfo ->
                            fileInfo.path.let { path ->
                                knownFiles.add(File(path).absolutePath)
                                knownFiles.add(File("$path.aria2").absolutePath)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e("SettingsVM", "Error fetching Aria2 tasks", e)
                }
                
                // Scan download directory (Downloads/Rabbit)
                val downloadDir = getRabbitDir()
                var count = 0
                
                if (downloadDir.exists()) {
                    downloadDir.walk().forEach { file ->
                        if (file.name.endsWith(".aria2")) {
                            val controlFile = file.absolutePath
                            val dataFile = controlFile.removeSuffix(".aria2")
                            
                            if (File(controlFile).absolutePath !in knownFiles) {
                                try {
                                    File(controlFile).delete()
                                    val data = File(dataFile)
                                    if (data.exists()) {
                                        if (data.isFile) data.delete() else data.deleteRecursively()
                                    }
                                    count++
                                    Log.d("SettingsVM", "CLEANUP: Removed orphaned -> ${file.name}")
                                } catch (e: Exception) {
                                    Log.e("SettingsVM", "CLEANUP ERROR", e)
                                }
                            }
                        }
                    }
                }
                
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Cleaned $count orphaned downloads", Toast.LENGTH_SHORT).show()
                }
                refreshCleanupAssistant()
                Log.d("SettingsVM", "CLEANUP: Finished. Removed $count sets of orphaned files.")
            } catch (e: Exception) {
                Log.e("SettingsVM", "CLEANUP CRITICAL ERROR", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Cleanup failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun cleanupFailedDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val removed = repository.cleanupFailedDownloads(deleteFile = true)
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Removed $removed failed download(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Failed cleanup error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                refreshCleanupAssistant()
            }
        }
    }

    fun cleanupOldCompletedDownloads(days: Int = 7) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val removed = repository.cleanupOldCompletedDownloads(days = days, deleteFile = true)
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Removed $removed old completed download(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Old cleanup failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                refreshCleanupAssistant()
            }
        }
    }

    fun refreshCleanupAssistant() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (partials, failed, oldCompleted) = repository.listCleanupCandidates(oldCompletedDays = 7)
                withContext(Dispatchers.Main) {
                    _uiState.value = _uiState.value.copy(
                        cleanupPartialsCount = partials,
                        cleanupFailedCount = failed,
                        cleanupOldCompletedCount = oldCompleted
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    fun nukeEverything() {
        dismissNukeDialog()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Log.d("SettingsVM", "NUCLEAR: Starting full wipe...")
                val token = "token:${repository.getRpcToken()}"
                
                // 1. Stop and remove all Aria2 tasks
                try {
                    ariaRpc.executeString("aria2.purgeDownloadResult", token)
                    val activeResp = ariaRpc.tellActive(token)
                    
                    activeResp.body()?.result?.forEach { task ->
                        ariaRpc.executeString("aria2.forceRemove", token, task.gid)
                    }
                } catch (e: Exception) {
                    Log.e("SettingsVM", "Error stopping Aria2 tasks", e)
                }
                
                // 2. Wipe the download directory (Downloads/Rabbit)
                val downloadDir = getRabbitDir()
                if (downloadDir.exists()) {
                    downloadDir.listFiles()?.forEach { file ->
                        try {
                            if (file.isFile) file.delete() else file.deleteRecursively()
                        } catch (e: Exception) {
                            Log.e("SettingsVM", "NUCLEAR ERROR (file): ${e.message}")
                        }
                    }
                }
                
                // 3. Also wipe internal files (sessions, logs, etc.)
                val internalDir = getApplication<Application>().getExternalFilesDir(null)
                internalDir?.let { dir ->
                    dir.listFiles()?.forEach { file ->
                        try {
                            if (file.isFile) file.delete() else file.deleteRecursively()
                        } catch (e: Exception) {
                            Log.e("SettingsVM", "NUCLEAR ERROR (internal): ${e.message}")
                        }
                    }
                }
                
                // 3. Clear database
                try {
                    repository.deleteAllDownloads()
                } catch (e: Exception) {
                    Log.e("SettingsVM", "NUCLEAR ERROR (DB)", e)
                }
                
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "All data wiped successfully", Toast.LENGTH_SHORT).show()
                }
                refreshCleanupAssistant()
                Log.d("SettingsVM", "NUCLEAR: Wipe complete.")
            } catch (e: Exception) {
                Log.e("SettingsVM", "NUCLEAR CRITICAL ERROR", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Nuke failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }


    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return SettingsViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}

