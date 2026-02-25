@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.rabbit.downloader.data.Download
import com.rabbit.downloader.network.model.Aria2Task
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.DebugTasksViewModel

@Composable
fun DebugTasksScreen(navController: NavController) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: DebugTasksViewModel = viewModel(
        factory = DebugTasksViewModel.Factory(application)
    )
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Debug Task Inspector") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Button(
                        onClick = { viewModel.refresh() },
                        enabled = !uiState.isLoading,
                        modifier = Modifier.padding(end = AppSpacing.sm)
                    ) {
                        Text(if (uiState.isLoading) "Loading..." else "Refresh")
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
                .padding(SettingsUiTokens.rowPaddingHorizontal),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            item {
                Text(
                    text = "Last updated: ${uiState.lastUpdated.ifBlank { "--" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!uiState.errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Text(
                        text = uiState.errorMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.generateDemoData() },
                        enabled = !uiState.isLoading,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 38.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 10.dp,
                            vertical = 6.dp
                        )
                    ) {
                        Text("Generate Demo Data", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { viewModel.clearDemoData() },
                        enabled = !uiState.isLoading,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 38.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 10.dp,
                            vertical = 6.dp
                        )
                    ) {
                        Text("Clear Demo Data", fontSize = 12.sp)
                    }
                }
            }

            item {
                SectionTitle("DB Tasks (${uiState.dbTasks.size})")
            }
            items(uiState.dbTasks, key = { "db_${it.id}" }) { task ->
                DbTaskRow(task)
            }

            item {
                SectionTitle("Engine Active (${uiState.engineActive.size})")
            }
            items(uiState.engineActive, key = { "a_${it.gid}" }) { task ->
                EngineTaskRow(task)
            }

            item {
                SectionTitle("Engine Waiting (${uiState.engineWaiting.size})")
            }
            items(uiState.engineWaiting, key = { "w_${it.gid}" }) { task ->
                EngineTaskRow(task)
            }

            item {
                SectionTitle("Engine Stopped (${uiState.engineStopped.size})")
            }
            items(uiState.engineStopped, key = { "s_${it.gid}" }) { task ->
                EngineTaskRow(task)
            }

            item {
                SectionTitle("Engine-Only Tasks (${uiState.engineOnlyTasks.size})")
            }
            item {
                Button(
                    onClick = { viewModel.removeEngineOnlyTasks() },
                    enabled = !uiState.isLoading && uiState.engineOnlyTasks.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Remove Engine-Only Tasks")
                }
            }
            if (uiState.lastRemovalResults.isNotEmpty()) {
                item {
                    SectionTitle("Last Removal Results (${uiState.lastRemovalResults.size})")
                }
                items(uiState.lastRemovalResults, key = { "r_${it.gid}" }) { result ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (result.removed) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                            }
                        )
                    ) {
                        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs)) {
                            Text("gid=${result.gid}", style = MaterialTheme.typography.labelSmall)
                            Text(
                                text = if (result.removed) "REMOVED" else "REMAINING",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (result.removed) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = result.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            items(uiState.engineOnlyTasks, key = { "o_${it.gid}" }) { task ->
                EngineTaskRow(task)
            }

            item {
                SectionTitle("Metadata Discovery Orphans (${uiState.metadataDiscoveryOrphans.size})")
            }
            items(uiState.metadataDiscoveryOrphans, key = { "m_${it.gid}" }) { task ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
                    )
                ) {
                    Column(modifier = Modifier.padding(AppSpacing.md)) {
                        Text(
                            text = "Ignoring orphaned task ${task.gid} as it appears to be a metadata discovery task.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Column {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(AppSpacing.xs))
        Divider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun DbTaskRow(task: Download) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs)) {
            Text("id=${task.id} gid=${task.gid ?: "null"}", style = MaterialTheme.typography.labelSmall)
            Text("status=${task.status ?: "null"} engine=${task.engine ?: "null"} progress=${"%.1f".format(task.progress)}", style = MaterialTheme.typography.labelSmall)
            Text(
                text = task.title ?: "(no title)",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EngineTaskRow(task: Aria2Task) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("gid=${task.gid}", style = MaterialTheme.typography.labelSmall)
                Text("status=${task.status}", style = MaterialTheme.typography.labelSmall)
                Text(
                    text = task.bittorrent?.info?.name ?: task.files?.firstOrNull()?.path ?: "(no name)",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            Text(
                text = "${task.completedLength}/${task.totalLength}",
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
