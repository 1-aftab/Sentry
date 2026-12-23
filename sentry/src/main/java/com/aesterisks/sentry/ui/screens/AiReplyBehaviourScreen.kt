package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** How replies are written: AI on/off, fallback ladder, last attempt. */
@Composable
fun AiReplyBehaviourScreen() {
    val aiDraft by SentryPreferences.aiDraft.state.collectAsState()
    val template by SentryPreferences.autoReplyTemplate.state.collectAsState()
    val fallback2 by SentryPreferences.fallback2.state.collectAsState()
    val fallback3 by SentryPreferences.fallback3.state.collectAsState()
    val fallback4 by SentryPreferences.fallback4.state.collectAsState()
    val lastAi by SentryAutoReplyManager.lastAiStatus.collectAsState()

    SubScreenScaffold(title = "AI Reply Behaviour", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "AI contextual replies",
                subtitle = "Gemini drafts as you; falls back to replies 1-4 when AI is off",
                checked = aiDraft,
            ) { SentryPreferences.aiDraft.set(it) }
            lastAi?.let { JHint("Last AI attempt: $it") }
        }

        SectionLabel("FALLBACK REPLIES — ROTATE WHEN AI IS OFF OR FAILS")
        JCard {
            JField("Reply 1", template) { SentryPreferences.autoReplyTemplate.set(it.take(220)) }
            JField("Reply 2", fallback2) { SentryPreferences.fallback2.set(it.take(220)) }
            JField("Reply 3", fallback3) { SentryPreferences.fallback3.set(it.take(220)) }
            JField("Reply 4", fallback4) { SentryPreferences.fallback4.set(it.take(220)) }
            JHint("Blank slots are skipped. Reply 1 sends first, then 2-4 rotate.")
        }

        JCard {
            JHint("Personality, tone and writing examples live in Settings → AI & Personality.")
        }
    }
}
