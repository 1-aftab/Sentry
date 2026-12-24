package com.aesterisks.sentry.data.automation

/** Which chat a notification belongs to. */
class ChatInfo(
    val isGroup: Boolean,
    /** The other person, or the group. */
    val name: String,
    /** Who wrote messages that don't name their sender. */
    val sender: String = name,
    private val ownHandle: String = "",
) {
    fun isOwner(who: String?): Boolean =
        ownHandle.isNotEmpty() && SentryAutoReplyHelper.cleanSenderDisplay(who).equals(ownHandle, ignoreCase = true)
}

/**
 * How one app writes its notifications. Free of Android imports so it can be unit tested. When it is unclear
 * whether a chat is private, it counts as a group, because groups get fewer replies and no private notes.
 */
interface AppParser {
    /** False: a text without a reply button and without a list of messages is a like, a follow or an ad. */
    val textIsAlwaysAMessage: Boolean get() = false

    /** True: the notification itself tells chats apart when the app gives no chat id. */
    val chatIdFromNotification: Boolean get() = true

    /** @param senders who wrote each message, without the owner's own. Null when the app doesn't say. */
    fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>): ChatInfo

    /** True for lines such as "is typing", which contain no message. */
    fun isNotice(text: String): Boolean = false
}

/** "Group: Sender" and "Sender @ Group" titles. */
private fun titledChat(title: String?, conversationTitle: String?, groupFlag: Boolean): ChatInfo {
    val (isGroup, group, sender) = SentryAutoReplyHelper.parseGroupMetadata(title, conversationTitle, groupFlag)
    return ChatInfo(isGroup, (if (isGroup) group else sender).orEmpty(), sender)
}

object WhatsAppParser : AppParser {
    override val textIsAlwaysAMessage get() = true
    override val chatIdFromNotification get() = false
    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>) =
        titledChat(title, conversationTitle, groupFlag)
}

object TelegramParser : AppParser {
    override val chatIdFromNotification get() = false
    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>) =
        titledChat(title, conversationTitle, groupFlag)
}

object InstagramParser : AppParser {
    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>): ChatInfo {
        val chat = SentryAutoReplyHelper.readInstagramChat(title, conversationTitle, groupFlag, senders)
        return ChatInfo(chat.isGroup, chat.name, ownHandle = chat.handle)
    }
}

/** Private only when the title, the conversation and the sender all name the same person. */
private fun strictChat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>): ChatInfo {
    val shown = SentryAutoReplyHelper.cleanSenderDisplay(title)
    val conversation = SentryAutoReplyHelper.cleanSenderDisplay(conversationTitle)
    val people = senders.map(SentryAutoReplyHelper::cleanSenderDisplay).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    val person = people.firstOrNull() ?: shown
    fun other(name: String) = name.isNotEmpty() && !name.equals(person, ignoreCase = true)
    val isGroup = groupFlag || people.size > 1 || other(conversation) || other(shown)
    return if (isGroup) ChatInfo(true, conversation.ifEmpty { shown }, person) else ChatInfo(false, person)
}

object MessengerParser : AppParser {
    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>) =
        strictChat(title, conversationTitle, groupFlag, senders)
}

/** Snapchat often hides the message and only says that there is one. */
object SnapchatParser : AppParser {
    private val NOTICE = Regex(
        listOf(
            """(?:.{1,40} )?(?:just )?sent (?:you )?(?:an? |\d+ )?(?:new )?(?:snap|chat|message|photo|video|sticker|voice note)s?""",
            """(?:.{1,40} )?(?:is|are) typing""",
            """(?:\d+ )?new (?:snap|chat|message)s?(?: from .{1,40})?""",
            """tap to (?:view|open|chat|reply)""",
            """(?:.{1,40} )?(?:added you(?: .{1,40})?|mentioned you(?: in .{1,60})?|replied to your (?:story|snap)|(?:saved|viewed|opened|screenshotted) your .{1,40})""",
        ).joinToString("|", "(?:", ")[.…! ]*"),
        RegexOption.IGNORE_CASE,
    )

    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>) =
        strictChat(title, conversationTitle, groupFlag, senders)

    override fun isNotice(text: String): Boolean = NOTICE.matches(text)
}

/** Server channels look like "#general (Server)". They also send notifications, so they must never count as private. */
object DiscordParser : AppParser {
    override fun chat(title: String?, conversationTitle: String?, groupFlag: Boolean, senders: List<String?>): ChatInfo =
        strictChat(title, conversationTitle, groupFlag || '#' in "$title $conversationTitle", senders)
}
