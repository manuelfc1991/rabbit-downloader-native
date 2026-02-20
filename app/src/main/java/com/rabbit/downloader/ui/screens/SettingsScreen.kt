@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.rabbit.downloader.ui.screens

import androidx.compose.material3.ExperimentalMaterial3Api
import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rabbit.downloader.ui.navigation.Screen
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel
import java.util.Locale
import android.content.Context
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.content.ClipboardManager
import android.content.ClipData
import android.widget.Toast
import com.rabbit.downloader.util.UserAgentPresets
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner

@Composable
@Suppress("UNUSED_VALUE")
fun SettingsScreen(navController: NavController) {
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
    
    // Live check: Refresh accessibility status whenever the user returns to this screen
    val lifecycleOwner = LocalLifecycleOwner.current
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

    // Initial check
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.checkRabbitMagicStatus()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (backHandled) return@IconButton
                        backHandled = true

                        val poppedToDashboard = navController.popBackStack(Screen.Dashboard.route, false)
                        if (!poppedToDashboard) {
                            navController.navigate(Screen.Dashboard.route) {
                                launchSingleTop = true
                            }
                        }
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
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
            contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item {
                SettingsCategory("Appearance") {
                    SettingSwitchItem(
                        title = "Auto Theme (System)",
                        description = "Follow system light/dark mode settings.",
                        checked = uiState.autoTheme,
                        onCheckedChange = { viewModel.updateAutoTheme(it) }
                    )
                    SettingSwitchItem(
                        title = "Dark Mode",
                        description = "Force dark theme for the entire app.",
                        checked = uiState.darkMode,
                        onCheckedChange = { viewModel.updateDarkMode(it) }
                    )
                    SettingSwitchItem(
                        title = "Haptic Feedback",
                        description = "Vibrate when starting or deleting downloads.",
                        checked = uiState.hapticEnabled,
                        onCheckedChange = { viewModel.updateHapticEnabled(it) }
                    )
                }
            }

            item {
                SettingsCategory("Media & Metadata") {
                    SettingSwitchItem(
                        title = "Auto-Categorize Files",
                        description = "Move files to Downloads/rabbit/Movies, Music, etc.",
                        checked = uiState.autoCategory,
                        onCheckedChange = { viewModel.updateAutoCategory(it) }
                    )
                    SettingSwitchItem(
                        title = "Disable Media List",
                        description = "Disable the 'Available Resolutions' section in media details for a cleaner look.",
                        checked = uiState.hideQualityPreview,
                        onCheckedChange = { viewModel.updateHideQualityPreview(it) }
                    )
                }
            }

            item {
                SettingsCategory("Smart Scheduling") {
                    SettingSwitchItem(
                        title = "Night Owl Mode",
                        description = "Only allow downloads and force dark mode during a specific time range.",
                        checked = uiState.nightOwlEnabled,
                        onCheckedChange = { viewModel.updateNightOwlEnabled(it) }
                    )
                    if (uiState.nightOwlEnabled) {
                        @Suppress("UNUSED_VALUE")
                        var showStartPicker by remember { mutableStateOf(false) }
                        @Suppress("UNUSED_VALUE")
                        var showEndPicker by remember { mutableStateOf(false) }

                        if (showStartPicker) {
                            val initial = uiState.nightOwlStart.split(":")
                            val state = rememberTimePickerState(
                                initialHour = initial[0].toIntOrNull() ?: 0,
                                initialMinute = initial[1].toIntOrNull() ?: 0,
                                is24Hour = false
                            )
                            var isInputMode by remember { mutableStateOf(false) }

                            TimePickerDialog(
                                onDismissRequest = { showStartPicker = false },
                                confirmButton = {
                                    TextButton(onClick = {
                                        viewModel.updateNightOwlStart(String.format(Locale.US, "%02d:%02d", state.hour, state.minute))
                                        showStartPicker = false
                                    }) { Text("OK") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showStartPicker = false }) { Text("Cancel") }
                                }
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (isInputMode) {
                                        TimeInput(state = state)
                                    } else {
                                        TimePicker(state = state)
                                    }
                                    
                                    Spacer(modifier = Modifier.height(8.dp))
                                    
                                    IconButton(
                                        onClick = { isInputMode = !isInputMode },
                                        modifier = Modifier.align(Alignment.Start)
                                    ) {
                                        Icon(
                                            imageVector = if (isInputMode) Icons.Default.AccessTime else Icons.Default.Keyboard,
                                            contentDescription = "Switch Input Mode"
                                        )
                                    }
                                }
                            }
                        }

                        if (showEndPicker) {
                            val initial = uiState.nightOwlEnd.split(":")
                            val state = rememberTimePickerState(
                                initialHour = initial[0].toIntOrNull() ?: 8,
                                initialMinute = initial[1].toIntOrNull() ?: 0,
                                is24Hour = false
                            )
                            var isInputMode by remember { mutableStateOf(false) }

                            TimePickerDialog(
                                onDismissRequest = { showEndPicker = false },
                                confirmButton = {
                                    TextButton(onClick = {
                                        viewModel.updateNightOwlEnd(String.format(Locale.US, "%02d:%02d", state.hour, state.minute))
                                        showEndPicker = false
                                    }) { Text("OK") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showEndPicker = false }) { Text("Cancel") }
                                }
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (isInputMode) {
                                        TimeInput(state = state)
                                    } else {
                                        TimePicker(state = state)
                                    }
                                    
                                    Spacer(modifier = Modifier.height(8.dp))
                                    
                                    IconButton(
                                        onClick = { isInputMode = !isInputMode },
                                        modifier = Modifier.align(Alignment.Start)
                                    ) {
                                        Icon(
                                            imageVector = if (isInputMode) Icons.Default.AccessTime else Icons.Default.Keyboard,
                                            contentDescription = "Switch Input Mode"
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = formatTimeDisplay(uiState.nightOwlStart),
                                onValueChange = { _ -> },
                                label = { Text("Start Time") },
                                modifier = Modifier.weight(1f).clickable { showStartPicker = true },
                                enabled = false,
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            OutlinedTextField(
                                value = formatTimeDisplay(uiState.nightOwlEnd),
                                onValueChange = { _ -> },
                                label = { Text("End Time") },
                                modifier = Modifier.weight(1f).clickable { showEndPicker = true },
                                enabled = false,
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }

            item {
                SettingsCategory("Network & Battery") {
                    // Auto-Link Detection (Accessibility) Status
                    SettingSwitchItem(
                        title = "Auto-Link Detection",
                        description = if (uiState.rabbitMagicEnabled) "Active: Automatically detecting links from clipboard." else "Disabled: Tap to enable smart background detection.",
                        checked = uiState.rabbitMagicEnabled,
                        onCheckedChange = { 
                            viewModel.openAccessibilitySettings() 
                        }
                    )
                    
                    SettingSwitchItem(
                        title = "Wi-Fi Only",
                        description = "Only start or resume downloads when connected to Wi-Fi to save mobile data.",
                        checked = uiState.wifiOnly,
                        onCheckedChange = { viewModel.updateWifiOnly(it) }
                    )
                    SettingSwitchItem(
                        title = "Mobile Data Torrent Compatibility Mode",
                        description = "On mobile data, use HTTP/HTTPS-first trackers with longer timeouts for carrier-restricted networks.",
                        checked = uiState.mobileTorrentCompatMode,
                        onCheckedChange = { viewModel.updateMobileTorrentCompatMode(it) }
                    )
                    SettingSwitchItem(
                        title = "Auto Fallback Mode for Torrents",
                        description = "If metadata discovery fails, retry automatically with HTTP/HTTPS trackers and longer timeout.",
                        checked = uiState.autoTorrentFallbackMode,
                        onCheckedChange = { viewModel.updateAutoTorrentFallbackMode(it) }
                    )
                    SettingSwitchItem(
                        title = "Auto Resume on Network Change",
                        description = "Automatically wake queued/retry downloads when network becomes available.",
                        checked = uiState.autoResumeOnNetworkChange,
                        onCheckedChange = { viewModel.updateAutoResumeOnNetworkChange(it) }
                    )
                    SettingSwitchItem(
                        title = "Category Scheduler Rules",
                        description = "Apply time windows per category (format: HH:mm-HH:mm). Empty means always allowed.",
                        checked = uiState.categorySchedulerEnabled,
                        onCheckedChange = { viewModel.updateCategorySchedulerEnabled(it) }
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.retryBackoffMinutes,
                            onValueChange = {
                                if (it.all { ch -> ch.isDigit() || ch == ',' || ch == ' ' }) {
                                    viewModel.updateRetryBackoffMinutes(it)
                                }
                            },
                            label = { Text("Retry Backoff (min, comma-separated)") },
                            supportingText = { Text("Example: 3,5,10") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        OutlinedTextField(
                            value = uiState.retryMaxAttempts,
                            onValueChange = {
                                if (it.all { ch -> ch.isDigit() }) {
                                    viewModel.updateRetryMaxAttempts(it)
                                }
                            },
                            label = { Text("Max Retry Attempts") },
                            supportingText = { Text("Per download; after this it becomes Error") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                    if (uiState.categorySchedulerEnabled) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = uiState.categoryRuleTorrent,
                                onValueChange = { viewModel.updateCategoryRuleTorrent(it) },
                                label = { Text("Torrent Window") },
                                supportingText = { Text("Example: 00:00-06:00") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = uiState.categoryRuleVideo,
                                onValueChange = { viewModel.updateCategoryRuleVideo(it) },
                                label = { Text("Video Window") },
                                supportingText = { Text("Example: 22:00-08:00") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = uiState.categoryRuleMusic,
                                onValueChange = { viewModel.updateCategoryRuleMusic(it) },
                                label = { Text("Music Window") },
                                supportingText = { Text("Example: 09:00-23:00") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = uiState.categoryRuleOther,
                                onValueChange = { viewModel.updateCategoryRuleOther(it) },
                                label = { Text("Other Window") },
                                supportingText = { Text("Example: 00:00-23:59") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    SettingSwitchItem(
                        title = "Battery Guard (Stop if < 15%)",
                        description = "Pause downloads if battery level drops below 15% to prevent shutdown.",
                        checked = uiState.batteryGuard,
                        onCheckedChange = { viewModel.updateBatteryGuard(it) }
                    )
                    SettingClickableItem(
                        title = "User Agent",
                        description = UserAgentPresets.PRESETS.entries.find { it.value == uiState.userAgent }?.key ?: "Custom",
                        onClick = { showUserAgentDialog.value = true }
                    )
                }
            }

            item {
                SettingsCategory("Performance") {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        SettingSwitchItem(
                            title = "Turbo Download Mode",
                            description = "Use aria2c to accelerate media downloads with multiple connections.",
                            checked = uiState.useAria2ForYtdlp,
                            onCheckedChange = { viewModel.updateUseAria2ForYtdlp(it) }
                        )

                        SettingSwitchItem(
                            title = "Enable Seeding",
                            description = "Keep torrents active after download to share with others.",
                            checked = uiState.seedingEnabled,
                            onCheckedChange = { viewModel.updateSeedingEnabled(it) }
                        )

                        SettingSwitchItem(
                            title = "Force Clean Start",
                            description = "Before adding a torrent, remove matching partial data/tasks so it always starts fresh.",
                            checked = uiState.forceCleanStart,
                            onCheckedChange = { viewModel.updateForceCleanStart(it) }
                        )
                        
                        // Existing fields wrapped in Column with padding
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedTextField(
                            value = uiState.maxConcurrentDownloads,
                            onValueChange = { if (it.all { char -> char.isDigit() }) viewModel.updateMaxConcurrent(it) },
                            label = { Text("Max Concurrent Downloads") },
                            supportingText = { Text("Maximum number of files to download at the same time.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        
                        OutlinedTextField(
                            value = uiState.downloadLimit,
                            onValueChange = { if (it.all { char -> char.isDigit() }) viewModel.updateDownloadLimit(it) },
                            label = { Text("Download Limit (KB/s, 0=Unlimited)") },
                            supportingText = { Text("Global maximum download speed across all active tasks.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )

                        OutlinedTextField(
                            value = uiState.uploadLimit,
                            onValueChange = { if (it.all { char -> char.isDigit() }) viewModel.updateUploadLimit(it) },
                            label = { Text("Upload Limit (KB/s, 0=Unlimited)") },
                            supportingText = { Text("Global maximum upload speed. Affects seeding efficiency.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )

                        OutlinedTextField(
                            value = uiState.seedRatio,
                            onValueChange = { 
                                if (it.isEmpty() || it.all { char -> char.isDigit() || char == '.' }) {
                                    viewModel.updateSeedRatio(it)
                                }
                            },
                            label = { Text("Seed Ratio (e.g. 1.0)") },
                            supportingText = { Text("Stop seeding automatically after reaching this ratio (0.0 = Seed forever).") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                    }
                }
            }
        }

            item {
                SettingsCategory("Diagnostics") {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingClickableItem(
                            title = "Torrent Diagnostics",
                            description = "Check tracker, peer, DHT, and network signals when magnet/torrent downloads fail.",
                            onClick = { navController.navigate(Screen.TorrentDiagnostics.route) }
                        )

                        SettingSwitchItem(
                            title = "Debug Mode",
                            description = "Enable internal debug tools and task inspector.",
                            checked = uiState.debugMode,
                            onCheckedChange = { viewModel.updateDebugMode(it) }
                        )

                        if (uiState.debugMode) {
                            SettingClickableItem(
                                title = "Debug Task Inspector",
                                description = "View all tasks in DB and engine, including metadata discovery orphans.",
                                onClick = { navController.navigate(Screen.DebugTasks.route) }
                            )
                        }

                        Button(
                            onClick = { viewModel.runSelfTest() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !uiState.selfTestRunning,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (uiState.selfTestRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Running Self Test...")
                            } else {
                                Text("Run Self Test")
                            }
                        }

                        if (uiState.selfTestSummary.isNotBlank()) {
                            Text(
                                text = uiState.selfTestSummary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        uiState.selfTestResults.forEach { result ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = result.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = if (result.passed) "PASS" else "FAIL",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (result.passed) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsCategory("Maintenance") {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        SettingSwitchItem(
                            title = "Continuous Engine Updates",
                            description = "Keep the download engine updated with the latest site fixes. Disable if you experience stability issues with certain websites.",
                            checked = uiState.ytdlpAutoUpdate,
                            onCheckedChange = { viewModel.updateYtdlpAutoUpdate(it) }
                        )
                        
                        // Engine Versions Info
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("yt-dlp version:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(uiState.ytdlpVersion, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            if (uiState.ytdlpLatestVersion != null && uiState.ytdlpLatestVersion != uiState.ytdlpVersion) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Update Available:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    Text(uiState.ytdlpLatestVersion ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            } else if (uiState.isCheckingUpdates) {
                                Text("Checking for updates...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else if (uiState.ytdlpLatestVersion == uiState.ytdlpVersion) {
                                Text("Engine is up to date", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
                            }
                            
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("aria2 version:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(uiState.aria2Version, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        // Manual Update Button
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Button(
                                onClick = { viewModel.forceUpdateEngine() },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !uiState.isUpdatingEngine,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                if (uiState.isUpdatingEngine) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text("Updating Engine...")
                                } else {
                                    Text(if (uiState.ytdlpLatestVersion != null && uiState.ytdlpLatestVersion != uiState.ytdlpVersion) "Update Engine Now" else "Check for Engine Updates")
                                }
                            }
                            Text(
                                text = "Use this if you encounter 403 errors or site-specific failures.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Divider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(modifier = Modifier.height(8.dp))

                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { viewModel.showClearPartialsDialog() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Clear Partial Downloads")
                            }
                            
                            Button(
                                onClick = { viewModel.showNukeDialog() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("NUKE (Delete Everything)")
                            }
                        }
                    }
                }
            }


            item {
                SettingsCategory("Remote Access") {
                    Column(modifier = Modifier.padding(16.dp)) {
                        SettingSwitchItem(
                            title = "Console",
                            description = "Enable the experimental web console for advanced monitoring.",
                            checked = uiState.advancedDashboardEnabled,
                            onCheckedChange = { viewModel.updateAdvancedDashboardEnabled(it) }
                        )
                        SettingSwitchItem(
                            title = "Enable Remote Access",
                            description = "Allow control via Web UI using the RPC secret provided below. Works best with Aria2 browser extensions.",
                            checked = uiState.remoteEnabled,
                            onCheckedChange = { viewModel.updateRemoteEnabled(it) }
                        )
                        if (uiState.remoteEnabled) {
                            Spacer(modifier = Modifier.height(16.dp))
                            
                            OutlinedTextField(
                                value = uiState.rpcToken,
                                onValueChange = { viewModel.updateRpcToken(it) },
                                label = { Text("RPC Secret/Token") },
                                supportingText = { Text("Used for Web UI authentication. Keep this private.") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                )
                            )

                            Spacer(modifier = Modifier.height(16.dp))
                            
                            val secret = uiState.rpcToken
                            val encodedSecret = android.util.Base64.encodeToString(secret.toByteArray(), android.util.Base64.NO_WRAP)
                            @Suppress("SpellCheckingInspection")
                            val ariaNgUrl = "http://ariang.mayswind.net/latest/#!/settings/rpc/set/http/${uiState.localIp}/6800/jsonrpc/$encodedSecret"
                            
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedCard(
                                    colors = CardDefaults.outlinedCardColors(containerColor = Color.Transparent)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Connection Details", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            IconButton(onClick = {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                val details = "Host IP: ${uiState.localIp}\nPort: 6800\nSecret: $secret"
                                                val clip = ClipData.newPlainText("Connection Details", details)
                                                clipboard.setPrimaryClip(clip)
                                                Toast.makeText(context, "Details Copied", Toast.LENGTH_SHORT).show()
                                            }, modifier = Modifier.size(24.dp)) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy All", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Host IP: ${uiState.localIp}", style = MaterialTheme.typography.bodySmall)
                                        Text("Port: 6800", style = MaterialTheme.typography.bodySmall)
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("AriaNg Web UI", ariaNgUrl)
                                            clipboard.setPrimaryClip(clip)
                                            Toast.makeText(context, "Link Copied! Open in Browser", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Copy Web UI Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    
                                    OutlinedButton(
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("RPC Secret", secret)
                                            clipboard.setPrimaryClip(clip)
                                            Toast.makeText(context, "Secret Copied", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("Copy Secret")
                                    }
                                }
                                
                                Text(
                                    text = "Note: Web UI requires both devices to be on the same Wi-Fi. Works great with browser extensions (Aria2 for Chrome/Firefox).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    // Dialogs attached to the screen context

    
    // Clear Partials Confirmation Dialog
    if (showClearPartialsDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissClearPartialsDialog() },
            title = { Text("Clear Partial Downloads?") },
            text = { Text("This will delete all unfinished downloads (files ending in .aria2 and their data) NOT in your current list. This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.clearPartialDownloads() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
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
    
    // Nuke Confirmation Dialog
    if (showNukeDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissNukeDialog() },
            title = { Text("NUKE EVERYTHING?") },
            text = { Text("This will stop all downloads, DELETE EVERY FILE in the download folder, and CLEAR ALL HISTORY. This is irreversible!") },
            confirmButton = {
                Button(
                    onClick = { viewModel.nukeEverything() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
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
fun SettingSwitchItem(
    title: String, 
    description: String? = null,
    checked: Boolean, 
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title, 
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked, 
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
fun SettingsCategory(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column {
                content()
            }
        }
    }
}

@Composable
fun TimePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        text = { content() }
    )
}

private fun formatTimeDisplay(time: String): String {
    return try {
        val sdf24 = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val sdf12 = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US)
        val date = sdf24.parse(time)
        if (date != null) sdf12.format(date) else time
    } catch (e: Exception) {
        time
    }
}

@Composable
fun SettingClickableItem(
    title: String,
    description: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (description != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = androidx.compose.material.icons.Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun UserAgentSelectionDialog(
    initialValue: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedValue by remember { mutableStateOf(initialValue) }
    // If initial value is not in presets, assume it's custom
    var isCustom by remember { mutableStateOf(!UserAgentPresets.PRESETS.containsValue(initialValue)) }
    var customValue by remember { mutableStateOf(if (isCustom) initialValue else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select User-Agent") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 400.dp)
            ) {
                items(UserAgentPresets.ORDERED_KEYS) { key ->
                    val value = UserAgentPresets.PRESETS[key]!!
                    val isSelected = !isCustom && selectedValue == value
                    
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedValue = value
                                isCustom = false
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = {
                                selectedValue = value
                                isCustom = false
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = key, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                
                // Custom Option
                item {
                    val isCustomSelected = isCustom
                    
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isCustom = true }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isCustomSelected,
                                onClick = { isCustom = true }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Custom...", style = MaterialTheme.typography.bodyLarge)
                        }
                        
                        if (isCustomSelected) {
                            OutlinedTextField(
                                value = customValue,
                                onValueChange = { 
                                    customValue = it
                                    selectedValue = it
                                },
                                label = { Text("User-Agent String") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, bottom = 8.dp),
                                maxLines = 3
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { 
                    val finalValue = if (isCustom) customValue else selectedValue
                    if (finalValue.isNotBlank()) {
                        onConfirm(finalValue)
                        onDismiss()
                    }
                }
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
