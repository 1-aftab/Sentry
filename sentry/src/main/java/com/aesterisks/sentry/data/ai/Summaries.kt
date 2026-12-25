package com.aesterisks.sentry.data.ai

import android.util.Log
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.ChatSummaryRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.automation.PrivateContent
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * One short summary of each chat: the topics, the questions already asked and what is still open.
 * It is updated after a reply, outside the reply's time budget, so it never slows a message down.
 * Sensitive messages are never part of it.
 */
object Summaries {
    private const val TAG = "SentrySummaries"
    const val MAX_CHARS = 400
    const val MAX_LINES = 8
    const val BUDGET_MS = 15_000L
    /** Days to keep a summary, or 0 for ever. */
    val RETENTION = listOf(7, 30, 90, 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun on(global: Boolean = SentryPreferences.summaryEnabled.value): Boolean = global

    /** The saved summary of this chat, or "". Never throws. */
    suspend fun text(chatKey: String): String = runCatching {
        if (!SentryPreferences.summaryEnabled.value) return@runCatching ""
        val row = ActivityLog.dao.summary(chatKey) ?: return@runCatching ""
        row.summary?.let(SecretBox::decrypt).orEmpty().take(MAX_CHARS)
    }.getOrDefault("")

    fun system(chatName: String, owner: String): String = buildString {
        append("You keep a short summary of one chat for ").append(owner.ifBlank { "the owner" }).append(". ")
        append("The summary is used later so replies remember the conversation. Write it as notes, not prose: ")
        append("the topics, what was asked and already answered, plans or requests that are still open, and anything ")
        append("personal worth remembering. At most ").append(MAX_CHARS).append(" characters. ")
        append("Only facts from the messages. Nothing about codes, passwords, money or health. ")
        append("Answer with the summary only, without a title or quotes.")
        if (chatName.isNotBlank()) append(" This chat is with ").append(chatName.take(40)).append('.')
    }

    /** Everything the summary may be built from. Secret messages are dropped here. */
    fun lines(lines: List<ReplyPrompt.Line>): List<ReplyPrompt.Line> =
        lines.filter { it.text.isNotBlank() && !PrivateContent.isSecret(it.text) }.takeLast(MAX_LINES)

    fun user(chatName: String, old: String, lines: List<ReplyPrompt.Line>, reply: String): String = buildString {
        append("Summary so far:\n").append(old.ifBlank { "(none yet)" }).append("\n\n")
        append("New messages:\n")
        lines.forEach { append(it.name.take(20)).append(": ").append(it.text.take(200)).append('\n') }
        if (reply.isNotBlank() && !PrivateContent.isSecret(reply)) append("The owner replied: ").append(reply.take(200)).append('\n')
        append("\nWrite the updated summary in at most ").append(MAX_CHARS).append(" characters, in English.")
    }

    /** Cleans up what a model sends: JSON, quotes, new lines. */
    fun parse(raw: String): String {
        val bare = raw.substringAfterLast("</think>").trim()
        val json = runCatching { JSONObject(bare.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()) }.getOrNull()
        val text = (json?.opt("summary") as? String) ?: bare
        return text.removeSurrounding("\"").replace(Regex("\\s+"), " ").trim().take(MAX_CHARS)
    }

    /** Starts the update without waiting for it. Called after a reply went out. */
    fun updateLater(chatKey: String, chatName: String, app: String, lines: List<ReplyPrompt.Line>, reply: String) {
        if (!SentryPreferences.summaryEnabled.value) return
        val clean = lines(lines)
        if (clean.isEmpty()) return
        scope.launch {
            runCatching { update(chatKey, chatName, app, clean, reply) }
                .onFailure { Log.w(TAG, "could not update the summary", it) }
        }
    }

    /** Asks one AI for the new summary and saves it. Safe to call directly. */
    suspend fun update(chatKey: String, chatName: String, app: String, lines: List<ReplyPrompt.Line>, reply: String) {
        ActivityLog.awaitReady()
        val owner = com.aesterisks.sentry.data.prefs.OwnerProfile.name
        val old = runCatching { ActivityLog.dao.summary(chatKey)?.summary?.let(SecretBox::decrypt).orEmpty() }.getOrDefault("")
        val answer = ReplyAi.askText(system(chatName, owner), user(chatName, old, lines, reply), app, BUDGET_MS) ?: return
        val summary = parse(answer)
        if (summary.isEmpty()) return
        val encrypted = SecretBox.encrypt(summary) ?: return
        ActivityLog.dao.putSummary(
            ChatSummaryRow(
                chatKey = chatKey,
                chatName = chatName.take(60),
                summary = encrypted,
                coveredUntil = lines.lastOrNull()?.let { System.currentTimeMillis() } ?: 0L,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }
}
