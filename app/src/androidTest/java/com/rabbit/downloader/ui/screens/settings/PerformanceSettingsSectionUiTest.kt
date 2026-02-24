package com.rabbit.downloader.ui.screens.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.rabbit.downloader.ui.theme.RabbitDownloaderTheme
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import org.junit.Rule
import org.junit.Test

class PerformanceSettingsSectionUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun seedingControls_hiddenWhenSeedingFeatureDisabled() {
        composeRule.setContent {
            RabbitDownloaderTheme(dynamicColor = false) {
                PerformanceSettingsSection(
                    uiState = SettingsUiState(),
                    showAdvanced = true,
                    seedingEnabled = false,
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

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(0)
    }

    @Test
    fun seedingControls_hiddenInBasicModeEvenWhenFeatureEnabled() {
        composeRule.setContent {
            RabbitDownloaderTheme(dynamicColor = false) {
                PerformanceSettingsSection(
                    uiState = SettingsUiState(),
                    showAdvanced = false,
                    seedingEnabled = true,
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

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(0)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(0)
    }

    @Test
    fun seedingControls_visibleInAdvancedModeWhenFeatureEnabled() {
        composeRule.setContent {
            RabbitDownloaderTheme(dynamicColor = false) {
                PerformanceSettingsSection(
                    uiState = SettingsUiState(),
                    showAdvanced = true,
                    seedingEnabled = true,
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

        composeRule.onAllNodesWithTag("setting-enable-seeding").assertCountEquals(1)
        composeRule.onAllNodesWithTag("setting-upload-limit").assertCountEquals(1)
        composeRule.onAllNodesWithTag("setting-seed-ratio").assertCountEquals(1)
    }
}
