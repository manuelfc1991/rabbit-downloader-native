package com.rabbit.downloader.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.rabbit.downloader.NotificationHelper

class RabbitAccessibilityService : AccessibilityService() {

    private lateinit var notificationHelper: NotificationHelper
    private var lastUrl: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false

    // Periodic clipboard check runnable
    private val clipboardCheckRunnable = object : Runnable {
        override fun run() {
            if (isRunning) {
                checkClipboard()
                handler.postDelayed(this, 2000) // Check every 2 seconds
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        notificationHelper = NotificationHelper(this)
        isRunning = true
        // Start periodic clipboard checking
        handler.post(clipboardCheckRunnable)
        Log.d("RabbitAccessibility", "Accessibility Service Connected - Periodic clipboard monitoring started")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Check clipboard on any accessibility event as well
        checkClipboard()
    }

    override fun onInterrupt() {
        Log.d("RabbitAccessibility", "Accessibility Service Interrupted")
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(clipboardCheckRunnable)
        super.onDestroy()
        Log.d("RabbitAccessibility", "Accessibility Service Destroyed - Periodic monitoring stopped")
    }

    private fun checkClipboard() {
        try {
            val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboardManager.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0).text?.toString()?.trim()
                if (!text.isNullOrBlank() && isDownloadableLink(text)) {
                    if (text != lastUrl) {
                        lastUrl = text
                        Log.d("RabbitAccessibility", "Magically detected link: $text")
                        notificationHelper.showLinkDetectedNotification(text)
                    }
                }
            }
        } catch (e: Exception) {
            // Some events might not allow clipboard access, we just ignore them silently
            Log.d("RabbitAccessibility", "Clipboard check failed: ${e.message}")
        }
    }

    private fun isDownloadableLink(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("magnet:")) {
            return false
        }
        
        val videoDomains = listOf("youtube.com", "youtu.be", "vimeo.com", "tiktok.com", "x.com", "twitter.com", "facebook.com", "instagram.com")
        val fileExtensions = listOf(".mp4", ".mkv", ".mp3", ".zip", ".rar", ".exe", ".pdf", ".torrent", ".iso")
        
        val lowerUrl = url.lowercase()
        return videoDomains.any { lowerUrl.contains(it) } || fileExtensions.any { lowerUrl.contains(it) } || url.startsWith("magnet:")
    }
}
