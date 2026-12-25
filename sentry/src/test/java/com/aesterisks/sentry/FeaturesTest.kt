package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.AskMe
import com.aesterisks.sentry.data.automation.Corrections
import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.FallbackRule
import com.aesterisks.sentry.data.automation.FlagAction
import com.aesterisks.sentry.data.automation.Intros
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.automation.StopWords
import com.aesterisks.sentry.data.ai.Summaries
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.prefs.Status
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The features of 1.9.0 that can be checked without a phone. */
class FeaturesTest {
    @After fun reset() {
        SentryPreferences.stopWordsEnabled.set(true)
        SentryPreferences.stopWords.set(StopWords.DEFAULT_TEXT)
        SentryPreferences.introEnabled.set(false)
        SentryPreferences.statusEnabled.set(true)
        SentryPreferences.statusText.set("")
        SentryPreferences.statusUntil.set(0L)
        SentryPreferences.correctionsEnabled.set(true)
        SentryPreferences.askMeEnabled.set(true)
        SentryPreferences.askMeLine.set(AskMe.LINE_DEFAULT)
        SentryPreferences.ownerName.set("")
        SentryPreferences.contactNotes.set("{}")
    }

    // ---------------------------------------------------------------- know when to stop

    @Test fun `short acknowledgements need no reply`() {
        listOf("ok", "Ok.", "OKAY", "k", "hmm", "👍", "🙂", "acha", "thik hai", "fine", "cool 👍").forEach {
            assertTrue(it, StopWords.needsNoReply(listOf(it), lastFromMe = "kal milte hain"))
        }
        // A question is always worth an answer.
        assertFalse(StopWords.needsNoReply(listOf("ok?"), lastFromMe = "hi"))
        // It answers a question Sentry asked, so it needs a follow-up.
        assertFalse(StopWords.needsNoReply(listOf("ok"), lastFromMe = "kal aa raha hai?"))
        // One real sentence in a batch makes it a conversation.
        assertFalse(StopWords.needsNoReply(listOf("ok", "kal college aa raha hai?"), lastFromMe = "hi"))
        // Off means every message is answered.
        assertFalse(StopWords.needsNoReply(listOf("ok"), lastFromMe = "hi", enabled = false))
    }

    @Test fun `the stop list can be changed`() {
        val saved = StopWords.save(listOf(" chal ", "theek", "", "chal"))
        assertEquals(listOf("chal", "theek"), StopWords.list(saved))
        assertTrue(StopWords.needsNoReply(listOf("CHAL!"), lastFromMe = "", words = StopWords.list(saved)))
        assertEquals("", StopWords.normalize("?!"))
        assertEquals("ok bhai", StopWords.normalize("OK, bhai!"))
    }

    // ---------------------------------------------------------------- intro messages

    @Test fun `a greeting goes out on the first message and after a silence`() {
        val hour = 3_600_000L
        val now = 10_000L * hour
        assertTrue(Intros.due(true, false, lastIncoming = 0L, lastIntro = 0L, quietHours = 6, now = now))
        assertTrue(Intros.due(true, false, lastIncoming = now - 7 * hour, lastIntro = 0L, quietHours = 6, now = now))
        assertFalse(Intros.due(true, false, lastIncoming = now - hour, lastIntro = 0L, quietHours = 6, now = now))
        // Never two greetings in a row.
        assertFalse(Intros.due(true, false, lastIncoming = 0L, lastIntro = now - hour, quietHours = 6, now = now))
        // Switched off, or a group.
        assertFalse(Intros.due(false, false, lastIncoming = 0L, lastIntro = 0L, quietHours = 6, now = now))
        assertFalse(Intros.due(true, true, lastIncoming = 0L, lastIntro = 0L, quietHours = 6, now = now))
    }

    @Test fun `greetings take turns and use the owner's name`() {
        SentryPreferences.ownerName.set("Aftab")
        val lines = Intros.lines("Hi, {name}'s assistant", "Hey {name}", "  ", "Third one")
        assertEquals(3, lines.size)
        assertEquals("Hi, Aftab's assistant", Intros.text(lines, 0, "Aftab"))
        assertEquals("Hey Aftab", Intros.text(lines, 1, "Aftab"))
        assertEquals("Hi, Aftab's assistant", Intros.text(lines, 3, "Aftab"))
        assertEquals("Hi, the owner's assistant", Intros.text(lines, 0, ""))
        assertEquals("", Intros.text(emptyList(), 0, "Aftab"))
    }

    @Test fun `Sentry speaks as the assistant only for a while after the greeting`() {
        val hour = 3_600_000L
        val intro = 100 * hour
        assertTrue(Intros.assistantStillOn(intro, lastOwnAt = 0L, quietHours = 6, now = intro + hour))
        // The owner answered himself.
        assertFalse(Intros.assistantStillOn(intro, lastOwnAt = intro + hour, quietHours = 6, now = intro + 2 * hour))
        // The chat settled.
        assertFalse(Intros.assistantStillOn(intro, lastOwnAt = 0L, quietHours = 6, now = intro + 7 * hour))
        assertFalse(Intros.assistantStillOn(0L, lastOwnAt = 0L, quietHours = 6, now = intro))
    }

    // ---------------------------------------------------------------- current status

    @Test fun `a status ends by itself`() {
        val now = 1_000_000_000_000L
        assertEquals("In class", Status.active("In class", until = 0L, now = now))
        assertEquals("In class", Status.active("  In class  ", until = now + 60_000L, now = now))
        assertEquals("", Status.active("In class", until = now - 1L, now = now))
        assertEquals("", Status.active("   ", until = 0L, now = now))
        assertEquals(now + 3_600_000L, Status.until(Status.Expiry.HOUR, now))
        assertEquals(0L, Status.until(Status.Expiry.NEVER, now))
        assertEquals("No end", Status.label(0L, now))
        assertEquals("Over", Status.label(now - 1L, now))
    }

    @Test fun `presets are saved and read back`() {
        val saved = Status.savePresets(listOf(" In class ", "", "Travelling", "In class"))
        assertEquals(listOf("In class", "Travelling"), Status.presets(saved))
        assertEquals(emptyList<String>(), Status.presets("broken"))
        assertTrue(Status.presets(Status.DEFAULT_PRESETS).isNotEmpty())
    }

    @Test fun `a person's status wins over the owner's`() {
        SentryPreferences.statusEnabled.set(true)
        SentryPreferences.statusText.set("At home")
        SentryPreferences.statusUntil.set(0L)
        val person = Person("rahul", "Rahul", status = "In college", statusUntil = 0L)
        assertEquals("In college", Status.forChat(person))
        assertEquals("At home", Status.forChat(Person("rahul", "Rahul")))
        assertEquals("At home", Status.forChat(null))
    }

    // ---------------------------------------------------------------- people

    @Test fun `a person's profile is saved and read back`() {
        val person = Person(
            key = "rahul", name = "Rahul", nickname = "Ralu", note = "School friend",
            tone = "friendly", language = "Hinglish", aliases = listOf("rahul_sharma"),
            switches = mapOf(People.INTRO to false), status = "In class", statusUntil = 5L,
        )
        val back = Person.fromJson("rahul", "Rahul", person.toJson(), updatedAt = 7L)
        assertEquals(person.copy(updatedAt = 7L), back)
        // Broken or empty JSON never loses the person.
        assertEquals(Person("rahul", "Rahul"), Person.fromJson("rahul", "Rahul", "not json"))
        assertEquals(Person("rahul", "Rahul"), Person.fromJson("rahul", "Rahul", ""))
    }

    @Test fun `notes are shortened and switches follow the app`() {
        val long = Person("a", "A", note = "x".repeat(600))
        assertEquals(People.NOTE_MAX, Person.fromJson("a", "A", long.toJson()).note.length)
        val person = Person("a", "A", switches = mapOf(People.STOP to false))
        assertFalse(person.on(People.STOP, global = true))
        assertTrue(person.on(People.ASK_ME, global = true))
        assertFalse(person.on(People.ASK_ME, global = false))
    }

    @Test fun `names are linked by the owner only`() {
        val people = listOf(
            Person("rahul", "Rahul", aliases = listOf("rahul_sharma")),
            Person("neha", "Neha"),
        )
        assertEquals("rahul", People.find(people, "Rahul Sharma 🔥")?.key)
        assertEquals("rahul", People.find(people, "rahul_sharma")?.key)
        assertEquals("neha", People.find(people, "neha")?.key)
        // Rahul Sharma is not linked to Rahul by itself.
        assertNull(People.find(listOf(Person("rahul", "Rahul")), "Rahul Sharma"))
        assertNull(People.find(people, ""))
    }

    @Test fun `a linked name is added without losing the old ones`() {
        val person = People.withAlias(Person("rahul", "Rahul"), "Rahul Sharma")
        assertEquals(listOf("Rahul Sharma"), person.aliases)
        // The main name is not repeated, and the same name is not added twice.
        assertEquals(person, People.withAlias(person, "Rahul"))
        assertEquals(person, People.withAlias(person, " rahul sharma "))
        assertEquals(People.ALIASES_MAX, (1..20).fold(person) { p, i -> People.withAlias(p, "name $i") }.aliases.size)
    }

    @Test fun `old private notes become people and nothing is overwritten`() {
        val notes = """{"rahul":"school friend","Neha":"cousin"}"""
        val people = People.mergeNotes(listOf(Person("rahul", "Rahul", note = "my own note")), notes)
        assertEquals("my own note", People.find(people, "Rahul")?.note)
        assertEquals("cousin", People.find(people, "Neha")?.note)
        assertEquals(2, people.size)
        // A note is never copied twice.
        assertEquals(people, People.mergeNotes(people, notes))
        assertEquals(emptyList<Person>(), People.mergeNotes(emptyList(), "broken"))
    }

    // ---------------------------------------------------------------- corrections

    @Test fun `a few relevant corrections reach the prompt`() {
        val list = listOf(
            Corrections.Correction(1, "rahul", "kya haal", "badhiya tu bata", at = 10),
            Corrections.Correction(2, "", "", "haan bhai", at = 20),
            Corrections.Correction(3, "neha", "", "theek hai", at = 30),
            Corrections.Correction(4, "rahul", "", "badhiya tu bata", at = 40),
            Corrections.Correction(5, "someone", "", "chill", at = 50),
        )
        val picked = Corrections.pick(list, "rahul")
        assertEquals(2, picked.size)
        // The person's own first, newest first, and no repeats.
        assertEquals("rahul", picked.first().personKey)
        assertEquals(1, picked.count { it.personKey == "rahul" })
        assertEquals(1, picked.count { it.personKey.isBlank() })
        // Someone else's correction is never used for this person.
        assertTrue(picked.none { it.personKey == "someone" || it.personKey == "neha" })
        // Without a person, everyone's are considered.
        assertEquals(3, Corrections.pick(list, "").size)
        assertTrue(Corrections.lines(picked).contains("the owner answered"))
    }

    // ---------------------------------------------------------------- chat summaries

    @Test fun `a summary is cleaned up and sensitive messages stay out`() {
        assertEquals("In class, exam talk", Summaries.parse("""{"summary":"In class,   exam talk"}"""))
        assertEquals("Short talk", Summaries.parse("  \"Short talk\"  "))
        assertEquals("Plain notes", Summaries.parse("Plain notes"))
        assertTrue(Summaries.parse("x".repeat(1_000)).length <= Summaries.MAX_CHARS)
        val lines = listOf(
            ReplyPrompt.Line("them", "kal milte hain"),
            ReplyPrompt.Line("them", "Your OTP is 482913"),
            ReplyPrompt.Line("them", "class kab hai"),
        )
        assertEquals(listOf("kal milte hain", "class kab hai"), Summaries.lines(lines).map { it.text })
        assertTrue(Summaries.lines((1..20).map { ReplyPrompt.Line("them", "m$it") }).size <= Summaries.MAX_LINES)
    }

    // ---------------------------------------------------------------- the prompt

    private fun prompt(context: ReplyPrompt.Context, now: Long = 0L) = ReplyPrompt.build(
        "WhatsApp", "Rahul", false, emptyList(), listOf(ReplyPrompt.Line("them", "kya kar raha hai")), context = context, now = now,
    )

    @Test fun `the status is a fact the reply may use`() {
        val now = 1_000_000L
        val system = prompt(ReplyPrompt.Context(status = "In class", statusUntil = now + 3_600_000L), now).system
        assertTrue(system.contains("CURRENT STATUS, true right now"))
        assertTrue(system.contains("In class"))
        assertTrue(system.contains("may be answered from it"))
        // An expired status is not used, though the rules still mention that a status exists.
        assertFalse(
            prompt(ReplyPrompt.Context(status = "In class", statusUntil = now - 1L), now).system
                .contains("CURRENT STATUS, true right now"),
        )
        // Never a promise, whatever the status says.
        assertTrue(system.contains("never a promise"))
    }

    @Test fun `the summary and the corrections are part of the same request`() {
        val system = prompt(
            ReplyPrompt.Context(
                summary = "They talked about the exam on Friday and he promised to send notes.",
                corrections = "the owner answered \"bhej dunga\"\n",
            ),
        ).system
        assertTrue(system.contains("THIS CHAT SO FAR"))
        assertTrue(system.contains("exam on Friday"))
        assertTrue(system.contains("HOW THE OWNER WOULD ANSWER"))
        assertTrue(system.contains("bhej dunga"))
        // Everything extra is capped, however much is saved.
        val big = prompt(
            ReplyPrompt.Context(summary = "s".repeat(2_000), corrections = "c".repeat(2_000), status = "t".repeat(500)),
        ).system
        assertTrue(big.length < 12_000)
        assertTrue(ReplyPrompt.extra(ReplyPrompt.Context(summary = "s".repeat(2_000), corrections = "c".repeat(2_000))).length <= ReplyPrompt.EXTRA_MAX)
    }

    @Test fun `after an introduction the reply may name the assistant`() {
        val normal = prompt(ReplyPrompt.Context()).system
        assertTrue(normal.contains("Never mention being an AI"))
        val intro = prompt(ReplyPrompt.Context(assistant = true)).system
        assertFalse(intro.contains("Never mention being an AI"))
        assertTrue(intro.contains("you may say you are his assistant"))
        assertTrue(intro.contains("Never claim to be the owner"))
    }

    @Test fun `the owner's own wording for a person wins over the app`() {
        val system = prompt(ReplyPrompt.Context(nickname = "Ralu", tone = "reserved", language = "Hindi")).system
        assertTrue(system.contains("calls this person \"Ralu\""))
        assertTrue(system.contains("in a reserved way"))
        assertTrue(system.contains("in Hindi"))
    }

    @Test fun `ask me asks for the missing fact instead of asking back`() {
        val on = prompt(ReplyPrompt.Context(askMe = true)).system
        assertTrue(on.contains("write that fact in needs"))
        assertFalse(on.contains("do you still play chess?"))
        val off = prompt(ReplyPrompt.Context(askMe = false)).system
        assertTrue(off.contains("do you still play chess?"))
        assertFalse(off.contains("write that fact in needs"))
    }

    @Test fun `a missing fact is read from the answer`() {
        val decision = Decision.parse(
            """{"action":"reply","reason":"needs a fact","reply":"let me check","needs":"whether he still plays Free Fire"}""",
        )!!
        assertEquals(FlagAction.REPLY, decision.action)
        assertEquals("whether he still plays Free Fire", decision.needs)
        assertEquals("", Decision.parse("""{"action":"reply","reply":"haan bhai"}""")!!.needs)
        // Both answer formats offer the field.
        val gemini = Decision.schema().getJSONObject("properties")
        assertTrue(gemini.has("needs"))
        assertTrue(Decision.jsonSchema().getJSONObject("properties").has("needs"))
    }

    @Test fun `the ask line is short and defaults to something usable`() {
        assertEquals(AskMe.LINE_DEFAULT, AskMe.line(""))
        assertEquals(AskMe.LINE_DEFAULT, AskMe.line("   "))
        assertEquals("ek minute", AskMe.line("  ek minute  "))
        assertEquals(AskMe.MAX_LINE, AskMe.line("x".repeat(500)).length)
    }

    // ---------------------------------------------------------------- fallbacks

    @Test fun `a person without fallbacks gets only an alert`() {
        val later = 3_600_000L
        assertEquals(FallbackRule.Step.SEND, FallbackRule.next(urgent = false, lastSentAt = 0L, now = later, gapMinutes = 30))
        assertEquals(
            FallbackRule.Step.TELL_OWNER,
            FallbackRule.next(urgent = false, lastSentAt = 0L, now = later, gapMinutes = 30, allowed = false),
        )
        assertEquals(
            FallbackRule.Step.TELL_OWNER_LOUDLY,
            FallbackRule.next(urgent = true, lastSentAt = 0L, now = later, gapMinutes = 30, allowed = false),
        )
    }

    // ---------------------------------------------------------------- settings

    @Test fun `the hourly limit starts at ten for new installs and every switch exists`() {
        assertEquals(10, SentryPreferences.hourlyLimit.default)
        // Every feature of 1.9.0 can be switched off.
        listOf(
            SentryPreferences.introEnabled, SentryPreferences.statusEnabled, SentryPreferences.stopWordsEnabled,
            SentryPreferences.correctionsEnabled, SentryPreferences.summaryEnabled, SentryPreferences.askMeEnabled,
        ).forEach { assertTrue(it.key in SentryPreferences.backupJson(includeKey = false)) }
        assertEquals(4, Intros.MAX)
        assertEquals(3, Corrections.IN_PROMPT)
        // The new data is part of a backup once it is asked for, and the settings file stays as it was.
        val backup = JSONObject(SentryPreferences.backupJson(includeKey = false))
        assertFalse(backup.has("data"))
    }
}
