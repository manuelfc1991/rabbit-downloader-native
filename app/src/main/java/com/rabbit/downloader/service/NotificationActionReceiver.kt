package com.rabbit.downloader.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.DownloadRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        private const val ACTION_PAUSE_ALL = "com.rabbit.downloader.NOTIFICATION_PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.rabbit.downloader.NOTIFICATION_RESUME_ALL"
        private const val ACTION_RETRY_DOWNLOAD = "com.rabbit.downloader.NOTIFICATION_RETRY_DOWNLOAD"
        private const val EXTRA_DOWNLOAD_ID = "download_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = DownloadRepository(AppDatabase.getDatabase(appContext).appDao(), appContext)
                when (intent.action) {
                    ACTION_PAUSE_ALL -> repo.pauseAllDownloads()
                    ACTION_RESUME_ALL -> repo.resumeAllDownloads()
                    ACTION_RETRY_DOWNLOAD -> {
                        val id = intent.getIntExtra(EXTRA_DOWNLOAD_ID, -1)
                        if (id != -1) {
                            val download = repo.getDownloadById(id)
                            if (download != null) {
                                repo.updateStatus(download.gid ?: download.url, "Pending", timestamp = System.currentTimeMillis())
                                repo.enqueueDownloadWork()
                            }
                        }
                    }
                }
                repo.enqueueDownloadWork()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
