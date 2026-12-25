package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.prefs.Status
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JExpander
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** What the owner is doing right now. Replies may use it as a fact until it ends. */
@Composable
fun StatusScreen() {
    val on by SentryPreferences.statusEnabled.state.collectAsState()
    val text by SentryPreferences.statusText.state.collectAsState()
    val until by SentryPreferences.statusUntil.state.collectAsState()
    val presetsRaw by SentryPreferences.statusPresets.state.collectAsState()
    val presets = remember(presetsRaw) { Status.presets(presetsRaw) }
    var expiry by remember { mutableStateOf(Status.Expiry.NEVER.id) }

    SubScreenScaffold(title = "Current status", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Use my current status",
                subtitle = "Sentry may tell people what you are doing, and stops when it ends",
                checked = on,
            ) { SentryPreferences.statusEnabled.set(it) }
        }
        if (on) {
            SectionLabel("WHAT YOU ARE DOING")
            JCard {
                JField("Status", text, singleLine = false, placeholder = "In class, will reply later") {
                    SentryPreferences.statusText.set(it.take(Status.MAX_TEXT))
                }
                JHint("${text.length} of ${Status.MAX_TEXT} characters. One line is enough.")
            }

            SectionLabel("PRESETS — TAP TO USE")
            JCard {
                presets.forEach { preset ->
                    Text(
                        preset,
                        color = if (preset == text) Ink.accent else Ink.text,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { SentryPreferences.statusText.set(preset) }
                            .padding(vertical = 6.dp),
                    )
                }
                if (presets.isEmpty()) JHint("Add your own below.")
            }

            SectionLabel("HOW LONG IT LASTS")
            JCard {
                SegmentedRow(Status.Expiry.entries.map { it.id to it.label }, expiry) { expiry = it }
                ApprovalButton(if (text.isBlank()) "Set a status first" else "Start the status") {
                    if (text.isNotBlank()) SentryPreferences.statusUntil.set(Status.until(Status.Expiry.of(expiry), System.currentTimeMillis()))
                }
                JHint(
                    if (until <= System.currentTimeMillis()) "No end: it stays until you change or clear it."
                    else "Now: ${Status.label(until, System.currentTimeMillis())}. Tap Start again to change it.",
                )
                if (text.isNotBlank()) {
                    ApprovalButton("Clear the status") {
                        SentryPreferences.statusText.set("")
                        SentryPreferences.statusUntil.set(0L)
                    }
                }
            }

            SectionLabel("FOR ONE PERSON")
            JCard {
                JHint("A person can have their own status, which wins over this one.")
                ApprovalButton("Open people") { SentryNav.open(SubScreen.People) }
            }

            JExpander("Edit the presets") {
                var lines by remember(presetsRaw) { mutableStateOf(presets.joinToString("\n")) }
                JField("One per line", lines, singleLine = false) {
                    lines = it
                    SentryPreferences.statusPresets.set(Status.savePresets(it.lines()))
                }
            }
        }
    }
}

/** The most replies per chat in an hour, set with a slider. */
@Composable
fun HourlyLimitCard() {
    val limit by SentryPreferences.hourlyLimit.state.collectAsState()
    JCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (limit == 0) "No limit" else "$limit replies", color = Ink.text, fontSize = 15.sp)
            if (limit != 0) {
                Text(
                    "Off",
                    color = Ink.accent,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { SentryPreferences.hourlyLimit.set(0) },
                )
            }
        }
        Slider(
            value = if (limit == 0) 10f else limit.coerceIn(10, 50).toFloat(),
            onValueChange = { SentryPreferences.hourlyLimit.set(it.toInt()) },
            valueRange = 10f..50f,
            steps = 39,
            colors = SliderDefaults.colors(
                thumbColor = Ink.accent,
                activeTrackColor = Ink.accent,
                inactiveTrackColor = Ink.fill,
            ),
        )
        JHint("10 to 50 replies in one chat per hour. Tap Off for no limit.")
        JHint("Two bots can answer each other without end and use up your daily requests. Messages above the limit are skipped, and you are still alerted when one of them looks urgent.")
    }
}
