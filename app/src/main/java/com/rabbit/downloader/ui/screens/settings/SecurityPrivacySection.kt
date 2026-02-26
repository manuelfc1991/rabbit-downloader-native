package com.rabbit.downloader.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

private val appLockTimeoutOptions = listOf(
    0L to "Immediately",
    30L to "30 seconds",
    60L to "1 minute",
    120L to "2 minutes",
    300L to "5 minutes",
    600L to "10 minutes"
)

private fun appLockTimeoutLabel(secondsText: String): String {
    val seconds = secondsText.toLongOrNull()
    return appLockTimeoutOptions.firstOrNull { it.first == seconds }?.second ?: "${seconds ?: 60L} seconds"
}

@Composable
fun SecurityPrivacySection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenNetworkTransparency: () -> Unit
) {
    var showTimeoutDialog by remember { mutableStateOf(false) }

    SettingsCategory(
        title = "Security & Privacy",
        headingColor = MaterialTheme.colorScheme.primary
    ) {
        SettingSwitchItem(
            title = "App Lock",
            description = "Require biometric or device credential when reopening the app.",
            checked = uiState.appLockEnabled,
            onCheckedChange = { viewModel.updateAppLockEnabled(it) }
        )
        SettingClickableItem(
            title = "App Lock Timeout",
            description = "Lock after: ${appLockTimeoutLabel(uiState.appLockTimeoutSeconds)}",
            onClick = { showTimeoutDialog = true }
        )
        SettingClickableItem(
            title = "Network Permission Transparency",
            description = "Review all network/storage/notification permissions and why they are used.",
            onClick = onOpenNetworkTransparency
        )
        Text(
            text = "Secret storage: RPC token is encrypted with device-backed keystore protection.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = SettingsUiTokens.rowPaddingHorizontal,
                vertical = AppSpacing.sm
            )
        )
    }

    if (showTimeoutDialog) {
        var selectedSeconds by remember { mutableStateOf(uiState.appLockTimeoutSeconds.toLongOrNull() ?: 60L) }
        AlertDialog(
            onDismissRequest = { showTimeoutDialog = false },
            title = { Text("App Lock Timeout") },
            text = {
                LazyColumn {
                    items(appLockTimeoutOptions) { option ->
                        val selected = selectedSeconds == option.first
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedSeconds = option.first }
                                .padding(vertical = AppSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { selectedSeconds = option.first }
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.xs))
                            Column {
                                Text(option.second, style = MaterialTheme.typography.bodyLarge)
                                if (option.first == 0L) {
                                    Text(
                                        text = "Prompt every time app returns from background",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateAppLockTimeoutSeconds(selectedSeconds.toString())
                        showTimeoutDialog = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimeoutDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
