package com.rabbit.downloader

import android.annotation.SuppressLint
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.work.ForegroundInfo
import com.rabbit.downloader.R
import com.rabbit.downloader.service.NotificationActionReceiver
import java.util.zip.CRC32
import kotlin.math.roundToInt

class NotificationHelper(private val context: Context) {
 
    companion object {
        private const val CHANNEL_ID = "rabbit_download_progress_v3"
        private const val COMPLETE_CHANNEL_ID = "rabbit_download_complete_v2"
        private const val SERVICE_CHANNEL_ID = "rabbit_silent_status_v3"
        private const val LINK_CHANNEL_ID = "rabbit_link_discovery"
        private const val ERROR_CHANNEL_ID = "rabbit_error_actions_v1"
        private const val PROGRESS_NOTIF_ID = 999
        private const val REMOTE_NOTIF_ID = 1000
        private const val LINK_NOTIF_ID = 1001
        private const val ACCESSIBILITY_PROMPT_ID = 1002
        private const val ACTION_PAUSE_ALL = "com.rabbit.downloader.NOTIFICATION_PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "com.rabbit.downloader.NOTIFICATION_RESUME_ALL"
        private const val ACTION_RETRY_DOWNLOAD = "com.rabbit.downloader.NOTIFICATION_RETRY_DOWNLOAD"
        private const val EXTRA_DOWNLOAD_ID = "download_id"
    }

    init {
        createNotificationChannels()
    }

    private fun maskSecret(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return "••••"
        if (trimmed.length <= 4) return "••••"
        return "••••${trimmed.takeLast(4)}"
    }

    private val cachedSmallIconCompat: IconCompat? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        smallIconBitmap?.let { IconCompat.createWithBitmap(it) }
    }

    private fun applySmallIcon(builder: NotificationCompat.Builder) {
        val iconCompat = cachedSmallIconCompat
        if (iconCompat != null) {
            builder.setSmallIcon(iconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }
    }

    private fun canPostNotifications(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(id: Int, notification: Notification) {
        if (!canPostNotifications()) return
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // 1. Active download progress channel (visible, not silent)
            val name = "Downloads (Progress)"
            val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Active download progress notifications"
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(channel)

            // 1b. Completion alert channel (audible/high)
            val completeName = "Download Complete Alerts"
            val completeChannel = NotificationChannel(COMPLETE_CHANNEL_ID, completeName, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Sound/vibration alerts when downloads complete"
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(completeChannel)

            // 2. Service/Status channel (Low priority for background worker / remote access)
            val serviceName = "Service Status"
            val serviceChannel = NotificationChannel(SERVICE_CHANNEL_ID, serviceName, NotificationManager.IMPORTANCE_MIN).apply {
                description = "Background service and remote access status"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(serviceChannel)

            // 3. Link discovery channel
            val linkName = "Link Discovery"
            val linkChannel = NotificationChannel(LINK_CHANNEL_ID, linkName, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Notifications for detected download links"
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(linkChannel)

            val errorChannel = NotificationChannel(ERROR_CHANNEL_ID, "Download Errors", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Actionable notifications for failed downloads"
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(errorChannel)
        }
    }


    fun getForegroundInfo(
        filename: String,
        progress: Float,
        speed: String?,
        activeCount: Int = 1,
        lines: List<String>? = null
    ): ForegroundInfo {
        val notification = createProgressNotification(filename, progress, speed, activeCount, lines)
        return ForegroundInfo(PROGRESS_NOTIF_ID, notification, foregroundServiceTypeDataSync)
    }

    fun getWaitingForegroundInfo(title: String, reason: String): ForegroundInfo {
        val notification = createWaitingNotification(title, reason)
        return ForegroundInfo(PROGRESS_NOTIF_ID, notification, foregroundServiceTypeDataSync)
    }

    fun getRemoteAccessForegroundInfo(ip: String, token: String): ForegroundInfo {
        val masked = maskSecret(token)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Remote Access Active")
            .setContentText("Remote control service is active at $ip:6800 | Secret: $masked")
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        applySmallIcon(builder)

        return ForegroundInfo(REMOTE_NOTIF_ID, builder.build(), foregroundServiceTypeDataSync)
    }

    fun showRemoteAccessNotification(ip: String, token: String) {
        if (!canPostNotifications()) return
        val masked = maskSecret(token)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Remote Access Active")
            .setContentText("Direct: $ip:6800 | Secret: $masked")
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        applySmallIcon(builder)

        notifySafely(REMOTE_NOTIF_ID, builder.build())
    }

    fun cancelRemoteAccessNotification() {
        NotificationManagerCompat.from(context).cancel(REMOTE_NOTIF_ID)
    }

    private fun createProgressNotification(
        filename: String,
        progress: Float,
        speed: String?,
        activeCount: Int,
        lines: List<String>?
    ): android.app.Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val parts = mutableListOf<String>()
        if (!speed.isNullOrEmpty()) parts.add(speed)
        val infoText = parts.joinToString(" • ")
        val progressInt = progress.coerceIn(0f, 100f).roundToInt()
        
        val displayTitle = when {
            activeCount == 0 && progressInt == 100 -> "$filename (100%)"
            activeCount == 0 -> filename
            else -> "$filename (${String.format(java.util.Locale.US, "%.1f", progress)}%)"
        }

        // Small Icon Zoom Logic: Extract and zoom the monochrome icon to make it bigger
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle(displayTitle)
            .setContentText(infoText)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progressInt, false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            
        applySmallIcon(builder)
        builder
            .addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                createBroadcastActionPendingIntent(ACTION_PAUSE_ALL, 1)
            )

        if (activeCount > 1 && !lines.isNullOrEmpty()) {
            val style = NotificationCompat.InboxStyle()
                .setBigContentTitle(filename)
            
            lines.take(8).forEach { style.addLine(it) }
            if (lines.size > 8) {
                style.setSummaryText("+${lines.size - 8} more")
            }
            builder.setStyle(style)
        }

        return builder.build()
    }

    private fun createWaitingNotification(
        title: String,
        reason: String
    ): android.app.Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle(title)
            .setContentText(reason)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        applySmallIcon(builder)
        builder
            .addAction(
                android.R.drawable.ic_media_play,
                "Resume",
                createBroadcastActionPendingIntent(ACTION_RESUME_ALL, 2)
            )

        return builder.build()
    }


    fun showCompleted(filename: String) {
        if (!canPostNotifications()) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, COMPLETE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Download Complete")
            .setContentText(filename)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        applySmallIcon(builder)

        val crc = CRC32()
        crc.update(filename.toByteArray())
        val notifId = (crc.value.toInt()) + 2000

        notifySafely(notifId, builder.build())
        
        // Ensure widget is updated when a completion notification is shown
        val widgetIntent = Intent("com.rabbit.downloader.REFRESH_WIDGET")
        widgetIntent.setComponent(android.content.ComponentName(context, "com.rabbit.downloader.widget.ActiveDownloadsWidget"))
        widgetIntent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        context.sendBroadcast(widgetIntent)
    }

    fun showLinkDetectedNotification(url: String) {
        if (!canPostNotifications()) return

        val intent = Intent(context, MainActivity::class.java).apply {
            action = "com.rabbit.downloader.ADD_DOWNLOAD"
            putExtra("url", url)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, url.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, LINK_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Link Detected")
            .setContentText("Download $url?")
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(R.drawable.ic_launcher_monochrome, "DOWNLOAD NOW", pendingIntent)

        applySmallIcon(builder)

        notifySafely(LINK_NOTIF_ID, builder.build())
    }

    fun showAccessibilityPrompt() {
        if (!canPostNotifications()) return

        val intent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, LINK_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Enable Rabbit Magic")
            .setContentText("Background link detection is disabled by Android. Tap here to enable it in Accessibility.")
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        applySmallIcon(builder)

        notifySafely(ACCESSIBILITY_PROMPT_ID, builder.build())
    }

    fun showClipboardMonitorSilentNotification() {
        if (!canPostNotifications()) return

        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Rabbit Link Monitor")
            .setContentText("Monitoring clipboard for download links...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        applySmallIcon(builder)

        notifySafely(1005, builder.build())
    }

    fun getClipboardMonitorForegroundInfo(): ForegroundInfo {
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Rabbit Link Monitor")
            .setContentText("Monitoring clipboard for download links...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        applySmallIcon(builder)

        return ForegroundInfo(1005, builder.build(), foregroundServiceTypeDataSync)
    }

    fun cancelProgress() {
        NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIF_ID)
    }

    fun showErrorWithActions(downloadId: Int, title: String, errorMessage: String?) {
        if (!canPostNotifications()) return

        val normalizedTitle = title.ifBlank { "Download failed" }
        val normalizedError = errorMessage?.take(120)?.ifBlank { "Tap to open details and retry." }
            ?: "Tap to open details and retry."
        val dedupeKey = "error_notified_${downloadId}_${normalizedError.hashCode()}"
        val prefs = context.getSharedPreferences("rabbit_notifications", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(dedupeKey, 0L)
        if (now - last < 10 * 60_000L) return
        prefs.edit { putLong(dedupeKey, now) }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("id", downloadId)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            2000 + downloadId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val retryIntent = createBroadcastActionPendingIntent(
            action = ACTION_RETRY_DOWNLOAD,
            requestCode = 3000 + downloadId,
            downloadId = downloadId
        )

        val builder = NotificationCompat.Builder(context, ERROR_CHANNEL_ID)
            .setColor(0xFFE57373.toInt())
            .setContentTitle("Download Error")
            .setContentText("$normalizedTitle: $normalizedError")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$normalizedTitle\n$normalizedError"
                )
            )
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(android.R.drawable.ic_popup_sync, "Retry", retryIntent)
            .addAction(android.R.drawable.ic_menu_view, "Open", openPendingIntent)

        applySmallIcon(builder)
        notifySafely(4000 + downloadId, builder.build())
    }

    private fun createBroadcastActionPendingIntent(
        action: String,
        requestCode: Int,
        downloadId: Int? = null
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            if (downloadId != null) {
                putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun getBitmapFromResource(resId: Int): Bitmap? {
        val drawable = ContextCompat.getDrawable(context, resId) ?: return null
        
        // Use a fixed larger size for high-quality rendering
        val size = (128 * context.resources.displayMetrics.density).toInt().coerceIn(128, 256)
        val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        
        // Adaptive icons have a lot of padding (the "safe zone"). 
        // We expand the bounds significantly beyond the canvas into the "safe zone" to "zoom in" on the logo.
        val zoomFactor = 0.50f // 33% zoom in to maximize visibility
        val margin = -(size * zoomFactor).toInt()
        drawable.setBounds(margin, margin, size - margin, size - margin)
        drawable.draw(canvas)
        
        return bitmap
    }
}


    private val foregroundServiceTypeDataSync: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
