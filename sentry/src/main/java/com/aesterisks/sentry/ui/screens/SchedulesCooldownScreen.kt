package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold

/** Pacing and quiet hours. */
@Composable
fun SchedulesCooldownScreen() {
    val cooldownSecs by SentryPreferences.cooldownSecs.state.collectAsState()
    val pauseMins by SentryPreferences.pauseMins.state.collectAsState()
    val scheduleOn by SentryPreferences.scheduleEnabled.state.collectAsState()
    val scheduleStart by SentryPreferences.scheduleStart.state.collectAsState()
    val scheduleEnd by SentryPreferences.scheduleEnd.state.collectAsState()

    SubScreenScaffold(title = "Schedules & Cooldown", onBack = { SentryNav.back() }) {
        SectionLabel("COOLDOWN")
        JCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Gap between replies to one person", color = Ink.text, fontSize = 14.5.sp)
                Text(
                    if (cooldownSecs == 0) "Off" else "${cooldownSecs}s",
                    color = Ink.accent, fontSize = 14.sp,
                )
            }
            Slider(
                value = cooldownSecs.toFloat(),
                onValueChange = { SentryPreferences.cooldownSecs.set(it.toInt()) },
                valueRange = 0f..120f,
                colors = SliderDefaults.colors(
                    thumbColor = Ink.accent,
                    activeTrackColor = Ink.accent,
                    inactiveTrackColor = Ink.fill,
                ),
            )
            JHint("Off answers every message. If the other person also uses a bot, the two can keep answering each other, so set a gap if that happens.")
        }

        SectionLabel("WHEN YOU ANSWER YOURSELF")
        JCard {
            SegmentedRow(
                options = listOf("0" to "Off", "5" to "5 min", "15" to "15 min", "30" to "30 min"),
                selected = pauseMins.toString(),
            ) { SentryPreferences.pauseMins.set(it.toInt()) }
            JHint(
                "Sentry leaves a chat alone for this long after you open it or reply in it. " +
                    "Other chats keep getting replies. Needs Android 8 or newer.",
            )
        }

        SectionLabel("QUIET HOURS")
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
    }
}
