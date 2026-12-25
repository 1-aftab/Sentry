package com.aesterisks.sentry.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves and restores every setting. */
@Composable
fun DataBackupScreen() {
    SubScreenScaffold(title = "Backup", onBack = { SentryNav.back() }) {
        BackupCard()
    }
}

@Composable
private fun BackupCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var includeKey by rememberSaveable { mutableStateOf(false) }
    var includeData by rememberSaveable { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = if (includeData) {
                        val root = JSONObject(SentryPreferences.backupJson(includeKey))
                        root.put("data", ActivityLog.exportData()).toString()
                    } else {
                        SentryPreferences.backupJson(includeKey)
                    }
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: error("no stream")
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
                if (n < 0) {
                    "Not a Sentry backup file"
                } else {
                    val data = ActivityLog.importData(runCatching { JSONObject(result).optJSONObject("data") }.getOrNull())
                    if (data > 0) "Restored $n settings and $data saved entries" else "Restored $n settings"
                }
            }
        }
    }

    JCard(title = "EXPORT / IMPORT") {
        JSwitch(
            title = "Include the API keys",
            subtitle = "Anyone who gets the file could then use your keys",
            checked = includeKey,
        ) { includeKey = it }
        JSwitch(
            title = "Include people and chat summaries",
            subtitle = "Readable to anyone who opens the file",
            checked = includeData,
        ) { includeData = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ApprovalButton("Export") { exportLauncher.launch("sentry-backup.json") }
            ApprovalButton("Import") {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        }
        status?.let { JHint(it) }
        JHint(
            "One file with every setting. Chats and activity records are never in it. The people, chat summaries " +
                "and corrections you saved are only added when you choose it.",
        )
    }
}
