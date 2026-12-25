package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.prefs.SentryPreferences

/**
 * Intro messages: one short greeting on a person's first message, or after the chat was quiet for a
 * while. It needs no AI, and it is only sent in private chats.
 */
object Intros {
    const val MAX = 4
    const val MAX_CHARS = 300
    const val QUIET_MIN = 1
    const val QUIET_MAX = 48
    /** After this long the owner has to answer himself again; until then Sentry speaks as his assistant. */
    const val MIN_AGAIN_MS = 10 * 60_000L

    fun lines(
        first: String = SentryPreferences.intro1.value,
        second: String = SentryPreferences.intro2.value,
        third: String = SentryPreferences.intro3.value,
        fourth: String = SentryPreferences.intro4.value,
    ): List<String> = listOf(first, second, third, fourth)
        .map { SentryAutoReplyHelper.sanitizeText(it).take(MAX_CHARS) }
        .filter { it.isNotEmpty() }
        .take(MAX)

    fun quietHours(value: Int): Int = value.coerceIn(QUIET_MIN, QUIET_MAX)

    /**
     * @param lastIncoming the newest message from that person before this batch, or 0 when there is none.
     * @param lastIntro when an intro was last sent in this chat, or 0.
     */
    fun due(
        enabled: Boolean,
        isGroup: Boolean,
        lastIncoming: Long,
        lastIntro: Long,
        quietHours: Int,
        now: Long,
    ): Boolean {
        if (!enabled || isGroup) return false
        val gap = quietHours(quietHours) * 3_600_000L
        // Never two greetings in a row.
        if (lastIntro > 0 && now - lastIntro < maxOf(gap, MIN_AGAIN_MS)) return false
        // Their first message ever, or the first one after a long silence.
        return lastIncoming <= 0L || now - lastIncoming >= gap
    }

    /** Takes turns, and puts the owner's name in. */
    fun text(lines: List<String>, turn: Int, name: String): String {
        if (lines.isEmpty()) return ""
        val owner = name.ifBlank { "the owner" }
        val index = ((turn % lines.size) + lines.size) % lines.size
        return lines[index].replace("{name}", owner, ignoreCase = true)
    }

    /** True while Sentry may speak as the owner's assistant, from the intro until the chat settles. */
    fun assistantStillOn(introAt: Long, lastOwnAt: Long, quietHours: Int, now: Long): Boolean {
        if (introAt <= 0L) return false
        if (lastOwnAt > introAt) return false
        return now - introAt < quietHours(quietHours) * 3_600_000L
    }
}
