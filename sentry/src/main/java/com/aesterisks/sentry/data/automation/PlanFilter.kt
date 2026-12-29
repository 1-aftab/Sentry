package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.prefs.SentryPreferences
import java.util.Locale

/**
 * The owner's own "this is a plan" filter. It reads the reply the AI drafted, on the phone, and stops
 * it when it promises a meeting, a time or money — the same care 1.9.0 already took with codes,
 * passwords and bank details.
 *
 * The words are the owner's: the app ships with a few, every one of them can be switched off, and
 * their own phrases are added to the same list. Case, punctuation and extra spaces are ignored, and a
 * phrase inside a longer reply still counts.
 */
object PlanFilter {
    const val MAX_PHRASE = 120
    const val MAX_PHRASES = 40

    /** The phrases the app ships with. Each one can be switched off in Replies → Plan filter. */
    val BUILT_IN = listOf(
        "yes I'll come tomorrow",
        "sure, see you tomorrow",
        "haan kal 5 baje aa raha hoon",
        "ok done, 6 pm works",
        "haan bhej dunga paise",
        "ok I'll send it tonight",
        "pakka, kal milte hain",
    )

    /**
     * Lower case, apostrophes dropped, other punctuation turned into single spaces, and a digit split
     * from the letters beside it so "6pm" and "6 pm" are the same words.
     */
    fun normalize(raw: String): String = raw.lowercase(Locale.ROOT)
        .replace("'", "")
        .replace("\u2019", "")
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("(?<=\\p{N})(?=\\p{L})"), " ")
        .replace(Regex("(?<=\\p{L})(?=\\p{N})"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    /**
     * One phrase per line, cleaned, without blanks or repeats. The owner's own spelling is kept, but
     * two lines that mean the same words ("Aaj milte hain" and "aaj, milte hain") count as one.
     */
    fun list(text: String): List<String> = text.lines()
        .map { it.trim().take(MAX_PHRASE) }
        .filter { normalize(it).isNotEmpty() }
        .distinctBy { normalize(it) }
        .take(MAX_PHRASES)

    fun save(lines: List<String>): String = list(lines.joinToString("\n")).joinToString("\n")

    /** The built-in phrases the owner switched off, exactly as written in [BUILT_IN]. */
    fun switchedOff(text: String = SentryPreferences.planFilterOff.value): Set<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun on(): Boolean = SentryPreferences.planFilter.value

    /** Every phrase that is on: the built-ins still switched on, then the owner's own. */
    fun active(
        enabled: Boolean = SentryPreferences.planFilter.value,
        off: Set<String> = switchedOff(),
        own: List<String> = list(SentryPreferences.planFilterPhrases.value),
    ): List<String> = if (!enabled) emptyList() else (BUILT_IN.filter { it !in off } + own).take(MAX_PHRASES)

    /**
     * The phrase that stops [reply], or null when the reply may be sent. A phrase counts anywhere in
     * the reply, but only as whole words, so "done" alone is not a match for "ok done, 6 pm works".
     */
    fun matched(reply: String, phrases: List<String>): String? {
        val said = normalize(reply)
        if (said.isEmpty()) return null
        val padded = " $said "
        return phrases.firstOrNull { phrase ->
            val word = normalize(phrase)
            word.isNotEmpty() && padded.contains(" $word ")
        }
    }

    /**
     * What stops the drafted [reply], or null. [on] is the switch as [Policy] resolved it for this
     * chat, so a filter switched off for one app or one person really is off there.
     */
    fun blocks(reply: String, on: Boolean = PlanFilter.on()): String? = matched(reply, active(enabled = on))

    /** The reason shown to the owner and written into the records. */
    fun reason(phrase: String): String = "My plan filter matched \"$phrase\""
}
