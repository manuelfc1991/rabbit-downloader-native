package com.rabbit.downloader.util

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DownloadPolicyManagerTest {

    private lateinit var networkProvider: NetworkProvider
    private lateinit var batteryProvider: BatteryProvider
    private lateinit var timeProvider: TimeProvider
    private lateinit var settingsProvider: SettingsProvider
    private lateinit var policyManager: DownloadPolicyManager

    @Before
    fun setup() {
        networkProvider = mockk()
        batteryProvider = mockk()
        timeProvider = mockk()
        settingsProvider = mockk()
        
        policyManager = DownloadPolicyManager(
            networkProvider,
            batteryProvider,
            timeProvider,
            settingsProvider
        )

        // Default: Everything is OK
        every { settingsProvider.isWifiOnlyEnabled() } returns false
        every { settingsProvider.isBatteryGuardEnabled() } returns false
        every { settingsProvider.isNightOwlEnabled() } returns false
        every { networkProvider.isWifiConnected() } returns true
        every { batteryProvider.isBatteryLow() } returns false
        every { timeProvider.getCurrentTime() } returns "12:00"
    }

    @Test
    fun `canDownload returns true when all rules disabled`() {
        assertTrue(policyManager.canDownload())
    }

    @Test
    fun `canDownload returns false when wifiOnly enabled and no wifi`() {
        every { settingsProvider.isWifiOnlyEnabled() } returns true
        every { networkProvider.isWifiConnected() } returns false
        
        assertFalse(policyManager.canDownload())
    }

    @Test
    fun `canDownload returns false when batteryGuard enabled and battery low`() {
        every { settingsProvider.isBatteryGuardEnabled() } returns true
        every { batteryProvider.isBatteryLow() } returns true
        
        assertFalse(policyManager.canDownload())
    }

    @Test
    fun `canDownload returns false when nightOwl enabled and outside range`() {
        every { settingsProvider.isNightOwlEnabled() } returns true
        every { settingsProvider.getNightOwlRange() } returns Pair("02:00", "08:00")
        every { timeProvider.getCurrentTime() } returns "14:00"
        
        assertFalse(policyManager.canDownload())
    }

    @Test
    fun `canDownload returns true when nightOwl enabled and inside range`() {
        every { settingsProvider.isNightOwlEnabled() } returns true
        every { settingsProvider.getNightOwlRange() } returns Pair("02:00", "08:00")
        every { timeProvider.getCurrentTime() } returns "04:00"
        
        assertTrue(policyManager.canDownload())
    }

    @Test
    fun `nightOwl range works across midnight`() {
        every { settingsProvider.isNightOwlEnabled() } returns true
        every { settingsProvider.getNightOwlRange() } returns Pair("22:00", "06:00")
        
        // 11 PM should be OK
        every { timeProvider.getCurrentTime() } returns "23:00"
        assertTrue(policyManager.canDownload())
        
        // 5 AM should be OK
        every { timeProvider.getCurrentTime() } returns "05:00"
        assertTrue(policyManager.canDownload())
        
        // Noon should NOT be OK
        every { timeProvider.getCurrentTime() } returns "12:00"
        assertFalse(policyManager.canDownload())
    }

    @Test
    fun `canDownload returns false when individual schedule is in the future`() {
        val futureTime = System.currentTimeMillis() + 10000 // 10 seconds in future
        assertFalse(policyManager.canDownload(futureTime))
    }

    @Test
    fun `canDownload returns true when individual schedule is in the past`() {
        val pastTime = System.currentTimeMillis() - 10000 // 10 seconds in past
        assertTrue(policyManager.canDownload(pastTime))
    }
}
