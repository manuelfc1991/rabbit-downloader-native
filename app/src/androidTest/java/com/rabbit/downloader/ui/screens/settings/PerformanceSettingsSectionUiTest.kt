package com.rabbit.downloader.ui.screens.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbit.downloader.ui.theme.RabbitDownloaderTheme
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel
import org.junit.Rule
import org.junit.Test

class PerformanceSettingsSectionUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun seedingControls_hiddenWhenSeedingFeatureDisabled() {
        composeRule.setContent {
            TestContent(showAdvanced = true, seedingEnabled = false)
        }

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(0)
    }

    @Test
    fun seedingControls_hiddenInBasicModeEvenWhenFeatureEnabled() {
        composeRule.setContent {
            TestContent(showAdvanced = false, seedingEnabled = true)
        }

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(0)
    }

    @Test
    fun seedingControls_visibleInAdvancedModeWhenFeatureEnabled() {
        composeRule.setContent {
            TestContent(showAdvanced = true, seedingEnabled = true)
        }

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(1)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(1)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(1)
    }

    @Composable
    private fun TestContent(showAdvanced: Boolean, seedingEnabled: Boolean) {
        RabbitDownloaderTheme(dynamicColor = false) {
            val app = LocalContext.current.applicationContext as Application
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(app)
            )
            PerformanceSettingsSection(
                uiState = SettingsUiState(),
                viewModel = settingsViewModel,
                showAdvanced = showAdvanced,
                seedingEnabled = seedingEnabled,
                onUseAria2ForYtdlpChanged = {},
                onForceCleanStartChanged = {},
                onMaxConcurrentChanged = {},
                onDownloadLimitChanged = {},
                onUploadLimitChanged = {},
                onSeedingChanged = {},
                onSeedRatioChanged = {},
                onReset = {}
            )
        }
    }
}
