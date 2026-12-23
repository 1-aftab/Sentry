package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JExpander
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** Who receives replies: allowlist, exclude, VIP + raw editing (auto-send is the tab-level switch). */
@Composable
fun WhoGetsRepliesScreen() {
    val onlyAllowed by SentryPreferences.onlyAllowedContacts.state.collectAsState()
    val allowedRaw by SentryPreferences.allowedContacts.state.collectAsState()
    val excludedRaw by SentryPreferences.excludedContacts.state.collectAsState()
    val vipRaw by SentryPreferences.vipContacts.state.collectAsState()

    SubScreenScaffold(title = "Who Gets Replies", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Allowlist only",
                subtitle = "Reply only to people added below",
                checked = onlyAllowed,
            ) { SentryPreferences.onlyAllowedContacts.set(it) }
        }

        SectionLabel("ALLOWLIST")
        JCard {
            if (allowedRaw.isBlank()) {
                JHint("Empty — everyone can get replies (unless allowlist-only is on).")
            } else {
                JHint(allowedRaw.replace("\n", " · "))
            }
            ImportContactsButton()
        }

        SectionLabel("EXCLUDED — NEVER REPLY")
        JCard {
            if (excludedRaw.isBlank()) JHint("Nobody excluded.") else {
                JHint(excludedRaw.replace("\n", " · "))
            }
            ImportContactsButton()
        }

        SectionLabel("VIP — INSTANT, BYPASSES COOLDOWN")
        JCard {
            JField("VIP names (comma or newline)", vipRaw, singleLine = false) {
                SentryPreferences.vipContacts.set(it)
            }
            JHint("VIPs reply instantly, even during cooldown.")
        }

        JExpander(title = "Advanced — raw list editing") {
            JField("Allowlist (raw)", allowedRaw, singleLine = false) {
                SentryPreferences.allowedContacts.set(it)
            }
            JField("Excluded (raw)", excludedRaw, singleLine = false) {
                SentryPreferences.excludedContacts.set(it)
            }
            JField("VIP (raw)", vipRaw, singleLine = false) {
                SentryPreferences.vipContacts.set(it)
            }
        }
    }
}
