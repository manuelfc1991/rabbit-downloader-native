package com.rabbit.downloader

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.createBitmap
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.rabbit.downloader.R
import java.util.zip.CRC32
import kotlin.math.roundToInt

class NotificationHelper(private val context: Context) {
 
    companion object {
        private const val CHANNEL_ID = "rabbit_download_progress_v2"
        private const val COMPLETE_CHANNEL_ID = "rabbit_download_complete_v1"
        private const val SERVICE_CHANNEL_ID = "rabbit_silent_status_v3"
        private const val LINK_CHANNEL_ID = "rabbit_link_discovery"
        private const val PROGRESS_NOTIF_ID = 999
        private const val REMOTE_NOTIF_ID = 1000
        private const val LINK_NOTIF_ID = 1001
        private const val ACCESSIBILITY_PROMPT_ID = 1002
    }

    init {
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // 1. Download progress channel (silent foreground/progress updates)
            val name = "Downloads (Silent Progress)"
            val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW).apply {
                description = "Silent background progress and engine status notifications"
                setShowBadge(true)
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(channel)

            // 1b. Completion alert channel (audible)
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
        return ForegroundInfo(PROGRESS_NOTIF_ID, notification)
    }

    fun getWaitingForegroundInfo(title: String, reason: String): ForegroundInfo {
        val notification = createWaitingNotification(title, reason)
        return ForegroundInfo(PROGRESS_NOTIF_ID, notification)
    }

    fun getRemoteAccessForegroundInfo(ip: String, token: String): ForegroundInfo {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Remote Access Active")
            .setContentText("Remote control service is active at $ip:6800 | Secret: $token")
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        return ForegroundInfo(REMOTE_NOTIF_ID, builder.build())
    }

    fun showRemoteAccessNotification(ip: String, token: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Remote Access Active")
            .setContentText("Direct: $ip:6800 | Secret: $token")
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        NotificationManagerCompat.from(context).notify(REMOTE_NOTIF_ID, builder.build())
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
        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle(displayTitle)
            .setContentText(infoText)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setProgress(100, progressInt, false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            
        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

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

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle(title)
            .setContentText(reason)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        return builder.build()
    }


    fun showCompleted(filename: String) {
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, COMPLETE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Download Complete")
            .setContentText(filename)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        val crc = CRC32()
        crc.update(filename.toByteArray())
        val notifId = (crc.value.toInt()) + 2000

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
        
        // Ensure widget is updated when a completion notification is shown
        val widgetIntent = Intent("com.rabbit.downloader.REFRESH_WIDGET")
        widgetIntent.setComponent(android.content.ComponentName(context, "com.rabbit.downloader.widget.ActiveDownloadsWidget"))
        widgetIntent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        context.sendBroadcast(widgetIntent)
    }

    fun showLinkDetectedNotification(url: String) {
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(context, MainActivity::class.java).apply {
            action = "com.rabbit.downloader.ADD_DOWNLOAD"
            putExtra("url", url)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, url.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, LINK_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Link Detected")
            .setContentText("Download $url?")
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(R.drawable.ic_launcher_monochrome, "DOWNLOAD NOW", pendingIntent)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        }

        NotificationManagerCompat.from(context).notify(LINK_NOTIF_ID, builder.build())
    }

    fun showAccessibilityPrompt() {
        val intent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, LINK_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Enable Rabbit Magic")
            .setContentText("Background link detection is disabled by Android. Tap here to enable it in Accessibility.")
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        }

        NotificationManagerCompat.from(context).notify(ACCESSIBILITY_PROMPT_ID, builder.build())
    }

    fun showClipboardMonitorSilentNotification() {
        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Rabbit Link Monitor")
            .setContentText("Monitoring clipboard for download links...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        NotificationManagerCompat.from(context).notify(1005, builder.build())
    }

    fun getClipboardMonitorForegroundInfo(): ForegroundInfo {
        val largeIcon = getBitmapFromResource(R.mipmap.ic_launcher)
        val smallIconBitmap = getBitmapFromResource(R.drawable.ic_launcher_monochrome) ?: largeIcon
        val smallIconCompat = smallIconBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }

        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
            .setColor(0xFF4DB6AC.toInt())
            .setContentTitle("Rabbit Link Monitor")
            .setContentText("Monitoring clipboard for download links...")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setGroup("rabbit_service_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (smallIconCompat != null) {
            builder.setSmallIcon(smallIconCompat)
        } else {
            builder.setSmallIcon(R.drawable.ic_launcher_monochrome)
        }

        return ForegroundInfo(1005, builder.build())
    }

    fun cancelProgress() {
        NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIF_ID)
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
