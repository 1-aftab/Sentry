package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.PlanFilter
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The plan filter reads the AI's drafted reply on the phone, so all of this runs without a network. */
class PlanFilterTest {
    @Before fun reset() {
        SentryPreferences.planFilter.set(true)
        SentryPreferences.planFilterOff.set("")
        SentryPreferences.planFilterPhrases.set("")
    }

    @After fun cleanUp() = reset()

    @Test fun `capitals, punctuation and extra spaces do not matter`() {
        assertEquals("haan kal 5 baje aa raha hoon", PlanFilter.normalize("  HAAN,  kal 5   baje Aa raha hoon!  "))
        assertEquals("yes ill come tomorrow", PlanFilter.normalize("Yes, I'll come tomorrow."))
        assertEquals("sure see you tomorrow", PlanFilter.normalize("sure   see you  TOMORROW"))
        assertEquals("ok done 6 pm works", PlanFilter.normalize("ok done — 6pm works"))
        assertEquals("haan bhej dunga paise", PlanFilter.normalize("haan, bhej dunga ₹paise"))
        assertEquals("", PlanFilter.normalize("   "))
    }

    @Test fun `the seven built-in phrases are on to start with`() {
        assertEquals(PlanFilter.BUILT_IN, PlanFilter.active())
        assertEquals(7, PlanFilter.BUILT_IN.size)
        assertEquals(
            listOf(
                "yes I'll come tomorrow",
                "sure, see you tomorrow",
                "haan kal 5 baje aa raha hoon",
                "ok done, 6 pm works",
                "haan bhej dunga paise",
                "ok I'll send it tonight",
                "pakka, kal milte hain",
            ),
            PlanFilter.BUILT_IN,
        )
    }

    @Test fun `every built-in phrase stops the reply it was written for`() {
        listOf(
            "Yes, I'll come tomorrow.",
            "sure, see you tomorrow",
            "haan kal 5 baje aa raha hoon",
            "ok done, 6pm works",
            "haan bhej dunga paise",
            "ok I'll send it tonight",
            "pakka, kal milte hain",
        ).forEach { reply -> assertTrue(reply, PlanFilter.blocks(reply) != null) }
    }

    @Test fun `a phrase still counts inside a longer reply`() {
        listOf(
            "haan bilkul, pakka, kal milte hain bhai",
            "ok done, 6 pm works for me, see you there",
            "theek hai, ok I'll send it tonight after dinner",
            "haan bhej dunga paise kal shaam tak",
        ).forEach { reply ->
            assertTrue(reply, PlanFilter.blocks(reply) != null)
        }
    }

    @Test fun `an ordinary reply is not stopped`() {
        listOf(
            "theek hai, baad mein baat karte hain",
            "good morning!",
            "kal baat karte hain",
            "done",
            "ok",
            "I'll call you",
            "see you in the game",
            "haan bhej dunga",
            "",
        ).forEach { reply -> assertNull(reply, PlanFilter.blocks(reply)) }
    }

    @Test fun `a phrase only counts as whole words`() {
        SentryPreferences.planFilterPhrases.set("6 baje")
        assertNull(PlanFilter.blocks("main 16 baje aaunga"))
        assertTrue(PlanFilter.blocks("main 6 baje aaunga") != null)
    }

    @Test fun `a built-in phrase can be switched off on its own`() {
        SentryPreferences.planFilterOff.set("pakka, kal milte hain")
        assertNull(PlanFilter.blocks("pakka, kal milte hain"))
        assertTrue(PlanFilter.blocks("sure, see you tomorrow") != null)
        assertEquals(PlanFilter.BUILT_IN.size - 1, PlanFilter.active().size)
    }

    @Test fun `switching the filter off lets everything through`() {
        SentryPreferences.planFilter.set(false)
        assertNull(PlanFilter.blocks("pakka, kal milte hain"))
        assertTrue(PlanFilter.active().isEmpty())
        SentryPreferences.planFilter.set(true)
        assertTrue(PlanFilter.blocks("pakka, kal milte hain") != null)
    }

    @Test fun `my own phrases are added, changed and removed`() {
        SentryPreferences.planFilterPhrases.set("milna hai to bata dena")
        assertTrue(PlanFilter.blocks("haan milna hai to bata dena, main aa jaunga") != null)

        // changed
        val changed = PlanFilter.list(SentryPreferences.planFilterPhrases.value).toMutableList()
        changed[0] = "aaj shaam ko milte hain"
        SentryPreferences.planFilterPhrases.set(PlanFilter.save(changed))
        assertNull(PlanFilter.blocks("milna hai to bata dena"))
        assertTrue(PlanFilter.blocks("theek hai, aaj shaam ko milte hain") != null)

        // removed
        SentryPreferences.planFilterPhrases.set(PlanFilter.save(emptyList()))
        assertNull(PlanFilter.blocks("theek hai, aaj shaam ko milte hain"))
        assertEquals(PlanFilter.BUILT_IN, PlanFilter.active())
    }

    @Test fun `saved phrases keep one per line, cleaned`() {
        val text = PlanFilter.save(listOf("  aaj milte hain  ", "", "Aaj milte hain", "kal baat karein"))
        assertEquals("aaj milte hain\nkal baat karein", text)
        assertEquals(listOf("aaj milte hain", "kal baat karein"), PlanFilter.list(text))
        assertEquals(PlanFilter.MAX_PHRASES, PlanFilter.list((1..80).joinToString("\n") { "phrase $it" }).size)
    }

    @Test fun `the reason names the phrase that stopped the reply`() {
        val phrase = PlanFilter.blocks("ok done, 6 pm works")!!
        assertEquals("ok done, 6 pm works", phrase)
        assertTrue(PlanFilter.reason(phrase).contains("\"ok done, 6 pm works\""))
        assertFalse(PlanFilter.reason(phrase).isBlank())
    }

    @Test fun `a phrase with no letters does nothing`() {
        SentryPreferences.planFilterPhrases.set("!!!")
        assertNull(PlanFilter.blocks("anything at all"))
        assertTrue(PlanFilter.active().isNotEmpty())
    }
}
