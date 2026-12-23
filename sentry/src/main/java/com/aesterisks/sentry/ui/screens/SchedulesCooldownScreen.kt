package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
    val scheduleOn by SentryPreferences.scheduleEnabled.state.collectAsState()
    val scheduleStart by SentryPreferences.scheduleStart.state.collectAsState()
    val scheduleEnd by SentryPreferences.scheduleEnd.state.collectAsState()

    SubScreenScaffold(title = "Schedules & Cooldown", onBack = { SentryNav.back() }) {
        SectionLabel("ANTI-LOOP COOLDOWN")
        JCard {
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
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
                steps = 119,
                colors = SliderDefaults.colors(
                    thumbColor = Ink.accent,
                    activeTrackColor = Ink.accent,
                    inactiveTrackColor = Ink.fill,
                ),
            )
            JHint("0 = reply to every message. Default 120s.")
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
                JHint("OTP/bank messages still hold for approval, any hour.")
            }
        }
    }
}
