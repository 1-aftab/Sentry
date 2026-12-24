package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.prefs.AppRules
import com.aesterisks.sentry.data.prefs.AppSettings
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRulesTest {
    @After fun reset() = SentryPreferences.appSettings.set(AppRules.DEFAULT)

    @Test fun `a new installation answers in WhatsApp only`() {
        assertEquals(listOf("WhatsApp", "WhatsApp Business"), AppRules.switchedOn(AppRules.DEFAULT).map { it.name })
        assertEquals(AppSettings(on = true), AppRules.of("com.whatsapp"))
        assertEquals(AppSettings(), AppRules.of("org.telegram.messenger"))
        assertTrue(AppRules.switchedOn("broken").isEmpty())
    }

    @Test fun `settings of older versions are kept for every app`() {
        val raw = AppRules.fromOldSettings(AppRules.DEFAULT, "com.whatsapp, com.instagram.android", "always", 30)
        assertEquals(listOf("WhatsApp", "Instagram"), AppRules.switchedOn(raw).map { it.name })
        assertEquals(AppSettings(true, "always", 30), AppRules.of("com.instagram.android", raw))
        assertEquals(AppSettings(false, "always", 30), AppRules.of("org.telegram.messenger", raw))
    }

    @Test fun `only settings the owner had changed are moved`() {
        val groupsOnly = AppRules.fromOldSettings(AppRules.DEFAULT, null, "off", null)
        assertEquals(AppSettings(true, "off", 0), AppRules.of("com.whatsapp", groupsOnly))
        assertTrue(AppRules.switchedOn(AppRules.fromOldSettings(AppRules.DEFAULT, "", null, null)).isEmpty())
    }

    @Test fun `an old backup moves into the new settings`() {
        val old = """{"app":"sentry","prefs":[{"k":"apps_enabled","t":"s","v":"org.telegram.messenger"},""" +
            """{"k":"group_reply_mode","t":"s","v":"off"},{"k":"cooldown_secs","t":"i","v":15}]}"""
        assertEquals(3, SentryPreferences.restoreJson(old))
        assertEquals(AppSettings(true, "off", 15), AppRules.of("org.telegram.messenger"))
        assertFalse(AppRules.of("com.whatsapp").on)

        val backup = SentryPreferences.backupJson(includeKey = false)
        assertFalse(backup.contains("apps_enabled"))
        SentryPreferences.appSettings.set(AppRules.DEFAULT)
        SentryPreferences.restoreJson(backup)
        assertEquals(AppSettings(true, "off", 15), AppRules.of("org.telegram.messenger"))
    }

    @Test fun `each app has its own settings and tone`() {
        AppRules.set("com.instagram.android", AppSettings(on = true, tone = "friendly"))
        assertEquals("friendly", AppRules.of("com.instagram.android").tone)
        assertEquals("", AppRules.of("com.whatsapp").tone)
        val prompt = ReplyPrompt.build("Instagram", "Neha", false, emptyList(), emptyList(), "friendly").system
        assertTrue(prompt.contains("Communication style: friendly."))
    }
}
