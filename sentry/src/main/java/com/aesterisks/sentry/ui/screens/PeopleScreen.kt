package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.prefs.People
import com.aesterisks.sentry.data.prefs.Person
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import kotlinx.coroutines.launch

private const val RECENT_DAYS = 30L

/** Everyone gets replies, except the people and groups on the exclude list. */
@Composable
fun PeopleScreen() {
    val excluded by SentryPreferences.excludedContacts.state.collectAsState()
    val vip by SentryPreferences.vipContacts.state.collectAsState()
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf<List<Person>>(emptyList()) }
    var recent by remember { mutableStateOf<List<String>>(emptyList()) }
    var newName by remember { mutableStateOf("") }

    suspend fun reload() {
        People.importOldNotes()
        people = People.all()
        recent = runCatching {
            ActivityLog.dao.recentSenders(System.currentTimeMillis() - RECENT_DAYS * 24 * 3_600_000L, 60)
                .map { it.sender }.distinct()
        }.getOrDefault(emptyList())
    }

    LaunchedEffect(Unit) { reload() }

    fun open(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val known = People.find(people, clean)
        if (known == null) {
            scope.launch {
                People.save(Person(key = clean, name = clean))
                SentryNav.open(SubScreen.PersonProfile(clean))
            }
        } else {
            SentryNav.open(SubScreen.PersonProfile(known.key))
        }
    }

    SubScreenScaffold(title = "People", onBack = { SentryNav.back() }) {
        JHint("Sentry replies to everyone, except the names below. People you save here get their own note, style and switches.")

        SectionLabel("PEOPLE")
        JCard {
            JField("Add a person by name", newName) { newName = it }
            if (newName.isNotBlank()) {
                PlainRow("Save \"${newName.trim()}\"") { open(newName); newName = "" }
            }
            JHint("Names are linked by you only. Sentry never merges two names by itself.")
        }
        if (people.isEmpty()) JHint("Nobody saved yet.") else {
            JCard {
                people.forEachIndexed { i, person ->
                    if (i > 0) JDivider()
                    PlainRow(
                        person.name + if (person.nickname.isBlank()) "" else " · ${person.nickname}",
                        person.note.take(28).ifBlank { "Open" },
                    ) { SentryNav.open(SubScreen.PersonProfile(person.key)) }
                }
            }
        }

        SectionLabel("FROM RECENT CHATS")
        JCard {
            if (recent.isEmpty()) {
                JHint("Nobody wrote in the last $RECENT_DAYS days.")
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    recent.take(8).forEach { name ->
                        Text(
                            name,
                            color = Ink.text,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .clickable { open(name) }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                        )
                    }
                }
                JHint("Tap a name to open that person. People who wrote in the last $RECENT_DAYS days.")
            }
        }

        SectionLabel("EXCLUDED — NEVER REPLY")
        JCard {
            JField("People and groups, one per line", excluded, singleLine = false) {
                SentryPreferences.excludedContacts.set(it)
            }
            ImportContactsButton()
            JHint(
                "Write the full name as it appears in the chat. \"Rahul\" does not exclude \"Rahul Sharma\". " +
                    "An excluded person is also ignored in groups, and excluding a group ignores all of it.",
            )
        }

        SectionLabel("VIP — SKIPS THE COOLDOWN")
        JCard {
            JField("Names, one per line", vip, singleLine = false) { SentryPreferences.vipContacts.set(it) }
        }

        SectionLabel("MOVE OLD NOTES")
        RowCard {
            PlainRow("Notes from older versions", "Import") {
                scope.launch {
                    People.importOldNotes()
                    people = People.all()
                }
            }
        }
        JHint("Notes saved before 1.9.0 are copied into people automatically, and each one is kept.")
    }
}
