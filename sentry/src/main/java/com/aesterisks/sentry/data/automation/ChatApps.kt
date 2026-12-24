package com.aesterisks.sentry.data.automation

/** An app Sentry can answer in. */
data class ChatApp(val pkg: String, val name: String)

object ChatApps {
    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val TELEGRAM = "org.telegram.messenger"
    const val INSTAGRAM = "com.instagram.android"

    val all = listOf(
        ChatApp(WHATSAPP, "WhatsApp"),
        ChatApp(WHATSAPP_BUSINESS, "WhatsApp Business"),
        ChatApp(TELEGRAM, "Telegram"),
        ChatApp(INSTAGRAM, "Instagram"),
    )

    fun find(pkg: String): ChatApp? = all.firstOrNull { it.pkg == pkg }
}
