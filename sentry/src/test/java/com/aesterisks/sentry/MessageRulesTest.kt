package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.MessageSafety
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRulesTest {
    @Test fun `everyday talk is not flagged`() {
        listOf(
            "Kya kar raha hai bhai?", "Bhai kal class hai?", "Bhai tera kya plan hai?", "tera kya haal hai bhai",
            "Family function me busy tha", "Kal shaadi me jaana hai", "Rahul ki shaadi kab hai?",
            "Kal milte hain?", "Call kar do free hoke", "Help kar do assignment me", "miss you yaar",
            "love you bhai", "Rahul aur Neha married ho gaye", "Tera package kab aayega?",
            "udhar do log khade hain", "Mummy bula rahi hai, baad me baat karte hain", "Apna college kab khulega?",
            "Is job me salary kitni hai?", "I am dating stress", "movie chalo?", "teri class kab hai?",
        ).forEach { assertNull(it, MessageSafety.flagReason(it)) }
    }

    @Test fun `personal questions are flagged`() {
        listOf(
            "Tumhare papa kya karte hain?", "Teri salary kitni hai?", "salary kitni hai teri", "tera bhai kya karta hai",
            "Aftab ki gf kaun hai?", "do you have a girlfriend", "are you single?", "tum single ho?", "I love you",
            "What's your address?", "apna number do", "kahan rehte ho", "how old are you", "kitna kamate ho",
            "teri shaadi kab hai?", "Teri tabiyat kaisi hai?", "are you angry with me", "mujhse naraz ho?",
            "udhaar do 500", "tumhari badi behen kya karti hai?",
        ).forEach { assertNotNull(it, MessageSafety.flagReason(it)) }
    }

    @Test fun `real messages are not mistaken for system notices`() {
        listOf("You coming today?", "Calling you later", "Restoring my old phone today", "uploading the file now, wait", "missed voice call from you yesterday, sorry")
            .forEach { assertFalse(it, SentryAutoReplyHelper.isSystemNotice("Rahul", it)) }
        listOf("3 new messages", "Missed voice call", "2 missed calls", "Calling…", "You: ok", "Reacted ❤️ to: \"hi\"", "This message was deleted")
            .forEach { assertTrue(it, SentryAutoReplyHelper.isSystemNotice("Rahul", it)) }
        assertTrue(SentryAutoReplyHelper.isSystemNotice("WhatsApp", "Checking for new messages"))
    }

    @Test fun `exclude list needs the full name`() {
        val list = SentryAutoReplyHelper.parseContacts("Rahul, 98765 43210\n🔥🔥")
        assertTrue(SentryAutoReplyHelper.isListed(list, "rahul"))
        assertTrue(SentryAutoReplyHelper.isListed(list, "Neha", "Rahul"))
        assertTrue(SentryAutoReplyHelper.isListed(list, "+91 98765 43210"))
        assertTrue(SentryAutoReplyHelper.isListed(list, "🔥🔥"))
        assertFalse(SentryAutoReplyHelper.isListed(list, "Rahul Sharma"))
        assertFalse(SentryAutoReplyHelper.isListed(list, "🎉"))
        assertFalse(SentryAutoReplyHelper.isListed(emptyList(), "Rahul"))
    }

    @Test fun `group titles give the group and the sender`() {
        val expected = Triple(true, "Class 12", "Rahul")
        assertEquals(expected, SentryAutoReplyHelper.parseGroupMetadata("Class 12: Rahul", "Class 12", true))
        assertEquals(expected, SentryAutoReplyHelper.parseGroupMetadata("Class 12 (3 messages): Rahul", "Class 12 (3 messages)", true))
        assertEquals(Triple(false, null, "Rahul"), SentryAutoReplyHelper.parseGroupMetadata("Rahul (2 messages)", null, false))
    }

    @Test fun `an instagram chat titled with my own username is not a group`() {
        val chat = SentryAutoReplyHelper.readInstagramChat("my.user: Rahul", "my.user", false, listOf("Rahul", "Rahul"))
        assertEquals(SentryAutoReplyHelper.InstagramChat(false, "Rahul", "my.user"), chat)
        assertTrue(chat.isOwner("my.user"))
        assertFalse(chat.isOwner("Rahul"))
        // The app can list my own replies under my username too.
        assertEquals(chat, SentryAutoReplyHelper.readInstagramChat("my.user: Rahul", "my.user", false, listOf("Rahul", "my.user")))
        fun plain(title: String, conversation: String?, vararg senders: String) =
            SentryAutoReplyHelper.readInstagramChat(title, conversation, false, senders.toList())
        assertEquals(SentryAutoReplyHelper.InstagramChat(false, "Rahul"), plain("Rahul", null, "Rahul"))
        assertEquals(SentryAutoReplyHelper.InstagramChat(false, "Rahul"), plain("Rahul", "Rahul", "Rahul"))
        assertEquals(SentryAutoReplyHelper.InstagramChat(false, "Rahul"), plain("my.user: Rahul", null))
    }

    @Test fun `real instagram groups stay groups`() {
        val flagged = SentryAutoReplyHelper.readInstagramChat("Squad: Rahul", "Squad", true, listOf("Rahul"))
        assertEquals(SentryAutoReplyHelper.InstagramChat(true, "Squad"), flagged)
        val twoPeople = SentryAutoReplyHelper.readInstagramChat("Squad: Neha", "Squad", false, listOf("Rahul", "Neha"))
        assertEquals(SentryAutoReplyHelper.InstagramChat(true, "Squad"), twoPeople)
    }

    @Test fun `quiet hours can pass midnight`() {
        assertTrue(SentryAutoReplyHelper.inQuietHours(23, 22, 7))
        assertTrue(SentryAutoReplyHelper.inQuietHours(6, 22, 7))
        assertFalse(SentryAutoReplyHelper.inQuietHours(7, 22, 7))
        assertFalse(SentryAutoReplyHelper.inQuietHours(12, 22, 7))
    }
}
