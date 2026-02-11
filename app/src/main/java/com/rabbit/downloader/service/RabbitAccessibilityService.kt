package com.rabbit.downloader.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.rabbit.downloader.NotificationHelper

class RabbitAccessibilityService : AccessibilityService() {

    private lateinit var notificationHelper: NotificationHelper
    private var lastUrl: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        notificationHelper = NotificationHelper(this)
        Log.d("RabbitAccessibility", "Accessibility Service Connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // We look for clipboard changes here. 
        // Modern Android allows Accessibility services to query the clipboard 
        // when certain events happen (like window changes) which helps bypass background restrictions.
        try {
            val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboardManager.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0).text?.toString()?.trim()
                if (!text.isNullOrBlank() && isDownloadableLink(text)) {
                    if (text != lastUrl) {
                        lastUrl = text
                        Log.d("RabbitAccessibility", "Magicly detected link: $text")
                        notificationHelper.showLinkDetectedNotification(text)
                    }
                }
            }
        } catch (e: Exception) {
            // Some events might not allow clipboard access, we just ignore them silently
        }
    }

    override fun onInterrupt() {
        Log.d("RabbitAccessibility", "Accessibility Service Interrupted")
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
