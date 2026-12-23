package com.aesterisks.sentry.data.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.aesterisks.sentry.MainActivity
import com.aesterisks.sentry.R
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.widget.SentryWidgetToggleReceiver

/**
 * Background protection: runs while auto-reply is ON so the OS is far less
 * likely to kill the process (which would silently stop replies). The
 * persistent notification doubles as the Pause/Resume remote control.
 *
 * Started/stopped by [sync], which the application calls whenever the
 * auto-reply pref changes and on every process start.
 */
class SentryForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "sentry_status"
        private const val NOTIF_ID = 44

        fun sync(context: Context) {
            val app = context.applicationContext
            SentryPreferences.init(app)
            if (SentryPreferences.autoReplyEnabled.value) {
                val intent = Intent(app, SentryForegroundService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { app.startForegroundService(intent) }
                } else {
                    runCatching { app.startService(intent) }
                }
            } else {
                runCatching { app.stopService(Intent(app, SentryForegroundService::class.java)) }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SentryPreferences.init(applicationContext)
        if (!SentryPreferences.autoReplyEnabled.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID, buildNotification())
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Sentry status", NotificationManager.IMPORTANCE_LOW)
                        .apply { description = "Keeps auto-reply alive in the background" }
                )
            }
        }

        val openPi = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val togglePi = PendingIntent.getBroadcast(
            this,
            11,
            Intent(this, SentryWidgetToggleReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sentry Auto-Reply is ON")
            .setContentText("Background protection active — replies send automatically")
            .setContentIntent(openPi)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(
                Notification.Action.Builder(
                    R.drawable.ic_notification, "Pause", togglePi
                ).build()
            )
            .build()
    }
}
