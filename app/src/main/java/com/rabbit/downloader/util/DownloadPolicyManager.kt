package com.rabbit.downloader.util

import java.text.SimpleDateFormat
import java.util.*

interface NetworkProvider {
    fun isWifiConnected(): Boolean
}

interface BatteryProvider {
    fun isBatteryLow(): Boolean
}

interface TimeProvider {
    fun getCurrentTime(): String // Format HH:mm
}

interface SettingsProvider {
    fun isWifiOnlyEnabled(): Boolean
    fun isBatteryGuardEnabled(): Boolean
    fun isNightOwlEnabled(): Boolean
    fun getNightOwlRange(): Pair<String, String> // Pair(start, end)
}

/**
 * Handles the logic for whether downloads should be active based on user settings and system state.
 * This class is decoupled from Android context to allow for easy unit testing.
 */
class DownloadPolicyManager(
    private val networkProvider: NetworkProvider,
    private val batteryProvider: BatteryProvider,
    private val timeProvider: TimeProvider,
    private val settingsProvider: SettingsProvider
) {

    fun canDownload(scheduledTime: Long? = null): Boolean {
        // 1. Individual Schedule Check
        if (scheduledTime != null && scheduledTime > System.currentTimeMillis()) {
            return false
        }

        // 2. Wi-Fi Check
        if (settingsProvider.isWifiOnlyEnabled() && !networkProvider.isWifiConnected()) {
            return false
        }

        // 3. Battery Check
        if (settingsProvider.isBatteryGuardEnabled() && batteryProvider.isBatteryLow()) {
            return false
        }

        // 4. Night Owl schedule Check
        if (settingsProvider.isNightOwlEnabled()) {
            val (start, end) = settingsProvider.getNightOwlRange()
            if (!isWithinTimeRange(start, end, timeProvider.getCurrentTime())) {
                return false
            }
        }

        return true
    }

    private fun isWithinTimeRange(start: String, end: String, now: String): Boolean {
        try {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val currentTime = sdf.parse(now)
            val startTime = sdf.parse(start)
            val endTime = sdf.parse(end)
            
            if (currentTime == null || startTime == null || endTime == null) return true
            
            return if (startTime.before(endTime)) {
                // Daytime range (e.g., 08:00 to 20:00)
                !currentTime.before(startTime) && !currentTime.after(endTime)
            } else {
                // Overnight range (e.g., 22:00 to 06:00)
                !currentTime.before(startTime) || !currentTime.after(endTime)
            }
        } catch (_: Exception) {
            return true
        }
    }
}
