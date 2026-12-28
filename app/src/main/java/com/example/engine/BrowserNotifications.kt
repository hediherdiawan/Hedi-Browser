package com.example.engine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class BrowserNotifications(private val context: Context) {

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val downloadChannel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                context.getString(R.string.notification_channel_downloads),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Status akselerator unduhan Hedi Browser"
            }
            val mediaChannel = NotificationChannel(
                CHANNEL_MEDIA,
                context.getString(R.string.notification_channel_media),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifikasi saat media bisa diunduh terdeteksi"
            }
            manager.createNotificationChannel(downloadChannel)
            manager.createNotificationChannel(mediaChannel)
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun notifyDownloadStarted(notifId: Int, fileName: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_hedi_logo)
            .setContentTitle("Mengunduh dengan Akselerator")
            .setContentText(fileName)
            .setOngoing(true)
            .setContentIntent(contentIntent())
            .setProgress(0, 0, true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notif) }
    }

    fun notifyDownloadCompleted(notifId: Int, fileName: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_hedi_logo)
            .setContentTitle("Unduhan Selesai")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notif) }
    }

    fun notifyDownloadFailed(notifId: Int, fileName: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_hedi_logo)
            .setContentTitle("Unduhan Gagal")
            .setContentText(fileName)
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notif) }
    }

    fun notifyMediaDetected(count: Int, pageTitle: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_MEDIA)
            .setSmallIcon(R.drawable.ic_hedi_logo)
            .setContentTitle("$count media siap diunduh")
            .setContentText(pageTitle.ifBlank { "Ketuk untuk membuka Hedi Browser" })
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent())
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(MEDIA_NOTIF_ID, notif) }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "hedi_downloads"
        const val CHANNEL_MEDIA = "hedi_media"
        const val MEDIA_NOTIF_ID = 9001
    }
}
