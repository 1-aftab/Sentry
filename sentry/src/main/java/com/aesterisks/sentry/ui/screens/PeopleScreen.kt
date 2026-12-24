package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import org.json.JSONObject

/** Everyone gets replies, except the people and groups on the exclude list. */
@Composable
fun PeopleScreen() {
    val excluded by SentryPreferences.excludedContacts.state.collectAsState()
    val vip by SentryPreferences.vipContacts.state.collectAsState()

    SubScreenScaffold(title = "People", onBack = { SentryNav.back() }) {
        JHint("Sentry replies to everyone, except the names below.")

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

        SectionLabel("PRIVATE NOTES")
        NotesCard()
    }
}

@Composable
private fun NotesCard() {
    val notesRaw by SentryPreferences.contactNotes.state.collectAsState()
    var nameField by remember { mutableStateOf("") }
    var noteField by remember { mutableStateOf("") }
    val notes = runCatching { JSONObject(notesRaw) }.getOrNull()

    JCard(title = "NOTES THE AI REMEMBERS") {
        JField("Contact name", nameField) { nameField = it }
        JField("Note — how you know them, inside jokes…", noteField, singleLine = false) {
            noteField = it
        }
        ApprovalButton("Save note") {
            val key = nameField.trim()
            if (key.isNotBlank() && noteField.isNotBlank()) {
                val obj = notes ?: JSONObject()
                // The same person can be saved under a slightly different spelling.
                obj.keys().asSequence().toList().filter { SentryAutoReplyHelper.isListed(listOf(it), key) }.forEach(obj::remove)
                obj.put(key, noteField.trim().take(300))
                SentryPreferences.contactNotes.set(obj.toString())
                nameField = ""
                noteField = ""
            }
        }
        if (notes != null && notes.length() > 0) {
            Spacer(Modifier.height(6.dp))
            notes.keys().forEach { k ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "$k — ${notes.optString(k).take(60)}",
                        color = Ink.text, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    )
                    Text(
                        "✕", color = Ink.danger, fontSize = 14.sp,
                        modifier = Modifier.clickable {
                            notes.remove(k)
                            SentryPreferences.contactNotes.set(notes.toString())
                        }.padding(horizontal = 6.dp),
                    )
                }
            }
        } else {
            JHint("Notes are used in private chats with that person, never in groups.")
        }
    }
}
