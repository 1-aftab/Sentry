package com.aesterisks.sentry.data.activity

import android.content.Context
import android.util.Log
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/** The one place that writes and reads activity records. Room is the source of truth. */
object ActivityLog {
    private const val TAG = "SentryActivity"
    const val CHAT = "Chat"
    const val VOICE = "Voice"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    @Volatile private var db: ActivityDb? = null

    /** Safe to call more than once. */
    @Synchronized
    fun init(context: Context) {
        if (db != null) return
        db = ActivityDb.open(context)
        scope.launch {
            runCatching {
                dao.importLegacyTotals(
                    SentryPreferences.legacyTotals(),
                    System.currentTimeMillis(),
                )
                purgeOld()
                // Notes from before 1.9.0 become person profiles, once.
                com.aesterisks.sentry.data.prefs.People.importOldNotes()
            }.onFailure { Log.e(TAG, "startup failed", it) }
            ready.complete(Unit)
        }
    }

    val dao: ActivityDao get() = checkNotNull(db) { "ActivityLog.init was not called" }.dao()

    /** Waits until the old counters are imported, so a new total can never be lost. */
    suspend fun awaitReady() = ready.await()

    /**
     * Stores one event. [key] identifies the real-world event; recording the same key again
     * does nothing. Never throws, because bookkeeping must not break a reply.
     */
    suspend fun record(
        type: String,
        platform: String,
        key: String = UUID.randomUUID().toString(),
        sender: String = "",
        chatKey: String = "",
        reason: String = "",
        outcome: String = "",
        model: String = "",
        httpStatus: Int = 0,
        attempt: Int = 0,
        content: String? = null,
        reply: String? = null,
        total: String? = null,
        tookMs: Long = 0,
        trace: String = "",
    ) {
        runCatching {
            awaitReady()
            val now = System.currentTimeMillis()
            dao.record(
                ActivityEvent(
                    dedupeKey = "$type:$key",
                    type = type,
                    ts = now,
                    quotaDay = QuotaClock.dayKey(now),
                    platform = platform,
                    sender = sender,
                    chatKey = chatKey,
                    reason = reason,
                    outcome = outcome,
                    model = model,
                    httpStatus = httpStatus,
                    attempt = attempt,
                    content = content?.let(SecretBox::encrypt),
                    reply = reply?.let(SecretBox::encrypt),
                    tookMs = tookMs,
                    trace = trace,
                ),
                total,
            )
        }.onFailure { Log.e(TAG, "could not record $type", it) }
    }

    fun recordAsync(type: String, platform: String) {
        scope.launch { record(type, platform) }
    }

    fun watchDay(day: String): Flow<DayStats> = dao.watchCounts(day).map(DayStats::from)

    /** Every day that has records, newest first. */
    fun watchDays(): Flow<List<Pair<String, DayStats>>> = dao.watchAllCounts().map { rows ->
        rows.groupBy { it.quotaDay }.map { (day, r) -> day to DayStats.from(r) }
    }

    fun markReviewed(id: Long) {
        scope.launch { dao.markReviewed(id, System.currentTimeMillis()) }
    }

    /** Applies the retention settings. All-time totals are kept. */
    suspend fun purgeOld() {
        val now = System.currentTimeMillis()
        val days = SentryPreferences.retentionDays.value
        if (days > 0) dao.deleteBefore(now - TimeUnit.DAYS.toMillis(days.toLong()))
        val summaryDays = SentryPreferences.summaryRetentionDays.value
        val summaries = if (summaryDays > 0) now - TimeUnit.DAYS.toMillis(summaryDays.toLong()) else 0L
        // A question that is a week old can no longer be answered in its chat.
        dao.deleteOldSummaries(summaries, now - TimeUnit.DAYS.toMillis(7))
    }

    fun applyRetention() {
        scope.launch { runCatching { purgeOld() } }
    }

    fun deleteDay(day: String) {
        val range = QuotaClock.range(day) ?: return
        forgetSafely()
        scope.launch {
            dao.deleteBetween(range.first, range.last)
            // Shows the days that are left.
            LiveFeed.load()
        }
    }

    fun deleteAll() {
        forgetSafely()
        scope.launch {
            dao.deleteBetween(0, Long.MAX_VALUE)
            dao.clearSaved()
        }
    }

    /** Everything the owner saved about people, chats and questions, as readable JSON for a backup. */
    suspend fun exportData(): JSONObject {
        val people = dao.people().map { row ->
            JSONObject().put("key", row.personKey).put("name", row.name)
                .put("profile", SecretBox.decrypt(row.profile).orEmpty())
        }
        val summaries = dao.summaries().map { row ->
            JSONObject().put("chatKey", row.chatKey).put("chatName", row.chatName)
                .put("summary", row.summary?.let(SecretBox::decrypt).orEmpty()).put("updatedAt", row.updatedAt)
        }
        val corrections = dao.corrections(200).map { row ->
            JSONObject().put("personKey", row.personKey)
                .put("theirs", row.theirs?.let(SecretBox::decrypt).orEmpty())
                .put("mine", SecretBox.decrypt(row.mine).orEmpty())
                .put("createdAt", row.createdAt)
        }
        return JSONObject().put("people", JSONArray(people)).put("summaries", JSONArray(summaries))
            .put("corrections", JSONArray(corrections))
    }

    /** Puts [exportData] back. Nothing is deleted; the same person or chat is replaced. */
    suspend fun importData(root: JSONObject?): Int {
        if (root == null) return 0
        var count = 0
        runCatching {
            val people = root.optJSONArray("people") ?: JSONArray()
            for (i in 0 until people.length()) {
                val o = people.optJSONObject(i) ?: continue
                val key = o.optString("key").trim().ifEmpty { continue }
                val name = o.optString("name").ifEmpty { key }
                dao.putPerson(PersonProfileRow(key, name, SecretBox.encrypt(o.optString("profile")), System.currentTimeMillis()))
                count++
            }
            val summaries = root.optJSONArray("summaries") ?: JSONArray()
            for (i in 0 until summaries.length()) {
                val o = summaries.optJSONObject(i) ?: continue
                val chatKey = o.optString("chatKey").trim().ifEmpty { continue }
                dao.putSummary(ChatSummaryRow(chatKey, o.optString("chatName"), SecretBox.encrypt(o.optString("summary")), 0L, o.optLong("updatedAt")))
                count++
            }
            val corrections = root.optJSONArray("corrections") ?: JSONArray()
            for (i in 0 until corrections.length()) {
                val o = corrections.optJSONObject(i) ?: continue
                val mine = o.optString("mine").trim()
                if (mine.isEmpty()) continue
                val encrypted = SecretBox.encrypt(mine) ?: continue
                val theirs = o.optString("theirs")
                dao.insertCorrection(
                    CorrectionRow(
                        0, o.optString("personKey"), theirs.takeIf { it.isNotBlank() }?.let(SecretBox::encrypt),
                        encrypted, o.optLong("createdAt").takeIf { it > 0 } ?: System.currentTimeMillis(),
                    ),
                )
                count++
            }
        }.onFailure { Log.e(TAG, "could not import saved data", it) }
        return count
    }

    /** Deleting also removes the "already answered" marks, so old messages must be ignored. */
    private fun forgetSafely() {
        SentryPreferences.ignoreBefore.set(System.currentTimeMillis())
        LiveFeed.clear()
    }

    fun setLimit(model: String, limit: Int?) {
        scope.launch {
            val tag = keyTag()
            val old = dao.limits(tag).firstOrNull { it.model == model }
            dao.put(
                QuotaLimit(model, tag, limit, false, System.currentTimeMillis(), old?.exhaustedDay.orEmpty()),
            )
        }
    }

    /** Fingerprint of the current API key. The key itself is never copied to the database. */
    fun keyTag(key: String = SentryPreferences.liveApiKey.value): String = hash(Providers.cleanKey(key)).take(16)

    fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
