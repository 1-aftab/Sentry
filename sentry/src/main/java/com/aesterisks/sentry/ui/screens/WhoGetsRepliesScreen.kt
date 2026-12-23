package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Everyone gets replies, except the people and groups on the exclude list. */
@Composable
fun WhoGetsRepliesScreen() {
    val excluded by SentryPreferences.excludedContacts.state.collectAsState()
    val vip by SentryPreferences.vipContacts.state.collectAsState()

    SubScreenScaffold(title = "Who Gets Replies", onBack = { SentryNav.back() }) {
        JHint("Sentry replies to everyone, except the names below.")

        SectionLabel("EXCLUDED — NEVER REPLY")
        JCard {
            JField("People and groups, one per line", excluded, singleLine = false) {
                SentryPreferences.excludedContacts.set(it)
            }
            ImportContactsButton()
            JHint(
                "Write the full name as it appears in the chat. \"Rahul\" does not exclude \"Rahul Sharma\". " +
                    "An excluded person is also ignored in groups, and excluding a group ignores all of it.",
            )
        }

        SectionLabel("VIP — SKIPS THE COOLDOWN")
        JCard {
            JField("Names, one per line", vip, singleLine = false) { SentryPreferences.vipContacts.set(it) }
        }
    }
}
