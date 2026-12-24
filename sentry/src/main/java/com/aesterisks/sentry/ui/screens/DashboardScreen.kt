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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.BuildConfig
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.DayStats
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.activity.QuotaLimit
import com.aesterisks.sentry.data.activity.TotalName
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** Stats tab: today's quota day, Gemini quota, all-time WhatsApp totals and recent days. */
@Composable
fun DashboardScreen() {
    val now by rememberNow()
    val today = QuotaClock.dayKey(now)
    val stats by remember(today) { ActivityLog.watchDay(today) }.collectAsState(DayStats())
    val totals by remember { ActivityLog.dao.watchTotals() }.collectAsState(emptyList())
    val days by remember { ActivityLog.watchDays() }.collectAsState(emptyList())
    val listenerConnected by SentryAutoReplyManager.listenerConnected.collectAsState()
    val autoReply by SentryPreferences.autoReplyEnabled.state.collectAsState()
    val listenerEnabled = SentryAutoReplyManager.isNotificationListenerEnabled(LocalContext.current)
    val reset = QuotaClock.nextReset(now)
    fun total(name: String) = (totals.firstOrNull { it.name == name }?.value ?: 0L).toString()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Stats", color = Ink.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Settings",
                color = Ink.text2,
                fontSize = 15.sp,
                modifier = Modifier
                    .clickable { SentryNav.open(SubScreen.SettingsHub) }
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
            )
        }

        Spacer(Modifier.height(26.dp))
        Text(stats.aiReplies.toString(), color = Ink.text, fontSize = 58.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text("AI replies today", color = Ink.text, fontSize = 15.5.sp)
        Text(
            stats.aiRepliesByPlatform.entries.sortedByDescending { it.value }
                .joinToString(" · ") { "${it.key} ${it.value}" }
                .ifEmpty { "Messaging apps and Chat" },
            color = Ink.text2,
            fontSize = 12.5.sp,
        )

        Spacer(Modifier.height(24.dp))
        JDivider()
        DayRows(stats)

        Spacer(Modifier.height(18.dp))
        SectionLabel("GEMINI QUOTA")
        PlainRow("Resets in", countdown(reset - now), valueColor = Ink.text)
        JHint("Daily quota resets at ${clockTime(reset)} your time (midnight Pacific).")
        Spacer(Modifier.height(10.dp))
        JDivider()
        QuotaRows(today)

        Spacer(Modifier.height(18.dp))
        SectionLabel("ALL TIME — WHATSAPP")
        PlainRow("Auto-sent", total(TotalName.WA_AUTO_SENT), valueColor = Ink.text)
        JDivider()
        PlainRow("Deflected or left for you", total(TotalName.WA_SAFETY), valueColor = Ink.text)
        JDivider()
        PlainRow("Skipped", total(TotalName.WA_SKIPPED), valueColor = Ink.text)

        Spacer(Modifier.height(18.dp))
        SectionLabel("DAILY ACTIVITY")
        val recent = days.take(5)
        if (recent.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            JHint("Nothing recorded yet. Counting started with version 1.6.0.")
            Spacer(Modifier.height(8.dp))
        }
        recent.forEach { (day, s) ->
            PlainRow(if (day == today) "Today" else dayTitle(day), dayValue(s)) {
                SentryNav.open(SubScreen.ActivityDay(day, report = false))
            }
            JDivider()
        }
        if (days.size > recent.size) {
            PlainRow("All days", days.size.toString()) { SentryNav.open(SubScreen.ActivityHistory) }
            JDivider()
        }
        PlainRow("Last daily report") {
            SentryNav.open(SubScreen.ActivityDay(QuotaClock.lastCompletedDay(now), report = true))
        }
        JDivider()
        PlainRow("Report, quota and records", "Manage") { SentryNav.open(SubScreen.ActivitySettings) }

        Spacer(Modifier.height(18.dp))
        SectionLabel("STATUS")
        PlainRow("Gemini API key", "Manage") { SentryNav.open(SubScreen.AiPersonality) }
        JDivider()
        PlainRow(
            title = "Notification listener",
            value = when {
                !listenerEnabled -> "Not granted"
                listenerConnected -> "Connected"
                else -> "Waiting"
            },
            valueColor = when {
                !listenerEnabled -> Ink.danger
                listenerConnected -> Ink.success
                else -> Ink.warning
            },
        )
        JDivider()
        PlainRow(
            title = "Auto-reply",
            value = if (autoReply) "On" else "Off",
            valueColor = if (autoReply) Ink.success else Ink.text2,
        )
        JDivider()
        PlainRow(title = "Sentry", value = "v${BuildConfig.VERSION_NAME}")
        Spacer(Modifier.height(16.dp))
    }
}

internal fun dayValue(s: DayStats) = "${s.aiReplies} AI · ${s.apiRequests} API"

/** The counts shown for a day, on the Stats tab and in the daily report. */
@Composable
internal fun DayRows(s: DayStats) {
    PlainRow("API requests used", s.apiRequests.toString(), valueColor = Ink.text)
    JDivider()
    PlainRow("Fallback replies", s.fallbackReplies.toString())
    JDivider()
    PlainRow(
        "Failed API attempts", s.failedAttempts.toString(),
        valueColor = if (s.failedAttempts > 0) Ink.warning else Ink.text2,
    )
    JDivider()
    PlainRow(
        "Flagged messages", s.flagged.toString(),
        valueColor = if (s.flagged > 0) Ink.warning else Ink.text2,
    )
    JDivider()
    PlainRow("Skipped messages", s.skipped.toString())
    if (s.safetyBlocked > 0) {
        JDivider()
        PlainRow("Left for you", s.safetyBlocked.toString())
    }
    if (s.sendFailed > 0) {
        JDivider()
        PlainRow("Not answered, something failed", s.sendFailed.toString(), valueColor = Ink.danger)
    }
    if (s.voiceCalls > 0) {
        JDivider()
        PlainRow("Voice calls", s.voiceCalls.toString())
    }
}

/** Requests per model, with a limit only when Google or the user has given one. */
@Composable
private fun QuotaRows(today: String) {
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val limits by remember(apiKey) { ActivityLog.dao.watchLimits(ActivityLog.keyTag(apiKey)) }
        .collectAsState(emptyList())
    val used by remember(today) { ActivityLog.dao.watchRequestsByModel(today) }.collectAsState(emptyList())

    val models = (GeminiModels.list() + used.map { it.model }).distinct()
        .filter { m -> used.any { it.model == m } || limits.any { it.model == m } }
    models.forEach { model ->
        val limit = limits.firstOrNull { it.model == model }
        val count = used.firstOrNull { it.model == model }?.count ?: 0
        PlainRow(
            model.removePrefix("gemini-"), quotaText(count, limit, today),
            valueColor = if (limit?.exhaustedDay == today) Ink.warning else Ink.text2,
        )
        JDivider()
    }
    Spacer(Modifier.height(8.dp))
    JHint(
        if (limits.any { it.dailyLimit != null }) {
            "Remaining is an estimate. Other apps using the same Google project share this quota."
        } else {
            "Quota limit unknown. Google only reports it once a limit is reached. You can enter yours under Manage."
        },
    )
}

private fun quotaText(used: Int, limit: QuotaLimit?, today: String): String {
    val max = limit?.dailyLimit
    return when {
        limit?.exhaustedDay == today -> if (max != null) "$used used · limit $max reached" else "$used used · limit reached"
        max != null -> "$used of $max · about ${(max - used).coerceAtLeast(0)} left"
        else -> "$used used · limit unknown"
    }
}
