@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.rabbit.downloader.ui.navigation.Screen
import com.rabbit.downloader.ui.screens.settings.AppearanceSettingsSection
import com.rabbit.downloader.ui.screens.settings.DiagnosticsSection
import com.rabbit.downloader.ui.screens.settings.MaintenanceSection
import com.rabbit.downloader.ui.screens.settings.MediaMetadataSettingsSection
import com.rabbit.downloader.ui.screens.settings.NetworkBatterySection
import com.rabbit.downloader.ui.screens.settings.PerformanceSettingsSection
import com.rabbit.downloader.ui.screens.settings.RemoteAccessSection
import com.rabbit.downloader.ui.screens.settings.SecurityPrivacySection
import com.rabbit.downloader.ui.screens.settings.SettingsCategory
import com.rabbit.downloader.ui.screens.settings.SmartSchedulingSection
import com.rabbit.downloader.ui.screens.settings.UserAgentSelectionDialog
import com.rabbit.downloader.ui.viewmodels.SettingsProfile
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

@Composable
fun SettingsScreen(
    navController: NavController,
    seedingEnabled: Boolean = false
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(application)
    )

    val uiState by viewModel.uiState.collectAsState()
    val showClearPartialsDialog by viewModel.showClearPartialsDialog.collectAsState()
    val showNukeDialog by viewModel.showNukeDialog.collectAsState()
    val showUserAgentDialog = remember { mutableStateOf(false) }
    var backHandled by rememberSaveable { mutableStateOf(false) }
    var selectedProfile by rememberSaveable { mutableStateOf(SettingsProfile.BALANCED.name) }
    val showAdvanced = uiState.showAdvancedSettings

    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkRabbitMagicStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.checkRabbitMagicStatus()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = {
                        if (backHandled) return@IconButton
                        backHandled = true

                        val poppedToDashboard = navController.popBackStack(Screen.Dashboard.route, false)
                        if (!poppedToDashboard) {
                            navController.navigate(Screen.Dashboard.route) {
                                launchSingleTop = true
                            }
                        }
                    }) {
                        androidx.compose.material3.Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item {
                SettingsCategory(
                    title = "Configuration",
                    headingColor = MaterialTheme.colorScheme.primary
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(if (showAdvanced) "Advanced Mode" else "Basic Mode")
                                    Text(
                                        text = if (showAdvanced) "All settings visible" else "Essential settings only",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = showAdvanced,
                                    onCheckedChange = { viewModel.updateShowAdvancedSettings(it) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                                        checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    )
                                )
                            }
                        }
                        if (showAdvanced) {
                            Text("Quick Profiles", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsProfile.values().forEach { profile ->
                                    val selected = selectedProfile == profile.name
                                    if (selected) {
                                        Button(
                                            onClick = { selectedProfile = profile.name },
                                            modifier = Modifier.height(38.dp)
                                        ) {
                                            Text(profile.name.lowercase().replaceFirstChar { it.uppercase() })
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { selectedProfile = profile.name },
                                            modifier = Modifier.height(38.dp)
                                        ) {
                                            Text(profile.name.lowercase().replaceFirstChar { it.uppercase() })
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = { viewModel.applyProfile(SettingsProfile.valueOf(selectedProfile)) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Apply ${selectedProfile.lowercase().replaceFirstChar { it.uppercase() }} Profile")
                            }
                        } else {
                            Button(
                                onClick = { viewModel.applyProfile(SettingsProfile.BALANCED) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Apply Balanced Defaults")
                            }
                            Text(
                                text = "Tip: Console, diagnostics tools, and deep tuning are in Advanced mode.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { AppearanceSettingsSection(uiState = uiState, viewModel = viewModel) }
            item { MediaMetadataSettingsSection(uiState = uiState, viewModel = viewModel) }
            item { SmartSchedulingSection(uiState = uiState, viewModel = viewModel) }
            item {
                NetworkBatterySection(
                    uiState = uiState,
                    viewModel = viewModel,
                    showAdvanced = showAdvanced,
                    onShowUserAgentDialog = { showUserAgentDialog.value = true }
                )
            }
            item {
                PerformanceSettingsSection(
                    uiState = uiState,
                    viewModel = viewModel,
                    showAdvanced = showAdvanced,
                    seedingEnabled = seedingEnabled,
                    onUseAria2ForYtdlpChanged = { viewModel.updateUseAria2ForYtdlp(it) },
                    onForceCleanStartChanged = { viewModel.updateForceCleanStart(it) },
                    onMaxConcurrentChanged = { viewModel.updateMaxConcurrent(it) },
                    onDownloadLimitChanged = { viewModel.updateDownloadLimit(it) },
                    onUploadLimitChanged = { viewModel.updateUploadLimit(it) },
                    onSeedingChanged = { viewModel.updateSeedingEnabled(it) },
                    onSeedRatioChanged = { viewModel.updateSeedRatio(it) },
                    onReset = { viewModel.resetSection(SettingsSection.PERFORMANCE) }
                )
            }
            if (showAdvanced) {
                item {
                    DiagnosticsSection(
                        uiState = uiState,
                        viewModel = viewModel,
                        showAdvanced = showAdvanced,
                        onOpenTorrentDiagnostics = { navController.navigate(Screen.TorrentDiagnostics.route) },
                        onOpenDebugTasks = { navController.navigate(Screen.DebugTasks.route) }
                    )
                }
                item { MaintenanceSection(uiState = uiState, viewModel = viewModel) }
            }
            item {
                SecurityPrivacySection(
                    uiState = uiState,
                    viewModel = viewModel,
                    onOpenNetworkTransparency = { navController.navigate(Screen.NetworkTransparency.route) }
                )
            }
            item {
                RemoteAccessSection(
                    context = context,
                    uiState = uiState,
                    viewModel = viewModel,
                    showAdvanced = showAdvanced
                )
            }
        }
    }

    if (showClearPartialsDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissClearPartialsDialog() },
            title = { Text("Clear Partial Downloads?") },
            text = { Text("This will delete unfinished orphan downloads (.aria2 + data). This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.clearPartialDownloads() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("DELETE")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissClearPartialsDialog() }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showNukeDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissNukeDialog() },
            title = { Text("NUKE EVERYTHING?") },
            text = { Text("This will stop all downloads, delete all files in the download folder, and clear all history.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.nukeEverything() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("CONFIRM NUKE")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissNukeDialog() }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showUserAgentDialog.value) {
        UserAgentSelectionDialog(
            initialValue = uiState.userAgent,
            onConfirm = { viewModel.updateUserAgent(it) },
            onDismiss = { showUserAgentDialog.value = false }
        )
    }
}
