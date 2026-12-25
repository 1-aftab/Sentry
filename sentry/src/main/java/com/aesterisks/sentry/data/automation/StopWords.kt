package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.prefs.SentryPreferences
import java.util.Locale

/**
 * Short acknowledgements that need no answer ("ok", "hmm", "👍"). Checked on the phone, so they cost
 * no AI request. A message that asks something is always answered, and so is one that answers a
 * question Sentry itself asked.
 */
object StopWords {
    const val MAX = 60
    const val MAX_CHARS = 24

    /** One per line. Emojis count too. */
    const val DEFAULT_TEXT = "ok\nokay\nok ok\nk\nhmm\nhmmm\nhmmmm\nhaan\nhan\nha\nyeah\nyep\nsure\ncool\nnice\nfine\ngood\nacha\nachha\nthik hai\ntheek hai\nok thik hai\nokay 👍\n👍\n👍👍\n🙂\n😊\n🙏"

    /** Lower case, without punctuation or emojis. An emoji-only entry becomes "". */
    fun normalize(raw: String): String = raw.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun list(text: String = SentryPreferences.stopWords.value): List<String> = text.lines()
        .map { it.trim().take(MAX_CHARS) }
        .filter { it.isNotEmpty() }
        .map(::normalize)
        .distinct()
        .take(MAX)

    fun save(lines: List<String>): String = lines
        .map { it.trim().take(MAX_CHARS) }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX)
        .joinToString("\n")

    /**
     * True when nothing has to be sent. [lastFromMe] is the newest message Sentry sent in this chat:
     * if it asked something, this message is the answer and gets a reply.
     */
    fun needsNoReply(
        texts: List<String>,
        lastFromMe: String,
        enabled: Boolean = SentryPreferences.stopWordsEnabled.value,
        words: List<String> = list(),
    ): Boolean {
        if (!enabled || texts.isEmpty() || words.isEmpty()) return false
        if (texts.any { it.isBlank() }) return false
        // A question in any of them is always worth an answer.
        if (texts.any { it.contains('?') || it.contains('¿') || it.contains('？') }) return false
        // It answers a question Sentry asked, so it needs a follow-up.
        if (lastFromMe.trimEnd().endsWith("?")) return false
        val known = words.toSet()
        return texts.all { normalize(it) in known }
    }
}
