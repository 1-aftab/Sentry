package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.automation.Intros
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Up to four greetings, sent before the first answer in a private chat. They work without an AI. */
@Composable
fun IntrosScreen() {
    val on by SentryPreferences.introEnabled.state.collectAsState()
    val first by SentryPreferences.intro1.state.collectAsState()
    val second by SentryPreferences.intro2.state.collectAsState()
    val third by SentryPreferences.intro3.state.collectAsState()
    val fourth by SentryPreferences.intro4.state.collectAsState()
    val quiet by SentryPreferences.introQuietHours.state.collectAsState()
    val owner by SentryPreferences.ownerName.state.collectAsState()

    SubScreenScaffold(title = "Intro messages", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Greet people first",
                subtitle = "One short hello before the first answer, or after a long silence",
                checked = on,
            ) { SentryPreferences.introEnabled.set(it) }
        }
        if (on) {
            SectionLabel("THE GREETINGS — THEY TAKE TURNS")
            JCard {
                JField("Greeting 1", first, singleLine = false) { SentryPreferences.intro1.set(it.take(Intros.MAX_CHARS)) }
                JField("Greeting 2", second, singleLine = false) { SentryPreferences.intro2.set(it.take(Intros.MAX_CHARS)) }
                JField("Greeting 3", third, singleLine = false) { SentryPreferences.intro3.set(it.take(Intros.MAX_CHARS)) }
                JField("Greeting 4", fourth, singleLine = false, placeholder = "Leave empty to use three") {
                    SentryPreferences.intro4.set(it.take(Intros.MAX_CHARS))
                }
                JHint("\"{name}\" becomes your name${if (owner.isBlank()) ", which you set under Me" else ", $owner"}. Empty lines are skipped.")
            }

            SectionLabel("AFTER HOW MANY QUIET HOURS")
            JCard {
                SegmentedRow(listOf(2, 6, 12, 24).map { "$it" to "$it h" }, "$quiet") {
                    SentryPreferences.introQuietHours.set(it.toInt())
                }
                JHint("The greeting goes out on someone's first message, and again after this many quiet hours. Private chats only.")
                JHint("Until the chat settles or you answer yourself, replies say they come from your assistant. Your own name is never claimed.")
            }

            JHint("Every greeting is one more message in that chat, so it counts towards the hourly limit.")
        }
    }
}
