package com.aesterisks.sentry.ui.screens

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import java.util.Calendar

/** Daily report time, Gemini limits, and how long records are kept. */
@Composable
fun ActivitySettingsScreen() {
    val context = LocalContext.current
    val reportOn by SentryPreferences.reportEnabled.state.collectAsState()
    val reportTime by SentryPreferences.reportTime.state.collectAsState()
    val retention by SentryPreferences.retentionDays.state.collectAsState()
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    SubScreenScaffold(title = "Report, quota and records", onBack = { SentryNav.back() }) {
        SectionLabel("DAILY REPORT")
        JCard {
            JSwitch(
                title = "Daily report notification",
                subtitle = "Covers the last full quota day. Counts only, no message text",
                checked = reportOn,
            ) { DailyReport.update(context, it, reportTime) }
            if (reportOn) PlainRow("Time", minuteLabel(reportTime), valueColor = Ink.text) { pickTime = true }
        }

        SectionLabel("GEMINI DAILY LIMITS")
        LimitFields()

        SectionLabel("KEEP RECORDS FOR")
        JCard {
            SegmentedRow(
                options = listOf("7" to "7 days", "30" to "30 days", "90" to "90 days", "0" to "Forever"),
                selected = retention.toString(),
            ) {
                SentryPreferences.retentionDays.set(it.toInt())
                ActivityLog.applyRetention()
            }
            JHint(
                "Older records and chat memory are deleted automatically. Message text is encrypted on " +
                    "this phone and left out of phone backups. All-time totals always stay.",
            )
            ApprovalButton("Delete all records", danger = true) { confirmDelete = true }
        }
    }

    if (pickTime) {
        TimeDialog(reportTime, onDismiss = { pickTime = false }) { DailyReport.update(context, true, it) }
    }
    if (confirmDelete) {
        DeleteDialog(
            "Delete all records?",
            "Every activity record and the memory of every chat are removed for good. All-time totals stay.",
            onDismiss = { confirmDelete = false },
        ) { ActivityLog.deleteAll() }
    }
}

@Composable
private fun LimitFields() {
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val saved by remember(apiKey) { ActivityLog.dao.watchLimits(ActivityLog.keyTag(apiKey)) }.collectAsState(null)
    val limits = saved ?: return
    JCard {
        JHint(
            "Optional. Your limits are listed in Google AI Studio. Sentry also learns a limit by itself " +
                "when Google reports it. Leave a field empty if you don't know it.",
        )
        GeminiApi.MODELS.forEach { model ->
            val limit = limits.firstOrNull { it.model == model }
            // A new value from Google replaces the text, but the user's own typing never does.
            key(apiKey, model, limit?.dailyLimit.takeIf { limit?.fromGoogle == true }) {
                var text by remember { mutableStateOf(limit?.dailyLimit?.toString().orEmpty()) }
                JField(
                    "$model — requests per day" + if (limit?.fromGoogle == true) " (from Google)" else "",
                    text, numeric = true, placeholder = "Unknown",
                ) { typed ->
                    text = typed.filter(Char::isDigit).take(7)
                    ActivityLog.setLimit(model, text.toIntOrNull()?.takeIf { it > 0 })
                }
            }
        }
    }
}

private fun minuteLabel(minutes: Int): String = clockTime(
    Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, minutes / 60)
        set(Calendar.MINUTE, minutes % 60)
    }.timeInMillis,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(minutes: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.card,
        text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * 60 + state.minute); onDismiss() }) {
                Text("Save", color = Ink.accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Ink.text2) } },
    )
}
