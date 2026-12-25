package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.automation.StopWords
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.ApprovalButton
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** The short messages that need no answer. Checked on the phone, so they cost nothing. */
@Composable
fun StopWordsScreen() {
    val on by SentryPreferences.stopWordsEnabled.state.collectAsState()
    val saved by SentryPreferences.stopWords.state.collectAsState()
    var draft by remember(saved) { mutableStateOf(saved) }

    SubScreenScaffold(title = "Know when to stop", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Leave short replies alone",
                subtitle = "\"ok\", \"hmm\" and \"👍\" do not need an answer",
                checked = on,
            ) { SentryPreferences.stopWordsEnabled.set(it) }
        }
        if (on) {
            SectionLabel("WORDS AND EMOJIS")
            JCard {
                JField("One per line", draft, singleLine = false) {
                    draft = it
                    SentryPreferences.stopWords.set(StopWords.save(it.lines()))
                }
                JHint("${StopWords.list(draft).size} of ${StopWords.MAX} entries. Capitals, punctuation and spacing don't matter.")
                JHint("A message with a question is always answered. So is an \"ok\" that answers a question Sentry asked.")
            }
            ApprovalButton("Back to the suggested list") { SentryPreferences.stopWords.set(StopWords.DEFAULT_TEXT) }
        }
    }
}
