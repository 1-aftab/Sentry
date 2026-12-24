package com.aesterisks.sentry.check

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.automation.NotificationReader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One field. [hidden] ones are shown on the phone, but hidden in logs and in the copied report. */
class Field(val name: String, val value: String, val hidden: Boolean = false)

class Entry(val app: String, val pkg: String, val time: Long, val hasText: Boolean, val hasReply: Boolean, val fields: List<Field>) {
    fun report(): String = buildString {
        append("== ").append(app).append(" text=").append(hasText).append(" reply=").append(hasReply).append('\n')
        fields.forEach { append(it.name).append(": ").append(if (it.hidden) Redact.shape(it.value) else it.value).append('\n') }
    }
}

/** Reads notifications only to show their fields. It never answers, and nothing is saved. */
class NotificationCheckListener : NotificationListenerService() {
    companion object {
        private const val TAG = "SentryCheck"
        val entries = MutableStateFlow<List<Entry>>(emptyList())
        val connected = MutableStateFlow(false)
    }

    override fun onListenerConnected() {
        connected.value = true
        runCatching { activeNotifications }.getOrNull()?.forEach(::add)
    }

    override fun onListenerDisconnected() {
        connected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) add(sbn)
    }

    private fun add(sbn: StatusBarNotification) {
        val app = ChatApps.find(sbn.packageName) ?: return
        val entry = runCatching { describe(app.name, sbn) }.getOrElse {
            Entry(app.name, sbn.packageName, sbn.postTime, false, false, listOf(Field("could not read", it.javaClass.simpleName)))
        }
        entries.update { (listOf(entry) + it).take(60) }
        entry.report().lines().forEach { Log.i(TAG, it) }
    }

    private fun describe(app: String, sbn: StatusBarNotification): Entry {
        val n = sbn.notification
        val x = n.extras
        val fields = mutableListOf<Field>()
        fun put(name: String, value: Any?, hidden: Boolean = false) {
            fields += Field(name, value?.toString() ?: "(none)", hidden)
        }

        val result = NotificationReader.read(sbn, catchUp = false)
        put(
            "Sentry sees",
            when (result) {
                is NotificationReader.Result.Message -> "a message"
                is NotificationReader.Result.Hidden -> "text hidden by Android"
                is NotificationReader.Result.Ignored -> "nothing: ${result.reason}"
            },
        )
        if (result is NotificationReader.Result.Message) {
            val post = result.post
            val chat = ChatApps.find(sbn.packageName)?.parser
                ?.chat(post.title, post.conversationTitle, post.isGroup, post.messages.filter { !it.fromMe }.map { it.sender })
            put("Sentry chat type", if (chat?.isGroup == true) "group" else "private")
            put("Sentry chat name", chat?.name, hidden = true)
        }
        put("title", x.getCharSequence(Notification.EXTRA_TITLE), hidden = true)
        put("text", x.getCharSequence(Notification.EXTRA_TEXT), hidden = true)
        put("bigText", x.getCharSequence(Notification.EXTRA_BIG_TEXT), hidden = true)
        put("subText", x.getCharSequence(Notification.EXTRA_SUB_TEXT), hidden = true)
        put("textLines", x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString(" | "), hidden = true)
        put("conversationTitle", x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE), hidden = true)
        put("isGroupConversation", if (x.containsKey("android.isGroupConversation")) x.getBoolean("android.isGroupConversation") else null)
        put("selfDisplayName", x.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME), hidden = true)
        val messages = NotificationReader.readMessages(x)
        put("messages", messages.size)
        messages.takeLast(5).forEachIndexed { i, m ->
            put("message ${i + 1} from", m.sender, hidden = true)
            put("message ${i + 1} is mine", m.fromMe)
            put("message ${i + 1} has a time", m.time > 0)
            put("message ${i + 1} text", m.text, hidden = true)
        }
        val actions = n.actions.orEmpty().toList()
        put("actions", actions.size)
        actions.forEachIndexed { i, a ->
            val semantic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) a.semanticAction else -1
            put("action ${i + 1}", "${a.title}, inputs ${a.remoteInputs.orEmpty().map { it.resultKey }}, semantic $semantic")
        }
        put("wear actions", Notification.WearableExtender(n).actions.map { "${it.title}, inputs ${it.remoteInputs.orEmpty().size}" })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            put("channel", n.channelId, hidden = true)
            put("shortcutId", n.shortcutId, hidden = true)
        }
        put("id", sbn.id, hidden = true)
        put("tag", sbn.tag, hidden = true)
        put("group", n.group, hidden = true)
        put("category", n.category)
        put("summary", n.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        put("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        put("time", SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(sbn.postTime)))

        val hasText = messages.any { !it.fromMe } || !x.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank()
        return Entry(app, sbn.packageName, sbn.postTime, hasText, NotificationReader.replyHandle(n) != null, fields)
    }
}
