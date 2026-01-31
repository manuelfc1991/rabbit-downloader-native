package com.rabbit.downloader.ui.viewmodels

import android.app.Application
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
import com.rabbit.downloader.network.Aria2Client
import com.rabbit.downloader.network.model.JsonRpcRequest
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

data class SettingsUiState(
    val maxConcurrentDownloads: String = "3",
    val downloadLimit: String = "0",
    val uploadLimit: String = "0",
    val remoteEnabled: Boolean = false,
    val darkMode: Boolean = true,
    val autoTheme: Boolean = false,
    val wifiOnly: Boolean = false,
    val batteryGuard: Boolean = true,
    val nightOwlEnabled: Boolean = false,
    val nightOwlStart: String = "22:00",
    val nightOwlEnd: String = "06:00",
    val autoCategory: Boolean = false,
    val hideQualityPreview: Boolean = false,
    val seedRatio: String = "1.0",
    val localIp: String = "Detecting...",
    val rpcToken: String = "Loading..."
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    // Lazy init to avoid blocking main thread in init
    private val repository: DownloadRepository by lazy {
        val database = AppDatabase.getDatabase(application)
        DownloadRepository(database.appDao(), application)
    }


    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    // Maintenance Dialogs
    private val _showClearPartialsDialog = MutableStateFlow(false)
    val showClearPartialsDialog: StateFlow<Boolean> = _showClearPartialsDialog.asStateFlow()

    private val _showNukeDialog = MutableStateFlow(false)
    val showNukeDialog: StateFlow<Boolean> = _showNukeDialog.asStateFlow()

    init {
        loadSettings()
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
                darkMode = (settings["dark_mode"] ?: "true").toBoolean(),
                autoTheme = (settings["auto_theme"] ?: "false").toBoolean(),
                wifiOnly = (settings["wifi_only"] ?: "false").toBoolean(),
                batteryGuard = (settings["battery_guard"] ?: "true").toBoolean(),
                nightOwlEnabled = (settings["night_owl_enabled"] ?: "false").toBoolean(),
                nightOwlStart = settings["night_owl_start"] ?: "22:00",
                nightOwlEnd = settings["night_owl_end"] ?: "06:00",
                autoCategory = (settings["auto_category"] ?: "false").toBoolean(),
                hideQualityPreview = (settings["hide_quality_preview"] ?: "false").toBoolean(),
                seedRatio = settings["seed_ratio"] ?: "1.0",
                rpcToken = rpcToken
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
    }

    fun updateUploadLimit(value: String) {
        _uiState.value = _uiState.value.copy(uploadLimit = value)
        saveSetting("upload_limit", value)
    }
    
    fun updateRemoteEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(remoteEnabled = enabled)
        saveSetting("remote_enabled", enabled.toString())
        if (enabled) {
            viewModelScope.launch {
                repository.enqueueDownloadWork()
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

    fun updateSeedRatio(value: String) {
        _uiState.value = _uiState.value.copy(seedRatio = value)
        saveSetting("seed_ratio", value)
    }

    fun updateRpcToken(value: String) {
        _uiState.value = _uiState.value.copy(rpcToken = value)
        saveSetting("rpc_token", value)
        // Restarting engine if remote access is on is handled by worker when settings change (if implemented)
        // For now, simple save.
    }

    private fun getRabbitDir(): File {
        val baseDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        return File(baseDir, "Rabbit")
    }

    private fun getLocalIpAddress(): String {
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en.hasMoreElements()) {
                val intf = en.nextElement()
                val enumIpAddr = intf.inetAddresses
                while (enumIpAddr.hasMoreElements()) {
                    val inetAddress = enumIpAddr.nextElement()
                    if (!inetAddress.isLoopbackAddress && inetAddress is Inet4Address) {
                        return inetAddress.hostAddress ?: "Unknown"
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
        return "Unknown"
    }

    private fun saveSetting(key: String, value: String) {
        viewModelScope.launch {
            repository.setSetting(key, value)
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
                    val activeReq = JsonRpcRequest(id = "cleanup_active", method = "aria2.tellActive", params = listOf(token))
                    val activeResp = Aria2Client.service.tellActive(activeReq)
                    
                    val waitingReq = JsonRpcRequest(id = "cleanup_waiting", method = "aria2.tellWaiting", params = listOf(token, 0, 1000))
                    val waitingResp = Aria2Client.service.tellWaiting(waitingReq)
                    
                    val stoppedReq = JsonRpcRequest(id = "cleanup_stopped", method = "aria2.tellStopped", params = listOf(token, 0, 1000))
                    val stoppedResp = Aria2Client.service.tellStopped(stoppedReq)
                    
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
                Log.d("SettingsVM", "CLEANUP: Finished. Removed $count sets of orphaned files.")
            } catch (e: Exception) {
                Log.e("SettingsVM", "CLEANUP CRITICAL ERROR", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(getApplication(), "Cleanup failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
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
                    val purgeReq = JsonRpcRequest(id = "nuke_purge", method = "aria2.purgeDownloadResult", params = listOf(token))
                    Aria2Client.service.executeStringResult(purgeReq)
                    
                    val activeReq = JsonRpcRequest(id = "nuke_active", method = "aria2.tellActive", params = listOf(token))
                    val activeResp = Aria2Client.service.tellActive(activeReq)
                    
                    activeResp.body()?.result?.forEach { task ->
                        val removeReq = JsonRpcRequest(id = "nuke_remove_${task.gid}", method = "aria2.forceRemove", params = listOf(token, task.gid))
                        Aria2Client.service.executeStringResult(removeReq)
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
