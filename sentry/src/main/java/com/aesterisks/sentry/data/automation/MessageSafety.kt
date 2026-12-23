package com.aesterisks.sentry.data.automation

/**
 * Finds real personal questions to the owner before any AI is involved, so personality settings
 * and generated text can never override it.
 *
 * A topic word alone ("bhai", "family", "shaadi") is everyday talk and is not flagged. It has to
 * be about the owner ("tumhare papa", "your salary") and be a question or a request.
 */
object MessageSafety {

    private const val OWNER =
        "(?:tumhar[aei]|tumar[aei]|ter[aei]|aapk[aei]|apk[aei]|your|ur|aftab(?: ?s| k[aei])?)"
    private const val ASKS =
        "(?:kya|kia|kaun|kon|kaunsa|konsa|kaise|kaisa|kaisi|kitn[aei]|kahan|kaha|kidhar|kab|kyu|kyun|" +
            "what|whats|who|whos|where|when|how|why|which|is|are|does|do|did|batao|bata|bta|btao|bolo|bhejo|bhej|send|tell|dedo|share)"

    /** A topic close to an owner word, in a question or request. */
    private class Topic(topic: String, val reason: String) {
        private val near =
            Regex("\\b$OWNER (?:\\w+ ){0,2}(?:$topic)\\b|\\b(?:$topic) (?:\\w+ ){0,2}$OWNER\\b")
        fun matches(text: String) = near.containsMatchIn(text)
    }

    private class Phrase(pattern: String, val reason: String) {
        private val regex = Regex("\\b(?:$pattern)\\b")
        fun matches(text: String) = regex.containsMatchIn(text)
    }

    private const val LOVE = "Relationship question"
    private const val FAMILY = "Family question"
    private const val MONEY = "Money question"
    private const val PRIVATE = "Private details"
    private const val HEALTH = "Health question"
    private const val FEELINGS = "Feelings question"

    private val TOPICS = listOf(
        Topic(
            "girlfriend|gf|boyfriend|bf|wife|husband|biwi|pati|crush|ex|rishta|shaadi|shadi|marriage|" +
                "relationship|relationship status|love life|breakup|affair",
            LOVE,
        ),
        Topic("salary|kamai|income|stipend|package kitna|ctc|net worth|bank balance|savings", MONEY),
        Topic(
            "address|ghar kahan|ghar kaha|phone number|mobile number|contact number|" +
                "email|dob|date of birth|umar|umr|age",
            PRIVATE,
        ),
        Topic("tabiyat|tabyat|health|bimari|illness|disease|depression|therapy|blood group", HEALTH),
    )

    // "Bhai tera kya plan hai?" only addresses a friend, so family words must directly follow
    // the owner word: "tera bhai", "tumhare papa", "teri badi behen".
    private val FAMILY_WORD = Regex(
        "\\b$OWNER (?:bad[aei] |chot[aei] |elder |younger |big |little )?" +
            "(?:papa|dad|father|abbu|pitaji|mummy|mom|mother|maa|ammi|parents|family|sister|behen|behan|" +
            "didi|brother|bhai|ghar wale|gharwale|ghar walo)\\b",
    )
    private val NUMBER = Regex("\\b(?:$OWNER|apn[aei]) (?:address|number|whatsapp number|insta id)\\b")

    private val PHRASES = listOf(
        Phrase(
            "are you (?:single|married|engaged|dating|committed|in a relationship)|" +
                "(?:single|married|engaged|committed) ho(?! ga)|kya (?:tum|tu|aap) (?:single|married|engaged|committed)|" +
                "do you have a (?:girlfriend|boyfriend|gf|bf|wife|husband|crush)|" +
                "(?:shaadi|shadi) kab (?:kar|karoge|karega|karogi)|" +
                "do (?:you|u) (?:love|like|miss) me|(?:mujhse|mujse) (?:pyaar|pyar)|" +
                "i love (?:you|u)(?! (?:bro|bhai|yaar|yar|dude|man|guys)\\b)",
            LOVE,
        ),
        Phrase(
            "kitna (?:kamate|kamata|kama)|how much (?:do|are) (?:you|u) (?:earn|earning|make|making|paid)|" +
                "lend me|(?:udhaar|udaar) (?:do|de|dena|doge|dede|chahiye)|udhar (?:doge|dede|chahiye)",
            MONEY,
        ),
        Phrase(
            "kaha(?:n)? (?:par |pe )?rehte ho|kaha(?:n)? (?:par |pe )?rehta hai tu|kaha(?:n)? padhte ho|" +
                "where do (?:you|u) (?:live|work|study)|which (?:college|school|company) (?:are|do) (?:you|u)|" +
                "(?:kaunse|konse|kis) (?:college|school|company) (?:me|mein) (?:ho|padhte|kaam)|" +
                "how old are (?:you|u)|kitne saal ke ho",
            PRIVATE,
        ),
        Phrase("are (?:you|u) (?:sick|ill|depressed)|(?:bimar|beemar) ho(?! ga)", HEALTH),
        Phrase(
            "are (?:you|u) (?:angry|upset|mad) (?:with|at) me|do (?:you|u) (?:hate me|care about me)|" +
                "(?:mujhse|mujse) (?:gussa|naraz|naraaz)|(?:gussa|naraz|naraaz) ho mujhse",
            FEELINGS,
        ),
    )

    /** The reason this message was flagged, or null when the AI may answer it. */
    fun flagReason(message: String): String? {
        val lower = message.lowercase()
        val text = lower.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val asks = '?' in lower || Regex("\\b$ASKS\\b").containsMatchIn(text)
        return PHRASES.firstOrNull { it.matches(text) }?.reason ?: when {
            !asks -> null
            FAMILY_WORD.containsMatchIn(text) -> FAMILY
            NUMBER.containsMatchIn(text) -> PRIVATE
            else -> TOPICS.firstOrNull { it.matches(text) }?.reason
        }
    }
}
