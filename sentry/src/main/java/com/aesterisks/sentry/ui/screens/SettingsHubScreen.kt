package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Reply
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JSearchField
import com.aesterisks.sentry.ui.components.NavRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** Six organised settings sections + search across them. */
@Composable
fun SettingsHubScreen() {
    var query by remember { mutableStateOf("") }

    data class Entry(
        val title: String,
        val keywords: String,
        val subtitle: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector,
        val screen: SubScreen,
    )

    val entries = listOf(
        Entry(
            "General", "general theme notifications startup preferences",
            "Theme, notifications, startup",
            Icons.Outlined.Layers, SubScreen.General,
        ),
        Entry(
            "AI & Personality", "ai personality gemini api key tone style examples provider",
            "Provider, personality, tone, examples",
            Icons.Outlined.SmartToy, SubScreen.AiPersonality,
        ),
        Entry(
            "Auto-Reply", "automation rules allowlist excluded vip cooldown groups apps quiet hours",
            "Rules, contacts, apps, schedules",
            Icons.Outlined.Reply, SubScreen.AutoReplySettings,
        ),
        Entry(
            "System Authorizations", "system permissions battery accessibility microphone contacts notification access services",
            "Permissions & background services",
            Icons.Outlined.Lock, SubScreen.SystemAuth,
        ),
        Entry(
            "Data & Backup", "data backup export import approval queue reply logs contact notes",
            "Backup, queue, logs, notes",
            Icons.Outlined.Backup, SubScreen.DataBackup,
        ),
        Entry(
            "About", "about version updates credits changelog",
            "Version, updates, credits",
            Icons.Outlined.Info, SubScreen.About,
        ),
    )

    val filtered = remember(query) {
        if (query.isBlank()) entries
        else entries.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.keywords.contains(query, ignoreCase = true) ||
                it.subtitle.contains(query, ignoreCase = true)
        }
    }

    SubScreenScaffold(title = "Settings", onBack = { SentryNav.back() }) {
        JSearchField(query) { query = it }

        if (filtered.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                androidx.compose.material3.Text(
                    "No matches for “$query”",
                    color = Ink.text2,
                )
            }
        } else {
            SectionLabel("SECTIONS")
            RowCard {
                filtered.forEachIndexed { i, e ->
                    if (i > 0) com.aesterisks.sentry.ui.components.JDivider()
                    NavRow(
                        icon = e.icon,
                        title = e.title,
                        subtitle = e.subtitle,
                        onClick = { SentryNav.open(e.screen) },
                    )
                }
            }
        }

        SectionLabel("SHORTCUTS")
        RowCard {
            NavRow(
                icon = Icons.Outlined.Lock,
                title = "Permissions",
                subtitle = "Jump straight to System Authorizations",
                onClick = { SentryNav.open(SubScreen.SystemAuth) },
            )
        }
    }
}
