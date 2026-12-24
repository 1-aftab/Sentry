package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.AppParser
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.automation.DiscordParser
import com.aesterisks.sentry.data.automation.InstagramParser
import com.aesterisks.sentry.data.automation.MessengerParser
import com.aesterisks.sentry.data.automation.SnapchatParser
import com.aesterisks.sentry.data.automation.TelegramParser
import com.aesterisks.sentry.data.automation.WhatsAppParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppParserTest {
    private fun check(parser: AppParser, title: String?, conversation: String?, flag: Boolean, senders: List<String?>, group: Boolean, name: String) {
        val chat = parser.chat(title, conversation, flag, senders)
        assertEquals("$title / $conversation", group, chat.isGroup)
        assertEquals(name, chat.name)
    }

    @Test fun `apps that worked before are read the same way`() {
        for (parser in listOf(WhatsAppParser, TelegramParser)) {
            check(parser, "Rahul", null, false, listOf("Rahul"), false, "Rahul")
            check(parser, "Class 12 (3 messages): Neha", "Class 12 (3 messages)", true, listOf("Neha"), true, "Class 12")
        }
        assertEquals("Neha", WhatsAppParser.chat("Class 12: Neha", "Class 12", true, listOf(null)).sender)
        check(InstagramParser, "my.name: Rahul", "my.name", false, listOf("Rahul"), false, "Rahul")
        assertTrue(InstagramParser.chat("my.name: Rahul", "my.name", false, listOf("Rahul")).isOwner("My.Name"))
    }

    @Test fun `a chat in the new apps is private only when it clearly is`() {
        for (parser in listOf(MessengerParser, SnapchatParser, DiscordParser)) {
            check(parser, "Rahul", null, false, listOf("Rahul"), false, "Rahul")
            check(parser, "Rahul", "rahul", false, listOf("Rahul", "Rahul"), false, "Rahul")
            check(parser, "Rahul", null, false, listOf(null), false, "Rahul")
            check(parser, null, null, false, listOf("Rahul"), false, "Rahul")
            check(parser, "Goa trip", null, false, listOf("Rahul"), true, "Goa trip")
            check(parser, "Goa trip", "Goa trip", false, listOf("Rahul", "Neha"), true, "Goa trip")
            check(parser, "Rahul", "Goa trip", false, listOf("Rahul"), true, "Goa trip")
            check(parser, "Rahul", null, true, listOf("Rahul"), true, "Rahul")
        }
        check(DiscordParser, "#general (My Server)", null, false, listOf(null), true, "#general (My Server)")
    }

    @Test fun `snapchat lines without a message are not answered`() {
        listOf(
            "sent you a Chat", "Rahul sent a Snap", "is typing…", "Rahul is typing...", "New Snap from Rahul",
            "Tap to view", "added you as a friend", "replied to your story", "sent you 2 new snaps",
        ).forEach { assertTrue(it, SnapchatParser.isNotice(it)) }
        listOf("hey kya haal hai", "did you see the snap I sent you?", "typing master hai tu", "new phone liya kya?", "from Delhi", "I opened the door")
            .forEach { assertFalse(it, SnapchatParser.isNotice(it)) }
    }

    @Test fun `new apps are off until the owner turns them on, and every app warns`() {
        assertEquals(7, ChatApps.all.size)
        assertTrue(ChatApps.all.all { it.risk.isNotBlank() })
        assertTrue(ChatApps.find(ChatApps.DISCORD)!!.risk.contains("Discord forbids"))
        assertEquals(null, ChatApps.find("com.example"))
    }
}
