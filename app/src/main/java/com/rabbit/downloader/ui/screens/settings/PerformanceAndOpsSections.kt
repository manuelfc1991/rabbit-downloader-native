package com.rabbit.downloader.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

@Composable
fun PerformanceSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    showAdvanced: Boolean,
    seedingEnabled: Boolean,
    onUseAria2ForYtdlpChanged: (Boolean) -> Unit,
    onForceCleanStartChanged: (Boolean) -> Unit,
    onMaxConcurrentChanged: (String) -> Unit,
    onDownloadLimitChanged: (String) -> Unit,
    onUploadLimitChanged: (String) -> Unit,
    onSeedingChanged: (Boolean) -> Unit,
    onSeedRatioChanged: (String) -> Unit,
    onReset: () -> Unit
) {
    SettingsCategory(
        title = "Performance",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = onReset,
        showReset = viewModel.isSectionModified(SettingsSection.PERFORMANCE, uiState)
    ) {
        Column(modifier = Modifier.padding(vertical = AppSpacing.sm)) {
            SettingSwitchItem(
                title = "Turbo Download Mode",
                description = "Use aria2c to accelerate media downloads with multiple connections.",
                checked = uiState.useAria2ForYtdlp,
                onCheckedChange = onUseAria2ForYtdlpChanged
            )

            if (showAdvanced) {
                SettingSwitchItem(
                    title = "Force Clean Start",
                    description = "Before adding a torrent, remove matching partial data/tasks so it always starts fresh.",
                    checked = uiState.forceCleanStart,
                    onCheckedChange = onForceCleanStartChanged
                )
            }

            Column(
                modifier = Modifier.padding(SettingsUiTokens.rowPaddingHorizontal),
                verticalArrangement = Arrangement.spacedBy(SettingsUiTokens.rowPaddingHorizontal)
            ) {
                OutlinedTextField(
                    value = uiState.maxConcurrentDownloads,
                    onValueChange = { if (it.all { char -> char.isDigit() }) onMaxConcurrentChanged(it) },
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
                    onValueChange = { if (it.all { char -> char.isDigit() }) onDownloadLimitChanged(it) },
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

                if (showAdvanced && seedingEnabled) {
                    SettingSwitchItem(
                        title = "Enable Seeding",
                        description = "Keep torrents active after download to share with others.",
                        checked = uiState.seedingEnabled,
                        modifier = Modifier.testTag("setting-enable-seeding"),
                        onCheckedChange = onSeedingChanged
                    )

                    OutlinedTextField(
                        value = uiState.uploadLimit,
                        onValueChange = { if (it.all { char -> char.isDigit() }) onUploadLimitChanged(it) },
                        label = { Text("Upload Limit (KB/s, 0=Unlimited)") },
                        supportingText = { Text("Global maximum upload speed. Affects seeding efficiency.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("setting-upload-limit"),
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
                                onSeedRatioChanged(it)
                            }
                        },
                        label = { Text("Seed Ratio (e.g. 1.0)") },
                        supportingText = { Text("Stop seeding automatically after reaching this ratio (0.0 = Seed forever).") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("setting-seed-ratio"),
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
}

@Composable
fun DiagnosticsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    showAdvanced: Boolean,
    onOpenTorrentDiagnostics: () -> Unit,
    onOpenDebugTasks: () -> Unit
) {
    SettingsCategory(
        title = "Diagnostics",
        headingColor = MaterialTheme.colorScheme.primary
    ) {
        Column(
            modifier = Modifier.padding(SettingsUiTokens.rowPaddingHorizontal),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            if (showAdvanced) {
                SettingSwitchItem(
                    title = "Debug Mode",
                    description = "Enable internal debug tools and task inspector.",
                    checked = uiState.debugMode,
                    onCheckedChange = { viewModel.updateDebugMode(it) }
                )
                SettingClickableItem(
                    title = "Torrent Diagnostics",
                    description = "Check tracker, peer, DHT, and network signals when magnet/torrent downloads fail.",
                    onClick = onOpenTorrentDiagnostics
                )
            }

            if (showAdvanced && uiState.debugMode) {
                SettingClickableItem(
                    title = "Debug Task Inspector",
                    description = "View all tasks in DB and engine, including metadata discovery orphans.",
                    onClick = onOpenDebugTasks
                )
            }

            if (showAdvanced) {
                Button(
                    onClick = { viewModel.runSelfTest() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !uiState.selfTestRunning
                ) {
                    if (uiState.selfTestRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(AppSpacing.sm))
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
            } else {
                Text(
                    text = "Advanced diagnostics tools are available in Advanced mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MaintenanceSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel
) {
    SettingsCategory(
        title = "Maintenance",
        headingColor = MaterialTheme.colorScheme.primary
    ) {
        Column(modifier = Modifier.padding(vertical = AppSpacing.sm)) {
            SettingSwitchItem(
                title = "Continuous Engine Updates",
                description = "Keep the download engine updated with the latest site fixes. Disable if you experience stability issues.",
                checked = uiState.ytdlpAutoUpdate,
                onCheckedChange = { viewModel.updateYtdlpAutoUpdate(it) }
            )

            Column(
                modifier = Modifier.padding(
                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                    vertical = AppSpacing.sm
                )
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("yt-dlp version:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(uiState.ytdlpVersion, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (uiState.ytdlpLatestVersion != null && uiState.ytdlpLatestVersion != uiState.ytdlpVersion) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Update Available:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        Text(uiState.ytdlpLatestVersion, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                } else if (uiState.isCheckingUpdates) {
                    Text("Checking for updates...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (uiState.ytdlpLatestVersion == uiState.ytdlpVersion) {
                    Text("Engine is up to date", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
                }
                Spacer(modifier = Modifier.height(AppSpacing.xs))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("aria2 version:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(uiState.aria2Version, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }

            Column(
                modifier = Modifier.padding(
                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                    vertical = AppSpacing.sm
                )
            ) {
                Button(
                    onClick = { viewModel.forceUpdateEngine() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !uiState.isUpdatingEngine,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                ) {
                    if (uiState.isUpdatingEngine) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(AppSpacing.md))
                        Text("Updating Engine...")
                    } else {
                        Text(if (uiState.ytdlpLatestVersion != null && uiState.ytdlpLatestVersion != uiState.ytdlpVersion) "Update Engine Now" else "Check for Engine Updates")
                    }
                }
            }

            Spacer(modifier = Modifier.height(AppSpacing.sm))
            Divider(
                modifier = Modifier.padding(horizontal = SettingsUiTokens.rowPaddingHorizontal),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Spacer(modifier = Modifier.height(AppSpacing.sm))

            Column(
                modifier = Modifier.padding(
                    horizontal = SettingsUiTokens.rowPaddingHorizontal,
                    vertical = AppSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
            ) {
                Text(
                    text = "Storage Protection",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                SettingSwitchItem(
                    title = "Low-Storage Guard",
                    description = "Pause new starts when estimated size would leave less than reserved free space.",
                    checked = uiState.lowStorageGuardEnabled,
                    onCheckedChange = { viewModel.updateLowStorageGuardEnabled(it) }
                )
                OutlinedTextField(
                    value = uiState.lowStorageReserveMb,
                    onValueChange = { viewModel.updateLowStorageReserveMb(it) },
                    label = { Text("Reserved Free Space (MB)") },
                    supportingText = { Text("Default: 512MB. Downloads wait when free storage gets lower.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                Spacer(modifier = Modifier.height(AppSpacing.sm))
                Text(
                    text = "Cleanup Assistant",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Partials: ${uiState.cleanupPartialsCount}  •  Failed: ${uiState.cleanupFailedCount}  •  Old Completed: ${uiState.cleanupOldCompletedCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = { viewModel.cleanupFailedDownloads() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Text("Clean Failed Downloads")
                }
                Button(
                    onClick = { viewModel.cleanupOldCompletedDownloads(7) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Text("Clean Old Completed (7d+)")
                }
                Button(
                    onClick = { viewModel.showClearPartialsDialog() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Text("Clear Partial Downloads")
                }
                OutlinedButton(
                    onClick = { viewModel.refreshCleanupAssistant() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Refresh Cleanup Assistant")
                }
                Button(
                    onClick = { viewModel.showNukeDialog() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("NUKE (Delete Everything)")
                }
            }
        }
    }
}
