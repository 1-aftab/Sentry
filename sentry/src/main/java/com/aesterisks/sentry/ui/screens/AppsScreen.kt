package com.aesterisks.sentry.ui.screens

import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.automation.WhatsAppParser
import com.aesterisks.sentry.data.prefs.AppRules
import com.aesterisks.sentry.data.prefs.AppSettings
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JExpander
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** The apps Sentry can answer in. Each has its own page. */
@Composable
fun AppsScreen() {
    val raw by SentryPreferences.appSettings.state.collectAsState()
    val settings = AppRules.parse(raw)
    SubScreenScaffold(title = "Apps", onBack = { SentryNav.back() }) {
        JHint("Sentry only reads and answers messages in the apps that are on.")
        RowCard {
            ChatApps.all.forEachIndexed { i, app ->
                if (i > 0) JDivider()
                val on = settings[app.pkg]?.on == true
                PlainRow(app.name, if (on) "On" else "Off", if (on) Ink.success else Ink.text2) {
                    SentryNav.open(SubScreen.AppPage(app.pkg))
                }
            }
        }
    }
}

@Composable
fun AppPageScreen(pkg: String) {
    val raw by SentryPreferences.appSettings.state.collectAsState()
    val s = AppRules.of(pkg, raw)
    val app = ChatApps.find(pkg) ?: return
    fun save(new: AppSettings) = AppRules.set(pkg, new)

    SubScreenScaffold(title = app.name, onBack = { SentryNav.back() }) {
        JCard {
            JSwitch("Reply in this app", checked = s.on) { save(s.copy(on = it)) }
            Text(app.risk, color = Ink.warning, fontSize = 12.5.sp, lineHeight = 17.sp)
            if (!app.confirmed) JHint("New in Sentry. Watch the first replies here before you rely on it.")
        }

        JCard {
            PlainRow(
                "Every feature",
                if (s.features.isEmpty()) "Follows everyone" else "${s.features.size} set here",
            ) { SentryNav.open(SubScreen.Controls("app:$pkg")) }
        }

        SectionLabel("GROUPS")
        JCard {
            SegmentedRow(listOf("off" to "Never", "directed" to "When meant", "always" to "Always"), s.groups) {
                save(s.copy(groups = it))
            }
            JHint(
                when (s.groups) {
                    "off" -> "Group messages are ignored."
                    "always" -> "Sentry answers every group message."
                    else -> "Sentry answers when a message has your name or your @, and for 3 minutes after its last reply there."
                },
            )
            if (s.groups == "directed") {
                JField("My @ in ${app.name}", s.handle, placeholder = if (app.parser === WhatsAppParser) "Name or phone number" else "@username") {
                    save(s.copy(handle = it.take(120)))
                }
                val names = OwnerProfile.mentionNames(s.handle)
                JHint(if (names.isEmpty()) "Add your @ here, or your name under Me. Until then nothing counts as meant for you." else "Listens for: " + names.joinToString(", "))
            }
        }

        SectionLabel("TONE")
        JCard {
            SegmentedRow(listOf("" to "Same as Me", "casual" to "Casual", "friendly" to "Friendly"), s.tone) { save(s.copy(tone = it)) }
            SegmentedRow(listOf("formal" to "Formal", "professional" to "Professional", "reserved" to "Reserved"), s.tone) {
                save(s.copy(tone = it))
            }
        }

        JExpander(title = "Advanced") {
            JHint("Gap between replies to one person: " + if (s.cooldownSecs == 0) "off" else "${s.cooldownSecs} seconds")
            Slider(
                value = s.cooldownSecs.toFloat(),
                onValueChange = { save(s.copy(cooldownSecs = it.toInt())) },
                valueRange = 0f..120f,
                colors = SliderDefaults.colors(
                    thumbColor = Ink.accent, activeTrackColor = Ink.accent, inactiveTrackColor = Ink.fill,
                ),
            )
            JHint("Messages inside the gap are skipped, not answered later. Off answers every message.")
        }
    }
}
