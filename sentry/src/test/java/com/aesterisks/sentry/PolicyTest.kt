package com.aesterisks.sentry

import com.aesterisks.sentry.data.prefs.AppRules
import com.aesterisks.sentry.data.prefs.AppSettings
import com.aesterisks.sentry.data.prefs.Feature
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.Policy
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One switch for every feature, at three scopes, and which of them wins. */
class PolicyTest {

    /** What every switch was before this test, put back afterwards for the tests that follow. */
    private var before: Map<Feature, Boolean> = emptyMap()

    @Before fun remember() {
        before = Feature.entries.associateWith { it.everyone() }
        SentryPreferences.appSettings.set(AppRules.DEFAULT)
    }

    @After fun reset() {
        before.forEach { (feature, on) -> feature.setEveryone(on) }
        SentryPreferences.appSettings.set(AppRules.DEFAULT)
    }

    // ---------------------------------------------------------------- the list itself

    @Test fun `every feature has a stable id and a label`() {
        // Written for an app and for a person: changing one would silently orphan a saved choice.
        assertEquals(
            listOf("ai", "fallback", "intro", "stop", "ask", "corrections", "plan", "summary", "status", "schedule"),
            Feature.ids(),
        )
        assertEquals(Feature.entries.size, Feature.ids().distinct().size)
        assertTrue(Feature.entries.all { it.label.isNotBlank() && it.note.isNotBlank() })
        assertEquals(Feature.PLAN, Feature.of("plan"))
        assertNull(Feature.of("voice"))
        assertNull(Feature.of(null))
    }

    @Test fun `a person's ids are the ids the app already stored`() {
        // The switches saved by 1.9.0 must keep working, so the two lists cannot drift apart.
        assertEquals(People.AI, Feature.AI.id)
        assertEquals(People.FALLBACK, Feature.FALLBACK.id)
        assertEquals(People.INTRO, Feature.INTRO.id)
        assertEquals(People.STOP, Feature.STOP.id)
        assertEquals(People.ASK_ME, Feature.ASK.id)
        assertEquals(People.CORRECTIONS, Feature.CORRECTIONS.id)
    }

    @Test fun `every feature can be switched off for everyone`() {
        // Some start on and some start off, so the test follows whatever each one was.
        Feature.entries.forEach { feature ->
            val was = feature.everyone()
            feature.setEveryone(!was)
            assertEquals(feature.label, !was, feature.everyone())
            feature.setEveryone(was)
            assertEquals(feature.label, was, feature.everyone())
        }
    }

    @Test fun `the switch a screen follows is the setting the engine reads`() {
        // A row draws from the flow, the engine reads everyone(); the two must be the same number.
        Feature.entries.forEach { feature ->
            val was = feature.everyone()
            feature.setEveryone(!was)
            assertEquals(feature.label, !was, feature.prefState().value)
            feature.setEveryone(was)
            assertEquals(feature.label, was, feature.prefState().value)
        }
    }

    // ---------------------------------------------------------------- the order

    @Test fun `everyone decides when nobody took the switch over`() {
        Feature.PLAN.setEveryone(false)
        val app = AppSettings(on = true)
        assertFalse(Policy.isOn(Feature.PLAN, null, app))
        assertEquals(Policy.From.EVERYONE, Policy.from(Feature.PLAN, null, app))
        assertEquals(Policy.From.EVERYONE, Policy.from(Feature.PLAN, Person("amit", "Amit"), app))
    }

    @Test fun `an app beats everyone`() {
        Feature.PLAN.setEveryone(true)
        val app = AppSettings(on = true, features = mapOf(Feature.PLAN.id to false))
        assertFalse(Policy.isOn(Feature.PLAN, null, app))
        assertEquals(Policy.From.APP, Policy.from(Feature.PLAN, null, app))
    }

    @Test fun `a person beats the app`() {
        Feature.PLAN.setEveryone(true)
        val app = AppSettings(on = true, features = mapOf(Feature.PLAN.id to true))
        val person = Person("amit", "Amit", switches = mapOf(Feature.PLAN.id to false))
        assertFalse(Policy.isOn(Feature.PLAN, person, app))
        assertEquals(Policy.From.PERSON, Policy.from(Feature.PLAN, person, app))
    }

    @Test fun `a person without their own answer still follows the app`() {
        Feature.PLAN.setEveryone(true)
        val app = AppSettings(on = true, features = mapOf(Feature.PLAN.id to false))
        val person = Person("amit", "Amit", switches = mapOf(Feature.AI.id to false))
        assertFalse(Policy.isOn(Feature.PLAN, person, app))
        assertFalse(Policy.isOn(Feature.AI, person, app))
        assertEquals(Policy.From.APP, Policy.from(Feature.PLAN, person, app))
        assertEquals(Policy.From.PERSON, Policy.from(Feature.AI, person, app))
    }

    @Test fun `a switch can be given back to the layer above`() {
        val person = Person("amit", "Amit", switches = mapOf(Feature.PLAN.id to false, Feature.AI.id to false))
        val back = Policy.setPerson(Policy.setPerson(person, Feature.PLAN, null), Feature.STOP, true)
        assertFalse(back.switches.containsKey(Feature.PLAN.id))
        assertTrue(back.switches.getValue(Feature.STOP.id))
        assertFalse(back.switches.getValue(Feature.AI.id))
        assertNull(Policy.personValue(Feature.PLAN, back))
    }

    @Test fun `only the id is stored, nothing else`() {
        val person = Policy.setPerson(Person("amit", "Amit"), Feature.PLAN, false)
        assertEquals(mapOf("plan" to false), person.switches)
        assertEquals(
            """{"plan":false}""",
            JSONObject(person.toJson()).getJSONObject("switches").toString(),
        )
    }

    // ---------------------------------------------------------------- one app

    @Test fun `an app's own switches are saved and read back`() {
        SentryPreferences.appSettings.set(AppRules.DEFAULT)
        Policy.setApp(Feature.PLAN, "com.whatsapp", false)
        Policy.setApp(Feature.INTRO, "com.whatsapp", false)
        val app = AppRules.of("com.whatsapp")
        assertEquals(mapOf("plan" to false, "intro" to false), app.features)
        assertFalse(Policy.isOn(Feature.PLAN, null, "com.whatsapp"))
        assertEquals(2, Policy.countForApp("com.whatsapp"))
        // Another app, and another feature, are untouched.
        assertTrue(Policy.isOn(Feature.PLAN, null, "com.instagram.android"))
        assertTrue(Policy.isOn(Feature.STOP, null, "com.whatsapp"))
        assertTrue(AppRules.of("com.whatsapp").on)
    }

    @Test fun `an app can follow everyone again`() {
        SentryPreferences.appSettings.set(AppRules.DEFAULT)
        Policy.setApp(Feature.PLAN, "com.whatsapp", false)
        Policy.setApp(Feature.PLAN, "com.whatsapp", null)
        assertTrue(AppRules.of("com.whatsapp").features.isEmpty())
        assertTrue(Policy.isOn(Feature.PLAN, null, "com.whatsapp"))
        assertEquals(0, Policy.countForApp("com.whatsapp"))
        // The other rows of that app are still there.
        assertTrue(AppRules.of("com.whatsapp").on)
    }

    @Test fun `an app with no switches reads as following everyone`() {
        assertNull(Policy.appValue(Feature.AI, "org.telegram.messenger"))
        assertEquals(0, Policy.countForApp("org.telegram.messenger"))
        assertEquals("On", Policy.reads(Feature.AI, null, null))
        assertEquals("On", Policy.reads(Feature.AI, null, AppSettings(on = true)))
        assertEquals(
            "Off · just for this app, everyone has it on",
            Policy.reads(Feature.AI, null, AppSettings(on = true, features = mapOf(Feature.AI.id to false))),
        )
        assertEquals(
            "On · just for this person",
            Policy.reads(Feature.AI, Person("amit", "Amit", switches = mapOf(Feature.AI.id to true)), null),
        )
    }

    @Test fun `a person beats an app even when the app has nothing set`() {
        Feature.PLAN.setEveryone(false)
        val person = Person("amit", "Amit", switches = mapOf(Feature.PLAN.id to true))
        assertTrue(Policy.isOn(Feature.PLAN, person, AppSettings(on = true)))
        assertEquals(Policy.From.PERSON, Policy.from(Feature.PLAN, person, AppSettings(on = true)))
    }

    // ---------------------------------------------------------------- what older versions saved

    @Test fun `an app setting saved before this version still loads`() {
        val old = """{"com.whatsapp":{"on":true,"groups":"directed","cooldown":0,"tone":"","handle":""}}"""
        val app = AppRules.of("com.whatsapp", old)
        assertEquals(AppSettings(on = true), app)
        assertTrue(app.features.isEmpty())
    }

    @Test fun `an unknown feature id in the file is kept, not crashed on`() {
        val saved = """{"com.whatsapp":{"on":true,"features":{"plan":false,"voice":true}}}"""
        val app = AppRules.of("com.whatsapp", saved)
        assertEquals(mapOf("plan" to false, "voice" to true), app.features)
        assertNull(Feature.of("voice"))
        assertEquals(Policy.From.APP, Policy.from(Feature.PLAN, null, app))
        // Writing it back keeps the id a newer version wrote, so a downgrade loses nothing.
        assertTrue(AppRules.save(mapOf("com.whatsapp" to app)).contains("\"voice\":true"))
    }

    @Test fun `an app without feature switches writes none`() {
        val raw = AppRules.save(mapOf("com.whatsapp" to AppSettings(on = true)))
        assertFalse(raw.contains("features"))
    }

    @Test fun `adding a feature switch keeps the rest of the app's JSON`() {
        AppRules.set("com.instagram.android", AppSettings(on = true, groups = "always", cooldownSecs = 30))
        Policy.setApp(Feature.STOP, "com.instagram.android", false)
        val app = AppRules.of("com.instagram.android")
        assertEquals("always", app.groups)
        assertEquals(30, app.cooldownSecs)
        assertTrue(app.on)
        assertEquals(mapOf("stop" to false), app.features)
        // WhatsApp keeps its own row.
        assertTrue(AppRules.of("com.whatsapp").on)
        assertNotNull(AppRules.of("com.whatsapp").features)
    }

    @Test fun `fallback replies have their own switch for everyone`() {
        assertTrue(Feature.FALLBACK.everyone())
        Feature.FALLBACK.setEveryone(false)
        assertFalse(Policy.isOn(Feature.FALLBACK, null, AppSettings(on = true)))
        Feature.FALLBACK.setEveryone(true)
        assertTrue(Policy.isOn(Feature.FALLBACK, null, AppSettings(on = true)))
    }
}
