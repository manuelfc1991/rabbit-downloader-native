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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Divider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.rabbit.downloader.ui.theme.AppShape
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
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

    val riskScore = buildRiskScore(
        internetValidated = uiState.internetValidated,
        rpcReachable = uiState.rpcReachable,
        totalTorrentTasks = uiState.totalTorrentTasks,
        activeTorrentTasks = uiState.activeTorrentTasks,
        totalConnections = uiState.totalConnections,
        totalDownloadSpeed = uiState.totalDownloadSpeed,
        hints = uiState.hints
    )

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
                .padding(horizontal = SettingsUiTokens.listHorizontalPadding),
            contentPadding = PaddingValues(top = AppSpacing.lg, bottom = AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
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
                HealthCard(
                    riskScore = riskScore,
                    rpcReachable = uiState.rpcReachable,
                    internetValidated = uiState.internetValidated,
                    lastUpdated = uiState.lastUpdated.ifBlank { "--" }
                )
            }

            item {
                StatCard(
                    title = "Network",
                    entries = listOf(
                        "Transport" to uiState.transportLabel,
                        "Internet" to yesNo(uiState.internetValidated, "Validated", "Not validated"),
                        "Metered" to yesNo(uiState.networkMetered, "Yes", "No"),
                        "Wi-Fi only" to yesNo(uiState.wifiOnlyEnabled)
                    )
                )
            }

            item {
                StatCard(
                    title = "Engine",
                    entries = listOf(
                        "RPC reachable" to yesNo(uiState.rpcReachable),
                        "DHT" to uiState.dhtEnabled.uppercase(Locale.US),
                        "DHT6" to uiState.dht6Enabled.uppercase(Locale.US),
                        "Configured trackers" to uiState.trackerCountConfigured.toString()
                    )
                )
            }

            item {
                StatCard(
                    title = "Torrent Snapshot",
                    entries = listOf(
                        "Total torrents" to uiState.totalTorrentTasks.toString(),
                        "Active/waiting" to uiState.activeTorrentTasks.toString(),
                        "Peer connections" to uiState.totalConnections.toString(),
                        "Download speed" to formatSpeed(uiState.totalDownloadSpeed)
                    )
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        Text("Hints", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        uiState.hints.forEach { hint ->
                            Text(
                                "• $hint",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        uiState.errorMessage?.let {
                            Spacer(modifier = Modifier.height(AppSpacing.xxs))
                            Text(
                                "Error: $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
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

            if (uiState.tasks.isEmpty() && !uiState.isLoading) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Text(
                            text = "No torrent tasks found. Start a magnet or .torrent download, then refresh.",
                            modifier = Modifier.padding(AppSpacing.md),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else {
                items(uiState.tasks, key = { it.gid }) { task ->
                    TaskRowCard(task = task)
                }
            }
        }
    }
}

@Composable
private fun HealthCard(
    riskScore: Int,
    rpcReachable: Boolean,
    internetValidated: Boolean,
    lastUpdated: String
) {
    val statusLabel = when {
        riskScore >= 5 -> "Critical"
        riskScore >= 3 -> "Needs Attention"
        else -> "Healthy"
    }
    val statusColor = when (statusLabel) {
        "Critical" -> MaterialTheme.colorScheme.errorContainer
        "Needs Attention" -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val statusOnColor = when (statusLabel) {
        "Critical" -> MaterialTheme.colorScheme.onErrorContainer
        "Needs Attention" -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    Text(
                        "Overall Health",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Last updated: $lastUpdated",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Surface(
                    color = statusColor,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = statusLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusOnColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Text(
                text = "RPC ${yesNo(rpcReachable, "OK", "Fail")} • Internet ${yesNo(internetValidated, "OK", "Fail")} • Risk score $riskScore",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun StatCard(title: String, entries: List<Pair<String, String>>) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            entries.forEach { (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.width(AppSpacing.sm))
                    Text(
                        value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskRowCard(task: TorrentDiagnosticsTaskRow) {
    val statusLabel = task.status.lowercase(Locale.US)
    val statusContainer = when (statusLabel) {
        "active" -> MaterialTheme.colorScheme.primaryContainer
        "waiting", "paused" -> MaterialTheme.colorScheme.tertiaryContainer
        "complete" -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val statusContent = when (statusLabel) {
        "active" -> MaterialTheme.colorScheme.onPrimaryContainer
        "waiting", "paused" -> MaterialTheme.colorScheme.onTertiaryContainer
        "complete" -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    task.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(AppSpacing.sm))
                Surface(
                    color = statusContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.chip)
                ) {
                    Text(
                        text = task.status.uppercase(Locale.US),
                        modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xxs),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusContent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                "GID ${task.gid}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Peers ${task.connections}", style = MaterialTheme.typography.bodySmall)
                Text("Seeders ${task.seeders}", style = MaterialTheme.typography.bodySmall)
                Text("Trackers ${task.trackers}", style = MaterialTheme.typography.bodySmall)
                Text(formatSpeed(task.downloadSpeed), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }

            if (task.downloadSpeed <= 0L && (statusLabel == "active" || statusLabel == "waiting")) {
                Text(
                    text = "No active download speed. Check trackers and peer availability.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!task.errorCode.isNullOrBlank() || !task.errorMessage.isNullOrBlank()) {
                Divider(color = MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                Text(
                    "Error ${task.errorCode ?: "-"}: ${task.errorMessage ?: "Unknown"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun buildRiskScore(
    internetValidated: Boolean,
    rpcReachable: Boolean,
    totalTorrentTasks: Int,
    activeTorrentTasks: Int,
    totalConnections: Int,
    totalDownloadSpeed: Long,
    hints: List<String>
): Int {
    var score = 0
    if (!internetValidated) score += 2
    if (!rpcReachable) score += 3
    if (totalTorrentTasks > 0 && activeTorrentTasks > 0 && totalConnections == 0) score += 2
    if (totalTorrentTasks > 0 && activeTorrentTasks > 0 && totalDownloadSpeed <= 0L) score += 1
    if (hints.any { it.contains("error", ignoreCase = true) }) score += 1
    return score
}

private fun yesNo(value: Boolean, whenTrue: String = "Yes", whenFalse: String = "No"): String {
    return if (value) whenTrue else whenFalse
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
