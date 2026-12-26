package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.OpenQuestionRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.SentryPreferences

/**
 * "Ask me": when the AI says it is missing a fact, Sentry tells the other person it will check, asks
 * the owner, and sends the owner's answer to that chat once.
 */
object AskMe {
    const val LINE_DEFAULT = "let me check and tell you"
    const val MAX_LINE = 120

    /** The language of the message being answered. Each one has its own editable holding line. */
    enum class Lang { EN, HINGLISH, HINDI }

    /** Words that only show up in romanised Hindi, so an English sentence is not mistaken for it. */
    private val HINGLISH_WORDS = setOf(
        "hai", "haan", "nahi", "nhi", "kal", "aaj", "baje", "kya", "kaise", "mujhe", "bhai", "yaar",
        "theek", "thik", "achha", "acha", "abhi", "chahiye", "hoon", "raha", "rahi", "karna", "kyunki",
        "matlab", "batao", "batana", "milega", "karo", "karna", "hai?", "hoga", "wala", "wala",
    )

    /** Hindi script anywhere means Hindi; romanised Hindi words mean Hinglish; otherwise English. */
    fun languageOf(text: String, preferred: String = ""): Lang {
        when (preferred.lowercase().trim()) {
            "hindi", "हिंदी" -> return Lang.HINDI
            "hinglish" -> return Lang.HINGLISH
            "english" -> return Lang.EN
        }
        if (text.any { it in '\u0900'..'\u097F' }) return Lang.HINDI
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{N}?]+")).filter { it.isNotEmpty() }
        return when {
            words.count { it in HINGLISH_WORDS || it.removeSuffix("?") in HINGLISH_WORDS } >= 1 -> Lang.HINGLISH
            else -> Lang.EN
        }
    }

    /** The holding line for [lang]. An empty setting falls back to the built-in line. */
    fun lineFor(
        lang: Lang,
        english: String = SentryPreferences.askMeLine.value,
        hinglish: String = SentryPreferences.askMeLineHinglish.value,
        hindi: String = SentryPreferences.askMeLineHindi.value,
    ): String = when (lang) {
        Lang.EN -> line(english)
        Lang.HINGLISH -> line(hinglish, LINE_HINGLISH_DEFAULT)
        Lang.HINDI -> line(hindi, LINE_HINDI_DEFAULT)
    }

    /**
     * The line to send, or null while this chat is still waiting for the owner. A second holding
     * line in the same chat would read like a loop.
     */
    fun nextLine(
        waiting: Boolean,
        lang: Lang,
        english: String = SentryPreferences.askMeLine.value,
        hinglish: String = SentryPreferences.askMeLineHinglish.value,
        hindi: String = SentryPreferences.askMeLineHindi.value,
    ): String? = if (waiting) null else lineFor(lang, english, hinglish, hindi)

    const val LINE_HINGLISH_DEFAULT = "ek min, confirm karke batata hoon"
    const val LINE_HINDI_DEFAULT = "एक मिनट, कन्फर्म करके बताता हूँ"
    const val MAX_KEEP = 40
    /** A question that waited longer than this is no longer worth sending. */
    const val STALE_MS = 7 * 24 * 3_600_000L

    data class Question(
        val id: Long,
        val chatKey: String,
        val packageName: String,
        val chatName: String,
        val notificationKey: String,
        val theirMessage: String,
        val missing: String,
        val askedAt: Long,
    )

    fun line(value: String = SentryPreferences.askMeLine.value, fallback: String = LINE_DEFAULT): String =
        value.trim().take(MAX_LINE).ifEmpty { fallback }

    fun enabled(person: Person?, global: Boolean = SentryPreferences.askMeEnabled.value): Boolean =
        person?.on(People.ASK_ME, global) ?: global

    /** The fact the AI says it is missing, or "" when it needs nothing. */
    fun missing(value: String): String = value.trim().take(120)

    suspend fun open(): List<Question> = runCatching {
        ActivityLog.dao.questions().mapNotNull(::load).take(MAX_KEEP)
    }.getOrDefault(emptyList())

    /** Stores it and returns its id, or 0 when it could not be saved. */
    suspend fun open(
        chatKey: String,
        packageName: String,
        chatName: String,
        notificationKey: String,
        theirMessage: String,
        missing: String,
    ): Long = runCatching {
        ActivityLog.dao.insertQuestion(
            OpenQuestionRow(
                chatKey = chatKey,
                packageName = packageName,
                chatName = chatName,
                notificationKey = notificationKey,
                theirMessage = theirMessage.take(300).takeIf { it.isNotBlank() }?.let(SecretBox::encrypt),
                missing = missing.take(120).takeIf { it.isNotBlank() }?.let(SecretBox::encrypt),
                askedAt = System.currentTimeMillis(),
            ),
        )
    }.getOrDefault(0L)

    /**
     * True while a question in this chat is still waiting for the owner. A second "I'll check" line
     * would only look like a loop, so none is sent until the first one is answered.
     */
    suspend fun waiting(chatKey: String): Boolean = runCatching {
        ActivityLog.dao.questions().any { it.chatKey == chatKey }
    }.getOrDefault(false)

    suspend fun answered(id: Long) = runCatching { ActivityLog.dao.markAnswered(id) }.let { }

    private fun load(row: OpenQuestionRow) = Question(
        id = row.id,
        chatKey = row.chatKey,
        packageName = row.packageName,
        chatName = row.chatName.ifBlank { "this chat" },
        notificationKey = row.notificationKey,
        theirMessage = row.theirMessage?.let(SecretBox::decrypt).orEmpty(),
        missing = row.missing?.let(SecretBox::decrypt).orEmpty(),
        askedAt = row.askedAt,
    )
}
