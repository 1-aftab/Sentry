package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.OwnerProfile.Example
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerProfileTest {
    @After fun reset() {
        SentryPreferences.aiPersona.set("")
        SentryPreferences.examplePairs.set("[]")
        SentryPreferences.contactNotes.set("{}")
    }

    private fun prompt(group: Boolean) = ReplyPrompt.build(
        "WhatsApp", if (group) "Class 12" else "Rahul 🔥", group, emptyList(), listOf(ReplyPrompt.Line("them", "hi")),
    ).system

    @Test fun `the whole profile reaches the prompt`() {
        SentryPreferences.aiPersona.set("word ".repeat(600) + "THE END")
        assertTrue(prompt(group = false).contains("THE END"))
        assertTrue(OwnerProfile.about.length in 3_000..OwnerProfile.ABOUT_MAX)
    }

    @Test fun `twenty example pairs reach the prompt`() {
        val list = List(25) { Example("message $it?", "reply $it") }
        SentryPreferences.examplePairs.set(OwnerProfile.saveExamples(list))
        val text = prompt(group = false)
        assertTrue(text.contains("Message: message 19?\nOwner's reply: reply 19"))
        assertFalse(text.contains("reply 20"))
    }

    @Test fun `old examples are kept as replies`() {
        assertEquals(listOf(Example("", "haan bhai"), Example("", "kal dekhte hain")), OwnerProfile.examplesFromText("haan bhai\n\n kal dekhte hain "))
        val many = OwnerProfile.examplesFromText((1..45).joinToString("\n") { "line$it" })
        assertTrue(many.size <= OwnerProfile.EXAMPLES_MAX)
        (1..45).forEach { n -> assertTrue(many.any { "line$n" in it.reply.split(" / ") }) }
        assertEquals(emptyList<Example>(), OwnerProfile.examplesFromText("  \n "))
    }

    @Test fun `private notes match by name and stay out of groups`() {
        val notes = """{"rahul":"school friend","Class 12":"never tell them"}"""
        assertEquals("school friend", OwnerProfile.noteFor(notes, "Rahul 🔥"))
        assertNull(OwnerProfile.noteFor(notes, "Rahul Sharma"))
        assertNull(OwnerProfile.noteFor("broken", "Rahul"))
        SentryPreferences.contactNotes.set(notes)
        assertTrue(prompt(group = false).contains("school friend"))
        assertFalse(prompt(group = true).contains("never tell them"))
    }
}
