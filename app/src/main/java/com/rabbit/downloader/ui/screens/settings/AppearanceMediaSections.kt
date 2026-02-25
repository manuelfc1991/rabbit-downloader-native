package com.rabbit.downloader.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

@Composable
fun AppearanceSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel
) {
    SettingsCategory(
        title = "Appearance",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = { viewModel.resetSection(SettingsSection.APPEARANCE) },
        showReset = viewModel.isSectionModified(SettingsSection.APPEARANCE, uiState)
    ) {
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

@Composable
fun MediaMetadataSettingsSection(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel
) {
    SettingsCategory(
        title = "Organization",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = { viewModel.resetSection(SettingsSection.MEDIA_METADATA) },
        showReset = viewModel.isSectionModified(SettingsSection.MEDIA_METADATA, uiState)
    ) {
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
        SettingSwitchItem(
            title = "Use Built-in Video Player",
            description = "Play videos inside Rabbit. Turn off to open videos with external apps.",
            checked = uiState.useBuiltinVideoPlayer,
            onCheckedChange = { viewModel.updateUseBuiltinVideoPlayer(it) }
        )
    }
}
