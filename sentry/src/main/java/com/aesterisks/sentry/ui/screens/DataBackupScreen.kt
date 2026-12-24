package com.aesterisks.sentry.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Data & Backup: export/import, contact notes, activity records. */
@Composable
fun DataBackupScreen() {
    SubScreenScaffold(title = "Data & Backup", onBack = { SentryNav.back() }) {
        SectionLabel("BACKUP")
        BackupCard()

        SectionLabel("CONTACT NOTES")
        NotesCard()

        SectionLabel("ACTIVITY RECORDS")
        RowCard {
            PlainRow("Daily activity") { SentryNav.open(SubScreen.ActivityHistory) }
            JDivider()
            PlainRow("Report, quota and records", "Manage") { SentryNav.open(SubScreen.ActivitySettings) }
        }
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

@Composable
private fun BackupCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var includeKey by rememberSaveable { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(SentryPreferences.backupJson(includeKey).toByteArray())
                    } ?: error("no stream")
                }.isSuccess
            }
            status = if (ok) "Backup saved" else "Export failed"
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        String(it.readBytes())
                    } ?: error("no stream")
                }.getOrNull()
            }
            status = if (result == null) {
                "Import failed — could not read file"
            } else {
                val n = SentryPreferences.restoreJson(result)
                if (n < 0) "Not a Sentry backup file" else "Restored $n settings"
            }
        }
    }

    JCard(title = "EXPORT / IMPORT") {
        JSwitch(
            title = "Include the API key",
            subtitle = "Anyone who gets the file could then use your key",
            checked = includeKey,
        ) { includeKey = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ApprovalButton("Export") { exportLauncher.launch("sentry-backup.json") }
            ApprovalButton("Import") {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
        status?.let { JHint(it) }
        JHint("One file with every setting. Chats and activity records are never in it.")
    }
}
