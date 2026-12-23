package com.aesterisks.sentry.data.automation

import java.util.Locale

/**
 * Text rules for auto-reply: names, groups, exclusions, system notices and sensitive content.
 * Free of Android imports so it can be unit tested.
 */
object SentryAutoReplyHelper {

    const val WHATSAPP_PACKAGE = "com.whatsapp"
    const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    const val INSTAGRAM_PACKAGE = "com.instagram.android"
    const val DEFAULT_FALLBACK_TEMPLATE = "Abhi busy hoon, thodi der mein baat karta hoon."

    private val BIDI_REGEX = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val TRAILING_COUNT_REGEX = Regex("\\s*\\(\\d+\\s+(?:new\\s+)?messages?\\)\\s*$", RegexOption.IGNORE_CASE)
    private val AGGREGATE_SUMMARY_REGEX = Regex("^\\d+\\s+(?:new\\s+)?messages?(?:\\s+from\\s+\\d+\\s+chats?)?$", RegexOption.IGNORE_CASE)

    /**
     * Status lines that apps show where a message would be. They must match the whole text,
     * because people really do send "You coming?" and "Calling you later".
     */
    private val SYSTEM_TEXT = Regex(
        listOf(
            """you: .*""",
            """(?:you )?reacted .+ to:? .+""",
            """checking for new messages""",
            """whatsapp web is currently active""",
            """(?:backup in progress|finished backup|restoring \w+|uploading \w+|downloading \w+)""",
            """(?:\d+ )?(?:ongoing|incoming|missed) (?:group )?(?:voice |video )?calls?""",
            """(?:ringing|calling)""",
            """waiting for this message(?:[.] this may take a while)?""",
            """(?:this message was deleted|you deleted this message)""",
        ).joinToString("|", "(?:", ")[.…]*"),
        RegexOption.IGNORE_CASE,
    )

    private val SENSITIVE_KEYWORDS = listOf(
        "otp", "one time password", "verification code", "verify code", "cvv",
        "atm pin", "upi pin", "mpin", "password", "passcode",
        "bank account", "netbanking", "aadhaar", "aadhar", "pan card",
        "send money", "paise bhej", "paise transfer", "pay me", "upi id",
        "gpay", "phonepe", "paytm", "neft", "imps", "ifsc",
        "emergency", "hospital", "accident", "police", "urgent help", "bachao"
    )

    private val CURRENCY_ASK_REGEX = Regex(
        "(?:₹|rs\\.?|inr|rupees?)\\s*\\d+|\\d+\\s*(?:rupees?|rs\\.?|inr)",
        RegexOption.IGNORE_CASE
    )

    fun isWhatsApp(packageName: String): Boolean =
        packageName == WHATSAPP_PACKAGE || packageName == WHATSAPP_BUSINESS_PACKAGE

    fun isInstagram(packageName: String): Boolean = packageName == INSTAGRAM_PACKAGE

    /** Name shown in Stats and the daily report. */
    fun appName(packageName: String): String = when (packageName) {
        WHATSAPP_PACKAGE -> "WhatsApp"
        WHATSAPP_BUSINESS_PACKAGE -> "WhatsApp Business"
        "org.telegram.messenger" -> "Telegram"
        INSTAGRAM_PACKAGE -> "Instagram"
        else -> packageName.substringAfterLast('.')
    }

    fun sanitizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return BIDI_REGEX.replace(raw, "").replace(Regex("\\s+"), " ").trim()
    }

    fun cleanSenderDisplay(rawTitle: String?): String {
        val cleaned = sanitizeText(rawTitle)
        return TRAILING_COUNT_REGEX.replace(cleaned, "").trim()
    }

    fun normalizeSenderKey(sender: String?): String {
        return cleanSenderDisplay(sender)
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s+]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** Parses a newline- or comma-separated list of people into trimmed, non-blank, case-insensitively deduplicated entries. */
    fun parseContacts(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (part in raw.split('\n', ',')) {
            val cleaned = sanitizeText(part)
            if (cleaned.isBlank()) continue
            val key = normalizeSenderKey(cleaned).ifBlank { cleaned.lowercase(Locale.ROOT) }
            if (seen.add(key)) {
                result.add(cleaned)
            }
        }
        return result
    }

    /**
     * True when one of [names] is on the list. Names must match in full, so "Rahul" does not
     * match "Rahul Sharma". Phone numbers match with or without the country code.
     */
    fun isListed(list: List<String>, vararg names: String?): Boolean = names.any { name ->
        val cleaned = cleanSenderDisplay(name)
        cleaned.isNotEmpty() && list.any { sameContact(it, cleaned) }
    }

    private fun sameContact(entry: String, name: String): Boolean {
        val a = cleanSenderDisplay(entry)
        val keyA = normalizeSenderKey(a)
        val keyB = normalizeSenderKey(name)
        // Emoji-only names have no key, so compare them as they are.
        if (if (keyA.isEmpty() || keyB.isEmpty()) a == name else keyA == keyB) return true
        if (a.any(Char::isLetter) || name.any(Char::isLetter)) return false
        val digitsA = a.filter(Char::isDigit)
        val digitsB = name.filter(Char::isDigit)
        return if (digitsA.length >= 10 && digitsB.length >= 10) {
            digitsA.takeLast(10) == digitsB.takeLast(10)
        } else {
            digitsA.length >= 7 && digitsA == digitsB
        }
    }

    /**
     * Extracts whether a WhatsApp notification represents a group chat and returns
     * `(isGroup, groupName, individualSender)` when encoded as `"Sender @ Group"` or `"Group: Sender"`.
     */
    fun parseGroupMetadata(
        rawTitle: String?,
        conversationTitle: String?,
        isGroupConversationExtra: Boolean = false
    ): Triple<Boolean, String?, String> {
        val cleanTitle = cleanSenderDisplay(rawTitle)
        val cleanConv = cleanSenderDisplay(conversationTitle)

        if (cleanConv.isNotBlank() && !cleanConv.equals(cleanTitle, ignoreCase = true)) {
            if (cleanTitle.contains(" @ ")) {
                val senderPart = cleanTitle.substringBefore(" @ ").trim()
                val groupPart = cleanTitle.substringAfter(" @ ").trim().ifBlank { cleanConv }
                return Triple(true, groupPart, senderPart.ifBlank { cleanTitle })
            }
            // Groups can arrive as "Group (3 messages): Sender".
            val sender = if (cleanTitle.startsWith(cleanConv)) {
                cleanTitle.removePrefix(cleanConv).replace(Regex("^\\s*(?:\\([^)]*\\))?\\s*:\\s*"), "").ifBlank { cleanTitle }
            } else {
                cleanTitle
            }
            return Triple(true, cleanConv, sender)
        }

        if (cleanTitle.contains(" @ ")) {
            val senderPart = cleanTitle.substringBefore(" @ ").trim()
            val groupPart = cleanTitle.substringAfter(" @ ").trim()
            if (senderPart.isNotBlank() && groupPart.isNotBlank()) {
                return Triple(true, groupPart, senderPart)
            }
        }

        if (cleanTitle.contains(": ") && !Regex("\\d+:\\d+").containsMatchIn(cleanTitle)) {
            val groupPart = cleanTitle.substringBefore(": ").trim()
            val senderPart = cleanTitle.substringAfter(": ").trim()
            if (groupPart.isNotBlank() && senderPart.isNotBlank()) {
                return Triple(true, groupPart, senderPart)
            }
        }

        if (isGroupConversationExtra) {
            return Triple(true, cleanConv.ifBlank { cleanTitle }, cleanTitle)
        }

        return Triple(false, null, cleanTitle)
    }

    /** [handle] is the conversation title when it names neither the other person nor a known group. */
    data class InstagramChat(val isGroup: Boolean, val name: String, val handle: String = "") {
        fun isOwner(sender: String?): Boolean =
            handle.isNotEmpty() && cleanSenderDisplay(sender).equals(handle, ignoreCase = true)
    }

    /**
     * Instagram puts the owner's own username in the conversation title of a private chat, so the
     * title reads "my.username: Rahul". Only the group flag or a second person makes it a group.
     *
     * @param senders who wrote each message, without the owner's messages.
     */
    fun readInstagramChat(
        rawTitle: String?, conversationTitle: String?, isGroupFlag: Boolean, senders: List<String?>,
    ): InstagramChat {
        val title = cleanSenderDisplay(rawTitle)
        val conversation = cleanSenderDisplay(conversationTitle)
        val people = senders.map(::cleanSenderDisplay).filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }
        val others = people.filterNot { it.equals(conversation, ignoreCase = true) }

        if (isGroupFlag || others.size > 1) return InstagramChat(true, conversation.ifEmpty { title })
        val name = others.firstOrNull()
            ?: people.firstOrNull()
            ?: title.removePrefix("$conversation: ").substringAfter(": ").trim().ifEmpty { title }
        return InstagramChat(false, name, conversation.takeIf { !it.equals(name, ignoreCase = true) }.orEmpty())
    }

    /** True for app status lines and "3 new messages" summaries, which nobody actually sent. */
    fun isSystemNotice(sender: String?, text: String?): Boolean {
        val cleanText = sanitizeText(text)
        val name = cleanSenderDisplay(sender).lowercase(Locale.ROOT)
        return cleanText.isEmpty() || name.isEmpty() || name in SYSTEM_SENDERS ||
            AGGREGATE_SUMMARY_REGEX.matches(cleanText) || SYSTEM_TEXT.matches(cleanText)
    }

    private val SYSTEM_SENDERS = setOf("whatsapp", "whatsapp business", "telegram", "instagram", "you")

    fun isSensitiveOrRiskyMessage(text: String?): Boolean {
        val clean = sanitizeText(text)
        if (clean.isBlank()) return false
        val lower = clean.lowercase(Locale.ROOT)
        if (SENSITIVE_KEYWORDS.any { keyword ->
                val escaped = Regex.escape(keyword)
                Regex("(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(lower)
            }
        ) {
            return true
        }
        return CURRENCY_ASK_REGEX.containsMatchIn(lower)
    }

    /** True inside the quiet window, which may run past midnight. */
    fun inQuietHours(hour: Int, start: Int, end: Int): Boolean =
        if (start <= end) hour in start until end else hour >= start || hour < end

    fun generateContextualFallbackDraft(
        incomingText: String,
        defaultTemplate: String = DEFAULT_FALLBACK_TEMPLATE
    ): String {
        val clean = sanitizeText(incomingText).lowercase(Locale.ROOT)
        val baseTemplate = sanitizeText(defaultTemplate).ifBlank { DEFAULT_FALLBACK_TEMPLATE }

        return when {
            clean.contains("good morning") || clean == "gm" || clean.startsWith("gm ") ->
                "Good morning! Abhi thoda busy hoon, thodi der mein baat karta hoon."
            clean.contains("good night") || clean == "gn" || clean.startsWith("gn ") ->
                "Good night! Kal baat karte hain."
            clean.contains("thank") || clean.contains("shukriya") || clean.contains("dhanyavad") || clean == "thx" ->
                "You're welcome! 😊"
            clean.contains("kaise ho") || clean.contains("kya haal") || clean.contains("how are you") ->
                "Sab badhiya hai! Abhi thoda busy hoon, thodi der mein baat karte hain."
            clean.contains("kahan") || clean.contains("where are you") || clean.contains("kab aa") ||
                clean.contains("free ho") || clean.contains("call karu") ->
                "Abhi thoda kaam mein hoon, free hote hi aapko call ya message karta hoon."
            clean == "hi" || clean == "hello" || clean == "hey" || clean == "hii" ||
                clean == "hlo" || clean.contains("namaste") || clean.contains("assalam") ->
                "Hi! Abhi thoda busy hoon, thodi der mein reply karta hoon."
            else -> baseTemplate
        }
    }
}
