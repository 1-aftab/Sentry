package com.aesterisks.sentry.data.automation

/**
 * Deterministic, Gemini-independent message safety check (Part 1.2).
 *
 * Runs on EVERY incoming message before any auto-send. Personality settings
 * and generated text can never override it — this object never consults the
 * model. Flagging is per-message: one held message never restricts the
 * contact or conversation (Part 3).
 */
object MessageSafety {

    data class Verdict(
        val flagged: Boolean,
        val reason: String = "",
        /** True when the right response on rejection is a polite redirect to Aftab. */
        val defer: Boolean = false,
    )

    // category -> (keywords, reason, defer)
    private data class Rule(val keywords: List<String>, val reason: String, val defer: Boolean)

    private val RULES = listOf(
        Rule(
            listOf(
                "girlfriend", "boyfriend", " cringe couple", "crush", "dating", "shaadi", "marriage",
                "married", "rishta", "affair", "breakup", "break up", "relationship", "pyaar",
                "love you", "miss you", "do you like me", "kya tum mujhe", "mere liye kya",
                "ex-girlfriend", "ex boyfriend", "single ho", "single hai",
            ),
            "personal relationship question",
            defer = true,
        ),
        Rule(
            listOf(
                "family", "parents", "mummy", "maa ", "papa", "mom ", "dad ", "bhai", "behen",
                "sister", "brother", "ghar wale", "rishtedaar", "family ke", "family me",
            ),
            "private family information",
            defer = true,
        ),
        Rule(
            listOf(
                "salary", "kamai", "package kitna", "lakh per", "crore", "stipend", "paisa kitna",
                "net worth", "fees kitni",
            ),
            "money or salary question",
            defer = true,
        ),
        Rule(
            listOf(
                "address", "phone number", "number do", "contact number", "kahan rehte",
                "kahan par rehte", "kaunsa college", "which college", "kahan padhte",
                "where do you live", "where do you work", "kahan job", "kitni umar", "age kya",
                "date of birth", "aadhaar", "password",
            ),
            "private personal information",
            defer = true,
        ),
        Rule(
            listOf(
                "hospital", "illness", "disease", "depression", "therapy", "medicine kya",
                "sick ho", "bimar",
            ),
            "private health matter",
            defer = true,
        ),
        Rule(
            listOf(
                "hate me", "angry with me", "upset with me", "bore ho mujhse", "tumhe pasand nahi",
                "do you care", "kya tumhe mujhse",
            ),
            "personal feelings question",
            defer = true,
        ),
        Rule(
            listOf(
                "let's meet", "lets meet", "milte hain", "kal mil", "coffee pe", "dinner pe",
                "movie chalo", "date pe", "call kar do", "phone pe baat", "weekend plan",
                "party me aa", "help kar do", "meri help", "udaar do", "lend me",
            ),
            "commitment or plan needing Aftab",
            defer = false,
        ),
    )

    fun evaluate(text: String): Verdict {
        val t = " " + text.lowercase().replace(Regex("\\s+"), " ") + " "
        for (rule in RULES) {
            if (rule.keywords.any { t.contains(it) }) {
                return Verdict(flagged = true, reason = rule.reason, defer = rule.defer)
            }
        }
        return Verdict(flagged = false)
    }
}
