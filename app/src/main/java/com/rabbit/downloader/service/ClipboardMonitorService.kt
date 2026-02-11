package com.rabbit.downloader.service

import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.rabbit.downloader.NotificationHelper

class ClipboardMonitorService : Service() {

    private lateinit var clipboardManager: ClipboardManager
    private lateinit var notificationHelper: NotificationHelper
    private var lastUrl: String? = null

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).text?.toString()?.trim()
            if (!text.isNullOrBlank() && isDownloadableLink(text)) {
                if (text != lastUrl) {
                    lastUrl = text
                    Log.d("ClipboardMonitor", "Detected downloadable link: $text")
                    notificationHelper.showLinkDetectedNotification(text)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        notificationHelper = NotificationHelper(this)
        clipboardManager.addPrimaryClipChangedListener(clipboardListener)
        Log.d("ClipboardMonitor", "Service started")
        
        // Start as foreground service to avoid being killed
        val foregroundInfo = notificationHelper.getClipboardMonitorForegroundInfo()
        startForeground(1005, foregroundInfo.notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        clipboardManager.removePrimaryClipChangedListener(clipboardListener)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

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
