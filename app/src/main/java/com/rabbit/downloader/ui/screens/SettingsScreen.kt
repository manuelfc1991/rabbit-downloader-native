@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.rabbit.downloader.ui.theme.AppElevation
import com.rabbit.downloader.ui.theme.AppShape
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsProfile
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

private enum class SettingsPageCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    MODE_PROFILE("Mode & Profile", "Switch Basic/Advanced and apply quick presets", Icons.Default.Tune),
    APPEARANCE("Appearance", "Theme, dark mode, and haptic feel", Icons.Default.Palette),
    ORGANIZATION("Organization", "Auto-categorize and media list behavior", Icons.Default.Folder),
    SMART_SCHEDULING("Smart Scheduling", "Night Owl time window controls", Icons.Default.AccessTime),
    NETWORK_BATTERY("Network & Battery", "Wi-Fi, battery guard, and network rules", Icons.Default.Wifi),
    PERFORMANCE("Performance", "Concurrency, limits, and speed controls", Icons.Default.Speed),
    DIAGNOSTICS("Diagnostics", "Debug tools and self-tests", Icons.Default.BugReport),
    MAINTENANCE("Maintenance", "Engine updates and cleanup utilities", Icons.Default.Build),
    SECURITY_PRIVACY("Security & Privacy", "App lock and sensitive settings", Icons.Default.Security),
    REMOTE_ACCESS("Remote Access", "RPC host/token and remote controls", Icons.Default.Dns)
}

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
    var selectedCategory by rememberSaveable { mutableStateOf<SettingsPageCategory?>(null) }
    val showAdvanced = uiState.showAdvancedSettings

    LaunchedEffect(showAdvanced, selectedCategory) {
        val advancedOnly = selectedCategory == SettingsPageCategory.DIAGNOSTICS ||
            selectedCategory == SettingsPageCategory.MAINTENANCE
        if (advancedOnly && !showAdvanced) {
            selectedCategory = null
        }
    }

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

    BackHandler {
        if (selectedCategory != null) {
            selectedCategory = null
        } else {
            if (backHandled) return@BackHandler
            backHandled = true
            val poppedToDashboard = navController.popBackStack(Screen.Dashboard.route, false)
            if (!poppedToDashboard) {
                navController.navigate(Screen.Dashboard.route) {
                    launchSingleTop = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(selectedCategory?.title ?: "Settings") },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = {
                        if (selectedCategory != null) {
                            selectedCategory = null
                        } else {
                            if (backHandled) return@IconButton
                            backHandled = true
                            val poppedToDashboard = navController.popBackStack(Screen.Dashboard.route, false)
                            if (!poppedToDashboard) {
                                navController.navigate(Screen.Dashboard.route) {
                                    launchSingleTop = true
                                }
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
                .padding(horizontal = SettingsUiTokens.listHorizontalPadding),
            contentPadding = PaddingValues(
                top = SettingsUiTokens.listTopPadding,
                bottom = SettingsUiTokens.listBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(SettingsUiTokens.sectionSpacing)
        ) {
            if (selectedCategory == null) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(SettingsUiTokens.categoryGap)
                    ) {
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.chip),
                            color = MaterialTheme.colorScheme.surfaceColorAtElevation(AppElevation.sectionCard)
                        ) {
                            Text(
                                text = if (showAdvanced) {
                                    "Advanced Mode is ON. All categories are available."
                                } else {
                                    "Advanced Mode is OFF. Diagnostics and Maintenance are locked."
                                },
                                modifier = Modifier.padding(
                                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                                    vertical = SettingsUiTokens.categoryHeaderPadding
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val items = SettingsPageCategory.entries
                        items.forEach { category ->
                            val advancedLocked = !showAdvanced &&
                                (category == SettingsPageCategory.DIAGNOSTICS || category == SettingsPageCategory.MAINTENANCE)
                            SettingsCategoryNavCard(
                                category = category,
                                locked = advancedLocked,
                                onClick = { selectedCategory = category }
                            )
                        }
                    }
                }
            } else {
                when (selectedCategory) {
                    SettingsPageCategory.MODE_PROFILE -> item {
                        ModeProfileSection(
                            showAdvanced = showAdvanced,
                            selectedProfile = selectedProfile,
                            onSelectedProfileChanged = { selectedProfile = it },
                            onShowAdvancedChanged = { viewModel.updateShowAdvancedSettings(it) },
                            onApplyProfile = { viewModel.applyProfile(it) }
                        )
                    }
                    SettingsPageCategory.APPEARANCE -> item {
                        AppearanceSettingsSection(uiState = uiState, viewModel = viewModel)
                    }
                    SettingsPageCategory.ORGANIZATION -> item {
                        MediaMetadataSettingsSection(uiState = uiState, viewModel = viewModel)
                    }
                    SettingsPageCategory.SMART_SCHEDULING -> item {
                        SmartSchedulingSection(uiState = uiState, viewModel = viewModel)
                    }
                    SettingsPageCategory.NETWORK_BATTERY -> item {
                        NetworkBatterySection(
                            uiState = uiState,
                            viewModel = viewModel,
                            showAdvanced = showAdvanced,
                            onShowUserAgentDialog = { showUserAgentDialog.value = true }
                        )
                    }
                    SettingsPageCategory.PERFORMANCE -> item {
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
                    SettingsPageCategory.DIAGNOSTICS -> item {
                        DiagnosticsSection(
                            uiState = uiState,
                            viewModel = viewModel,
                            showAdvanced = showAdvanced,
                            onOpenTorrentDiagnostics = { navController.navigate(Screen.TorrentDiagnostics.route) },
                            onOpenDebugTasks = { navController.navigate(Screen.DebugTasks.route) }
                        )
                    }
                    SettingsPageCategory.MAINTENANCE -> item {
                        MaintenanceSection(uiState = uiState, viewModel = viewModel)
                    }
                    SettingsPageCategory.SECURITY_PRIVACY -> item {
                        SecurityPrivacySection(
                            uiState = uiState,
                            viewModel = viewModel,
                            onOpenNetworkTransparency = { navController.navigate(Screen.NetworkTransparency.route) }
                        )
                    }
                    SettingsPageCategory.REMOTE_ACCESS -> item {
                        RemoteAccessSection(
                            context = context,
                            uiState = uiState,
                            viewModel = viewModel,
                            showAdvanced = showAdvanced
                        )
                    }
                    null -> Unit
                }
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

@Composable
private fun SettingsCategoryNavCard(
    category: SettingsPageCategory,
    locked: Boolean,
    onClick: () -> Unit
) {
    val unlockedChipColor = MaterialTheme.colorScheme.primary
    val unlockedIconTint = MaterialTheme.colorScheme.onPrimary

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (locked) 0.72f else 1f)
            .clickable(enabled = !locked, onClick = onClick),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(AppElevation.sectionCard)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                    vertical = SettingsUiTokens.rowPaddingVertical
                ),
            horizontalArrangement = Arrangement.spacedBy(SettingsUiTokens.rowPaddingVertical),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(SettingsUiTokens.iconChipSize),
                shape = androidx.compose.foundation.shape.CircleShape,
                color = if (locked) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    unlockedChipColor
                }
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    modifier = Modifier.padding(SettingsUiTokens.categoryHeaderPadding),
                    tint = if (locked) MaterialTheme.colorScheme.onSurfaceVariant else unlockedIconTint
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.xxs)) {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (locked) {
                        "Enable Advanced Mode in Mode & Profile to open"
                    } else {
                        category.subtitle
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (locked) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.pill),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = "Advanced",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ModeProfileSection(
    showAdvanced: Boolean,
    selectedProfile: String,
    onSelectedProfileChanged: (String) -> Unit,
    onShowAdvancedChanged: (Boolean) -> Unit,
    onApplyProfile: (SettingsProfile) -> Unit
) {
    SettingsCategory(
        title = "Mode & Profile",
        headingColor = MaterialTheme.colorScheme.primary
    ) {
        Column(
            modifier = Modifier.padding(SettingsUiTokens.rowPaddingHorizontal),
            verticalArrangement = Arrangement.spacedBy(SettingsUiTokens.rowPaddingVertical)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(AppShape.chip),
                color = MaterialTheme.colorScheme.surfaceColorAtElevation(AppElevation.nestedSurface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = SettingsUiTokens.rowPaddingHorizontal,
                            vertical = SettingsUiTokens.categoryHeaderPadding
                        ),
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
                        onCheckedChange = onShowAdvancedChanged,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                    )
                }
            }
            if (showAdvanced) {
                Text("Quick Profiles", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(SettingsUiTokens.categoryHeaderPadding)) {
                    SettingsProfile.values().forEach { profile ->
                        val selected = selectedProfile == profile.name
                        if (selected) {
                            Button(
                                onClick = { onSelectedProfileChanged(profile.name) },
                                modifier = Modifier.height(SettingsUiTokens.profileButtonHeight)
                            ) {
                                Text(profile.name.lowercase().replaceFirstChar { it.uppercase() })
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectedProfileChanged(profile.name) },
                                modifier = Modifier.height(SettingsUiTokens.profileButtonHeight)
                            ) {
                                Text(profile.name.lowercase().replaceFirstChar { it.uppercase() })
                            }
                        }
                    }
                }
                Button(
                    onClick = { onApplyProfile(SettingsProfile.valueOf(selectedProfile)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apply ${selectedProfile.lowercase().replaceFirstChar { it.uppercase() }} Profile")
                }
            } else {
                Button(
                    onClick = { onApplyProfile(SettingsProfile.BALANCED) },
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
