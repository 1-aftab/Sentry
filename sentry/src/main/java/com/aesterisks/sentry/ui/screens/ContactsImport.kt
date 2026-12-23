package com.aesterisks.sentry.ui.screens

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aesterisks.sentry.data.automation.ContactCaller
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JHint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Imports contacts from the phone book and lets the user drop them into the
 * allowlist or the exclude list. Handles the READ_CONTACTS runtime request
 * itself; falls back to app settings when permanently denied.
 */
@Composable
fun ImportContactsButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showPicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showPicker = true
    }

    ApprovalButton("Import contacts", onClick = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showPicker = true
        } else {
            permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    })

    if (showPicker) {
        ContactsPickerDialog(
            onDismiss = { showPicker = false },
            onChoose = { names, target ->
                addContactsToPref(target, names)
                showPicker = false
            },
        )
    }
}

private fun addContactsToPref(target: String, names: List<String>) {
    if (names.isEmpty()) return
    val pref = when (target) {
        "allow" -> SentryPreferences.allowedContacts
        "exclude" -> SentryPreferences.excludedContacts
        else -> return
    }
    val current = pref.value
        .split(',', '\n')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toMutableSet()
    current.addAll(names.map { it.trim() }.filter { it.isNotBlank() })
    pref.set(current.joinToString("\n"))
}

@Composable
private fun ContactsPickerDialog(
    onDismiss: () -> Unit,
    onChoose: (List<String>, String) -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var all by remember { mutableStateOf<List<ContactCaller.Contact>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(Unit) {
        val contacts = withContext(Dispatchers.IO) {
            runCatching { ContactCaller.loadPhoneContacts(context) }
                .getOrDefault(emptyList())
        }
        all = contacts
        loading = false
    }

    val filtered = remember(all, query) {
        if (query.isBlank()) all
        else all.filter {
            it.name.contains(query, ignoreCase = true) || it.number.contains(query)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.card,
        title = { Text("Import contacts", color = Ink.text, fontSize = 17.sp) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search", color = Ink.text2) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Ink.accent,
                        unfocusedBorderColor = Ink.cardBorder,
                        focusedTextColor = Ink.text,
                        unfocusedTextColor = Ink.text,
                        cursorColor = Ink.accent,
                        focusedContainerColor = Ink.fill,
                        unfocusedContainerColor = Ink.fill,
                    ),
                )
                Text(
                    if (loading) "Loading…" else "${checked.size} selected · ${filtered.size} shown",
                    color = Ink.text2, fontSize = 12.sp,
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (loading) {
                        item { JHint("Reading contacts…") }
                    }
                    items(filtered, key = { it.number + it.name }) { c ->
                        val on = c.name in checked
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    checked = if (on) checked - c.name else checked + c.name
                                }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(c.name, color = Ink.text, fontSize = 14.sp, maxLines = 1)
                                Text(c.number, color = Ink.text2, fontSize = 12.sp, maxLines = 1)
                            }
                            Text(
                                if (on) "✓" else "",
                                color = Ink.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                JHint("Pick people, then choose where they go.")
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onChoose(checked.toList(), "allow") },
                    enabled = checked.isNotEmpty(),
                ) { Text("→ Allowlist", color = Ink.accent, fontSize = 13.sp) }
                TextButton(
                    onClick = { onChoose(checked.toList(), "exclude") },
                    enabled = checked.isNotEmpty(),
                ) { Text("→ Exclude", color = Ink.danger, fontSize = 13.sp) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Ink.text2, fontSize = 13.sp) }
        },
    )
}
