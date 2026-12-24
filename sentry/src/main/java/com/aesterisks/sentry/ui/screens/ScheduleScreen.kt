package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** Hours without replies, and the most replies per chat. */
@Composable
fun ScheduleScreen() {
    val scheduleOn by SentryPreferences.scheduleEnabled.state.collectAsState()
    val scheduleStart by SentryPreferences.scheduleStart.state.collectAsState()
    val scheduleEnd by SentryPreferences.scheduleEnd.state.collectAsState()
    val limit by SentryPreferences.hourlyLimit.state.collectAsState()

    SubScreenScaffold(title = "Quiet hours and limit", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Pause replies at night",
                subtitle = "No auto-replies inside the window below",
                checked = scheduleOn,
            ) { SentryPreferences.scheduleEnabled.set(it) }
            if (scheduleOn) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HourPicker("From", scheduleStart) { SentryPreferences.scheduleStart.set(it) }
                    HourPicker("Until", scheduleEnd) { SentryPreferences.scheduleEnd.set(it) }
                }
                JHint("Messages that arrive in this window are counted as skipped.")
            }
        }

        SectionLabel("MOST REPLIES PER HOUR IN ONE CHAT")
        JCard {
            SegmentedRow(listOf(0, 10, 15, 20).map { "$it" to if (it == 0) "No limit" else "$it" }, "$limit") {
                SentryPreferences.hourlyLimit.set(it.toInt())
            }
            SegmentedRow(listOf(30, 40, 50).map { "$it" to "$it" }, "$limit") { SentryPreferences.hourlyLimit.set(it.toInt()) }
            JHint("Two bots can answer each other without end and use up your daily Gemini requests. A limit stops that. Messages above it are skipped.")
        }
    }
}
