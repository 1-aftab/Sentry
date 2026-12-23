package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** Supported apps (per-app toggles) and group-chat behaviour. */
@Composable
fun AppsGroupsScreen() {
    val appsRaw by SentryPreferences.appsEnabled.state.collectAsState()
    val groupMode by SentryPreferences.groupReplyMode.state.collectAsState()

    val appOptions = listOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "com.instagram.android" to "Instagram",
    )
    val selectedApps = appsRaw.split(',')
        .map { it.trim() }.filter { it.isNotBlank() }.toSet()

    SubScreenScaffold(title = "Apps & Groups", onBack = { SentryNav.back() }) {
        SectionLabel("APPS SENTRY READS")
        JCard {
            FlowCheckRow(appOptions, selectedApps) { pkg, on ->
                val next = if (on) selectedApps + pkg else selectedApps - pkg
                SentryPreferences.appsEnabled.set(next.joinToString(","))
            }
            JHint("WhatsApp is always on. Others use the same quick-reply notifications.")
        }

        SectionLabel("GROUP CHATS")
        JCard {
            SegmentedRow(
                options = listOf(
                    "off" to "Off",
                    "directed" to "Directed",
                    "always" to "Always",
                ),
                selected = groupMode,
            ) { SentryPreferences.groupReplyMode.set(it) }
            JHint("Directed = only @mentions or threads you recently replied in.")
        }
    }
}
