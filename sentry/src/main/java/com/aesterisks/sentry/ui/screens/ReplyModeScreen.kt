package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.automation.FallbackRule
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** How replies are written: AI on/off, fallback ladder, last attempt. */
@Composable
fun ReplyModeScreen() {
    val aiDraft by SentryPreferences.aiDraft.state.collectAsState()
    val template by SentryPreferences.autoReplyTemplate.state.collectAsState()
    val fallback2 by SentryPreferences.fallback2.state.collectAsState()
    val fallback3 by SentryPreferences.fallback3.state.collectAsState()
    val fallback4 by SentryPreferences.fallback4.state.collectAsState()
    val gap by SentryPreferences.fallbackGapMins.state.collectAsState()
    val lastAi by SentryAutoReplyManager.lastAiStatus.collectAsState()
    val askMe by SentryPreferences.askMeEnabled.state.collectAsState()
    val stop by SentryPreferences.stopWordsEnabled.state.collectAsState()
    val statusOn by SentryPreferences.statusEnabled.state.collectAsState()
    val statusText by SentryPreferences.statusText.state.collectAsState()
    val summaryOn by SentryPreferences.summaryEnabled.state.collectAsState()
    val correctionsOn by SentryPreferences.correctionsEnabled.state.collectAsState()
    val introOn by SentryPreferences.introEnabled.state.collectAsState()

    SubScreenScaffold(title = "AI replies", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Write replies with AI",
                subtitle = "The AI reads each message, decides what to do and writes as you",
                checked = aiDraft,
            ) { SentryPreferences.aiDraft.set(it) }
            PlainRow("Backup providers") { SentryNav.open(SubScreen.Providers) }
            JDivider()
            PlainRow("Ask me when a fact is missing", if (askMe) "On" else "Off") { SentryNav.open(SubScreen.AskMe) }
            JDivider()
            PlainRow("Know when to stop", if (stop) "On" else "Off") { SentryNav.open(SubScreen.StopWords) }
            lastAi?.let { JHint("Last AI attempt: $it") }
        }

        SectionLabel("WHAT SENTRY KNOWS")
        RowCard {
            PlainRow("Current status", if (statusOn) statusText.ifBlank { "On" } else "Off") { SentryNav.open(SubScreen.Status) }
            JDivider()
            PlainRow("Chat summaries", if (summaryOn) "On" else "Off") { SentryNav.open(SubScreen.Summaries) }
            JDivider()
            PlainRow("Corrections", if (correctionsOn) "On" else "Off") { SentryNav.open(SubScreen.Corrections) }
            JDivider()
            PlainRow("Intro messages", if (introOn) "On" else "Off") { SentryNav.open(SubScreen.Intros) }
            JDivider()
            PlainRow("People", "Notes and switches") { SentryNav.open(SubScreen.People) }
        }

        SectionLabel("FALLBACK REPLIES")
        JCard {
            JField("Reply 1", template) { SentryPreferences.autoReplyTemplate.set(it.take(220)) }
            JField("Reply 2", fallback2) { SentryPreferences.fallback2.set(it.take(220)) }
            JField("Reply 3", fallback3) { SentryPreferences.fallback3.set(it.take(220)) }
            JField("Reply 4", fallback4) { SentryPreferences.fallback4.set(it.take(220)) }
            JHint(
                "Sent in turn when no AI answers within 10 seconds, when its reply was not safe to send, or when AI is off. " +
                    "If the message looks urgent, you get an alert instead.",
            )
        }

        SectionLabel("TIME BETWEEN FALLBACK REPLIES")
        JCard {
            SegmentedRow(FallbackRule.GAPS.map { "$it" to if (it == 0) "Off" else "$it min" }, "$gap") {
                SentryPreferences.fallbackGapMins.set(it.toInt())
            }
            JHint(
                if (gap == 0) "A fallback reply is sent every time, even several in a row to the same person."
                else "Each chat gets at most one fallback reply in $gap minutes. Until then nothing is sent" +
                    if (aiDraft) " and you get a notification." else ".",
            )
        }
    }
}
