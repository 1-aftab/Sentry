package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.automation.FlagRules
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** What Sentry may answer, for whom and when. */
@Composable
fun RulesScreen() {
    val rules by SentryPreferences.flagRules.state.collectAsState()
    val excluded by SentryPreferences.excludedContacts.state.collectAsState()
    val aiDraft by SentryPreferences.aiDraft.state.collectAsState()
    val statusOn by SentryPreferences.statusEnabled.state.collectAsState()
    val askMe by SentryPreferences.askMeEnabled.state.collectAsState()
    SubScreenScaffold(title = "Rules", onBack = { SentryNav.back() }) {
        RowCard {
            PlainRow("Flagged sentences", FlagRules.parse(rules).size.toString()) { SentryNav.open(SubScreen.FlaggedSentences) }
            JDivider()
            PlainRow("People", peopleLabel(SentryAutoReplyHelper.parseContacts(excluded).size)) { SentryNav.open(SubScreen.People) }
            JDivider()
            PlainRow("Quiet hours and limit", quietHoursLabel()) { SentryNav.open(SubScreen.Schedule) }
            JDivider()
            PlainRow("AI replies", if (aiDraft) "On" else "Off") { SentryNav.open(SubScreen.ReplyMode) }
            JDivider()
            PlainRow("Current status", if (statusOn) "On" else "Off") { SentryNav.open(SubScreen.Status) }
            JDivider()
            PlainRow("Ask me", if (askMe) "On" else "Off") { SentryNav.open(SubScreen.AskMe) }
        }
    }
}

fun peopleLabel(excluded: Int): String = if (excluded == 0) "Everyone" else "Everyone except $excluded"

@Composable
fun quietHoursLabel(): String {
    val on by SentryPreferences.scheduleEnabled.state.collectAsState()
    val start by SentryPreferences.scheduleStart.state.collectAsState()
    val end by SentryPreferences.scheduleEnd.state.collectAsState()
    return if (on) "%02d:00 to %02d:00".format(start, end) else "Off"
}
