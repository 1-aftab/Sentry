package com.aesterisks.sentry.data.automation

import android.app.Notification
import android.app.Person
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.Post
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.RawMessage
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager.ReplyActionHandle

/** Turns a messaging app's notification into a [Post]. */
object NotificationReader {

    sealed interface Result {
        class Message(val post: Post) : Result

        /** Android 15 or newer replaced the text, because it may contain a code. */
        class Hidden(val time: Long) : Result
        class Ignored(val reason: String) : Result
    }

    fun read(sbn: StatusBarNotification, catchUp: Boolean): Result {
        val app = ChatApps.find(sbn.packageName) ?: return Result.Ignored("Not a supported app")
        val n = sbn.notification ?: return Result.Ignored("Empty")
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return Result.Ignored("Summary of other notifications")
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return Result.Ignored("Ongoing, such as a call")
        val extras = n.extras ?: return Result.Ignored("Empty")

        val time = n.`when`.takeIf { it > 0 } ?: sbn.postTime
        val listed = readMessages(extras)
        if ((listed.map { it.text } + plainText(extras)).any(::isHiddenByAndroid)) return Result.Hidden(time)
        val structured = listed.isNotEmpty()
        val handle = replyHandle(n)
        if (!structured && handle == null && !app.parser.textIsAlwaysAMessage) {
            return Result.Ignored("No list of messages and no reply button")
        }
        val messages = listed.map { if (it.time > 0) it else it.copy(time = time) }.ifEmpty {
            listOf(RawMessage(sender = null, text = plainText(extras), time = time, fromMe = false))
        }.filterNot { app.parser.isNotice(it.text) }
        if (messages.all { it.text.isBlank() }) return Result.Ignored("The app does not show the message")

        return Result.Message(
            Post(
                notificationKey = sbn.key,
                packageName = sbn.packageName,
                title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
                isGroup = extras.getBoolean("android.isGroupConversation", false),
                shortcutId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.shortcutId.orEmpty() else "",
                messages = messages,
                structured = structured,
                handle = handle,
                catchUp = catchUp,
            ),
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
    fun readMessages(extras: Bundle): List<RawMessage> {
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

    /** The quick-reply button, if there is one. */
    fun replyHandle(n: Notification): ReplyActionHandle? {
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
