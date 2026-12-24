package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import java.util.Locale

/** Every recent message with what Sentry did, and when each app last sent one. */
@Composable
fun LiveFeedScreen() {
    val items by LiveFeed.items.collectAsState()
    val seenJson by SentryPreferences.lastSeen.state.collectAsState()
    val seen = remember(seenJson) { LiveFeed.lastSeen(seenJson).entries.sortedByDescending { it.value } }

    SubScreenScaffold(title = "Live replies", onBack = { SentryNav.back() }) {
        SectionLabel("LAST MESSAGE SEEN")
        if (seen.isEmpty()) JHint("None since you installed this version.")
        Column {
            seen.forEach { (app, at) -> PlainRow(app, dateTime(at), valueColor = Ink.text) }
        }
        JHint("If a new message doesn't change this time, its app didn't show a notification that Sentry can read.")

        SectionLabel("RECENT")
        JHint("The first time is from the message to the reply. The AI line shows who was asked and how long each one took.")
        if (items.isEmpty()) JHint("Nothing in the last 24 hours.")
        Column {
            items.forEach {
                LiveRow(it)
                JDivider()
            }
            PlainRow("Older records") { SentryNav.open(SubScreen.ActivityHistory) }
        }
    }
}

@Composable
internal fun LiveRow(item: LiveFeed.Item) {
    val (label, color) = when (item.stage) {
        LiveFeed.Stage.RECEIVED -> "Received" to Ink.text
        LiveFeed.Stage.WRITING -> "Writing…" to Ink.accent
        LiveFeed.Stage.SENT -> "Sent" to Ink.success
        LiveFeed.Stage.SKIPPED -> "Skipped" to Ink.text2
        LiveFeed.Stage.FAILED -> "Not answered" to Ink.danger
    }
    val took = item.tookMs?.let { String.format(Locale.US, "in %.1f s", it / 1000.0) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.sender, color = Ink.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            JHint(listOfNotNull(item.app, clockTime(item.at), took, item.detail.ifBlank { null }).joinToString(" · "))
            if (item.ai.isNotEmpty()) JHint("AI: ${item.ai}")
        }
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
