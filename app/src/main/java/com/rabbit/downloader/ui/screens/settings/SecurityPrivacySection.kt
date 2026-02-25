package com.rabbit.downloader.ui.screens.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

@Composable
fun SecurityPrivacySection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenNetworkTransparency: () -> Unit
) {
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
}
