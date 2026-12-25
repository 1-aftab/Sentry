package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.automation.Corrections
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import kotlinx.coroutines.launch
import java.util.Locale

/** Every recent message with what Sentry did, and when each app last sent one. */
@Composable
fun LiveFeedScreen() {
    val items by LiveFeed.items.collectAsState()
    val seenJson by SentryPreferences.lastSeen.state.collectAsState()
    val seen = remember(seenJson) { LiveFeed.lastSeen(seenJson).entries.sortedByDescending { it.value } }
    val scope = rememberCoroutineScope()
    val waiting by remember { ActivityLog.dao.watchQuestions() }.collectAsState(emptyList())
    var correcting by remember { mutableStateOf<LiveFeed.Item?>(null) }
    var mine by remember { mutableStateOf("") }
    var theirs by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<String?>(null) }

    SubScreenScaffold(title = "Live replies", onBack = { SentryNav.back() }) {
        SectionLabel("LAST MESSAGE SEEN")
        if (seen.isEmpty()) JHint("None since you installed this version.")
        Column {
            seen.forEach { (app, at) -> PlainRow(app, dateTime(at), valueColor = Ink.text) }
        }
        JHint("If a new message doesn't change this time, its app didn't show a notification that Sentry can read.")

        if (waiting.isNotEmpty()) {
            SectionLabel("WAITING FOR YOUR ANSWER")
            PlainRow("Sentry asked you for a fact", waiting.size.toString(), valueColor = Ink.accent) {
                SentryNav.open(SubScreen.AskMe)
            }
        }

        SectionLabel("RECENT")
        JHint("The first time is from the message to the reply. The AI line shows who was asked and how long each one took.")
        JHint("On a sent reply, \"Would have said\" saves your own wording for next time. Nothing is sent by it.")
        saved?.let { JHint(it) }
        if (items.isEmpty()) JHint("Nothing in the last 24 hours.")
        Column {
            items.forEach { item ->
                LiveRow(item, onCorrect = if (item.stage == LiveFeed.Stage.SENT) {
                    { correcting = item; mine = ""; theirs = "" }
                } else {
                    null
                })
                JDivider()
            }
            PlainRow("Older records") { SentryNav.open(SubScreen.ActivityHistory) }
        }
    }

    val item = correcting
    if (item != null) {
        JDialog(
            "What would you have said?",
            onDismiss = { correcting = null },
            confirm = "Save",
            onConfirm = {
                scope.launch {
                    val ok = Corrections.save(item.sender.take(60), theirs, mine)
                    saved = if (ok) "Saved. It is used as an example for ${item.sender}." else "Write your reply first."
                    if (ok) correcting = null
                }
            },
        ) {
            JHint("${item.sender} · ${item.app}. Only your wording is used, as an example of how you write.")
            JField("When they said (optional)", theirs) { theirs = it.take(200) }
            JField("I would have said", mine) { mine = it.take(Corrections.MAX_CHARS) }
        }
    }
}

@Composable
internal fun LiveRow(item: LiveFeed.Item, onCorrect: (() -> Unit)? = null) {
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
            if (onCorrect != null) {
                Text(
                    "Would have said",
                    color = Ink.accent,
                    fontSize = 12.5.sp,
                    modifier = Modifier.clickable(onClick = onCorrect).padding(top = 4.dp),
                )
            }
        }
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
