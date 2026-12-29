package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.CorrectionRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.SentryPreferences

/**
 * What the owner would have said instead. Sent to an AI as an example of the voice, a few at a time,
 * and never anywhere else: it writes no reply by itself.
 */
object Corrections {
    const val MAX_KEEP = 200
    const val IN_PROMPT = 3
    const val MAX_CHARS = 200

    data class Correction(val id: Long = 0, val personKey: String = "", val theirs: String = "", val mine: String = "", val at: Long = 0)

    fun on(person: Person? = null, global: Boolean = SentryPreferences.correctionsEnabled.value): Boolean =
        person?.on(People.CORRECTIONS, global) ?: global

    /** The person's own corrections come before the ones for everyone. Newest first. */
    fun pick(all: List<Correction>, personKey: String, limit: Int = IN_PROMPT): List<Correction> = all
        .filter { it.mine.isNotBlank() && (personKey.isBlank() || it.personKey.isBlank() || it.personKey == personKey) }
        .sortedWith(compareBy({ if (personKey.isNotBlank() && it.personKey == personKey) 0 else 1 }, { -it.at }))
        .distinctBy { it.mine.lowercase().trim() }
        .take(limit)

    /** "When they said X, the owner answered Y". Only what the owner wrote, never quoted back. */
    fun lines(list: List<Correction>): String = list.joinToString("") { c ->
        (if (c.theirs.isBlank()) "" else "When they said \"${c.theirs.take(120)}\", ") + "the owner answered \"${c.mine.take(MAX_CHARS)}\"\n"
    }

    suspend fun recent(limit: Int = 100): List<Correction> = runCatching {
        ActivityLog.dao.corrections(limit).map(::load)
    }.getOrDefault(emptyList())

    suspend fun forPrompt(personKey: String, on: Boolean = SentryPreferences.correctionsEnabled.value): List<Correction> =
        if (!on) emptyList() else pick(recent(MAX_KEEP), personKey)

    /** Returns false when there is nothing to save. */
    suspend fun save(personKey: String, theirs: String, mine: String): Boolean {
        val reply = mine.trim().take(MAX_CHARS)
        if (reply.isEmpty()) return false
        // Without the phone's key nothing is stored, rather than stored readable.
        val encrypted = SecretBox.encrypt(reply) ?: return false
        return runCatching {
            ActivityLog.dao.insertCorrection(
                CorrectionRow(
                    personKey = personKey.take(60),
                    theirs = theirs.trim().take(200).takeIf { it.isNotEmpty() }?.let(SecretBox::encrypt),
                    mine = encrypted,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            true
        }.getOrDefault(false)
    }

    suspend fun update(id: Long, mine: String) {
        val reply = mine.trim().take(MAX_CHARS)
        if (reply.isEmpty()) return
        val encrypted = SecretBox.encrypt(reply) ?: return
        runCatching { ActivityLog.dao.updateCorrection(id, encrypted) }
    }

    suspend fun delete(id: Long) = runCatching { ActivityLog.dao.deleteCorrection(id) }.let { }

    private fun load(row: CorrectionRow) = Correction(
        id = row.id,
        personKey = row.personKey,
        theirs = row.theirs?.let(SecretBox::decrypt).orEmpty(),
        mine = SecretBox.decrypt(row.mine).orEmpty(),
        at = row.createdAt,
    )
}
