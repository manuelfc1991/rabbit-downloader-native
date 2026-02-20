package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.rabbit.downloader.ui.viewmodels.TorrentDiagnosticsTaskRow
import com.rabbit.downloader.ui.viewmodels.TorrentDiagnosticsViewModel
import java.util.Locale

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TorrentDiagnosticsScreen(navController: NavController) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val viewModel: TorrentDiagnosticsViewModel = viewModel(
        factory = TorrentDiagnosticsViewModel.Factory(app)
    )
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Torrent Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                if (uiState.isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            item {
                StatCard(
                    title = "Network",
                    lines = listOf(
                        "Internet validated: ${uiState.internetValidated}",
                        "Transport: ${uiState.transportLabel}",
                        "Metered: ${uiState.networkMetered}",
                        "Wi-Fi only setting: ${uiState.wifiOnlyEnabled}"
                    )
                )
            }

            item {
                StatCard(
                    title = "Engine",
                    lines = listOf(
                        "RPC reachable: ${uiState.rpcReachable}",
                        "DHT: ${uiState.dhtEnabled}",
                        "DHT6: ${uiState.dht6Enabled}",
                        "Configured trackers: ${uiState.trackerCountConfigured}"
                    )
                )
            }

            item {
                StatCard(
                    title = "Torrent Snapshot",
                    lines = listOf(
                        "Total torrent tasks: ${uiState.totalTorrentTasks}",
                        "Active/waiting torrents: ${uiState.activeTorrentTasks}",
                        "Total peer connections: ${uiState.totalConnections}",
                        "Aggregate download speed: ${formatSpeed(uiState.totalDownloadSpeed)}",
                        "Last updated: ${uiState.lastUpdated.ifBlank { "--" }}"
                    )
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Hints", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        uiState.hints.forEach { hint ->
                            Text("• $hint", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                        uiState.errorMessage?.let {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text("Error: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Torrent Tasks (Top 12)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            items(uiState.tasks, key = { it.gid }) { task ->
                TaskRowCard(task = task)
            }
        }
    }
}

@Composable
private fun StatCard(title: String, lines: List<String>) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            lines.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun TaskRowCard(task: TorrentDiagnosticsTaskRow) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                task.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text("Status: ${task.status} • GID: ${task.gid}", style = MaterialTheme.typography.bodySmall)
            Text(
                "Peers: ${task.connections} • Seeders: ${task.seeders} • DL: ${formatSpeed(task.downloadSpeed)} • Trackers: ${task.trackers}",
                style = MaterialTheme.typography.bodySmall
            )
            if (!task.errorCode.isNullOrBlank() || !task.errorMessage.isNullOrBlank()) {
                Text(
                    "Error ${task.errorCode ?: "-"}: ${task.errorMessage ?: "Unknown"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0 B/s"
    val kb = 1024.0
    val mb = kb * 1024.0
    return when {
        bytesPerSec >= mb -> String.format(Locale.US, "%.2f MB/s", bytesPerSec / mb)
        bytesPerSec >= kb -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / kb)
        else -> "$bytesPerSec B/s"
    }
}
