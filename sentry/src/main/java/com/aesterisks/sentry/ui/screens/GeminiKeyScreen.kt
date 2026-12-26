package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** The one key the app is built around. Stored like any other setting, never logged. */
@Composable
fun GeminiKeyScreen() {
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    SubScreenScaffold(title = "Gemini key", onBack = { SentryNav.back() }) {
        JCard {
            JField("Gemini API key (AI Studio)", apiKey, secret = true) { SentryPreferences.liveApiKey.set(it.trim()) }
            JHint(
                "Used for replies, chat and voice calls. It stays in Sentry's private storage, " +
                    "is left out of phone backups and is never written to a log.",
            )
        }
        RowCard {
            PlainRow("Models") { SentryNav.open(SubScreen.Models) }
            JDivider()
            PlainRow("Test the models") { SentryNav.open(SubScreen.Models) }
        }
        JHint("Without a key, only your fallback replies can be sent.")
    }
}
