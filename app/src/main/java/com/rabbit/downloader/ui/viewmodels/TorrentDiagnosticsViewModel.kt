package com.rabbit.downloader.ui.viewmodels

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.DownloadRepository
import com.rabbit.downloader.network.AriaRpcService
import com.rabbit.downloader.network.AriaTaskSnapshotService
import com.rabbit.downloader.network.model.Aria2Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TorrentDiagnosticsTaskRow(
    val gid: String,
    val name: String,
    val status: String,
    val connections: Int,
    val seeders: Int,
    val downloadSpeed: Long,
    val trackers: Int,
    val errorCode: String?,
    val errorMessage: String?
)

data class TorrentDiagnosticsUiState(
    val isLoading: Boolean = false,
    val rpcReachable: Boolean = false,
    val internetValidated: Boolean = false,
    val transportLabel: String = "Unknown",
    val networkMetered: Boolean = false,
    val wifiOnlyEnabled: Boolean = false,
    val dhtEnabled: String = "Unknown",
    val dht6Enabled: String = "Unknown",
    val trackerCountConfigured: Int = 0,
    val totalTorrentTasks: Int = 0,
    val activeTorrentTasks: Int = 0,
    val totalConnections: Int = 0,
    val totalDownloadSpeed: Long = 0L,
    val tasks: List<TorrentDiagnosticsTaskRow> = emptyList(),
    val hints: List<String> = emptyList(),
    val lastUpdated: String = "",
    val errorMessage: String? = null
)

class TorrentDiagnosticsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DownloadRepository by lazy {
        DownloadRepository(AppDatabase.getDatabase(application).appDao(), application)
    }
    private val ariaRpc = AriaRpcService()
    private val snapshotService = AriaTaskSnapshotService(ariaRpc)
    private val _uiState = MutableStateFlow(TorrentDiagnosticsUiState())
    val uiState: StateFlow<TorrentDiagnosticsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val network = cm.activeNetwork
                val caps = cm.getNetworkCapabilities(network)
                val internetValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                val isCell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                val transportLabel = when {
                    isWifi -> "Wi-Fi"
                    isCell -> "Mobile data"
                    isVpn -> "VPN"
                    else -> "Other/Unknown"
                }
                val networkMetered = cm.isActiveNetworkMetered

                val wifiOnly = repository.getSetting("wifi_only", "false")?.toBoolean() ?: false
                val token = "token:${repository.getRpcToken()}"

                var rpcReachable = false
                var dhtEnabled = "Unknown"
                var dht6Enabled = "Unknown"
                var trackerCountConfigured = 0

                try {
                    val optionsResp = ariaRpc.getGlobalOption(token)
                    if (optionsResp.isSuccessful) {
                        rpcReachable = true
                        val options = optionsResp.body()?.result.orEmpty()
                        dhtEnabled = options["enable-dht"] ?: "Unknown"
                        dht6Enabled = options["enable-dht6"] ?: "Unknown"
                        trackerCountConfigured = options["bt-tracker"]
                            ?.split(",")
                            ?.map { it.trim() }
                            ?.count { it.isNotBlank() }
                            ?: 0
                    }
                } catch (_: Exception) {
                    rpcReachable = false
                }

                val torrents = if (rpcReachable) {
                    val snap = snapshotService.fetch(token, waitingLimit = 300, stoppedLimit = 100)
                    (snap.active + snap.waiting + snap.stopped)
                        .filter { it.bittorrent != null || it.infoHash?.isNotBlank() == true }
                        .distinctBy { it.gid }
                } else {
                    emptyList()
                }

                val rows = torrents.map { it.toRow() }.sortedByDescending { it.downloadSpeed }
                val totalConnections = rows.sumOf { it.connections }
                val totalDownloadSpeed = rows.sumOf { it.downloadSpeed }
                val activeTorrentTasks = rows.count { it.status == "active" || it.status == "waiting" }

                val hints = buildHints(
                    rpcReachable = rpcReachable,
                    internetValidated = internetValidated,
                    wifiOnly = wifiOnly,
                    isWifi = isWifi,
                    rows = rows,
                    dhtEnabled = dhtEnabled,
                    dht6Enabled = dht6Enabled,
                    trackerCountConfigured = trackerCountConfigured
                )

                val now = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                _uiState.value = TorrentDiagnosticsUiState(
                    isLoading = false,
                    rpcReachable = rpcReachable,
                    internetValidated = internetValidated,
                    transportLabel = transportLabel,
                    networkMetered = networkMetered,
                    wifiOnlyEnabled = wifiOnly,
                    dhtEnabled = dhtEnabled,
                    dht6Enabled = dht6Enabled,
                    trackerCountConfigured = trackerCountConfigured,
                    totalTorrentTasks = rows.size,
                    activeTorrentTasks = activeTorrentTasks,
                    totalConnections = totalConnections,
                    totalDownloadSpeed = totalDownloadSpeed,
                    tasks = rows.take(12),
                    hints = hints,
                    lastUpdated = now
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "Failed to load diagnostics"
                )
            }
        }
    }

    private fun buildHints(
        rpcReachable: Boolean,
        internetValidated: Boolean,
        wifiOnly: Boolean,
        isWifi: Boolean,
        rows: List<TorrentDiagnosticsTaskRow>,
        dhtEnabled: String,
        dht6Enabled: String,
        trackerCountConfigured: Int
    ): List<String> {
        val hints = mutableListOf<String>()
        if (!internetValidated) {
            hints += "Internet is not validated. Check captive portal, VPN, or DNS settings."
        }
        if (!rpcReachable) {
            hints += "aria2 RPC is unreachable. Restart app/engine and retry diagnostics."
            return hints
        }
        if (wifiOnly && !isWifi) {
            hints += "Wi-Fi Only is enabled while current network is not Wi-Fi. Torrents may stay waiting."
        }
        if (trackerCountConfigured == 0) {
            hints += "No BitTorrent trackers configured. Add HTTP/HTTPS + UDP trackers."
        }
        if (dhtEnabled != "true" && dht6Enabled != "true") {
            hints += "Both DHT and DHT6 are disabled. Magnet metadata discovery may fail."
        }
        val activeRows = rows.filter { it.status == "active" || it.status == "waiting" }
        if (activeRows.isNotEmpty()) {
            val withConnections = activeRows.count { it.connections > 0 }
            val withSpeed = activeRows.count { it.downloadSpeed > 0 }
            if (withConnections == 0) {
                hints += "No peer connections on active/waiting torrents. Network may block torrent traffic (ports/UDP)."
            } else if (withSpeed == 0) {
                hints += "Peers connected but no download speed. Try different torrent or trackers, then refresh."
            }
        } else if (rows.isEmpty()) {
            hints += "No torrent tasks found in engine. Start a magnet or .torrent and refresh this page."
        }
        val recentErrors = rows.filter { !it.errorCode.isNullOrBlank() }
        if (recentErrors.isNotEmpty()) {
            hints += "Engine reports torrent errors on ${recentErrors.size} task(s). Open row details below."
        }
        if (hints.isEmpty()) {
            hints += "No obvious blockers detected. If issue persists, test another network and compare results."
        }
        return hints
    }

    private fun Aria2Task.toRow(): TorrentDiagnosticsTaskRow {
        val trackers = bittorrent?.announceList.orEmpty().flatten().map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val derivedName = bittorrent?.info?.name
            ?: files?.firstOrNull()?.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Torrent $gid"
        return TorrentDiagnosticsTaskRow(
            gid = gid,
            name = derivedName,
            status = status,
            connections = connections?.toIntOrNull() ?: 0,
            seeders = numSeeders?.toIntOrNull() ?: 0,
            downloadSpeed = downloadSpeed.toLongOrNull() ?: 0L,
            trackers = trackers.size,
            errorCode = errorCode,
            errorMessage = errorMessage
        )
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(TorrentDiagnosticsViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return TorrentDiagnosticsViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
