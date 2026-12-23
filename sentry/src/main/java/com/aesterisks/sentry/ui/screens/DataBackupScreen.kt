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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Data & Backup: export/import, approval queue, reply logs, contact notes. */
@Composable
fun DataBackupScreen() {
    SubScreenScaffold(title = "Data & Backup", onBack = { SentryNav.back() }) {
        SectionLabel("BACKUP")
        BackupCard()

        SectionLabel("APPROVAL QUEUE")

        SectionLabel("CONTACT NOTES")
        NotesCard()

        SectionLabel("REPLY LOG")
        ReplyLogCard()
    }
}

@Composable
private fun ReplyLogCard() {
    val logs by SentryAutoReplyManager.replyLogs.collectAsState()

    JCard(title = "RECENT REPLIES (${logs.size})") {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            JHint("Newest first")
            ApprovalButton("Clear") { SentryAutoReplyManager.clearLogs() }
        }
        if (logs.isEmpty()) {
            JHint("No replies yet.")
        } else {
            logs.take(30).forEach { log ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${log.senderName} • ${log.mode} • ${log.status}",
                        color = when (log.status) {
                        "sent" -> Ink.success
                        "shielded" -> Ink.warning
                        "blocked" -> Ink.text2
                        else -> Ink.danger
                    },
                        fontSize = 12.5.sp,
                    )
                    Text("In: ${log.incomingText.take(100)}", color = Ink.text2, fontSize = 12.sp)
                    Text("Out: ${log.replyText.take(140)}", color = Ink.text, fontSize = 12.5.sp)
                    Spacer(Modifier.height(6.dp))
                }
            }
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
            val key = nameField.trim().lowercase()
            if (key.isNotBlank() && noteField.isNotBlank()) {
                val obj = notes ?: JSONObject()
                obj.put(key, noteField.trim().take(300))
                SentryPreferences.contactNotes.set(obj.toString())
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
            JHint("Saved notes are injected into every AI draft for that person.")
        }
    }
}

@Composable
private fun BackupCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(SentryPreferences.backupJson().toByteArray())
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
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ApprovalButton("Export") { exportLauncher.launch("sentry-backup.json") }
            ApprovalButton("Import") {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
        status?.let { JHint(it) }
        JHint("One JSON file with every setting.")
    }
}
