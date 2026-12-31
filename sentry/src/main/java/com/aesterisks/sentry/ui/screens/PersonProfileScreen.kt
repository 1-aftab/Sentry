package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.prefs.Feature
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Policy
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.Status
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.launch

/** One person: their note, nickname, style, own status and their own switches. */
@Composable
fun PersonProfileScreen(key: String) {
    val scope = rememberCoroutineScope()
    var person by remember(key) { mutableStateOf<Person?>(null) }
    var loaded by remember(key) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var aliases by remember(key) { mutableStateOf("") }

    LaunchedEffect(key) {
        val found = People.of(key) ?: People.all().firstOrNull { it.key == key } ?: Person(key, key)
        person = found
        aliases = found.aliases.joinToString("\n")
        loaded = true
    }

    fun save(updated: Person) {
        person = updated
        scope.launch { People.save(updated) }
    }

    val p = person
    SubScreenScaffold(title = p?.name ?: "Person", onBack = { SentryNav.back() }) {
        if (!loaded) {
            JHint("Opening…")
            return@SubScreenScaffold
        }
        if (p == null) return@SubScreenScaffold

        SectionLabel("NAME")
        JCard {
            JField("Name as it appears in chats", p.name) { save(p.copy(name = it.take(60))) }
            JField("What you call them", p.nickname) { save(p.copy(nickname = it.take(40))) }
        }

        SectionLabel("NOTE — ${p.note.length} OF ${People.NOTE_MAX}")
        JCard {
            JField("How you know them, inside jokes…", p.note, singleLine = false) {
                save(p.copy(note = it.take(People.NOTE_MAX)))
            }
            JHint("Used in private chats only, never in a group and never quoted.")
        }

        SectionLabel("STYLE JUST FOR THEM")
        JCard {
            SegmentedRow(People.TONES, p.tone) { save(p.copy(tone = it)) }
            SegmentedRow(People.LANGUAGES.take(3), p.language) { save(p.copy(language = it)) }
            SegmentedRow(People.LANGUAGES.drop(3), p.language) { save(p.copy(language = it)) }
            JHint("Empty means the settings under Me.")
        }

        SectionLabel("WHAT SENTRY DOES HERE")
        JCard {
            Feature.entries.forEach { feature ->
                val own = p.switches[feature.id]
                JSwitch(
                    title = feature.label,
                    subtitle = when {
                        own == null -> "Follows the app · everyone has it ${if (feature.everyone()) "on" else "off"}"
                        else -> "${if (own) "On" else "Off"} · just for ${p.name}"
                    },
                    checked = own ?: feature.everyone(),
                ) { on -> save(Policy.setPerson(p, feature, on)) }
            }
            JHint(
                "A switch here beats the app, and the app beats everyone. Leave one alone and it follows " +
                    "the app it came in.",
            )
            if (p.switches.isNotEmpty()) {
                ApprovalButton("Follow everyone and every app again") { save(p.copy(switches = emptyMap())) }
            }
        }

        SectionLabel("THEIR OWN STATUS")
        JCard {
            JField("Status for this person", p.status, singleLine = false) {
                save(p.copy(status = it.take(Status.MAX_TEXT)))
            }
            SegmentedRow(Status.Expiry.entries.map { it.id to it.label }, Status.Expiry.NEVER.id) { id ->
                save(p.copy(statusUntil = Status.until(Status.Expiry.of(id), System.currentTimeMillis())))
            }
            JHint("A status here wins over the one under Current status. It ends by itself.")
        }

        SectionLabel("OTHER NAMES FOR THIS PERSON")
        JCard {
            JField("One per line", aliases, singleLine = false) {
                aliases = it
                save(p.copy(aliases = it.lines().map(String::trim).filter(String::isNotEmpty).take(People.ALIASES_MAX)))
            }
            JHint("Use this when the same person writes from another app or with another spelling.")
        }

        ApprovalButton("Delete this person", danger = true) { confirmDelete = true }
    }

    if (confirmDelete) {
        JDialog(
            "Delete ${p?.name.orEmpty()}?",
            onDismiss = { confirmDelete = false },
            confirm = "Delete",
            danger = true,
            onConfirm = {
                scope.launch {
                    People.delete(key)
                    confirmDelete = false
                    SentryNav.back()
                }
            },
        ) {
            JHint("Their note, nickname, style and switches are removed. Messages and records stay.")
        }
    }
}
