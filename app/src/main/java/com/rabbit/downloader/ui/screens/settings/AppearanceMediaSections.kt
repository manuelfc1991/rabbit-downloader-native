package com.rabbit.downloader.ui.screens.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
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
        icon = Icons.Default.Palette,
        accentColor = Color(0xFF4C8BF5),
        onReset = { viewModel.resetSection(SettingsSection.APPEARANCE) }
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
        title = "Media & Metadata",
        icon = Icons.Default.Movie,
        accentColor = Color(0xFF00A896),
        onReset = { viewModel.resetSection(SettingsSection.MEDIA_METADATA) }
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
    }
}
