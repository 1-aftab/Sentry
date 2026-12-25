package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.activity.ActivityEvent
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** What Sentry is doing with each message right now, for the Replies tab. It never holds message text. */
object LiveFeed {
    enum class Stage { RECEIVED, WRITING, SENT, SKIPPED, FAILED }

    data class Item(
        val id: String,
        val sender: String,
        val app: String,
        val stage: Stage,
        /** When the message arrived. */
        val at: Long,
        /** From arrival to sending, or null when nothing was sent or it wasn't measured. */
        val tookMs: Long? = null,
        /** Why it was skipped or failed, or which kind of reply was sent. */
        val detail: String = "",
        /** Which AI providers were asked and how long each took. */
        val ai: String = "",
    )

    private const val MAX = 40

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    /** Newest first. */
    val items: StateFlow<List<Item>> = _items.asStateFlow()

    /** Adds an item, or updates the one with the same id. */
    fun put(item: Item) = _items.update { list ->
        val index = list.indexOfFirst { it.id == item.id }
        if (index < 0) (listOf(item) + list).sortedByDescending { it.at }.take(MAX)
        else list.toMutableList().also { it[index] = item }
    }

    fun clear() {
        _items.value = emptyList()
    }

    /** Fills the list with today's records after a restart. */
    suspend fun load() {
        runCatching {
            ActivityLog.awaitReady()
            val old = ActivityLog.dao
                .eventsSince(System.currentTimeMillis() - 24 * 3_600_000L, FINISHED, MAX)
                .map(::fromEvent)
            _items.update { live -> (live + old).distinctBy { it.id }.sortedByDescending { it.at }.take(MAX) }
        }
    }

    private val FINISHED = listOf(
        EventType.AI_REPLY, EventType.FALLBACK_REPLY, EventType.SAFETY_REPLY,
        EventType.SKIPPED, EventType.SAFETY_BLOCKED, EventType.SEND_FAILED,
        EventType.INTRO_REPLY, EventType.ASKED_OWNER, EventType.ANSWER_SENT,
    )

    private fun fromEvent(e: ActivityEvent) = Item(
        id = e.dedupeKey.substringAfter(':'),
        sender = e.sender.ifBlank { "You" },
        app = e.platform,
        stage = when (e.type) {
            EventType.SKIPPED, EventType.SAFETY_BLOCKED -> Stage.SKIPPED
            EventType.SEND_FAILED -> Stage.FAILED
            else -> Stage.SENT
        },
        at = e.ts - e.tookMs,
        tookMs = e.tookMs.takeIf { it > 0 },
        ai = e.trace,
        detail = if (e.type == EventType.SKIPPED || e.type == EventType.SAFETY_BLOCKED || e.type == EventType.SEND_FAILED) {
            e.reason
        } else {
            replyKind(e.type)
        },
    )

    fun replyKind(type: String): String = when (type) {
        EventType.FALLBACK_REPLY -> "fallback reply"
        EventType.SAFETY_REPLY -> "deflected"
        EventType.INTRO_REPLY -> "intro message"
        EventType.ASKED_OWNER -> "asked you for a fact"
        EventType.ANSWER_SENT -> "your answer"
        else -> ""
    }

    // ---------------------------------------------------------------- last message seen

    /** Shows whether notifications still reach Sentry, also when it is paused. */
    fun seen(app: String, at: Long) {
        val all = lastSeen(SentryPreferences.lastSeen.value)
        if (at <= (all[app] ?: 0L)) return
        SentryPreferences.lastSeen.set(JSONObject(all + (app to at)).toString())
    }

    fun lastSeen(json: String): Map<String, Long> = runCatching {
        JSONObject(json).let { o -> o.keys().asSequence().associateWith { o.optLong(it) } }
    }.getOrDefault(emptyMap())
}
