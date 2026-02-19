package com.rabbit.downloader.util

object YtdlpUpdatePolicy {
    const val DEFAULT_AUTO_UPDATE_INTERVAL_MS: Long = 12 * 60 * 60 * 1000L

    fun parseEnabledSetting(value: String?): Boolean {
        return value?.toBoolean() ?: false
    }

    fun shouldRunStartupAutoUpdate(
        autoUpdateEnabled: Boolean,
        lastUpdateAtMs: Long,
        nowMs: Long,
        minIntervalMs: Long = DEFAULT_AUTO_UPDATE_INTERVAL_MS
    ): Boolean {
        if (!autoUpdateEnabled) return false
        if (nowMs < lastUpdateAtMs) return false
        return nowMs - lastUpdateAtMs > minIntervalMs
    }

    fun shouldRunAutomaticRecoveryUpdate(autoUpdateEnabled: Boolean): Boolean {
        return autoUpdateEnabled
    }

    fun shouldRunManualUpdate(): Boolean = true
}

