package com.aesterisks.sentry.data.automation

/**
 * The checks that run on the phone, without AI. They are narrow on purpose: talking about money, police
 * or passwords is normal, sending an actual code or account number is not.
 *
 * Free of Android imports so it can be unit tested.
 */
object PrivateContent {

    /** Between 4 and 8 digits, also written as "123 456" or "G-123456". */
    private const val CODE = """(?<![\d.,])(?:[A-Za-z]{1,2}-)?\d(?:[ -]?\d){3,7}(?![\d.,]*\d)"""
    private const val PASSWORD = """\b(?:password|passwd|pwd|passcode|wi-?fi pass)\b"""

    private val ONE_TIME_CODE = listOf(
        """\b(?:otp|one[- ]time (?:password|passcode|code|pin)|cvv|cvc|mpin|(?:upi|atm|card) pin)\b|ओटीपी""",
        """(?<!pin )(?<!zip )(?<!postal )(?<!promo )(?<!coupon )(?<!error )(?<!course )\bcode\b""" +
            """(?:\s*(?:is|hai|ye|yeh|no|number|for [\w ]{2,20} is|:|=|-|#))*\s*$CODE""",
        """(?<![\d.,])\d(?:[ -]?\d){3,7} (?:is|hai) (?:your|my|the|aapka|tera|mera)\b.{0,30}\b(?:code|pin|passcode)\b""",
        """\bpin\b(?! ?code)\s*(?:(?:is|hai|:|=|-)\s*)+$CODE""",
        """\b(?:use|enter|type) $CODE.{0,30}\b(?:verify|verification|log ?in|sign ?in|confirm)""",
        """^\W{0,3}(?:[A-Za-z]{1,2}-)?\d{3}[ -]?\d{3}\W{0,3}$""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private val PASSWORD_GIVEN = Regex("""$PASSWORD\s*(?:is\b|:|=)\s*(\S{4,})""", RegexOption.IGNORE_CASE)
    private val PASSWORD_WITH_DIGITS = Regex("""$PASSWORD(?:\s+(?:is|hai|ye|yeh|mera))*\s+(?=\S*\d)\S{4,}""", RegexOption.IGNORE_CASE)
    /** "My password is wrong" gives nothing away. */
    private val NOT_A_PASSWORD = setOf(
        "wrong", "incorrect", "correct", "right", "same", "changed", "expired", "required", "needed", "weak",
        "strong", "missing", "what", "still", "saved", "important", "there", "reset", "very", "getting",
        "invalid", "different", "secret", "private", "never", "always", "with", "nahi", "galat", "sahi",
    )

    private val CARD_LENGTH = Regex("""(?<!\d)\d(?:[ -]?\d){12,18}(?!\d)""")
    private val BANK = listOf(
        Regex("""\b(?:account|acct|a/c|khata)\b.{0,30}?(?<!\d)\d(?:[ -]?\d){8,17}(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""\bcard\b.{0,25}?(?<!\d)\d(?:[ -]?\d){11,18}(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""\baa?dhaa?r\b.{0,25}?(?<!\d)\d{4}[ -]?\d{4}[ -]?\d{4}(?!\d)""", RegexOption.IGNORE_CASE),
        // IFSC code, PAN and IBAN.
        Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b"""),
        Regex("""\b[A-Z]{3}[PCHFATBLJG][A-Z]\d{4}[A-Z]\b"""),
        Regex("""\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){3,7}\b"""),
        // UPI ID
        Regex(
            """\b[\w.-]{2,}@(?:ok(?:axis|icici|sbi|hdfcbank)|ybl|ibl|axl|upi|paytm|apl|pt(?:yes|sbi|hdfc|axis)|sbi|icici|hdfcbank|axisbank|kotak|yescred|fam|jupiteraxis|freecharge|wa(?:axis|hdfcbank|icici|sbi))\b(?!\.)""",
            RegexOption.IGNORE_CASE,
        ),
    )

    /** True for one-time codes, passwords, and card or bank details. These never leave the phone. */
    fun isSecret(message: String?): Boolean {
        val text = SentryAutoReplyHelper.sanitizeText(message)
        if (text.isEmpty()) return false
        if (ONE_TIME_CODE.any { it.containsMatchIn(text) } || BANK.any { it.containsMatchIn(text) }) return true
        if (PASSWORD_WITH_DIGITS.containsMatchIn(text)) return true
        val given = PASSWORD_GIVEN.find(text)?.groupValues?.get(1)?.lowercase()?.trim { !it.isLetterOrDigit() }
        if (given != null && given.length >= 4 && given !in NOT_A_PASSWORD) return true
        return CARD_LENGTH.findAll(text).any { isCardNumber(it.value.filter(Char::isDigit)) }
    }

    /** The checksum every real card number has. */
    private fun isCardNumber(digits: String): Boolean = digits.reversed().mapIndexed { i, c ->
        val n = c - '0'
        if (i % 2 == 0) n else if (n > 4) n * 2 - 9 else n * 2
    }.sum() % 10 == 0

    // ---------------------------------------------------------------- replies

    private const val NOT = """(?<!nahi )(?<!nhi )(?<!won't )(?<!can't )(?<!not )"""
    private val PROMISE = Regex(
        """\bi promise\b|\bpromise (?:karta|karti|hai)\b|\bvaada (?:karta|karti|hai|raha)\b|\bpakka (?:aa|kar|bhej|de|la)\w*""",
        RegexOption.IGNORE_CASE,
    )
    private val MONEY = Regex(
        """\b(?:i'?ll|i will|i can|let me) (?:pay|transfer|lend|send (?:you )?(?:the |some )?(?:money|cash|payment|rs|₹|\d))|""" +
            """\b(?:paise|paisa|rupaye|rupees|money|payment|udhaa?r)\b.{0,20}$NOT\b(?:bhej|transfer|de|kar) ?(?:dunga|dungi|deta hoon|deti hoon|raha hoon|rahi hoon|diya|diye)\b|""" +
            """\bpay kar (?:dunga|dungi|deta|deti|diya)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MEETING = Regex(
        """\b(?:i'?ll|i will) (?:be there|come (?:at|by|over|to)|meet you|join you|see you (?:at|on))\b|""" +
            """$NOT\b(?:aa ?jaunga|aa ?jaungi|aaunga|aaungi|pahunch jaunga|pahunch jaungi)\b|""" +
            """\bsee you at \d|\b(?:milte hain|milenge)\b.{0,20}\d|\d ?(?:baje|am|pm)\b.{0,15}\b(?:milte hain|milenge|done|pakka)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Why a written reply must not be sent, or null. The AI is told all of this too, but it can be wrong. */
    fun problemWithReply(reply: String): String? = when {
        isSecret(reply) -> "The AI's reply contained a code or account detail"
        MONEY.containsMatchIn(reply) -> "The AI's reply promised money"
        MEETING.containsMatchIn(reply) -> "The AI's reply confirmed a meeting"
        PROMISE.containsMatchIn(reply) -> "The AI's reply made a promise"
        else -> null
    }

    // ---------------------------------------------------------------- emergencies without AI

    private val URGENT = Regex(
        """\b(?:emergency|bachao|ambulance|heart attack|suicide|accident (?:ho ?ga?ya|hua|hogya)|(?:had|met with) an accident|""" +
            """(?:in|at) (?:the )?hospital|hospital (?:me|mein|le|jao|aao|aa jao)|help me|jaldi (?:call|phone|aao|aa)|""" +
            """call me (?:urgently|asap|now|immediately|right now)|(?<!not )(?<!nothing )urgent(?:ly)?(?! nahi)|asap|""" +
            """madad (?:karo|chahiye)|be ?hosh|unconscious|(?:tabiyat|tabiyet|halat|haalat) (?:bahut |bohot |zyada )?kharab)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Only used when no AI can judge a message, such as during quiet hours or without internet, to choose
     * a loud notification over a quiet one. It never decides whether a message is answered while AI works.
     */
    fun looksUrgent(message: String): Boolean = URGENT.containsMatchIn(message)
}
