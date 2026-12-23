package com.aesterisks.sentry.data.automation

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.aesterisks.sentry.SentryApp
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.ChatMessageRow
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.activity.TotalName
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Answers messaging notifications. Every chat has its own queue, memory and timers, so people who
 * write at the same time never mix, and several quick texts from one person get one reply.
 *
 * Notifications are handled one at a time under [lock]. Writing a reply happens outside the lock,
 * so a slow Gemini request in one chat never holds up another.
 */
object SentryAutoReplyManager {

    private const val TAG = "SentryAutoReply"

    /** Never wait longer than this after the first text. */
    private const val MAX_WAIT_MS = 5_000L
    /** A model that takes longer than this is dropped for the next one. */
    private const val SLOW_MODEL_MS = 5_000L
    /** Older unread texts are only used as context, not answered. */
    private const val BATCH_WINDOW_MS = 120_000L
    private const val MAX_AGE_MS = 24 * 3_600_000L
    private const val CATCH_UP_MS = 10 * 60_000L
    private const val GROUP_THREAD_MS = 180_000L
    private const val HISTORY_MS = 30L * 24 * 3_600_000L
    private const val HISTORY_LINES = 24

    data class RawMessage(val sender: String?, val text: String, val time: Long, val fromMe: Boolean)

    class ReplyActionHandle(val pendingIntent: PendingIntent, val remoteInputs: Array<RemoteInput>)

    /** One notification, already read from Android. */
    class Post(
        val notificationKey: String,
        val packageName: String,
        val title: String,
        val conversationTitle: String?,
        val isGroup: Boolean,
        val shortcutId: String,
        val messages: List<RawMessage>,
        /** False when the app shows plain text without a sender and time for each message. */
        val structured: Boolean,
        val handle: ReplyActionHandle?,
        /** Read after a reconnect rather than when it arrived. */
        val catchUp: Boolean,
    )

    private class Incoming(
        val key: String,
        val sender: String,
        val text: String,
        val time: Long,
        val arrivedAt: Long,
    )

    /** Live state of one conversation. Only touched while holding [lock]. */
    private class Chat(val key: String, val packageName: String, val name: String, val isGroup: Boolean) {
        var notificationKey = ""
        var handle: ReplyActionHandle? = null
        val pending = mutableListOf<Incoming>()
        var job: Job? = null
        var repliedAt = 0L
        var lastReply = ""
        val repliedTo = HashMap<String, Long>()
        val seenTexts = HashMap<String, Long>()
        var fallbackTurn = 0

        val app get() = SentryAutoReplyHelper.appName(packageName)
        val isWhatsApp get() = SentryAutoReplyHelper.isWhatsApp(packageName)
    }

    private class Draft(val text: String, val type: String, val model: String = "", val reason: String = "")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inbox = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val lock = Mutex()
    private val chats = HashMap<String, Chat>()
    private val chatByNotification = HashMap<String, Chat>()
    /** Messages that arrived while auto-reply was off, so switching it on doesn't answer them. */
    private val seenWhileOff = LinkedHashSet<String>()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    /** Result of the most recent AI attempt, shown on the Replies tab. */
    private val _lastAiStatus = MutableStateFlow<String?>(null)
    val lastAiStatus: StateFlow<String?> = _lastAiStatus.asStateFlow()

    init {
        scope.launch {
            for (task in inbox) {
                runCatching { lock.withLock { task() } }.onFailure { Log.e(TAG, "could not handle notification", it) }
            }
        }
    }

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    fun isNotificationListenerEnabled(context: Context): Boolean = runCatching {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    }.getOrNull().orEmpty().contains(context.packageName)

    fun onPosted(post: Post) {
        inbox.trySend { ingest(post) }
    }

    /** Android hid the text, so Sentry can't answer. It is recorded, or the message would seem lost. */
    fun onHidden(notificationKey: String, packageName: String, time: Long) {
        inbox.trySend {
            val apps = SentryPreferences.appsEnabled.value.split(',').map { it.trim() }
            val chat = chatByNotification[notificationKey]
            // The app also posts the notification again to show Sentry's own reply.
            val ownReply = chat != null && System.currentTimeMillis() - chat.repliedAt < 5_000L
            if (SentryPreferences.autoReplyEnabled.value && packageName in apps && !ownReply &&
                time >= maxOf(SentryPreferences.enabledAt.value, SentryPreferences.ignoreBefore.value)
            ) {
                val app = SentryAutoReplyHelper.appName(packageName)
                val key = ActivityLog.hash("hidden|$notificationKey|$time")
                val sender = chat?.name ?: "Unknown sender"
                val reason = "Android hid the text because it may contain a code"
                LiveFeed.seen(app, time)
                LiveFeed.put(LiveFeed.Item(key, sender, app, LiveFeed.Stage.SKIPPED, time, detail = reason))
                ActivityLog.record(
                    EventType.SKIPPED, app, key = key,
                    sender = sender, chatKey = chat?.key.orEmpty(), reason = reason,
                    total = TotalName.WA_SKIPPED.takeIf { SentryAutoReplyHelper.isWhatsApp(packageName) },
                )
            }
        }
    }

    // ---------------------------------------------------------------- incoming

    private suspend fun ingest(post: Post) {
        val apps = SentryPreferences.appsEnabled.value.split(',').map { it.trim() }
        if (post.packageName !in apps) return

        val now = System.currentTimeMillis()
        val isInstagram = SentryAutoReplyHelper.isInstagram(post.packageName)
        val posted = if (isInstagram) markOwnInstagramMessages(post, now) else post.messages
        if (isInstagram && posted.all { it.fromMe }) {
            // Nothing to answer. The title may show only the owner's username, so keep the known chat.
            chatByNotification[post.notificationKey]?.let { chat -> posted.lastOrNull()?.let { rememberOwnMessage(chat, it) } }
            return
        }
        val instagram = if (isInstagram) {
            SentryAutoReplyHelper.readInstagramChat(
                post.title, post.conversationTitle, post.isGroup, posted.filter { !it.fromMe }.map { it.sender },
            )
        } else {
            null
        }
        val (isGroup, groupName, titleSender) = instagram?.let { Triple(it.isGroup, it.name, it.name) }
            ?: SentryAutoReplyHelper.parseGroupMetadata(post.title, post.conversationTitle, post.isGroup)
        val chatName = (if (isGroup) groupName else titleSender).orEmpty()
        val nameKey = SentryAutoReplyHelper.normalizeSenderKey(chatName).ifBlank { chatName }
        if (nameKey.isBlank()) return
        // Without a chat id, Instagram's notification key still tells apart two chats with the same name.
        val chatId = post.shortcutId.ifEmpty { if (isInstagram) post.notificationKey else "" }
        val chatKey = listOf(post.packageName, if (isGroup) "group" else "direct", nameKey, chatId).joinToString("|")

        val (own, received) = posted.partition { it.fromMe || instagram?.isOwner(it.sender) == true }
        val incoming = received.mapNotNull { m ->
            val text = SentryAutoReplyHelper.sanitizeText(m.text)
            val sender = if (isGroup) SentryAutoReplyHelper.cleanSenderDisplay(m.sender ?: titleSender) else chatName
            if (SentryAutoReplyHelper.isSystemNotice(sender, text)) return@mapNotNull null
            Incoming(ActivityLog.hash("$chatKey|$sender|${m.time}|$text"), sender, text, m.time, now)
        }.distinctBy { it.key }
        incoming.maxOfOrNull { it.time }?.let { LiveFeed.seen(SentryAutoReplyHelper.appName(post.packageName), minOf(it, now)) }

        if (!SentryPreferences.autoReplyEnabled.value) {
            seenWhileOff += incoming.map { it.key }
            while (seenWhileOff.size > 500) seenWhileOff.remove(seenWhileOff.first())
            return
        }

        ActivityLog.awaitReady()
        val chat = chats.getOrPut(chatKey) { Chat(chatKey, post.packageName, chatName, isGroup) }
        post.handle?.let { chat.handle = it }
        chat.notificationKey = post.notificationKey
        chatByNotification[post.notificationKey] = chat

        val lastOwn = own.maxByOrNull { it.time }
        lastOwn?.let { rememberOwnMessage(chat, it) }

        // Excluded people first: their messages are never stored, queued or used as context.
        val excludedList = SentryAutoReplyHelper.parseContacts(SentryPreferences.excludedContacts.value)
        val (excluded, allowed) = incoming.partition {
            SentryAutoReplyHelper.isListed(excludedList, it.sender, chatName)
        }

        val known = ActivityLog.dao.knownMessages(incoming.map { it.key }).toSet()
        val queued = chat.pending.map { it.key }.toSet()
        fun isNew(m: Incoming) = m.key !in known && m.key !in queued && m.key !in seenWhileOff

        val oldest = maxOf(
            SentryPreferences.ignoreBefore.value,
            now - MAX_AGE_MS,
            if (post.catchUp) maxOf(now - CATCH_UP_MS, SentryPreferences.enabledAt.value) else 0L,
            // While Sentry was stopped, the owner may have answered already.
            if (post.catchUp) lastOwn?.time ?: 0L else 0L,
        )
        excluded.filter { isNew(it) && it.time >= oldest }.forEach { skip(chat, it, "On your exclude list", keepText = false) }

        val unseen = allowed.filter(::isNew)
        if (unseen.isEmpty()) return

        if (isGroup && !groupMessageIsForUs(chat, unseen, now)) {
            val reason = if (SentryPreferences.groupReplyMode.value == "off") "Group replies are off" else "Group message without an @mention"
            unseen.filter { it.time >= oldest }.forEach { skip(chat, it, reason, keepText = false) }
            return
        }

        val newest = unseen.maxOf { it.time }
        val (fresh, earlier) = unseen.partition { it.time >= oldest && it.time >= newest - BATCH_WINDOW_MS }
        earlier.forEach { remember(chat, it) }

        // Some apps post the same text again with a new time.
        val repeatWindow = if (post.structured) 6_000L else 20_000L
        val messages = fresh.filter { m ->
            val id = "${m.sender}|${m.text}"
            val before = chat.seenTexts.put(id, now) ?: 0L
            val repeated = now - before in 1 until repeatWindow ||
                (!post.structured && m.text == chat.lastReply && now - chat.repliedAt < 90_000L)
            if (repeated) remember(chat, m)
            !repeated
        }.sortedBy { it.time }
        chat.seenTexts.values.removeAll { now - it > 60_000L }
        if (messages.isEmpty()) return

        val quiet = SentryPreferences.scheduleEnabled.value && SentryAutoReplyHelper.inQuietHours(
            Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            SentryPreferences.scheduleStart.value,
            SentryPreferences.scheduleEnd.value,
        )
        val vips = SentryAutoReplyHelper.parseContacts(SentryPreferences.vipContacts.value)
        val cooldownMs = SentryPreferences.cooldownSecs.value * 1000L
        val (skipped, accepted) = messages.partition { m ->
            val coolingDown = now - (chat.repliedTo[m.sender] ?: 0L) < cooldownMs &&
                (isGroup || !SentryAutoReplyHelper.isListed(vips, m.sender))
            val reason = when {
                quiet -> "Quiet hours"
                coolingDown -> "Cooldown"
                else -> return@partition false
            }
            skip(chat, m, reason)
            true
        }
        if (skipped.size == messages.size) return

        chat.pending += accepted
        startReply(chat)
    }

    /**
     * Instagram can show the owner's replies under a username that Android doesn't mark as the owner.
     * Sentry's own reply, coming back in the same private chat under another name, reveals it.
     */
    private fun markOwnInstagramMessages(post: Post, now: Long): List<RawMessage> {
        val chat = chatByNotification[post.notificationKey]?.takeIf { !it.isGroup && now - it.repliedAt < 90_000L }
        if (chat != null) {
            post.messages.forEach { m ->
                val sender = SentryAutoReplyHelper.cleanSenderDisplay(m.sender)
                if (sender.isNotEmpty() && !sender.equals(chat.name, ignoreCase = true) &&
                    SentryAutoReplyHelper.sanitizeText(m.text) == SentryAutoReplyHelper.sanitizeText(chat.lastReply)
                ) {
                    val name = sender.lowercase(Locale.ROOT)
                    val saved = SentryPreferences.instagramUsernames.value
                    if (name !in saved.split('\n')) SentryPreferences.instagramUsernames.set("$saved\n$name".trim())
                }
            }
        }
        val ownUsernames = SentryPreferences.instagramUsernames.value.split('\n').filter { it.isNotEmpty() }
        return post.messages.map { m ->
            val own = m.fromMe || SentryAutoReplyHelper.cleanSenderDisplay(m.sender).lowercase(Locale.ROOT) in ownUsernames
            if (own == m.fromMe) m else m.copy(fromMe = true)
        }
    }

    /** "directed" answers a group only on an @mention or while a recent thread continues. */
    private fun groupMessageIsForUs(chat: Chat, messages: List<Incoming>, now: Long): Boolean =
        when (SentryPreferences.groupReplyMode.value) {
            "off" -> false
            "directed" -> messages.any { '@' in it.text } || now - chat.repliedAt < GROUP_THREAD_MS
            else -> true
        }

    /** Keeps what the owner wrote as context. It never stops Sentry: only the on/off switch does. */
    private suspend fun rememberOwnMessage(chat: Chat, own: RawMessage) {
        val text = SentryAutoReplyHelper.sanitizeText(own.text)
        val already = ActivityLog.dao.recentMessages(chat.key, 0, 20).any { it.fromMe && SecretBox.decrypt(it.text) == text }
        if (already || text.isEmpty()) return
        ActivityLog.dao.insert(
            ChatMessageRow(
                messageKey = ActivityLog.hash("${chat.key}|me|${own.time}|$text"),
                chatKey = chat.key, ts = own.time, fromMe = true, sender = "", text = SecretBox.encrypt(text),
            ),
        )
    }

    // ---------------------------------------------------------------- replying

    /** Starts the reply, or starts it again so a new text is answered together with the last one. */
    private fun startReply(chat: Chat) {
        val now = System.currentTimeMillis()
        val firstAt = chat.pending.minOf { it.arrivedAt }
        if (chat.job?.isActive == true) {
            // Someone who keeps typing still gets an answer. The rest goes into the next reply.
            if (now - firstAt >= MAX_WAIT_MS) return
            chat.job?.cancel()
        }
        keepAwake()
        val batch = chat.pending.toList()
        val finished = ReplyTiming.looksFinished(batch.map { it.text })
        val sendAt = minOf(now + if (finished) ReplyTiming.FINISHED_MS else ReplyTiming.UNSURE_MS, firstAt + MAX_WAIT_MS)
        val draftAt = minOf(now + if (finished) ReplyTiming.FINISHED_DRAFT_MS else ReplyTiming.UNSURE_DRAFT_MS, sendAt)
        show(chat, batch, LiveFeed.Stage.RECEIVED)
        chat.job = scope.launch { reply(chat, batch, draftAt, sendAt) }
    }

    /** Several texts answered together are one line in the live feed. */
    private fun show(chat: Chat, batch: List<Incoming>, stage: LiveFeed.Stage, detail: String = "", tookMs: Long? = null) {
        val people = batch.map { it.sender }.distinct().joinToString(", ")
        LiveFeed.put(
            LiveFeed.Item(
                id = batch.first().key,
                sender = if (chat.isGroup) "$people in ${chat.name}" else people,
                app = chat.app, stage = stage, at = batch.first().arrivedAt, tookMs = tookMs, detail = detail,
            ),
        )
    }

    private suspend fun reply(chat: Chat, batch: List<Incoming>, draftAt: Long, sendAt: Long) {
        try {
            val sensitive = batch.filter { SentryAutoReplyHelper.isSensitiveOrRiskyMessage(it.text) }
            val flags = batch.mapNotNull { m -> MessageSafety.flagReason(m.text)?.let { m to it } }
            val draft = when {
                sensitive.isNotEmpty() -> null
                flags.isNotEmpty() -> Draft(nextShieldReply(), EventType.SAFETY_REPLY, reason = flags.first().second)
                chat.handle == null -> null
                else -> {
                    delay(draftAt - System.currentTimeMillis())
                    show(chat, batch, LiveFeed.Stage.WRITING)
                    writeDraft(chat, batch)
                }
            }
            delay(sendAt - System.currentTimeMillis())
            lock.withLock {
                currentCoroutineContext().ensureActive()
                // From here the reply is final. A text that arrives now goes into the next one.
                withContext(NonCancellable) { finish(chat, batch, draft, sensitive, flags) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "reply failed", e)
            show(chat, batch, LiveFeed.Stage.FAILED, "Something went wrong")
            lock.withLock { chat.pending.removeAll(batch.toSet()) }
        }
    }

    private suspend fun finish(
        chat: Chat,
        batch: List<Incoming>,
        draft: Draft?,
        sensitive: List<Incoming>,
        flags: List<Pair<Incoming, String>>,
    ) {
        chat.pending.removeAll(batch.toSet())
        when {
            !SentryPreferences.autoReplyEnabled.value -> batch.forEach { skip(chat, it, "Auto-reply was paused") }
            sensitive.isNotEmpty() -> batch.forEach { m ->
                if (m in sensitive) block(chat, m) else skip(chat, m, "Sent together with a sensitive message")
            }
            else -> deliver(chat, batch, draft, flags)
        }
        if (chat.pending.isNotEmpty()) {
            chat.job = null
            startReply(chat)
        } else if (chats.values.none { it.pending.isNotEmpty() }) {
            letSleep()
        }
    }

    private suspend fun deliver(chat: Chat, batch: List<Incoming>, draft: Draft?, flags: List<Pair<Incoming, String>>) {
        val last = batch.last()
        val people = batch.map { it.sender }.distinct()
        val sender = people.joinToString(", ").let { if (chat.isGroup) "$it in ${chat.name}" else it }
        val content = batch.joinToString("\n") { if (people.size > 1) "${it.sender}: ${it.text}" else it.text }
        val sent = draft != null && (
            chat.handle?.let { send(it, draft.text) } == true ||
                // The button may have been replaced since the message came in.
                SentryNotificationListener.currentReplyHandle(chat.notificationKey)?.let { send(it, draft.text) } == true
            )

        batch.forEach { remember(chat, it) }
        flags.forEach { (m, reason) ->
            ActivityLog.record(
                EventType.FLAGGED, chat.app, m.key, m.sender, chat.key, reason,
                content = m.text, reply = draft?.text.takeIf { sent },
            )
        }

        if (draft == null || !sent) {
            val failure = if (chat.handle == null) "The notification had no reply button" else "${chat.app} did not accept the reply"
            ActivityLog.record(
                EventType.SEND_FAILED, chat.app, last.key, sender, chat.key,
                failure, content = content, reply = draft?.text,
            )
            show(chat, batch, LiveFeed.Stage.FAILED, failure)
            return
        }

        val now = System.currentTimeMillis()
        show(chat, batch, LiveFeed.Stage.SENT, LiveFeed.replyKind(draft.type), now - batch.first().arrivedAt)
        chat.repliedAt = now
        chat.lastReply = draft.text
        people.forEach { chat.repliedTo[it] = now }
        ActivityLog.dao.insert(
            ChatMessageRow(
                messageKey = "reply:${last.key}", chatKey = chat.key, ts = now, fromMe = true,
                sender = "", text = SecretBox.encrypt(draft.text),
            ),
        )
        val shielded = draft.type == EventType.SAFETY_REPLY
        ActivityLog.record(
            draft.type, chat.app, last.key, sender, chat.key, draft.reason, model = draft.model,
            content = content, reply = draft.text,
            total = TotalName.WA_SAFETY.takeIf { shielded && chat.isWhatsApp },
        )
        if (chat.isWhatsApp && !shielded) {
            ActivityLog.record(
                EventType.AUTO_SENT, chat.app, last.key, sender, chat.key, total = TotalName.WA_AUTO_SENT,
            )
        }
    }

    /** OTP, payment and emergency messages get no reply and are never used as AI context. */
    private suspend fun block(chat: Chat, m: Incoming) {
        remember(chat, m, keepText = false)
        show(chat, listOf(m), LiveFeed.Stage.SKIPPED, SENSITIVE_REASON)
        ActivityLog.record(
            EventType.FLAGGED, chat.app, m.key, m.sender, chat.key, SENSITIVE_REASON, content = m.text,
        )
        ActivityLog.record(
            EventType.SAFETY_BLOCKED, chat.app, m.key, m.sender, chat.key, SENSITIVE_REASON,
            total = TotalName.WA_SAFETY.takeIf { chat.isWhatsApp },
        )
    }

    private const val SENSITIVE_REASON = "OTP, payment or emergency"

    private suspend fun skip(chat: Chat, m: Incoming, reason: String, keepText: Boolean = true) {
        if (keepText) {
            val sensitive = SentryAutoReplyHelper.isSensitiveOrRiskyMessage(m.text)
            remember(chat, m, keepText = !sensitive)
        }
        show(chat, listOf(m), LiveFeed.Stage.SKIPPED, reason)
        ActivityLog.record(
            EventType.SKIPPED, chat.app, m.key, m.sender, chat.key, reason,
            content = m.text.takeIf { keepText },
            total = TotalName.WA_SKIPPED.takeIf { chat.isWhatsApp },
        )
    }

    /** Saves a message to this chat's memory, which also marks it as handled. */
    private suspend fun remember(chat: Chat, m: Incoming, keepText: Boolean = true) {
        ActivityLog.dao.insert(
            ChatMessageRow(
                messageKey = m.key, chatKey = chat.key, ts = m.time, fromMe = false, sender = m.sender,
                text = if (keepText) SecretBox.encrypt(m.text) else null,
            ),
        )
    }

    @SuppressLint("NewApi")
    private fun send(handle: ReplyActionHandle, text: String): Boolean = try {
        val intent = Intent()
        val results = Bundle()
        handle.remoteInputs.forEach { results.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(handle.remoteInputs, intent, results)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        }
        handle.pendingIntent.send(SentryApp.appContext, 0, intent)
        true
    } catch (e: PendingIntent.CanceledException) {
        Log.w(TAG, "the reply button expired")
        false
    }

    // ---------------------------------------------------------------- writing

    private suspend fun writeDraft(chat: Chat, batch: List<Incoming>): Draft {
        if (!SentryPreferences.aiDraft.value) return fallback(chat, "AI replies are off")
        if (SentryPreferences.liveApiKey.value.isBlank()) return fallback(chat, "No Gemini API key")

        val history = ActivityLog.dao
            .recentMessages(chat.key, System.currentTimeMillis() - HISTORY_MS, HISTORY_LINES)
            .reversed()
            .mapNotNull { row ->
                val name = if (row.fromMe) "me" else if (chat.isGroup) row.sender else "them"
                SecretBox.decrypt(row.text)?.let { ReplyPrompt.Line(name, it) }
            }
        val incoming = batch.map { ReplyPrompt.Line(if (chat.isGroup) it.sender else "them", it.text) }
        val prompt = ReplyPrompt.build(chat.app, chat.name, chat.isGroup, history, incoming)
        val result = GeminiApi.generate(
            platform = chat.app, sender = batch.last().sender,
            budgetMs = 15_000, attemptTimeoutMs = 10_000, switchAfterMs = SLOW_MODEL_MS, disableThinking = true,
        ) { ReplyPrompt.payload(prompt, it) }

        val text = result.text?.removeSurrounding("\"")?.trim()?.take(600)
        if (text.isNullOrEmpty()) return fallback(chat, "Gemini: ${result.error}")
        setAiStatus("OK via ${result.model}")
        return Draft(text, EventType.AI_REPLY, result.model)
    }

    private fun setAiStatus(message: String) {
        _lastAiStatus.value = "$message · ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}"
    }

    /** The owner's fallback replies take turns, so nobody gets the same line twice in a row. */
    private fun fallback(chat: Chat, reason: String): Draft {
        setAiStatus("Fallback used — $reason")
        val own = listOf(
            SentryPreferences.autoReplyTemplate, SentryPreferences.fallback2,
            SentryPreferences.fallback3, SentryPreferences.fallback4,
        ).map { SentryAutoReplyHelper.sanitizeText(it.value) }.filter { it.isNotEmpty() }
            .ifEmpty { listOf(SentryAutoReplyHelper.DEFAULT_FALLBACK_TEMPLATE) }
        return Draft(own[chat.fallbackTurn++ % own.size], EventType.FALLBACK_REPLY, reason = reason)
    }

    private val SHIELD_REPLIES = listOf(
        "That's personal — Aftab will answer you himself. I'm his ai agent.",
        "Not something I can answer — that's for Aftab. I'm his ai agent, I handle the rest.",
        "Aftab will take that one himself. I'm his ai agent, so ask me anything else!",
        "That's between them and Aftab. I'm his ai agent — I only handle the regular stuff.",
        "Personal question — Aftab answers that himself. I'm his ai agent by the way.",
    )
    private var shieldTurn = 0

    private fun nextShieldReply(): String = SHIELD_REPLIES[Math.floorMod(shieldTurn++, SHIELD_REPLIES.size)]

    // ---------------------------------------------------------------- staying awake

    /** Keeps the processor running while a reply is prepared, or it could wait until the screen is on. */
    private val wakeLock: PowerManager.WakeLock? by lazy {
        (SentryApp.appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sentry:reply")
            ?.apply { setReferenceCounted(false) }
    }

    private fun keepAwake() {
        runCatching { wakeLock?.acquire(25_000L) }
    }

    private fun letSleep() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
    }
}
