@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.rabbit.downloader.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel
import com.rabbit.downloader.util.UserAgentPresets
import java.util.Locale

@Composable
fun SmartSchedulingSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel
) {
    SettingsCategory(
        title = "Smart Scheduling",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = { viewModel.resetSection(SettingsSection.SMART_SCHEDULING) },
        showReset = viewModel.isSectionModified(SettingsSection.SMART_SCHEDULING, uiState)
    ) {
        SettingSwitchItem(
            title = "Night Owl Mode",
            description = "Only allow downloads and force dark mode during a specific time range.",
            checked = uiState.nightOwlEnabled,
            onCheckedChange = { viewModel.updateNightOwlEnabled(it) }
        )
        if (uiState.nightOwlEnabled) {
            var showStartPicker by remember { mutableStateOf(false) }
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
                        if (isInputMode) TimeInput(state = state) else TimePicker(state = state)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        IconButton(onClick = { isInputMode = !isInputMode }, modifier = Modifier.align(Alignment.Start)) {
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
                        if (isInputMode) TimeInput(state = state) else TimePicker(state = state)
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        IconButton(onClick = { isInputMode = !isInputMode }, modifier = Modifier.align(Alignment.Start)) {
                            Icon(
                                imageVector = if (isInputMode) Icons.Default.AccessTime else Icons.Default.Keyboard,
                                contentDescription = "Switch Input Mode"
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.padding(SettingsUiTokens.rowPaddingHorizontal),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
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

@Composable
fun NetworkBatterySection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    showAdvanced: Boolean,
    onShowUserAgentDialog: () -> Unit
) {
    SettingsCategory(
        title = "Network & Battery",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = { viewModel.resetSection(SettingsSection.NETWORK_BATTERY) },
        showReset = viewModel.isSectionModified(SettingsSection.NETWORK_BATTERY, uiState)
    ) {
        SettingSwitchItem(
            title = "Auto-Link Detection",
            description = if (uiState.rabbitMagicEnabled) {
                "Active: Automatically detecting links from clipboard."
            } else {
                "Disabled: Tap to enable smart background detection."
            },
            checked = uiState.rabbitMagicEnabled,
            onCheckedChange = { viewModel.openAccessibilitySettings() }
        )
        SettingSwitchItem(
            title = "Wi-Fi Only",
            description = "Only start or resume downloads when connected to Wi-Fi to save mobile data.",
            checked = uiState.wifiOnly,
            onCheckedChange = { viewModel.updateWifiOnly(it) }
        )

        if (showAdvanced) {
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
                modifier = Modifier.padding(
                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                    vertical = AppSpacing.xs
                ),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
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
                    modifier = Modifier.padding(
                        horizontal = SettingsUiTokens.rowPaddingHorizontal,
                        vertical = AppSpacing.xs
                    ),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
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

            SettingClickableItem(
                title = "User Agent",
                description = UserAgentPresets.PRESETS.entries.find { it.value == uiState.userAgent }?.key ?: "Custom",
                onClick = onShowUserAgentDialog
            )
        }

        SettingSwitchItem(
            title = "Battery Guard (Stop if < 15%)",
            description = "Pause downloads if battery level drops below 15% to prevent shutdown.",
            checked = uiState.batteryGuard,
            onCheckedChange = { viewModel.updateBatteryGuard(it) }
        )
    }
}
