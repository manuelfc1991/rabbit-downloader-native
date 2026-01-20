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
        
        // Initialize YoutubeDL
        try {
            YoutubeDL.getInstance().init(this)
            
            val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
            val lastUpdate = prefs.getLong("youtube_dl_last_update", 0L)
            val now = System.currentTimeMillis()
            
            // Only update once every 12 hours to reduce corruption risk and startup time
            if (now - lastUpdate > 12 * 60 * 60 * 1000L) {
                appScope.launch(Dispatchers.IO) {
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(this@MyApplication)
                        prefs.edit { putLong("youtube_dl_last_update", now) }
                        Log.d("MyApplication", "YoutubeDL updated successfully")
                    } catch (e: Exception) {
                        Log.e("MyApplication", "Failed to update YoutubeDL", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("MyApplication", "failed to initialize youtubedl-android", e)
        }
        
    }
}
