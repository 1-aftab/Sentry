package com.aesterisks.sentry.data.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.aesterisks.sentry.MainActivity
import com.aesterisks.sentry.R
import com.aesterisks.sentry.SentryApp
import com.aesterisks.sentry.data.prefs.SentryPreferences

/**
 * Tells the owner about messages Sentry left for them. There is one notification per chat, and it never
 * contains the message itself.
 */
object AttentionAlerts {
    private const val URGENT = "sentry_urgent"
    private const val UNANSWERED = "sentry_unanswered"
    private const val ID = 49

    /** Emergencies and anything the owner's rules send to them. Always shown. */
    fun urgent(chatKey: String, packageName: String, sender: String, app: String, reason: String, maybeSent: Boolean = false) =
        show(
            URGENT, chatKey, packageName, "$sender needs you",
            "$app: ${reason.ifBlank { "Sentry left this message for you" }}." + if (maybeSent) "" else " Sentry did not answer.",
        )

    /** No AI could answer and no fallback reply was sent, or sending failed. Part of the "Problem alerts" setting. */
    fun unanswered(chatKey: String, packageName: String, sender: String, app: String, reason: String, maybeSent: Boolean = false) {
        if (!SentryPreferences.problemAlerts.value) return
        show(UNANSWERED, chatKey, packageName, (if (maybeSent) "Check your chat: " else "Not answered: ") + sender, "$app: $reason." + if (maybeSent) "" else " Nothing was sent.")
    }

    private fun show(channel: String, chatKey: String, packageName: String, title: String, text: String) {
        val context = SentryApp.appContext ?: return
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        val urgent = channel == URGENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                if (urgent) {
                    NotificationChannel(channel, "Urgent messages", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Emergencies and messages your rules send to you"
                        enableVibration(true)
                    }
                } else {
                    NotificationChannel(channel, "Unanswered messages", NotificationManager.IMPORTANCE_DEFAULT)
                        .apply { description = "Messages Sentry could not answer" }
                },
            )
        }
        // Opens the messaging app, where the owner can answer.
        val open = context.packageManager.getLaunchIntentForPackage(packageName) ?: Intent(context, MainActivity::class.java)
        val tag = "$channel:$chatKey"
        val tap = PendingIntent.getActivity(
            context, tag.hashCode(), open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            notifications.notify(
                tag, ID,
                NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setOnlyAlertOnce(!urgent)
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }
}
