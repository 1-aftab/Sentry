package com.aesterisks.sentry.data.activity

import android.content.Context
import android.util.Log
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.prefs.SentryPreferences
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

    /** Applies the retention setting. All-time totals are kept. */
    suspend fun purgeOld() {
        val days = SentryPreferences.retentionDays.value
        if (days <= 0) return
        dao.deleteBefore(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong()))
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
        scope.launch { dao.deleteBetween(0, Long.MAX_VALUE) }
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
