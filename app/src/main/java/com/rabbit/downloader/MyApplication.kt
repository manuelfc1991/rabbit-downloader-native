package com.rabbit.downloader

import android.app.Application
import android.util.Log
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.core.content.ContextCompat
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.util.YtdlpUpdatePolicy
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MyApplication : Application() {
    
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        
        // Initialize Database
        AppDatabase.getDatabase(this)
        
        // Initialize YoutubeDL, FFmpeg, and Aria2c
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            Log.d("MyApplication", "All download engines initialized")
        } catch (e: Exception) {
            Log.e("MyApplication", "Failed to initialize engines", e)
        }
            
        appScope.launch(Dispatchers.IO) {
            try {
                val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
                val autoUpdate = YtdlpUpdatePolicy.parseEnabledSetting(
                    AppDatabase.getDatabase(this@MyApplication).appDao().getSetting("ytdlp_auto_update")
                )
                
                val lastUpdate = prefs.getLong("youtube_dl_last_update", 0L)
                val now = System.currentTimeMillis()
                if (YtdlpUpdatePolicy.shouldRunStartupAutoUpdate(autoUpdate, lastUpdate, now)) {
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(this@MyApplication)
                        prefs.edit { putLong("youtube_dl_last_update", now) }
                        Log.d("MyApplication", "YoutubeDL updated successfully")
                    } catch (e: Exception) {
                        Log.e("MyApplication", "Failed to update YoutubeDL", e)
                    }
                } else {
                    if (!autoUpdate) {
                        Log.d("MyApplication", "yt-dlp auto-update is disabled in settings")
                    } else {
                        Log.d("MyApplication", "Skipping yt-dlp startup update: interval not reached yet")
                    }
                }
            } catch (e: Exception) {
                Log.e("MyApplication", "failed to initialize youtubedl-android update logic", e)
            }
        }
        
        // Start Clipboard Monitor
        try {
            // We now use Accessibility Service for reliable background monitoring without persistent notification
            // val intent = Intent(this, com.rabbit.downloader.service.ClipboardMonitorService::class.java)
            // ContextCompat.startForegroundService(this, intent)
            
            // Check if accessibility is needed for Android 10+
            /* Disable automatic prompt. User can enable it from settings.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (!com.rabbit.downloader.util.AccessibilityUtils.isAccessibilityServiceEnabled(this)) {
                    val notificationHelper = NotificationHelper(this)
                    notificationHelper.showAccessibilityPrompt()
                }
            }
            */
        } catch (e: Exception) {
            Log.e("MyApplication", "Failed to start Clipboard Monitor", e)
        }
        
    }
}
