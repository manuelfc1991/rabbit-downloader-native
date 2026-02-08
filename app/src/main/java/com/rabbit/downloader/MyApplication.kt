package com.rabbit.downloader

import android.app.Application
import android.util.Log
import androidx.core.content.edit
import com.rabbit.downloader.data.AppDatabase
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
            com.yausername.youtubedl_android.YoutubeDL.getInstance().init(this)
            com.yausername.ffmpeg.FFmpeg.getInstance().init(this)
            com.yausername.aria2c.Aria2c.getInstance().init(this)
            Log.d("MyApplication", "All download engines initialized")
        } catch (e: Exception) {
            Log.e("MyApplication", "Failed to initialize engines", e)
        }
            
        appScope.launch(Dispatchers.IO) {
            try {
                val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
                val autoUpdate = (AppDatabase.getDatabase(this@MyApplication).appDao().getSetting("ytdlp_auto_update") ?: "false").toBoolean()
                
                if (autoUpdate) {
                    val lastUpdate = prefs.getLong("youtube_dl_last_update", 0L)
                    val now = System.currentTimeMillis()
                    
                    // Only update once every 12 hours to reduce corruption risk and startup time
                    if (now - lastUpdate > 12 * 60 * 60 * 1000L) {
                        try {
                            YoutubeDL.getInstance().updateYoutubeDL(this@MyApplication)
                            prefs.edit { putLong("youtube_dl_last_update", now) }
                            Log.d("MyApplication", "YoutubeDL updated successfully")
                        } catch (e: Exception) {
                            Log.e("MyApplication", "Failed to update YoutubeDL", e)
                        }
                    }
                } else {
                    Log.d("MyApplication", "yt-dlp auto-update is disabled in settings")
                }
            } catch (e: Exception) {
                Log.e("MyApplication", "failed to initialize youtubedl-android update logic", e)
            }
        }
        
    }
}
