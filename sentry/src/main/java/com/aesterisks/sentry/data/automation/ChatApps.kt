package com.aesterisks.sentry.data.automation

/**
 * An app Sentry can answer in.
 *
 * @param confirmed false until its notifications were checked on a real phone.
 */
class ChatApp(
    val pkg: String,
    val name: String,
    val parser: AppParser,
    val confirmed: Boolean = true,
    val risk: String = "Automated replies can break this app's rules, and it may restrict your account.",
    /**
     * True when its notifications also show what the owner wrote, which is what
     * "stop drafting when I reply" needs to see. Apps that stay quiet about the owner's own
     * messages can't be watched, so the switch does nothing for them.
     */
    val showsOwnMessages: Boolean = false,
)

object ChatApps {
    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val TELEGRAM = "org.telegram.messenger"
    const val INSTAGRAM = "com.instagram.android"
    const val MESSENGER = "com.facebook.orca"
    const val SNAPCHAT = "com.snapchat.android"
    const val DISCORD = "com.discord"

    val all = listOf(
        ChatApp(WHATSAPP, "WhatsApp", WhatsAppParser),
        ChatApp(WHATSAPP_BUSINESS, "WhatsApp Business", WhatsAppParser),
        ChatApp(TELEGRAM, "Telegram", TelegramParser),
        ChatApp(INSTAGRAM, "Instagram", InstagramParser, showsOwnMessages = true),
        ChatApp(MESSENGER, "Messenger", MessengerParser, confirmed = false, showsOwnMessages = true),
        ChatApp(SNAPCHAT, "Snapchat", SnapchatParser, confirmed = false),
        ChatApp(
            DISCORD, "Discord", DiscordParser, confirmed = false,
            risk = "Discord forbids automated replies from a personal account and can close the account for it.",
        ),
    )

    fun find(pkg: String): ChatApp? = all.firstOrNull { it.pkg == pkg }

    /** True when the owner's own messages can be seen in this app's notifications. */
    fun showsOwnMessages(pkg: String): Boolean = find(pkg)?.showsOwnMessages == true

    /** The apps where "stop drafting when I reply" cannot work, by name. */
    fun cannotSeeOwnMessages(): List<String> = all.filterNot { it.showsOwnMessages }.map { it.name }
}
