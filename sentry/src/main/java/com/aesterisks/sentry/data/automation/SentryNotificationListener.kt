package com.aesterisks.sentry.data.automation

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.aesterisks.sentry.data.prefs.SentryPreferences
import java.util.Locale

/**
 * Notification listener powering Sentry Auto-Reply: extracts the newest message body
 * from MessagingStyle notifications and the quick-reply (RemoteInput) handle, then
 * hands them to [SentryAutoReplyManager]. The read-aloud / accessibility / dismiss
 * halves of Aesterisk's listener are not part of Sentry.
 */
class SentryNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "SentryNotifListener"

        @Volatile
        var instance: SentryNotificationListener? = null
            private set
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        SentryAutoReplyManager.setListenerConnected(true)
        SentryAutoReplyManager.onListenerConnected(applicationContext)
        Log.i(TAG, "NotificationListenerService connected")
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        SentryAutoReplyManager.setListenerConnected(false)
        Log.w(TAG, "NotificationListenerService disconnected")
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: Bundle.EMPTY

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (isOngoing || isGroupSummary) return

        SentryPreferences.init(applicationContext)

        // Keep the helper's supported-package set in step with the per-app toggles.
        SentryAutoReplyHelper.extraPackages = SentryPreferences.appsEnabled.value.split(',')
            .map { it.trim() }.filter { it.isNotBlank() }.toSet()

        if (!SentryAutoReplyHelper.isWhatsAppPackage(pkg)) return

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        val isGroupConv = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        val messageBody = extractBestNotificationBody(notification, extras)
        val replyHandle = extractReplyActionHandle(sbn.key, notification)
        val cleanGroupName = conversationTitle?.trim()?.takeIf { it.isNotBlank() }

        SentryAutoReplyManager.recordLatestIncomingNotification(
            context = applicationContext,
            notificationKey = sbn.key,
            packageName = pkg,
            appLabel = resolveAppFriendlyName(pkg),
            rawTitle = rawTitle,
            rawText = messageBody,
            conversationTitle = cleanGroupName,
            isGroupConversationExtra = isGroupConv,
            isGroupSummary = isGroupSummary,
            replyHandle = replyHandle
        )

        if (SentryPreferences.autoReplyEnabled.value) {
            SentryAutoReplyManager.onWhatsAppNotificationPosted(
                context = applicationContext,
                notificationKey = sbn.key,
                packageName = pkg,
                rawTitle = rawTitle,
                rawText = messageBody,
                conversationTitle = conversationTitle,
                isGroupConversationExtra = isGroupConv,
                isGroupSummary = isGroupSummary,
                replyHandle = replyHandle
            )
        }
    }

    private fun resolveAppFriendlyName(pkg: String): String {
        val pm = applicationContext.packageManager
        val appName = runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString().trim()
        }.getOrNull()
        if (!appName.isNullOrBlank()) return appName
        return pkg.substringAfterLast('.').replaceFirstChar { it.uppercase(Locale.ROOT) }
    }

    private fun extractBestNotificationBody(notification: Notification, extras: Bundle): String {
        // 1. Prefer MessagingStyle EXTRA_MESSAGES to avoid "2 new messages" collapsed text
        @Suppress("DEPRECATION")
        val msgBundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!msgBundles.isNullOrEmpty()) {
            for (idx in msgBundles.indices.reversed()) {
                val bundle = msgBundles[idx] as? Bundle ?: continue
                val text = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
                if (text.isBlank()) continue

                val sender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    (bundle.getParcelable("sender_person") as? Person)?.name?.toString()?.trim()
                        ?: bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
                } else {
                    bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
                }

                // Skip own echoed bubble in MessagingStyle
                if (sender.equals("You", ignoreCase = true) || sender.equals("Me", ignoreCase = true)) {
                    continue
                }
                return text
            }
        }

        // 2. Try BIG_TEXT, then standard TEXT
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val stdText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()

        // 3. Fallback to InboxStyle TEXT_LINES if standard text is a summary like "2 new messages"
        if (stdText.isNullOrBlank() || stdText.contains("new messages", ignoreCase = true)) {
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            val lastLine = lines?.lastOrNull()?.toString()?.trim()
            if (!lastLine.isNullOrBlank()) {
                return if (lastLine.contains(": ")) lastLine.substringAfter(": ").trim() else lastLine
            }
        }

        return bigText?.takeIf { it.isNotBlank() } ?: stdText.orEmpty()
    }

    /** Public wrapper used when re-binding handles after a process restart. */
    fun handleFor(sbn: StatusBarNotification): SentryAutoReplyManager.ReplyActionHandle? {
        val n = sbn.notification ?: return null
        return extractReplyActionHandle(sbn.key, n)
    }

    private fun extractReplyActionHandle(
        notificationKey: String,
        notification: Notification
    ): SentryAutoReplyManager.ReplyActionHandle? {
        val candidates = mutableListOf<Notification.Action>()
        notification.actions?.let { candidates.addAll(it) }
        Notification.WearableExtender(notification).actions?.let { candidates.addAll(it) }

        val replyActions = candidates.filter { action ->
            val ri = action.remoteInputs
            val pi: PendingIntent? = action.actionIntent
            ri != null && ri.isNotEmpty() && pi != null
        }
        if (replyActions.isEmpty()) return null

        val preferred = replyActions.firstOrNull { action ->
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                action.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY) ||
                action.title?.toString()?.contains("reply", ignoreCase = true) == true
        } ?: replyActions.first()

        val remoteInputs = preferred.remoteInputs ?: return null
        val pendingIntent = preferred.actionIntent ?: return null
        return SentryAutoReplyManager.ReplyActionHandle(
            notificationKey = notificationKey,
            pendingIntent = pendingIntent,
            remoteInputs = remoteInputs
        )
    }
}
