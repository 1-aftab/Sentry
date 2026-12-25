package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.ChatSummaryRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.ai.Summaries
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.ApprovalButton
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.launch

/** One short summary per chat, updated after a reply. View, edit or clear it here. */
@Composable
fun SummariesScreen() {
    val on by SentryPreferences.summaryEnabled.state.collectAsState()
    val retention by SentryPreferences.summaryRetentionDays.state.collectAsState()
    val scope = rememberCoroutineScope()
    val rows by remember { ActivityLog.dao.watchSummaries() }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<ChatSummaryRow?>(null) }
    var text by remember { mutableStateOf("") }

    SubScreenScaffold(title = "Chat summaries", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Remember each chat",
                subtitle = "Topics, questions already asked and what is still open",
                checked = on,
            ) { SentryPreferences.summaryEnabled.set(it) }
            JHint("A short summary is written after each reply, outside its time budget. It uses one more AI request per reply, and an AI reads it before the next one.")
        }
        if (on) {
            SectionLabel("KEEP A SUMMARY FOR")
            JCard {
                SegmentedRow(
                    Summaries.RETENTION.map { "$it" to if (it == 0) "Forever" else "$it days" },
                    retention.toString(),
                ) {
                    SentryPreferences.summaryRetentionDays.set(it.toInt())
                }
                JHint("Codes, passwords and bank details are never part of a summary.")
            }
            SectionLabel("SAVED SUMMARIES")
            if (rows.isEmpty()) JHint("None yet. They appear after the next reply.")
            JCard {
                rows.forEach { row ->
                    PlainRow(row.chatName.ifBlank { "Chat" }, "Edit") {
                        text = row.summary?.let(SecretBox::decrypt).orEmpty()
                        editing = row
                    }
                }
            }
        }
    }

    val row = editing
    if (row != null) {
        JDialog(
            "Summary of ${row.chatName.ifBlank { "this chat" }}",
            onDismiss = { editing = null },
            confirm = "Save",
            onConfirm = {
                scope.launch {
                    val keep = text.trim().take(Summaries.MAX_CHARS)
                    ActivityLog.dao.putSummary(
                        row.copy(summary = SecretBox.encrypt(keep), updatedAt = System.currentTimeMillis()),
                    )
                    editing = null
                }
            },
            danger = false,
        ) {
            JField("Summary", text, singleLine = false) { text = it.take(Summaries.MAX_CHARS) }
            ApprovalButton("Clear it", danger = true) {
                scope.launch {
                    ActivityLog.dao.deleteSummary(row.chatKey)
                    editing = null
                }
            }
            JHint("What you write here is what the AI reads next time. Keep it short and factual.")
        }
    }
}
