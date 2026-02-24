package com.rabbit.downloader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.net.toUri
import com.rabbit.downloader.MainActivity
import com.rabbit.downloader.R
import com.rabbit.downloader.data.AppDatabase
import kotlinx.coroutines.runBlocking

class ActiveDownloadsWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if ("com.rabbit.downloader.REFRESH_WIDGET" == intent.action || Intent.ACTION_USER_PRESENT == intent.action) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, ActiveDownloadsWidget::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            
            // 1. Notify the collection to refresh its data
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list)
            
            // 2. Force a full widget update to ensure the RemoteViews are actually re-sent and re-bound
            for (appWidgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, appWidgetId)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        val summary = runBlocking {
            val db = AppDatabase.getDatabase(context)
            val queued = db.appDao().getDownloadsByStatusSync(
                listOf(
                    "Pending",
                    "Starting",
                    "Waiting",
                    "Waiting for Wi-Fi",
                    "Waiting (Low Battery)",
                    "Waiting (Scheduled)",
                    "Waiting (Retry)"
                )
            ).size
            val active = db.appDao().getDownloadsByStatusSync(listOf("Downloading", "Seeding")).size
            val errors = db.appDao().getDownloadsByStatusSync(listOf("Error")).size
            "Queue: $queued · Active: $active · Errors: $errors"
        }
        views.setTextViewText(R.id.widget_queue_summary, summary)

        // Set up the intent that starts the WidgetService, which will
        // provide the views for this collection.
        val intent = Intent(context, WidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            data = toUri(Intent.URI_INTENT_SCHEME).toUri()
        }
        @Suppress("DEPRECATION")
        views.setRemoteAdapter(R.id.widget_list, intent)

        // The empty view is shown when the collection has no items
        views.setEmptyView(R.id.widget_list, R.id.widget_empty_view)
        
        // Refresh button click
        val refreshIntent = Intent(context, ActiveDownloadsWidget::class.java).apply {
            action = "com.rabbit.downloader.REFRESH_WIDGET"
        }
        val refreshPendingIntent = PendingIntent.getBroadcast(context, 0, refreshIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_refresh, refreshPendingIntent)

        val quickAddIntent = Intent(context, MainActivity::class.java).apply {
            action = "com.rabbit.downloader.OPEN_ADD"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val quickAddPendingIntent = PendingIntent.getActivity(
            context,
            2,
            quickAddIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_quick_add, quickAddPendingIntent)

        // Template for item clicks
        val itemClickIntent = Intent(context, MainActivity::class.java)
        val itemClickPendingIntent = PendingIntent.getActivity(context, 1, itemClickIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setPendingIntentTemplate(R.id.widget_list, itemClickPendingIntent)

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }
}
