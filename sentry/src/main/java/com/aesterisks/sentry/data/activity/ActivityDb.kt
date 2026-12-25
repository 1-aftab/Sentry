package com.aesterisks.sentry.data.activity

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

object EventType {
    /** An AI-written reply that was actually delivered (messaging apps and Chat). */
    const val AI_REPLY = "ai_reply"
    const val FALLBACK_REPLY = "fallback_reply"
    /** A preset reply to a personal question. */
    const val SAFETY_REPLY = "safety_reply"
    /** One HTTP attempt to Gemini. Retries are separate events. See [Outcome]. */
    const val API_REQUEST = "api_request"
    /** Asking a backup provider for one reply. Kept apart, because it uses none of the Gemini quota. */
    const val BACKUP_REQUEST = "backup_request"
    const val FLAGGED = "flagged"
    /** A message that got no reply because it was sensitive (OTP, payment, emergency). */
    const val SAFETY_BLOCKED = "safety_blocked"
    const val SKIPPED = "skipped"
    /** A WhatsApp message sent automatically. Recorded next to the reply event. */
    const val AUTO_SENT = "auto_sent"
    const val SEND_FAILED = "send_failed"
    const val VOICE_CALL = "voice_call"
    /** An intro message Sentry sent on its own, without asking an AI. */
    const val INTRO_REPLY = "intro_reply"
    /** Sent the "let me check" line and asked the owner for a fact. */
    const val ASKED_OWNER = "asked_owner"
    /** The owner's answer, sent to the chat from the Ask me screen. */
    const val ANSWER_SENT = "answer_sent"
}

object Outcome {
    const val OK = "ok"
    const val FAILED = "failed"
    /** The phone never reached the service, so no quota was used. */
    const val NO_CONNECTION = "no_connection"
    /** Dropped because the person sent another message while the reply was being written. */
    const val CANCELLED = "cancelled"
}

object TotalName {
    const val WA_AUTO_SENT = "wa_auto_sent"
    const val WA_SAFETY = "wa_safety"
    const val WA_SKIPPED = "wa_skipped"
    const val LEGACY_IMPORTED = "legacy_imported"
    const val TRACKING_SINCE = "tracking_since"
}

@Entity(
    tableName = "events",
    indices = [Index("dedupeKey", unique = true), Index("quotaDay"), Index("ts")],
)
class ActivityEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable per real-world event, so repeated callbacks cannot be counted twice. */
    val dedupeKey: String,
    val type: String,
    val ts: Long,
    val quotaDay: String,
    val platform: String,
    val sender: String = "",
    val chatKey: String = "",
    val reason: String = "",
    val outcome: String = "",
    val model: String = "",
    val httpStatus: Int = 0,
    val attempt: Int = 0,
    /** Encrypted with [SecretBox]. */
    val content: ByteArray? = null,
    /** Encrypted with [SecretBox]. */
    val reply: ByteArray? = null,
    val reviewedAt: Long? = null,
    /** How long an AI request took, or a reply from arrival to sending. 0 when it wasn't measured. */
    @ColumnInfo(defaultValue = "0") val tookMs: Long = 0,
    /** Which AI providers were asked for this reply and how long each took. */
    @ColumnInfo(defaultValue = "") val trace: String = "",
)

/** Conversation memory for auto-replies. One row per message, separated by [chatKey]. */
@Entity(
    tableName = "chat_messages",
    indices = [Index("messageKey", unique = true), Index("chatKey", "ts"), Index("ts")],
)
class ChatMessageRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageKey: String,
    val chatKey: String,
    val ts: Long,
    /** True when it was sent from this phone, by Sentry or by the owner. */
    val fromMe: Boolean,
    val sender: String,
    /** Encrypted. Null for sensitive messages, which are never kept as AI context. */
    val text: ByteArray?,
)

/** A message waiting for its reply, so it survives when Android stops Sentry. Removed once it is handled. */
@Entity(tableName = "pending_messages")
class PendingMessage(
    @PrimaryKey val messageKey: String,
    val chatKey: String,
    val packageName: String,
    val chatName: String,
    val isGroup: Boolean,
    val notificationKey: String,
    val sender: String,
    val ts: Long,
    /** Encrypted. Null when it holds a code, password or bank detail. */
    val text: ByteArray?,
    /** Set right before the reply goes out. Such a message is never answered again. */
    val sending: Boolean = false,
)

/** Running totals that outlive deleted records, plus a few database markers. */
@Entity(tableName = "totals")
data class Total(@PrimaryKey val name: String, val value: Long)

@Entity(tableName = "quota_limits", primaryKeys = ["model", "keyTag"])
data class QuotaLimit(
    val model: String,
    /** Fingerprint of the API key, because limits belong to that key's project. */
    val keyTag: String,
    val dailyLimit: Int?,
    /** True when Google reported the limit, false when the user typed it. */
    val fromGoogle: Boolean,
    val updatedAt: Long,
    /** Quota day on which Google said the daily limit was used up. */
    val exhaustedDay: String,
)

/** Everything the owner saved about one person. The profile is encrypted JSON. See Person in prefs. */
@Entity(tableName = "person_profiles", indices = [Index("name")])
class PersonProfileRow(
    @PrimaryKey val personKey: String,
    val name: String,
    /** Encrypted with [SecretBox]. */
    val profile: ByteArray? = null,
    val updatedAt: Long,
)

/** Topics, questions already asked and open requests of one chat. Encrypted, never in groups' memory. */
@Entity(tableName = "chat_summaries")
class ChatSummaryRow(
    @PrimaryKey val chatKey: String,
    val chatName: String = "",
    /** Encrypted with [SecretBox]. */
    val summary: ByteArray? = null,
    /** Newest message that is part of the summary. */
    val coveredUntil: Long = 0,
    val updatedAt: Long = 0,
)

/** The intro messages already sent in a chat, so the next one takes its turn. */
@Entity(tableName = "chat_intros")
class ChatIntroRow(
    @PrimaryKey val chatKey: String,
    val sentAt: Long,
    val count: Int,
)

/** What the owner would have said. Both texts are encrypted. */
@Entity(tableName = "corrections", indices = [Index("personKey"), Index("createdAt")])
class CorrectionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Empty means it applies to everyone. */
    val personKey: String = "",
    /** What the other person wrote, when the owner typed it. */
    val theirs: ByteArray? = null,
    val mine: ByteArray,
    val createdAt: Long,
)

/** A fact Sentry needed and asked the owner for, with the chat that is waiting for it. */
@Entity(tableName = "open_questions", indices = [Index("answered")])
class OpenQuestionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatKey: String,
    val packageName: String = "",
    val chatName: String = "",
    /** Where the answer can be sent, until that notification is gone. */
    val notificationKey: String = "",
    /** Encrypted with [SecretBox]. */
    val theirMessage: ByteArray? = null,
    /** Encrypted with [SecretBox]. */
    val missing: ByteArray? = null,
    val askedAt: Long,
    val answered: Boolean = false,
)

/** One row per quota day that already had its notification. */
@Entity(tableName = "daily_reports")
data class DailyReportRow(@PrimaryKey val quotaDay: String, val notifiedAt: Long)

data class CountRow(
    val quotaDay: String,
    val type: String,
    val outcome: String,
    val platform: String,
    val count: Int,
)

data class ModelCount(val model: String, val count: Int)

/** One name that wrote recently. */
data class SenderRow(val sender: String, val chatKey: String, val ts: Long)

/** One chat that had a message recently. */
data class ChatRow(val chatKey: String, val sender: String, val ts: Long)

@Dao
abstract class ActivityDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(event: ActivityEvent): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(message: ChatMessageRow): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(total: Total): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(report: DailyReportRow): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(limit: QuotaLimit)

    @Query("UPDATE totals SET value = value + :by WHERE name = :name")
    protected abstract suspend fun increase(name: String, by: Long)

    /** Returns false, and changes nothing, when this event was already recorded. */
    @Transaction
    open suspend fun record(event: ActivityEvent, total: String?): Boolean {
        if (insert(event) == -1L) return false
        if (total != null) {
            insert(Total(total, 0))
            increase(total, 1)
        }
        return true
    }

    /** Carries the pre-1.6.0 all-time counters over, exactly once. */
    @Transaction
    open suspend fun importLegacyTotals(totals: Map<String, Long>, nowMs: Long) {
        insert(Total(TotalName.TRACKING_SINCE, nowMs))
        if (insert(Total(TotalName.LEGACY_IMPORTED, nowMs)) == -1L) return
        totals.forEach { (name, value) ->
            insert(Total(name, 0))
            increase(name, value)
        }
    }

    @Query("SELECT quotaDay, type, outcome, platform, COUNT(*) AS count FROM events WHERE quotaDay = :day GROUP BY type, outcome, platform")
    abstract fun watchCounts(day: String): Flow<List<CountRow>>

    @Query("SELECT quotaDay, type, outcome, platform, COUNT(*) AS count FROM events WHERE quotaDay = :day GROUP BY type, outcome, platform")
    abstract suspend fun counts(day: String): List<CountRow>

    @Query("SELECT quotaDay, type, outcome, platform, COUNT(*) AS count FROM events GROUP BY quotaDay, type, outcome, platform ORDER BY quotaDay DESC")
    abstract fun watchAllCounts(): Flow<List<CountRow>>

    @Query("SELECT * FROM events WHERE quotaDay = :day AND type IN (:types) ORDER BY ts DESC, id DESC LIMIT :limit")
    abstract fun watchEvents(day: String, types: List<String>, limit: Int): Flow<List<ActivityEvent>>

    @Query("SELECT * FROM events WHERE ts >= :since AND type IN (:types) ORDER BY ts DESC, id DESC LIMIT :limit")
    abstract suspend fun eventsSince(since: Long, types: List<String>, limit: Int): List<ActivityEvent>

    @Query("SELECT model, COUNT(*) AS count FROM events WHERE quotaDay = :day AND type = 'api_request' AND outcome != 'no_connection' GROUP BY model")
    abstract fun watchRequestsByModel(day: String): Flow<List<ModelCount>>

    @Query("UPDATE events SET reviewedAt = :at WHERE id = :id AND reviewedAt IS NULL")
    abstract suspend fun markReviewed(id: Long, at: Long)

    @Query("SELECT * FROM totals")
    abstract fun watchTotals(): Flow<List<Total>>

    @Query("SELECT value FROM totals WHERE name = :name")
    abstract suspend fun total(name: String): Long?

    @Query("SELECT * FROM quota_limits WHERE keyTag = :keyTag")
    abstract fun watchLimits(keyTag: String): Flow<List<QuotaLimit>>

    @Query("SELECT * FROM quota_limits WHERE keyTag = :keyTag")
    abstract suspend fun limits(keyTag: String): List<QuotaLimit>

    @Query("SELECT * FROM chat_messages WHERE chatKey = :chatKey AND ts >= :since ORDER BY ts DESC, id DESC LIMIT :limit")
    abstract suspend fun recentMessages(chatKey: String, since: Long, limit: Int): List<ChatMessageRow>

    @Query("SELECT messageKey FROM chat_messages WHERE messageKey IN (:keys)")
    abstract suspend fun knownMessages(keys: List<String>): List<String>

    /** Replies Sentry sent in this chat. */
    @Query("SELECT COUNT(*) FROM chat_messages WHERE chatKey = :chatKey AND ts >= :since AND messageKey LIKE 'reply:%'")
    abstract suspend fun repliesSince(chatKey: String, since: Long): Int

    @Query("SELECT MAX(ts) FROM events WHERE type = 'fallback_reply' AND chatKey = :chatKey")
    abstract suspend fun lastFallback(chatKey: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPending(messages: List<PendingMessage>)

    @Query("SELECT * FROM pending_messages ORDER BY ts")
    abstract suspend fun pendingMessages(): List<PendingMessage>

    @Query("UPDATE pending_messages SET sending = 1 WHERE messageKey IN (:keys)")
    abstract suspend fun markSending(keys: List<String>)

    @Query("DELETE FROM pending_messages WHERE messageKey IN (:keys)")
    abstract suspend fun deletePending(keys: List<String>)

    @Query("DELETE FROM pending_messages WHERE ts >= :from AND ts <= :to")
    protected abstract suspend fun deletePendingBetween(from: Long, to: Long)

    @Query("DELETE FROM events WHERE ts < :before")
    protected abstract suspend fun deleteEventsBefore(before: Long)

    @Query("DELETE FROM chat_messages WHERE ts < :before")
    protected abstract suspend fun deleteMessagesBefore(before: Long)

    @Transaction
    open suspend fun deleteBefore(before: Long) {
        deleteEventsBefore(before)
        deleteMessagesBefore(before)
    }

    // ---- people, summaries, intros, corrections and the questions Sentry asked

    @Query("SELECT * FROM person_profiles ORDER BY name COLLATE NOCASE")
    abstract fun watchPeople(): Flow<List<PersonProfileRow>>

    @Query("SELECT * FROM person_profiles")
    abstract suspend fun people(): List<PersonProfileRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putPerson(row: PersonProfileRow)

    @Query("DELETE FROM person_profiles WHERE personKey = :key")
    abstract suspend fun deletePerson(key: String)

    @Query("DELETE FROM person_profiles")
    protected abstract suspend fun clearPeople()

    @Query("SELECT * FROM chat_summaries ORDER BY updatedAt DESC")
    abstract fun watchSummaries(): Flow<List<ChatSummaryRow>>

    @Query("SELECT * FROM chat_summaries ORDER BY updatedAt DESC")
    abstract suspend fun summaries(): List<ChatSummaryRow>

    @Query("SELECT * FROM chat_summaries WHERE chatKey = :chatKey")
    abstract suspend fun summary(chatKey: String): ChatSummaryRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putSummary(row: ChatSummaryRow)

    @Query("DELETE FROM chat_summaries WHERE chatKey = :chatKey")
    abstract suspend fun deleteSummary(chatKey: String)

    @Query("DELETE FROM chat_summaries WHERE updatedAt < :before")
    protected abstract suspend fun deleteSummariesBefore(before: Long)

    @Query("DELETE FROM chat_summaries")
    protected abstract suspend fun clearSummaries()

    @Query("SELECT * FROM chat_intros WHERE chatKey = :chatKey")
    abstract suspend fun intro(chatKey: String): ChatIntroRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putIntro(row: ChatIntroRow)

    @Query("DELETE FROM chat_intros")
    protected abstract suspend fun clearIntros()

    @Query("SELECT * FROM corrections ORDER BY createdAt DESC LIMIT :limit")
    abstract fun watchCorrections(limit: Int): Flow<List<CorrectionRow>>

    @Query("SELECT * FROM corrections ORDER BY createdAt DESC LIMIT :limit")
    abstract suspend fun corrections(limit: Int): List<CorrectionRow>

    @Insert
    abstract suspend fun insertCorrection(row: CorrectionRow): Long

    @Query("UPDATE corrections SET mine = :mine WHERE id = :id")
    abstract suspend fun updateCorrection(id: Long, mine: ByteArray)

    @Query("DELETE FROM corrections WHERE id = :id")
    abstract suspend fun deleteCorrection(id: Long)

    @Query("DELETE FROM corrections")
    protected abstract suspend fun clearCorrections()

    @Query("SELECT * FROM open_questions WHERE answered = 0 ORDER BY askedAt DESC")
    abstract fun watchQuestions(): Flow<List<OpenQuestionRow>>

    @Query("SELECT * FROM open_questions WHERE answered = 0 ORDER BY askedAt DESC")
    abstract suspend fun questions(): List<OpenQuestionRow>

    @Insert
    abstract suspend fun insertQuestion(row: OpenQuestionRow): Long

    @Query("UPDATE open_questions SET answered = 1 WHERE id = :id")
    abstract suspend fun markAnswered(id: Long)

    @Query("DELETE FROM open_questions WHERE askedAt < :before")
    protected abstract suspend fun deleteQuestionsBefore(before: Long)

    @Query("DELETE FROM open_questions")
    protected abstract suspend fun clearQuestions()

    /** The newest message Sentry or the owner sent in this chat. */
    @Query("SELECT text FROM chat_messages WHERE chatKey = :chatKey AND fromMe = 1 ORDER BY ts DESC, id DESC LIMIT 1")
    abstract suspend fun lastOwnText(chatKey: String): ByteArray?

    @Query("SELECT MAX(ts) FROM chat_messages WHERE chatKey = :chatKey AND fromMe = 0")
    abstract suspend fun lastIncoming(chatKey: String): Long?

    @Query("SELECT MAX(ts) FROM chat_messages WHERE chatKey = :chatKey AND fromMe = 1")
    abstract suspend fun lastOwn(chatKey: String): Long?

    /** People who wrote recently, for the People screen. */
    @Query("SELECT sender, chatKey, MAX(ts) AS ts FROM chat_messages WHERE fromMe = 0 AND ts >= :since AND sender != '' GROUP BY sender ORDER BY ts DESC LIMIT :limit")
    abstract suspend fun recentSenders(since: Long, limit: Int): List<SenderRow>

    @Query("SELECT chatKey, sender, MAX(ts) AS ts FROM chat_messages WHERE ts >= :since AND sender != '' GROUP BY chatKey ORDER BY ts DESC LIMIT :limit")
    abstract suspend fun recentChats(since: Long, limit: Int): List<ChatRow>

    /** Applies the summary and question retention. */
    @Transaction
    open suspend fun deleteOldSummaries(before: Long, questionsBefore: Long) {
        deleteSummariesBefore(before)
        deleteQuestionsBefore(questionsBefore)
    }

    /** Every record of the new tables, for Delete all. */
    @Transaction
    open suspend fun clearSaved() {
        clearPeople()
        clearSummaries()
        clearIntros()
        clearCorrections()
        clearQuestions()
    }

    @Query("DELETE FROM events WHERE ts >= :from AND ts <= :to")
    protected abstract suspend fun deleteEventsBetween(from: Long, to: Long)

    @Query("DELETE FROM chat_messages WHERE ts >= :from AND ts <= :to")
    protected abstract suspend fun deleteMessagesBetween(from: Long, to: Long)

    @Transaction
    open suspend fun deleteBetween(from: Long, to: Long) {
        deleteEventsBetween(from, to)
        deleteMessagesBetween(from, to)
        deletePendingBetween(from, to)
    }
}

@Database(
    entities = [
        ActivityEvent::class, ChatMessageRow::class, Total::class,
        QuotaLimit::class, DailyReportRow::class, PendingMessage::class,
        PersonProfileRow::class, ChatSummaryRow::class, ChatIntroRow::class, CorrectionRow::class, OpenQuestionRow::class,
    ],
    version = 4,
    exportSchema = true,
    // 2 adds pending_messages, 3 adds the times of requests and replies, 4 adds people, chat summaries,
    // intro messages, corrections and the questions Sentry asked the owner. Adding tables only, so
    // Room generates and verifies the migration itself. Never destructive.
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class ActivityDb : RoomDatabase() {
    abstract fun dao(): ActivityDao

    companion object {
        /** Also listed in res/xml/backup_rules.xml and data_extraction_rules.xml. */
        private const val FILE = "sentry_activity.db"

        // No destructive fallback on purpose: a future schema change must ship a migration.
        fun open(context: Context): ActivityDb =
            Room.databaseBuilder(context.applicationContext, ActivityDb::class.java, FILE).build()
    }
}
