package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.automation.Corrections
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.ApprovalButton
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.launch

/** What the owner would have said. A few of them go to the AI as examples, nothing is sent by itself. */
@Composable
fun CorrectionsScreen() {
    val on by SentryPreferences.correctionsEnabled.state.collectAsState()
    val scope = rememberCoroutineScope()
    val rows by remember { ActivityLog.dao.watchCorrections(100) }.collectAsState(emptyList())
    var person by remember { mutableStateOf("") }
    var theirs by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf(0L) }

    SubScreenScaffold(title = "Corrections", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Give the AI my own wording",
                subtitle = "Your corrections become examples for the same person",
                checked = on,
            ) { SentryPreferences.correctionsEnabled.set(it) }
            JHint("Up to three relevant corrections are added to a reply request. They never send anything, and codes or passwords are not kept.")
        }
        if (on) {
            SectionLabel("ADD ONE")
            JCard {
                JField("Person (empty = everyone)", person) { person = it.take(60) }
                JField("When they say (optional)", theirs) { theirs = it.take(200) }
                JField("I would have said", mine) { mine = it.take(Corrections.MAX_CHARS) }
                ApprovalButton(if (mine.isBlank()) "Write your reply first" else "Save correction") {
                    if (mine.isNotBlank()) {
                        scope.launch {
                            Corrections.save(person.trim(), theirs.trim(), mine)
                            mine = ""
                            theirs = ""
                        }
                    }
                }
            }

            SectionLabel("SAVED — ${rows.size}")
            if (rows.isEmpty()) JHint("None yet. You can also add one from Live replies.")
            JCard {
                rows.forEach { row ->
                    val text = SecretBox.decrypt(row.mine).orEmpty()
                    if (editingId == row.id) {
                        var draft by remember(row.id) { mutableStateOf(text) }
                        JField("New wording", draft) { draft = it.take(Corrections.MAX_CHARS) }
                        ApprovalButton("Save") {
                            scope.launch {
                                Corrections.update(row.id, draft)
                                editingId = 0L
                            }
                        }
                    } else {
                        PlainRow(
                            if (row.personKey.isBlank()) "Everyone · $text" else "${row.personKey} · $text",
                            "Edit",
                        ) { editingId = row.id }
                    }
                    ApprovalButton("Delete", danger = true) {
                        scope.launch { Corrections.delete(row.id) }
                    }
                }
            }
        }
    }
}
