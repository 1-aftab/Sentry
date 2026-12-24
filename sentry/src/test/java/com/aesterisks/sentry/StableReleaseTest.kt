package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.automation.ReplyTiming
import com.aesterisks.sentry.data.chat.ChatMessage
import com.aesterisks.sentry.data.chat.ChatRecords
import com.aesterisks.sentry.data.chat.ChatStore
import com.aesterisks.sentry.data.chat.Conversation
import com.aesterisks.sentry.data.chat.GeminiChatManager
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StableReleaseTest {
    @Test fun `complete messages are answered sooner`() {
        listOf("You coming tonight?", "ok.", "kal college jaana hai kya", "Bhai kya kar raha hai").forEach {
            assertTrue(it, ReplyTiming.looksFinished(listOf(it)))
        }
        listOf("hey", "bhai sun", "wait...", "I was thinking that", "kal aa raha hoon lekin", "one thing,", "").forEach {
            assertFalse(it, ReplyTiming.looksFinished(listOf(it)))
        }
        assertFalse(ReplyTiming.looksFinished(listOf("hey", "You coming tonight?")))
        assertFalse(ReplyTiming.looksFinished(emptyList()))
    }

    @Test fun `records are only used for questions about them`() {
        listOf(
            "Summarise today’s replies", "Who messaged me today?", "aaj kisne message kiya?",
            "how many messages were skipped", "What was the last reply you sent?",
        ).forEach { assertTrue(it, ChatRecords.isAbout(it)) }
        listOf("Draft a polite reply", "Write a busy message", "What is the weather today?", "Explain recursion")
            .forEach { assertFalse(it, ChatRecords.isAbout(it)) }
    }

    @Test fun `model names can be pasted in any form`() {
        assertEquals("gemini-3.5-flash", GeminiModels.clean(" models/gemini-3.5-flash \n"))
        assertEquals("gemini-9_x", GeminiModels.clean("gemini-9_x/?"))
        assertEquals("", GeminiModels.clean("  "))
    }

    @Test fun `an answer never contains the model's reasoning`() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"hmm","thought":true},{"text":"Hi"},{"text":" there"}]}}]}"""
        assertEquals("Hi there", GeminiApi.readText(body))
        assertNull(GeminiApi.readText("""{"candidates":[{"finishReason":"STOP"}]}"""))
        assertNull(GeminiApi.readText("not json"))
    }

    @Test fun `saved chats read back the same`() {
        val chats = listOf(
            Conversation("a", "Ek \"quoted\" title", true, 20, listOf(ChatMessage("user", "hi\nthere 🔥", 1), ChatMessage("model", "yo", 2))),
            Conversation("b", "Empty", false, 10, emptyList()),
        )
        assertEquals(chats, ChatStore.parse(ChatStore.serialize(chats)))
    }

    @Test fun `titles come from the first words`() {
        assertEquals("Write a busy message", GeminiChatManager.titleFor("write a busy message!"))
        assertEquals("One two three four five six", GeminiChatManager.titleFor("one two three four five six seven"))
        assertEquals("???", GeminiChatManager.titleFor("???"))
    }

    @Test fun `back returns to the screen before`() {
        SentryNav.open(SubScreen.None)
        SentryNav.open(SubScreen.SettingsHub)
        SentryNav.open(SubScreen.DataBackup)
        SentryNav.back()
        assertEquals(SubScreen.SettingsHub, SentryNav.current.value)
        SentryNav.back()
        assertEquals(SubScreen.None, SentryNav.current.value)
        // Screens beside the Replies list replace each other.
        SentryNav.open(SubScreen.People)
        SentryNav.open(SubScreen.Apps)
        SentryNav.open(SubScreen.AppPage("com.whatsapp"))
        SentryNav.back()
        assertEquals(SubScreen.Apps, SentryNav.current.value)
        SentryNav.back()
        assertEquals(SubScreen.None, SentryNav.current.value)
        SentryNav.back()
        assertEquals(SubScreen.None, SentryNav.current.value)
    }

    @Test fun `the live feed updates a message in place`() {
        LiveFeed.clear()
        LiveFeed.put(LiveFeed.Item("1", "Amit", "WhatsApp", LiveFeed.Stage.RECEIVED, 100))
        LiveFeed.put(LiveFeed.Item("2", "Neha", "WhatsApp", LiveFeed.Stage.RECEIVED, 200))
        LiveFeed.put(LiveFeed.Item("1", "Amit", "WhatsApp", LiveFeed.Stage.SENT, 100, 2_000))
        assertEquals(listOf("2", "1"), LiveFeed.items.value.map { it.id })
        assertEquals(LiveFeed.Stage.SENT, LiveFeed.items.value.last().stage)
        assertEquals(mapOf("WhatsApp" to 5L), LiveFeed.lastSeen("""{"WhatsApp":5}"""))
        assertTrue(LiveFeed.lastSeen("broken").isEmpty())
        LiveFeed.clear()
    }
}
