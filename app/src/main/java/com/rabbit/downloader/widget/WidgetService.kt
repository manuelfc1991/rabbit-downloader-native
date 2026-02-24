package com.rabbit.downloader.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.rabbit.downloader.R
import com.rabbit.downloader.data.AppDatabase
import com.rabbit.downloader.data.Download
import kotlinx.coroutines.runBlocking

class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ActiveDownloadsRemoteViewsFactory(this.applicationContext)
    }
}

class ActiveDownloadsRemoteViewsFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    private var activeDownloads = listOf<Download>()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        // This is called when we call AppWidgetManager.notifyAppWidgetViewDataChanged
        // Since it runs on a background thread by the system, we can do blocking DB calls.
        runBlocking {
            try {
                val db = AppDatabase.getDatabase(context)
                val statuses = listOf(
                    "Downloading", "Pending", "Starting", "Seeding", 
                    "Waiting", "Waiting for Wi-Fi", "Waiting (Low Battery)", "Waiting (Scheduled)",
                    "Waiting (Low Storage)", "Completed"
                )
                val allRelevant = db.appDao().getDownloadsByStatusSync(statuses)
                // Only show "Completed" if they finished recently (last 5 minutes)
                // so the user has a chance to see them hit 100% on the widget.
                val now = System.currentTimeMillis()
                activeDownloads = allRelevant.filter { 
                    it.status != "Completed" || (now - it.timestamp) < 300000 
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onDestroy() {
        activeDownloads = emptyList()
    }

    override fun getCount(): Int = activeDownloads.size

    override fun getViewAt(position: Int): RemoteViews? {
        if (position >= activeDownloads.size) return null

        val download = activeDownloads[position]
        val views = RemoteViews(context.packageName, R.layout.widget_item)

        views.setTextViewText(R.id.widget_item_title, download.title ?: "Fetching...")
        
        val speed = download.downloadSpeed ?: "Connecting..."
        val status = download.status
        views.setTextViewText(R.id.widget_item_speed, if (status == "Downloading") speed else status)
        
        val progress = download.progress.toInt()
        views.setTextViewText(R.id.widget_item_progress_text, "$progress%")
        views.setProgressBar(R.id.widget_item_progress_bar, 100, progress, false)

        // Set fill-in intent for clicking the item
        val fillInIntent = Intent().apply {
            putExtra("id", download.id)
            putExtra("gid", download.gid)
        }
        views.setOnClickFillInIntent(R.id.widget_item_container, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews {
        return RemoteViews(context.packageName, R.layout.widget_item)
    }

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = activeDownloads[position].id.toLong()

    override fun hasStableIds(): Boolean = true
}
