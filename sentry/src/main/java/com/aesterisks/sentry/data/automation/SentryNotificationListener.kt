package com.aesterisks.sentry.data.automation

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.ReplyActionHandle

/** Hands new messages to [SentryAutoReplyManager]. */
class SentryNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "SentryNotifListener"

        @Volatile
        private var instance: SentryNotificationListener? = null

        /** The quick-reply button currently shown for this notification, if there is one. */
        fun currentReplyHandle(notificationKey: String): ReplyActionHandle? = runCatching {
            val service = instance ?: return null
            service.activeNotifications.firstOrNull { it.key == notificationKey }?.let { NotificationReader.replyHandle(it.notification) }
        }.getOrNull()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        SentryAutoReplyManager.setListenerConnected(true)
        Log.i(TAG, "connected")
        SentryAutoReplyManager.onConnected()
        // Messages can arrive while Android has the listener stopped. Pick those up now.
        runCatching { activeNotifications }.getOrNull()?.forEach { sbn ->
            handle(sbn, catchUp = true)
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        SentryAutoReplyManager.setListenerConnected(false)
        Log.w(TAG, "disconnected")
        // Does nothing when the user has revoked notification access.
        runCatching { requestRebind(ComponentName(this, SentryNotificationListener::class.java)) }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn, catchUp = false)
    }

    private fun handle(sbn: StatusBarNotification, catchUp: Boolean) {
        when (val result = NotificationReader.read(sbn, catchUp)) {
            is NotificationReader.Result.Message -> SentryAutoReplyManager.onPosted(result.post)
            is NotificationReader.Result.Hidden -> SentryAutoReplyManager.onHidden(sbn.key, sbn.packageName, result.time)
            is NotificationReader.Result.Ignored -> Unit
        }
    }
}
