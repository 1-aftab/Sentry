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

    fun line(value: String = SentryPreferences.askMeLine.value): String =
        value.trim().take(MAX_LINE).ifEmpty { LINE_DEFAULT }

    fun enabled(person: Person?, global: Boolean = SentryPreferences.askMeEnabled.value): Boolean =
        person?.on(People.ASK_ME, global) ?: global

    /** The fact the AI says it is missing, or "" when it needs nothing. */
    fun missing(value: String): String = value.trim().take(120)

    /** True when this chat is already waiting for the owner's answer, so no second line is sent. */
    suspend fun waiting(chatKey: String): Boolean =
        runCatching { ActivityLog.dao.questions().any { it.chatKey == chatKey } }.getOrDefault(false)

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
