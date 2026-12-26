package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.AskMe
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.automation.PrivateContent
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Promises, plans, the "ask me" flow and the switch that cancels a draft. */
class RepliesTest {

    // ------------------------------------------------------------ promises and plans

    @Test
    fun `promises and plans are caught`() {
        listOf(
            "yes I'll come tomorrow",
            "sure, see you tomorrow",
            "haan kal 5 baje aa raha hoon",
            "ok done, 6 pm works",
            "haan bhej dunga paise",
            "ok I'll send it tonight",
            "pakka, kal milte hain",
            "I'll be there at 7",
            "aa jaunga 8 baje",
            "see you tonight",
            "done, 6:30 pm",
        ).forEach { assertTrue(it, PrivateContent.problemWithReply(it) != null) }
    }

    @Test
    fun `a plan the owner has to confirm is a meeting`() {
        listOf("yes I'll come tomorrow", "sure, see you tomorrow", "haan kal 5 baje aa raha hoon", "pakka, kal milte hain")
            .forEach { assertEquals(it, PrivateContent.Risk.MEETING, PrivateContent.riskOf(it)) }
        assertEquals(PrivateContent.Risk.MONEY, PrivateContent.riskOf("haan bhej dunga paise"))
        assertEquals(PrivateContent.Risk.PROMISE, PrivateContent.riskOf("ok I'll send it tonight"))
    }

    @Test
    fun `harmless lines still pass`() {
        listOf(
            "see you in the game lol",
            "see you",
            "haha ok",
            "bhai kya kar raha hai",
            "nice pic",
            "good night",
            "I'll call you",
            "kal college jaana hai kya",
            "nahi aa raha hoon",
            "paise ka koi scene nahi",
        ).forEach { assertNull(it, PrivateContent.problemWithReply(it)) }
    }

    @Test
    fun `a code is never sent, not even inside a promise`() {
        val reply = "I'll send it tonight, my otp is 482913"
        assertEquals(PrivateContent.Risk.SECRET, PrivateContent.riskOf(reply))
        assertEquals(PrivateContent.SAID_SECRET, PrivateContent.problemWithReply(reply))
    }

    @Test
    fun `the reason behind a blocked reply can be routed`() {
        assertEquals(PrivateContent.Risk.MEETING, PrivateContent.riskOfProblem(PrivateContent.SAID_MEETING))
        assertEquals(PrivateContent.Risk.MONEY, PrivateContent.riskOfProblem(PrivateContent.SAID_MONEY))
        assertEquals(PrivateContent.Risk.PROMISE, PrivateContent.riskOfProblem(PrivateContent.SAID_PROMISE))
        assertEquals(PrivateContent.Risk.SECRET, PrivateContent.riskOfProblem(PrivateContent.SAID_SECRET))
        assertNull(PrivateContent.riskOfProblem("No AI could answer"))
        assertNull(PrivateContent.riskOfProblem(""))
    }

    @Test
    fun `without an AI a plan still goes to the owner`() {
        listOf("kal milte hain?", "are you coming tonight?", "let's meet at 6", "free ho aaj?")
            .forEach { assertTrue(it, PrivateContent.looksLikePlan(it)) }
        listOf("nice pic", "good morning", "send me the notes", "")
            .forEach { assertFalse(it, PrivateContent.looksLikePlan(it)) }
    }

    // ------------------------------------------------------------ the holding line

    @Test
    fun `the holding line follows the language of the chat`() {
        assertEquals(AskMe.Lang.EN, AskMe.languageOf("are you coming tonight?"))
        assertEquals(AskMe.Lang.HINGLISH, AskMe.languageOf("haan kal 5 baje aa raha hoon"))
        assertEquals(AskMe.Lang.HINDI, AskMe.languageOf("कल मिलते हैं?"))
        // A language chosen for this person wins over the message.
        assertEquals(AskMe.Lang.HINDI, AskMe.languageOf("are you coming tonight?", "Hindi"))
        assertEquals(AskMe.Lang.EN, AskMe.languageOf("kal milte hain", "English"))
        assertEquals(AskMe.Lang.HINGLISH, AskMe.languageOf("hello", "Hinglish"))
    }

    @Test
    fun `each language has its own editable line`() {
        SentryPreferences.askMeLine.set("let me check and tell you")
        SentryPreferences.askMeLineHinglish.set("ek min, confirm karke batata hoon")
        SentryPreferences.askMeLineHindi.set("एक मिनट, कन्फर्म करके बताता हूँ")
        assertEquals("let me check and tell you", AskMe.lineFor(AskMe.Lang.EN))
        assertEquals("ek min, confirm karke batata hoon", AskMe.lineFor(AskMe.Lang.HINGLISH))
        assertEquals("एक मिनट, कन्फर्म करके बताता हूँ", AskMe.lineFor(AskMe.Lang.HINDI))
        // An emptied setting falls back to the built-in line instead of saying nothing.
        assertEquals(AskMe.LINE_DEFAULT, AskMe.lineFor(AskMe.Lang.EN, english = "  "))
        assertEquals(AskMe.LINE_HINGLISH_DEFAULT, AskMe.lineFor(AskMe.Lang.HINGLISH, hinglish = ""))
        assertEquals(AskMe.LINE_HINDI_DEFAULT, AskMe.lineFor(AskMe.Lang.HINDI, hindi = ""))
        assertEquals(AskMe.MAX_LINE, AskMe.lineFor(AskMe.Lang.EN, english = "x".repeat(400)).length)
    }

    @Test
    fun `a waiting chat gets no second holding line`() {
        assertNull(AskMe.nextLine(waiting = true, lang = AskMe.Lang.EN, english = "one moment"))
        assertEquals("one moment", AskMe.nextLine(waiting = false, lang = AskMe.Lang.EN, english = "one moment"))
        assertEquals("bas aata hoon", AskMe.nextLine(waiting = false, lang = AskMe.Lang.HINGLISH, hinglish = "bas aata hoon"))
    }

    // ------------------------------------------------------------ stopping a draft

    @Test
    fun `only apps that show your own messages can stop a draft`() {
        assertTrue(ChatApps.showsOwnMessages(ChatApps.INSTAGRAM))
        assertTrue(ChatApps.showsOwnMessages(ChatApps.MESSENGER))
        listOf(ChatApps.WHATSAPP, ChatApps.WHATSAPP_BUSINESS, ChatApps.TELEGRAM, ChatApps.SNAPCHAT, ChatApps.DISCORD)
            .forEach { assertFalse(it, ChatApps.showsOwnMessages(it)) }
        assertFalse(ChatApps.showsOwnMessages("com.example.unknown"))
        assertEquals(
            listOf("WhatsApp", "WhatsApp Business", "Telegram", "Snapchat", "Discord"),
            ChatApps.cannotSeeOwnMessages(),
        )
    }

    @Test
    fun `the draft switch is off until the owner turns it on`() {
        assertEquals(false, SentryPreferences.stopDrafting.default)
        assertFalse(SentryPreferences.stopDrafting.value)
        SentryPreferences.stopDrafting.set(true)
        assertTrue(SentryPreferences.stopDrafting.value)
        SentryPreferences.stopDrafting.set(false)
    }
}
