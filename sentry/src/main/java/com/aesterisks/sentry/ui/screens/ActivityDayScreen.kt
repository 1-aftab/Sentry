package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.activity.ActivityEvent
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.activity.DayStats
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val LIST_LIMIT = 2_000

private val FLAGGED = listOf(EventType.FLAGGED)

/** Flagged messages have their own list, and "auto-sent" repeats the reply it belongs to. */
private val TIMELINE = listOf(
    EventType.AI_REPLY, EventType.FALLBACK_REPLY, EventType.SAFETY_REPLY, EventType.API_REQUEST,
    EventType.SKIPPED, EventType.SAFETY_BLOCKED, EventType.SEND_FAILED, EventType.VOICE_CALL,
)

/** One quota day: its counts, flagged messages and every record. Also the daily report. */
@Composable
fun ActivityDayScreen(screen: SubScreen.ActivityDay) {
    val now by rememberNow()
    val today = QuotaClock.dayKey(now)
    val day = screen.day
    val stats by remember(day) { ActivityLog.watchDay(day) }.collectAsState(DayStats())
    val todayStats by remember(today) { ActivityLog.watchDay(today) }.collectAsState(DayStats())
    val flagged by remember(day) { ActivityLog.dao.watchEvents(day, FLAGGED, LIST_LIMIT) }.collectAsState(emptyList())
    val timeline by remember(day) { ActivityLog.dao.watchEvents(day, TIMELINE, LIST_LIMIT) }.collectAsState(emptyList())
    var confirmDelete by remember { mutableStateOf(false) }

    SubScreenScaffold(
        title = if (screen.report) "Daily report" else if (day == today) "Today" else dayTitle(day),
        onBack = { SentryNav.back() },
        scrollable = false,
    ) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (screen.report && day != today) {
                item {
                    SectionLabel("TODAY SO FAR")
                    Spacer(Modifier.height(6.dp))
                    Text(DailyReport.summary(todayStats), color = Ink.text, fontSize = 14.5.sp)
                    Spacer(Modifier.height(20.dp))
                }
            }
            item {
                if (screen.report) SectionLabel(dayTitle(day).uppercase())
                Spacer(Modifier.height(6.dp))
                Text(stats.aiReplies.toString(), color = Ink.text, fontSize = 46.sp, fontWeight = FontWeight.Bold)
                Text("AI replies", color = Ink.text, fontSize = 15.5.sp)
                JHint(daySpan(day))
                Spacer(Modifier.height(16.dp))
                JDivider()
                DayRows(stats)
                Spacer(Modifier.height(18.dp))
            }
            item { SectionLabel("FLAGGED MESSAGES") }
            if (flagged.isEmpty()) item { EmptyHint("No flagged messages.") }
            items(flagged, key = { it.id }) { EventRow(it) }
            item {
                Spacer(Modifier.height(18.dp))
                SectionLabel("ACTIVITY")
            }
            if (timeline.isEmpty()) item { EmptyHint("No activity recorded.") }
            items(timeline, key = { it.id }) { EventRow(it) }
            if (timeline.size == LIST_LIMIT) item { EmptyHint("Showing the latest $LIST_LIMIT records.") }
            if (!stats.isEmpty) {
                item {
                    Spacer(Modifier.height(18.dp))
                    ApprovalButton("Delete this day", danger = true) { confirmDelete = true }
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }

    if (confirmDelete) {
        DeleteDialog(
            "Delete this day?",
            "Its records and chat memory are removed for good. All-time totals stay.",
            onDismiss = { confirmDelete = false },
        ) { ActivityLog.deleteDay(day) }
    }
}

/** Every day that has records. */
@Composable
fun ActivityHistoryScreen() {
    val days by remember { ActivityLog.watchDays() }.collectAsState(emptyList())
    val now by rememberNow()
    val today = QuotaClock.dayKey(now)
    SubScreenScaffold(title = "Daily activity", onBack = { SentryNav.back() }, scrollable = false) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (days.isEmpty()) item { EmptyHint("No activity recorded.") }
            items(days, key = { it.first }) { (day, stats) ->
                PlainRow(if (day == today) "Today" else dayTitle(day), dayValue(stats)) {
                    SentryNav.open(SubScreen.ActivityDay(day, report = false, parent = SubScreen.ActivityHistory))
                }
                JDivider()
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Spacer(Modifier.height(8.dp))
    JHint(text)
}

/** One record. The message text is only decrypted after a tap. */
@Composable
private fun EventRow(event: ActivityEvent) {
    var open by remember(event.id) { mutableStateOf(false) }
    val hasText = event.content != null || event.reply != null
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (hasText) it.clickable { open = !open } else it }
            .padding(vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOf(eventLabel(event.type), event.sender).filter { it.isNotBlank() }.joinToString(" · "),
                color = eventColor(event), fontSize = 14.5.sp, maxLines = 1, modifier = Modifier.weight(1f),
            )
            Text(clockTime(event.ts), color = Ink.text2, fontSize = 12.5.sp)
        }
        Text(eventDetail(event), color = Ink.text2, fontSize = 12.5.sp)
        if (open) EventText(event)
        if (event.type == EventType.FLAGGED) {
            val reviewed = event.reviewedAt
            if (reviewed != null) {
                Text("Reviewed at ${clockTime(reviewed)}", color = Ink.success, fontSize = 12.5.sp)
            } else {
                Text(
                    "Mark reviewed",
                    color = Ink.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { ActivityLog.markReviewed(event.id) }
                        .padding(vertical = 6.dp),
                )
            }
        }
    }
    JDivider()
}

@Composable
private fun EventText(event: ActivityEvent) {
    val texts by produceState<Pair<String?, String?>?>(null, event.id) {
        value = withContext(Dispatchers.IO) {
            SecretBox.decrypt(event.content) to SecretBox.decrypt(event.reply)
        }
    }
    val (message, reply) = texts ?: return
    if (message == null && reply == null) JHint("This text can't be read on this phone any more.")
    message?.let { Text(it, color = Ink.text, fontSize = 13.5.sp) }
    reply?.let { Text("Reply: $it", color = Ink.text2, fontSize = 13.5.sp) }
}

private fun eventDetail(e: ActivityEvent): String {
    val details = when (e.type) {
        EventType.API_REQUEST -> listOf(
            e.model,
            "attempt ${e.attempt}",
            when (e.outcome) {
                Outcome.OK -> "worked"
                Outcome.CANCELLED -> "stopped, ${e.reason}"
                else -> "failed, ${e.reason}"
            },
        )
        else -> listOf(e.reason, e.model)
    }
    return (listOf(e.platform) + details).filter { it.isNotBlank() }.joinToString(" · ")
}

private fun eventColor(e: ActivityEvent): Color = when {
    e.type == EventType.FLAGGED -> Ink.warning
    e.type == EventType.SEND_FAILED -> Ink.danger
    e.outcome == Outcome.FAILED || e.outcome == Outcome.NO_CONNECTION -> Ink.warning
    else -> Ink.text
}

@Composable
internal fun DeleteDialog(title: String, text: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.card,
        title = { Text(title, color = Ink.text, fontSize = 17.sp) },
        text = { JHint(text) },
        confirmButton = {
            TextButton(onClick = { onDelete(); onDismiss() }) { Text("Delete", color = Ink.danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Ink.text2) } },
    )
}
