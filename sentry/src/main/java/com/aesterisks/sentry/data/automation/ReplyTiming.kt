package com.aesterisks.sentry.data.automation

import java.util.Locale

/**
 * How long to wait for another text before replying. People often split one thought over several
 * messages, but a message that is clearly complete doesn't need the full wait.
 */
object ReplyTiming {
    const val FINISHED_MS = 1_000L
    const val UNSURE_MS = 2_000L

    /** Gemini starts this long after the last text. Quick follow-ups then cost no extra request. */
    const val FINISHED_DRAFT_MS = 300L
    const val UNSURE_DRAFT_MS = 800L

    /** Words that promise more. */
    private val OPEN_ENDINGS = setOf(
        "and", "or", "but", "so", "because", "cause", "that", "the", "to", "if", "then", "like", "with",
        "aur", "ya", "lekin", "par", "magar", "ki", "kyunki", "kyuki", "to", "toh", "phir", "fir", "agar", "matlab",
    )

    /** @param texts unanswered messages of one chat, oldest first. */
    fun looksFinished(texts: List<String>): Boolean {
        // Someone already sending in pieces will probably send another one.
        val text = texts.singleOrNull()?.trim() ?: return false
        val words = text.split(Regex("\\s+"))
        val last = text.lastOrNull() ?: return false
        if (text.endsWith("..") || last in ",:;-…") return false
        if (last in "?!.।") return true
        if (words.last().lowercase(Locale.ROOT) in OPEN_ENDINGS) return false
        return words.size >= 4
    }
}
