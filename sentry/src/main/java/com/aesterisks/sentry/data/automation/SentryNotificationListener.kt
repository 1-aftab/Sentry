package com.aesterisks.sentry.data.automation

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.Post
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.RawMessage
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.ReplyActionHandle

/** Turns messaging notifications into [Post]s and hands them to [SentryAutoReplyManager]. */
class SentryNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "SentryNotifListener"

        @Volatile
        private var instance: SentryNotificationListener? = null

        /** The quick-reply button currently shown for this notification, if there is one. */
        fun currentReplyHandle(notificationKey: String): ReplyActionHandle? = runCatching {
            val service = instance ?: return null
            service.activeNotifications.firstOrNull { it.key == notificationKey }
                ?.let { service.replyHandle(it.notification) }
        }.getOrNull()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        SentryAutoReplyManager.setListenerConnected(true)
        Log.i(TAG, "connected")
        // Messages can arrive while Android has the listener stopped. Pick those up now.
        runCatching { activeNotifications }.getOrNull()?.forEach { sbn ->
            toPost(sbn, catchUp = true)?.let(SentryAutoReplyManager::onPosted)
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
        if (sbn != null) toPost(sbn, catchUp = false)?.let(SentryAutoReplyManager::onPosted)
    }

    /** Called on Android 8 and newer. Older versions don't say why a notification went away. */
    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        if (sbn == null) return
        when (reason) {
            REASON_CLICK -> SentryAutoReplyManager.onChatOpened(sbn.key, tapped = true)
            REASON_APP_CANCEL, REASON_APP_CANCEL_ALL -> SentryAutoReplyManager.onChatOpened(sbn.key, tapped = false)
        }
    }

    private fun toPost(sbn: StatusBarNotification, catchUp: Boolean): Post? {
        val n = sbn.notification ?: return null
        if (sbn.packageName == packageName) return null
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return null
        val extras = n.extras ?: return null

        val listed = readMessages(extras)
        if ((listed.map { it.text } + plainText(extras)).any(::isHiddenByAndroid)) {
            SentryAutoReplyManager.onHidden(sbn.key, sbn.packageName, n.`when`.takeIf { it > 0 } ?: sbn.postTime)
            return null
        }
        val structured = listed.isNotEmpty()
        val messages = listed.ifEmpty {
            val time = n.`when`.takeIf { it > 0 } ?: sbn.postTime
            listOf(RawMessage(sender = null, text = plainText(extras), time = time, fromMe = false))
        }

        return Post(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            isGroup = extras.getBoolean("android.isGroupConversation", false),
            shortcutId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.shortcutId.orEmpty() else "",
            messages = messages,
            structured = structured,
            handle = replyHandle(n),
            catchUp = catchUp,
        )
    }

    /** Android 15 and newer replaces the text of notifications that seem to contain a code. */
    private fun isHiddenByAndroid(text: String): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && text.isNotEmpty() &&
            (text == hiddenText || text == "Sensitive notification content hidden")

    /** Android's own wording in the phone's language. */
    private val hiddenText: String? by lazy {
        runCatching {
            val system = Resources.getSystem()
            system.getString(system.getIdentifier("redacted_notification_message", "string", "android"))
        }.getOrNull()
    }

    /** Every message in a MessagingStyle notification, so several quick texts are all seen. */
    @Suppress("DEPRECATION")
    private fun readMessages(extras: Bundle): List<RawMessage> {
        val self = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim()
        return extras.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty().mapNotNull { item ->
            val bundle = item as? Bundle ?: return@mapNotNull null
            val text = bundle.getCharSequence("text")?.toString()?.trim()
            if (text.isNullOrEmpty()) return@mapNotNull null
            val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (bundle.getParcelable<android.os.Parcelable>("sender_person") as? Person)?.name
            } else {
                null
            }
            val sender = (person ?: bundle.getCharSequence("sender"))?.toString()?.trim()
            // Android leaves the sender empty for the phone owner's own messages.
            val fromMe = sender.isNullOrEmpty() || sender.equals("You", ignoreCase = true) || sender == self
            RawMessage(sender, text, bundle.getLong("time"), fromMe)
        }
    }

    private fun plainText(extras: Bundle): String {
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.contains("new messages", ignoreCase = true)) {
            val line = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString()?.trim()
            if (!line.isNullOrEmpty()) return line.substringAfter(": ").trim()
        }
        return extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()?.ifEmpty { null } ?: text
    }

    private fun replyHandle(n: Notification): ReplyActionHandle? {
        val actions = n.actions.orEmpty().toList() + Notification.WearableExtender(n).actions
        val replies = actions.filter { !it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }
        val best = replies.firstOrNull {
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY) ||
                it.title?.contains("reply", ignoreCase = true) == true
        } ?: replies.firstOrNull() ?: return null
        return ReplyActionHandle(best.actionIntent, best.remoteInputs)
    }
}
