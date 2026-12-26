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
import com.aesterisks.sentry.data.activity.PendingMessage
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.activity.TotalName
import com.aesterisks.sentry.data.ai.ReplyAi
import com.aesterisks.sentry.data.ai.Summaries
import com.aesterisks.sentry.data.activity.ChatIntroRow
import com.aesterisks.sentry.data.prefs.AppRules
import com.aesterisks.sentry.data.prefs.AppSettings
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.prefs.Status
import com.aesterisks.sentry.data.service.AttentionAlerts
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
 * so a slow AI request in one chat never holds up another.
 */
object SentryAutoReplyManager {

    private const val TAG = "SentryAutoReply"

    /** Never wait longer than this after the first text. */
    private const val MAX_WAIT_MS = 5_000L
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
        /** Accepted before Sentry was last stopped. */
        val restored: Boolean = false,
        /** Holds a code, password or bank detail. [text] can then be empty. */
        val secret: Boolean = PrivateContent.isSecret(text),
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
        var fallbackAt = 0L
        var deflectTurn = 0

        val app get() = SentryAutoReplyHelper.appName(packageName)
        val isWhatsApp get() = SentryAutoReplyHelper.isWhatsApp(packageName)
    }

    /** What to do with a batch of messages. */
    private sealed class Plan {
        /** Which AI providers were asked, and how long each took. */
        var ai = ""
    }

    private class Draft(val text: String, val type: String, val model: String = "", val reason: String = "") : Plan()
    /** Sends the "I'll check" line and asks the owner for the fact the AI was missing. */
    private class AskOwner(val line: String, val missing: String, val reason: String) : Plan()
    /** The AI or the owner's rules leave it to the owner. */
    private class Alert(val reason: String) : Plan()
    private class Skip(val reason: String) : Plan()
    /** No AI could answer safely, and a fallback reply isn't right either. */
    private class Unsure(val reason: String) : Plan()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inbox = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val lock = Mutex()
    private val chats = HashMap<String, Chat>()
    private val chatByNotification = HashMap<String, Chat>()
    /** Messages that arrived while auto-reply was off, so switching it on doesn't answer them. */
    private val seenWhileOff = LinkedHashSet<String>()
    private var restored = false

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

    /** Picks up messages that were waiting when Android stopped Sentry. Call before the current notifications. */
    fun onConnected() {
        inbox.trySend {
            if (!restored) {
                restored = true
                restore()
            }
        }
    }

    fun onPosted(post: Post) {
        inbox.trySend { ingest(post) }
    }

    /** Android hid the text, so Sentry can't answer. It is recorded, or the message would seem lost. */
    fun onHidden(notificationKey: String, packageName: String, time: Long) {
        inbox.trySend {
            val chat = chatByNotification[notificationKey]
            // The app also posts the notification again to show Sentry's own reply.
            val ownReply = chat != null && System.currentTimeMillis() - chat.repliedAt < 5_000L
            if (SentryPreferences.autoReplyEnabled.value && AppRules.of(packageName).on && !ownReply &&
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
        val app = ChatApps.find(post.packageName) ?: return
        val settings = AppRules.of(post.packageName)
        if (!settings.on) return

        val now = System.currentTimeMillis()
        val isInstagram = SentryAutoReplyHelper.isInstagram(post.packageName)
        val posted = if (isInstagram) markOwnInstagramMessages(post, now) else post.messages
        if (app.parser.chatIdFromNotification && posted.all { it.fromMe }) {
            // Nothing to answer. The title may show only the owner's name, so keep the known chat.
            chatByNotification[post.notificationKey]?.let { chat -> posted.lastOrNull()?.let { rememberOwnMessage(chat, it) } }
            return
        }
        val info = app.parser.chat(
            post.title, post.conversationTitle, post.isGroup, posted.filter { !it.fromMe }.map { it.sender },
        )
        val isGroup = info.isGroup
        val chatName = info.name
        val nameKey = SentryAutoReplyHelper.normalizeSenderKey(chatName).ifBlank { chatName }
        if (nameKey.isBlank()) return
        // Without a chat id, the notification key still tells apart two chats with the same name.
        val chatId = post.shortcutId.ifEmpty { if (app.parser.chatIdFromNotification) post.notificationKey else "" }
        val chatKey = listOf(post.packageName, if (isGroup) "group" else "direct", nameKey, chatId).joinToString("|")

        val (own, received) = posted.partition { it.fromMe || info.isOwner(it.sender) }
        val incoming = received.mapNotNull { m ->
            val text = SentryAutoReplyHelper.sanitizeText(m.text)
            val sender = if (isGroup) SentryAutoReplyHelper.cleanSenderDisplay(m.sender ?: info.sender) else chatName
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
        lastOwn?.let {
            rememberOwnMessage(chat, it)
            dropDraftForOwnMessage(chat, it)
        }
        if (post.catchUp && lastOwn != null) dropAnswered(chat, lastOwn.time)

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

        if (isGroup && !groupMessageIsForUs(settings, chat, unseen, now)) {
            val reason = if (settings.groups == "off") "Group replies are off" else "Group message that doesn't mention you"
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
        val cooldownMs = settings.cooldownSecs * 1000L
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
        save(chat, accepted)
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

    /** "directed" answers a group only when a message names the owner, or while a recent thread continues. */
    private fun groupMessageIsForUs(settings: AppSettings, chat: Chat, messages: List<Incoming>, now: Long): Boolean =
        when (settings.groups) {
            "off" -> false
            "directed" -> OwnerProfile.mentionNames(settings.handle).let { names ->
                messages.any { SentryAutoReplyHelper.mentions(it.text, names) }
            } || now - chat.repliedAt < GROUP_THREAD_MS
            else -> true
        }

    /**
     * "Stop drafting when I reply": the owner's own message cancels a draft that has not gone out yet.
     * Only apps whose notifications show the owner's messages can be watched, and Sentry's own reply
     * coming back as a notification must never cancel anything.
     */
    private suspend fun dropDraftForOwnMessage(chat: Chat, own: RawMessage) {
        if (!SentryPreferences.stopDrafting.value) return
        if (!ChatApps.showsOwnMessages(chat.packageName)) return
        if (chat.pending.isEmpty() || chat.job?.isActive != true) return
        val text = SentryAutoReplyHelper.sanitizeText(own.text)
        val echo = text.isEmpty() || text == chat.lastReply ||
            System.currentTimeMillis() - chat.repliedAt < 10_000L
        if (echo) return
        chat.job?.cancel()
        chat.job = null
        val dropped = chat.pending.toList()
        chat.pending.clear()
        dropped.forEach { skip(chat, it, "You replied first") }
        settle(dropped)
    }

    /** Keeps what the owner wrote as context. It never stops Sentry: only the on/off switch does. */
    private suspend fun rememberOwnMessage(chat: Chat, own: RawMessage) {
        val text = SentryAutoReplyHelper.sanitizeText(own.text)
        if (PrivateContent.isSecret(text)) return
        val already = ActivityLog.dao.recentMessages(chat.key, 0, 20).any { it.fromMe && SecretBox.decrypt(it.text) == text }
        if (already || text.isEmpty()) return
        ActivityLog.dao.insert(
            ChatMessageRow(
                messageKey = ActivityLog.hash("${chat.key}|me|${own.time}|$text"),
                chatKey = chat.key, ts = own.time, fromMe = true, sender = "", text = SecretBox.encrypt(text),
            ),
        )
    }

    // ---------------------------------------------------------------- waiting messages

    private suspend fun save(chat: Chat, messages: List<Incoming>) {
        runCatching {
            ActivityLog.dao.insertPending(
                messages.map { m ->
                    PendingMessage(
                        messageKey = m.key, chatKey = chat.key, packageName = chat.packageName, chatName = chat.name,
                        isGroup = chat.isGroup, notificationKey = chat.notificationKey, sender = m.sender, ts = m.time,
                        text = if (m.secret) null else SecretBox.encrypt(m.text),
                    )
                },
            )
        }.onFailure { Log.e(TAG, "could not save waiting messages", it) }
    }

    /** These messages are handled. Call after they were remembered, or a restart could answer them again. */
    private suspend fun settle(messages: List<Incoming>) {
        runCatching { ActivityLog.dao.deletePending(messages.map { it.key }) }
            .onFailure { Log.e(TAG, "could not clear waiting messages", it) }
    }

    /** Continues where Sentry was stopped. A message whose reply may already be out is never answered again. */
    private suspend fun restore() {
        ActivityLog.awaitReady()
        val rows = ActivityLog.dao.pendingMessages()
        if (rows.isEmpty()) return
        val known = ActivityLog.dao.knownMessages(rows.map { it.messageKey }).toSet()
        ActivityLog.dao.deletePending(known.toList())
        val now = System.currentTimeMillis()
        rows.filter { it.messageKey !in known }.groupBy { it.chatKey }.forEach { (key, waiting) ->
            val latest = waiting.last()
            val chat = chats.getOrPut(key) { Chat(key, latest.packageName, latest.chatName, latest.isGroup) }
            chat.notificationKey = latest.notificationKey
            chatByNotification[latest.notificationKey] = chat
            val handle = SentryNotificationListener.currentReplyHandle(latest.notificationKey)
            val on = SentryPreferences.autoReplyEnabled.value && AppRules.of(chat.packageName).on

            val messages = waiting.map { row ->
                val text = row.text?.let(SecretBox::decrypt)
                row.sending to Incoming(
                    row.messageKey, row.sender, text.orEmpty(), row.ts, now, restored = true,
                    secret = text == null || PrivateContent.isSecret(text),
                )
            }
            val sending = messages.filter { it.first }.map { it.second }
            val open = messages.filterNot { it.first }.map { it.second }
            val late = open.filter { it.time < now - CATCH_UP_MS }
            val fresh = open - late.toSet()
            if (sending.isNotEmpty()) {
                giveUp(chat, sending, "Sentry was stopped while sending, so check whether your reply is there", maybeSent = true)
            }
            if (!on) {
                open.forEach { skip(chat, it, "Auto-reply was paused") }
                settle(open)
            } else {
                if (late.isNotEmpty()) giveUp(chat, late, "Sentry was stopped before it could answer")
                if (fresh.isNotEmpty() && handle == null) {
                    giveUp(chat, fresh, "The notification was gone after Sentry was stopped")
                    settle(fresh)
                } else if (fresh.isNotEmpty()) {
                    chat.handle = handle
                    chat.pending += fresh
                    startReply(chat)
                }
            }
            settle(sending + late)
        }
    }

    /** While Sentry was stopped, the owner may have answered. */
    private suspend fun dropAnswered(chat: Chat, answeredAt: Long) {
        val answered = chat.pending.filter { it.restored && it.time < answeredAt }
        if (answered.isEmpty()) return
        chat.job?.cancel()
        chat.job = null
        chat.pending.removeAll(answered.toSet())
        answered.forEach { skip(chat, it, "You had already answered") }
        settle(answered)
        if (chat.pending.isNotEmpty()) startReply(chat)
    }

    /** Stops two bots from answering each other for ever. */
    private suspend fun overHourlyLimit(chat: Chat): Boolean {
        val limit = SentryPreferences.hourlyLimit.value
        return limit > 0 && ActivityLog.dao.repliesSince(chat.key, System.currentTimeMillis() - 3_600_000L) >= limit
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
    private fun show(chat: Chat, batch: List<Incoming>, stage: LiveFeed.Stage, detail: String = "", tookMs: Long? = null, ai: String = "") {
        val people = batch.map { it.sender }.distinct().joinToString(", ")
        LiveFeed.put(
            LiveFeed.Item(
                id = batch.first().key,
                sender = if (chat.isGroup) "$people in ${chat.name}" else people,
                app = chat.app, stage = stage, at = batch.first().arrivedAt, tookMs = tookMs, detail = detail, ai = ai,
            ),
        )
    }

    private suspend fun reply(chat: Chat, batch: List<Incoming>, draftAt: Long, sendAt: Long) {
        try {
            // Also catches a code that was split over two texts.
            val secret = batch.any { it.secret } ||
                PrivateContent.isSecret(batch.joinToString(" ") { it.text })
            val person = runCatching { People.of(chat.name) }.getOrNull()
            val plan = when {
                secret || chat.handle == null -> null
                overHourlyLimit(chat) -> Skip("Hourly reply limit for this chat")
                else -> {
                    // The greeting comes first and needs no AI, so it goes out at once.
                    withContext(NonCancellable) { greetIfDue(chat, batch, person) }
                    // "ok" and "👍" are answered on the phone, without asking anyone.
                    if (nothingToAnswer(chat, batch, person)) Skip("Nothing to answer")
                    else {
                        delay(draftAt - System.currentTimeMillis())
                        show(chat, batch, LiveFeed.Stage.WRITING)
                        decide(chat, batch, person)
                    }
                }
            }
            delay(sendAt - System.currentTimeMillis())
            lock.withLock {
                currentCoroutineContext().ensureActive()
                // From here the reply is final. A text that arrives now goes into the next one.
                withContext(NonCancellable) { finish(chat, batch, plan, secret) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "reply failed", e)
            lock.withLock {
                chat.pending.removeAll(batch.toSet())
                runCatching {
                    giveUp(chat, batch, "Something went wrong")
                    settle(batch)
                }
            }
        }
    }

    private suspend fun finish(chat: Chat, batch: List<Incoming>, plan: Plan?, secret: Boolean) {
        chat.pending.removeAll(batch.toSet())
        when {
            !SentryPreferences.autoReplyEnabled.value -> batch.forEach { skip(chat, it, "Auto-reply was paused") }
            secret -> block(chat, batch)
            plan is Skip -> batch.forEach { skip(chat, it, plan.reason) }
            plan is Alert -> alert(chat, batch, plan.reason, plan.ai)
            plan is AskOwner -> askOwner(chat, batch, plan)
            plan is Unsure -> giveUp(chat, batch, plan.reason, ai = plan.ai)
            else -> deliver(chat, batch, plan as? Draft)
        }
        settle(batch)
        if (chat.pending.isNotEmpty()) {
            chat.job = null
            startReply(chat)
        } else if (chats.values.none { it.pending.isNotEmpty() }) {
            letSleep()
        }
    }

    /** "Rahul", "Rahul, Neha" or "Rahul in Class 12". */
    private fun senders(chat: Chat, batch: List<Incoming>): String =
        batch.map { it.sender }.distinct().joinToString(", ").let { if (chat.isGroup) "$it in ${chat.name}" else it }

    private fun contentOf(batch: List<Incoming>): String {
        val several = batch.distinctBy { it.sender }.size > 1
        return batch.joinToString("\n") { if (several) "${it.sender}: ${it.text}" else it.text }
    }

    private suspend fun deliver(chat: Chat, batch: List<Incoming>, draft: Draft?) {
        val last = batch.last()
        val people = batch.map { it.sender }.distinct()
        val sender = senders(chat, batch)
        val content = contentOf(batch)
        // From here a restart must not answer again, because the reply may already be out.
        if (draft != null) runCatching { ActivityLog.dao.markSending(batch.map { it.key }) }
        val sent = draft != null && (
            chat.handle?.let { send(it, draft.text) } == true ||
                // The button may have been replaced since the message came in.
                SentryNotificationListener.currentReplyHandle(chat.notificationKey)?.let { send(it, draft.text) } == true
            )

        batch.forEach { remember(chat, it) }
        if (draft?.type == EventType.SAFETY_REPLY) {
            ActivityLog.record(
                EventType.FLAGGED, chat.app, last.key, sender, chat.key, draft.reason,
                content = content, reply = draft.text.takeIf { sent },
            )
        }

        if (draft == null || !sent) {
            val failure = if (chat.handle == null) "The notification had no reply button" else "${chat.app} did not accept the reply"
            giveUp(chat, batch, failure, draft?.text, ai = draft?.ai.orEmpty())
            return
        }

        val now = System.currentTimeMillis()
        val tookMs = now - batch.first().arrivedAt
        show(chat, batch, LiveFeed.Stage.SENT, LiveFeed.replyKind(draft.type), tookMs, draft.ai)
        chat.repliedAt = now
        if (draft.type == EventType.FALLBACK_REPLY) chat.fallbackAt = now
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
            total = TotalName.WA_SAFETY.takeIf { shielded && chat.isWhatsApp }, tookMs = tookMs, trace = draft.ai,
        )
        if (chat.isWhatsApp && !shielded) {
            ActivityLog.record(
                EventType.AUTO_SENT, chat.app, last.key, sender, chat.key, total = TotalName.WA_AUTO_SENT,
            )
        }
        // Remembering the chat happens after the reply, outside its 10 second budget.
        if (!shielded) Summaries.updateLater(chat.key, chat.name, chat.app, promptLines(chat, batch), draft.text)
    }

    /** The messages of one batch as the prompt sees them. */
    private fun promptLines(chat: Chat, batch: List<Incoming>): List<ReplyPrompt.Line> =
        batch.map { ReplyPrompt.Line(if (chat.isGroup) it.sender else "them", it.text) }

    /** Codes, passwords and bank details get no reply. Their text is not saved or sent anywhere. */
    private suspend fun block(chat: Chat, batch: List<Incoming>) {
        batch.forEach { remember(chat, it, keepText = false) }
        show(chat, batch, LiveFeed.Stage.SKIPPED, SECRET_REASON)
        recordLeftForOwner(chat, batch, SECRET_REASON, content = null)
        AttentionAlerts.unanswered(chat.key, chat.packageName, senders(chat, batch), chat.app, SECRET_REASON)
    }

    private const val SECRET_REASON = "Contains a code, password or bank detail"

    /** An emergency, or a sentence the owner wants to handle personally. */
    private suspend fun alert(chat: Chat, batch: List<Incoming>, reason: String, ai: String) {
        AttentionAlerts.urgent(chat.key, chat.packageName, senders(chat, batch), chat.app, reason)
        batch.forEach { remember(chat, it) }
        show(chat, batch, LiveFeed.Stage.SKIPPED, "Left for you: $reason", ai = ai)
        recordLeftForOwner(chat, batch, reason, contentOf(batch), ai)
    }

    private suspend fun recordLeftForOwner(chat: Chat, batch: List<Incoming>, reason: String, content: String?, ai: String = "") {
        val key = batch.last().key
        val sender = senders(chat, batch)
        ActivityLog.record(EventType.FLAGGED, chat.app, key, sender, chat.key, reason, content = content)
        ActivityLog.record(
            EventType.SAFETY_BLOCKED, chat.app, key, sender, chat.key, reason,
            total = TotalName.WA_SAFETY.takeIf { chat.isWhatsApp }, trace = ai,
        )
    }

    /** Nothing could be decided or sent, so the owner is told instead. */
    private suspend fun giveUp(
        chat: Chat, batch: List<Incoming>, reason: String, reply: String? = null, maybeSent: Boolean = false, ai: String = "",
    ) {
        val sender = senders(chat, batch)
        val safe = batch.none { it.secret }
        val why = if (ai.isEmpty()) reason else "$reason ($ai)"
        if (batch.any { PrivateContent.looksUrgent(it.text) }) {
            AttentionAlerts.urgent(chat.key, chat.packageName, sender, chat.app, "This may be urgent. $why", maybeSent)
        } else {
            AttentionAlerts.unanswered(chat.key, chat.packageName, sender, chat.app, why, maybeSent)
        }
        batch.forEach { remember(chat, it, keepText = !it.secret) }
        show(chat, batch, LiveFeed.Stage.FAILED, reason, ai = ai)
        ActivityLog.record(
            EventType.SEND_FAILED, chat.app, batch.last().key, sender, chat.key, reason,
            content = contentOf(batch).takeIf { safe }, reply = reply, trace = ai,
        )
    }

    private suspend fun skip(chat: Chat, m: Incoming, reason: String, keepText: Boolean = true) {
        val saveText = keepText && !m.secret
        if (keepText) {
            remember(chat, m, keepText = saveText)
            if (PrivateContent.looksUrgent(m.text)) {
                AttentionAlerts.urgent(chat.key, chat.packageName, senders(chat, listOf(m)), chat.app, "This may be urgent. $reason")
            }
        }
        show(chat, listOf(m), LiveFeed.Stage.SKIPPED, reason)
        ActivityLog.record(
            EventType.SKIPPED, chat.app, m.key, m.sender, chat.key, reason,
            content = m.text.takeIf { saveText },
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

    // ---------------------------------------------------------------- greetings, short replies, questions

    /**
     * Sends the intro message when a person writes for the first time, or after a long quiet spell.
     * It needs no AI, and it keeps the old reply coming right after it.
     */
    private suspend fun greetIfDue(chat: Chat, batch: List<Incoming>, person: Person?) {
        val on = person?.on(People.INTRO, SentryPreferences.introEnabled.value) ?: SentryPreferences.introEnabled.value
        val lines = Intros.lines()
        val handle = chat.handle
        if (!on || chat.isGroup || lines.isEmpty() || handle == null) return
        val now = System.currentTimeMillis()
        val before = runCatching { ActivityLog.dao.lastIncoming(chat.key) }.getOrNull() ?: 0L
        val sent = runCatching { ActivityLog.dao.intro(chat.key) }.getOrNull()
        if (!Intros.due(on, chat.isGroup, before, sent?.sentAt ?: 0L, SentryPreferences.introQuietHours.value, now)) return
        val text = Intros.text(lines, sent?.count ?: 0, OwnerProfile.name)
        if (text.isEmpty() || !send(handle, text)) return
        runCatching { ActivityLog.dao.putIntro(ChatIntroRow(chat.key, now, (sent?.count ?: 0) + 1)) }
        // It is a message from the owner's phone, so the AI must see it too.
        runCatching {
            ActivityLog.dao.insert(
                ChatMessageRow(
                    messageKey = "reply:intro:${ActivityLog.hash("${chat.key}|$now")}",
                    chatKey = chat.key, ts = now, fromMe = true, sender = "", text = SecretBox.encrypt(text),
                ),
            )
        }
        chat.repliedAt = now
        chat.lastReply = text
        val key = batch.first().key
        LiveFeed.put(
            LiveFeed.Item(
                id = "$key:intro", sender = senders(chat, batch), app = chat.app, stage = LiveFeed.Stage.SENT,
                at = now, tookMs = now - batch.first().arrivedAt, detail = "intro message",
            ),
        )
        ActivityLog.record(
            EventType.INTRO_REPLY, chat.app, ActivityLog.hash("intro|${chat.key}|$now"), senders(chat, batch),
            chat.key, reply = text, tookMs = now - batch.first().arrivedAt,
        )
    }

    /** True when the whole batch is an acknowledgement that needs no answer at all. */
    private suspend fun nothingToAnswer(chat: Chat, batch: List<Incoming>, person: Person?): Boolean {
        val on = person?.on(People.STOP, SentryPreferences.stopWordsEnabled.value) ?: SentryPreferences.stopWordsEnabled.value
        if (!on) return false
        val last = runCatching { ActivityLog.dao.lastOwnText(chat.key) }.getOrNull()
            ?.let(SecretBox::decrypt).orEmpty().ifEmpty { chat.lastReply }
        return StopWords.needsNoReply(batch.map { it.text }, last, enabled = true)
    }

    /**
     * Sends the "I'll check" line once, stores the question and tells the owner. The answer is sent
     * later from the Ask me screen.
     */
    private suspend fun askOwner(chat: Chat, batch: List<Incoming>, plan: AskOwner) {
        val last = batch.last()
        runCatching { ActivityLog.dao.markSending(batch.map { it.key }) }
        val sent = chat.handle?.let { send(it, plan.line) } == true ||
            SentryNotificationListener.currentReplyHandle(chat.notificationKey)?.let { send(it, plan.line) } == true
        batch.forEach { remember(chat, it) }
        if (!sent) {
            giveUp(chat, batch, "The notification had no reply button", plan.line, ai = plan.ai)
            return
        }
        val now = System.currentTimeMillis()
        chat.repliedAt = now
        chat.lastReply = plan.line
        batch.map { it.sender }.distinct().forEach { chat.repliedTo[it] = now }
        runCatching {
            ActivityLog.dao.insert(
                ChatMessageRow(
                    messageKey = "reply:${last.key}", chatKey = chat.key, ts = now, fromMe = true,
                    sender = "", text = SecretBox.encrypt(plan.line),
                ),
            )
        }
        AskMe.open(chat.key, chat.packageName, chat.name, chat.notificationKey, contentOf(batch), plan.missing)
        show(chat, batch, LiveFeed.Stage.SENT, "asked you for a fact", now - batch.first().arrivedAt, plan.ai)
        ActivityLog.record(
            EventType.ASKED_OWNER, chat.app, last.key, senders(chat, batch), chat.key, plan.reason,
            content = contentOf(batch), reply = plan.line, tookMs = now - batch.first().arrivedAt, trace = plan.ai,
        )
        AttentionAlerts.question(chat.key, chat.packageName, senders(chat, batch), chat.app, plan.missing)
    }

    /**
     * The owner is asked instead of the person back. The holding line is in the chat's language, and
     * a chat that is still waiting for an answer gets no second line.
     */
    private suspend fun askForOwner(
        chat: Chat,
        batch: List<Incoming>,
        reason: String,
        person: Person?,
        missing: String = "",
    ): Plan {
        val lang = AskMe.languageOf(batch.joinToString(" ") { it.text }, person?.language.orEmpty())
        val line = AskMe.nextLine(AskMe.waiting(chat.key), lang) ?: return Skip(WAITING_REASON)
        return AskOwner(line, missing, reason)
    }

    private const val WAITING_REASON = "Waiting for your answer in this chat"

    /** The result of sending the owner's answer from the Ask me screen. */
    class AskResult(val ok: Boolean, val message: String)

    /** False when the notification of that chat is gone, so there is no way to send anything. */
    fun canAnswer(chatKey: String, notificationKey: String): Boolean =
        chats[chatKey]?.handle != null || SentryNotificationListener.currentReplyHandle(notificationKey) != null

    /**
     * Sends the owner's answer to the chat that asked, exactly once. The question is only marked as
     * answered when the message really went out.
     */
    suspend fun answerQuestion(question: AskMe.Question, answer: String): AskResult = lock.withLock {
        val text = SentryAutoReplyHelper.sanitizeText(answer).take(500)
        if (text.isEmpty()) return@withLock AskResult(false, "Write an answer first")
        val chat = chats[question.chatKey]
        val handle = chat?.handle ?: SentryNotificationListener.currentReplyHandle(question.notificationKey)
        val gone = "That chat can no longer be replied to from here. Open ${question.chatName} and answer there."
        if (handle == null) return@withLock AskResult(false, gone)
        if (!send(handle, text)) return@withLock AskResult(false, gone)
        AskMe.answered(question.id)
        val now = System.currentTimeMillis()
        runCatching {
            ActivityLog.dao.insert(
                ChatMessageRow(
                    messageKey = "reply:answer:${question.id}", chatKey = question.chatKey, ts = now, fromMe = true,
                    sender = "", text = SecretBox.encrypt(text),
                ),
            )
        }
        chat?.let {
            it.repliedAt = now
            it.lastReply = text
        }
        ActivityLog.record(
            EventType.ANSWER_SENT, chat?.app ?: question.packageName, "answer:${question.id}", question.chatName,
            question.chatKey, reply = text,
        )
        AskResult(true, "Sent to ${question.chatName}")
    }

    // ---------------------------------------------------------------- writing

    /** Asks the AI what to do and what to write. When that fails, the owner's fallback replies are used. */
    private suspend fun decide(chat: Chat, batch: List<Incoming>, person: Person?): Plan {
        val aiOn = person?.on(People.AI, SentryPreferences.aiDraft.value) ?: SentryPreferences.aiDraft.value
        val noAi = when {
            !aiOn -> "AI replies are off"
            !ReplyAi.available -> "No API key"
            else -> null
        }
        if (noAi != null) {
            // Without an AI, a meeting or a plan is still a question for the owner.
            if (AskMe.enabled(person) && batch.any { PrivateContent.looksLikePlan(it.text) }) {
                return askForOwner(chat, batch, "A plan needed an answer", person, "the plan they asked about")
            }
            return when (fallbackStep(chat, batch, person)) {
                FallbackRule.Step.SEND -> fallback(chat, noAi)
                FallbackRule.Step.TELL_OWNER -> Skip("A fallback reply was sent a short while ago")
                FallbackRule.Step.TELL_OWNER_LOUDLY -> Alert("This may be urgent")
            }
        }

        val history = ActivityLog.dao
            .recentMessages(chat.key, System.currentTimeMillis() - HISTORY_MS, HISTORY_LINES)
            .reversed()
            .mapNotNull { row ->
                val name = if (row.fromMe) "me" else if (chat.isGroup) row.sender else "them"
                // Older versions kept some messages that are no longer sent to an AI.
                SecretBox.decrypt(row.text)?.takeUnless(PrivateContent::isSecret)?.let { ReplyPrompt.Line(name, it) }
            }
        val context = runCatching { contextFor(chat, person) }.getOrDefault(ReplyPrompt.Context())
        val prompt = ReplyPrompt.build(
            chat.app, chat.name, chat.isGroup, history, promptLines(chat, batch), AppRules.of(chat.packageName).tone, context,
        )
        val result = ReplyAi.ask(prompt, chat.app, batch.last().sender)
        return planFor(chat, batch, result, person).also { it.ai = result.trace }
    }

    /** What the AI may know besides the profile: status, the summary, the owner's corrections. */
    private suspend fun contextFor(chat: Chat, person: Person?): ReplyPrompt.Context {
        val now = System.currentTimeMillis()
        val summary = if (SentryPreferences.summaryEnabled.value) Summaries.text(chat.key) else ""
        val corrections = if (Corrections.on(person)) {
            Corrections.lines(Corrections.forPrompt(person?.key.orEmpty()))
        } else {
            ""
        }
        val intro = runCatching { ActivityLog.dao.intro(chat.key) }.getOrNull()
        val lastOwn = runCatching { ActivityLog.dao.lastOwn(chat.key) }.getOrNull() ?: 0L
        return ReplyPrompt.Context(
            nickname = person?.nickname.orEmpty(),
            note = person?.note.orEmpty(),
            tone = person?.tone.orEmpty(),
            language = person?.language.orEmpty(),
            status = Status.forChat(person, now = now),
            statusUntil = Status.untilForChat(person),
            summary = summary,
            corrections = corrections,
            assistant = Intros.assistantStillOn(
                intro?.sentAt ?: 0L, lastOwn, SentryPreferences.introQuietHours.value, now,
            ),
            askMe = AskMe.enabled(person),
        )
    }

    private suspend fun planFor(chat: Chat, batch: List<Incoming>, result: ReplyAi.Result, person: Person?): Plan {
        val answer = result.answer
        if (answer == null) {
            // A promise, a meeting or money is a question for the owner, not for a fallback line.
            // A reply that carries a code is simply never sent, and no line stands in for it either.
            val blocked = PrivateContent.riskOfProblem(result.problem)
            if (blocked != null && blocked != PrivateContent.Risk.SECRET && AskMe.enabled(person)) {
                return askForOwner(chat, batch, result.problem, person)
            }
            return when (fallbackStep(chat, batch, person)) {
                FallbackRule.Step.SEND -> fallback(chat, result.problem)
                FallbackRule.Step.TELL_OWNER -> unsure("${result.problem}. A fallback reply was sent a short while ago")
                FallbackRule.Step.TELL_OWNER_LOUDLY -> unsure(result.problem)
            }
        }
        val decision = answer.decision
        setAiStatus("OK via ${answer.model}")
        // A missing fact, only when the owner asked to be asked.
        if (decision.action == FlagAction.REPLY && decision.needs.isNotBlank() && AskMe.enabled(person)) {
            return askForOwner(chat, batch, decision.reason, person, AskMe.missing(decision.needs))
                .also { it.ai = answer.model }
        }
        return when (decision.action) {
            FlagAction.ALERT -> Alert(decision.reason.ifEmpty { "Needs you" })
            FlagAction.DEFLECT -> {
                val lines = OwnerProfile.deflectLines()
                Draft(lines[chat.deflectTurn++ % lines.size], EventType.SAFETY_REPLY, answer.model, decision.reason)
            }
            FlagAction.REPLY -> Draft(decision.reply, EventType.AI_REPLY, answer.model)
        }
    }

    private fun unsure(reason: String): Unsure {
        setAiStatus("Not answered: $reason")
        return Unsure(reason)
    }

    private fun setAiStatus(message: String) {
        _lastAiStatus.value = "$message · ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}"
    }

    private suspend fun fallbackStep(chat: Chat, batch: List<Incoming>, person: Person?): FallbackRule.Step {
        // This person may have fallback replies switched off, so only the owner is told.
        val allowed = person?.on(People.FALLBACK, true) ?: true
        // The records also know about replies from before a restart.
        val last = maxOf(chat.fallbackAt, runCatching { ActivityLog.dao.lastFallback(chat.key) }.getOrNull() ?: 0L)
        return FallbackRule.next(
            urgent = batch.any { PrivateContent.looksUrgent(it.text) },
            lastSentAt = last, now = System.currentTimeMillis(), gapMinutes = SentryPreferences.fallbackGapMins.value,
            allowed = allowed,
        )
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
