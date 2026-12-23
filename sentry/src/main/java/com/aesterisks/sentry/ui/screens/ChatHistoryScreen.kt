package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.chat.ChatStore
import com.aesterisks.sentry.data.chat.Conversation
import com.aesterisks.sentry.data.chat.GeminiChatManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSearchField
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Saved conversations of the Chat tab. */
@Composable
fun ChatHistoryScreen() {
    val context = LocalContext.current
    remember { ChatStore.init(context) }
    val all by ChatStore.conversations.collectAsState()
    val save by SentryPreferences.saveChats.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    var renaming by remember { mutableStateOf<Conversation?>(null) }
    var clearing by remember { mutableStateOf(false) }

    val saved = all.filterNot { it.temporary }
    val found = saved.filter { c ->
        query.isBlank() || c.title.contains(query, true) || c.messages.any { it.text.contains(query, true) }
    }
    val (pinned, recent) = found.partition { it.pinned }

    SubScreenScaffold(
        title = "Chat history",
        onBack = { SentryNav.back() },
        scrollable = false,
        action = {
            if (saved.isNotEmpty()) {
                TextButton(onClick = { clearing = true }) { Text("Clear all", color = Ink.danger, fontSize = 14.sp) }
            }
        },
    ) {
        JSearchField(query, placeholder = "Search chats") { query = it }
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            item {
                JSwitch(
                    title = "Save chats",
                    subtitle = "Off: new chats are forgotten when Sentry closes. Saved ones stay until you delete them.",
                    checked = save,
                ) { SentryPreferences.saveChats.set(it) }
            }
            if (found.isEmpty()) {
                item { JHint(if (saved.isEmpty()) "No saved chats." else "No chat matches “$query”.") }
            }
            section("PINNED", pinned, onRename = { renaming = it }, onDelete = { deleting = it })
            section("RECENT", recent, onRename = { renaming = it }, onDelete = { deleting = it })
        }
    }

    deleting?.let { chat ->
        DeleteDialog("Delete “${chat.title}”?", "This chat is removed for good.", onDismiss = { deleting = null }) {
            GeminiChatManager.deleteConversation(chat.id)
        }
    }
    if (clearing) {
        DeleteDialog(
            "Delete every chat?", "All ${saved.size} saved chats are removed for good, including pinned ones.",
            onDismiss = { clearing = false },
        ) { GeminiChatManager.deleteAll() }
    }
    renaming?.let { chat ->
        var title by remember(chat.id) { mutableStateOf(chat.title) }
        JDialog(
            "Rename chat", onDismiss = { renaming = null }, confirm = "Save",
            onConfirm = {
                ChatStore.rename(chat.id, title)
                renaming = null
            },
        ) { JField("Name", title) { title = it.take(60) } }
    }
}

private fun LazyListScope.section(
    label: String,
    chats: List<Conversation>,
    onRename: (Conversation) -> Unit,
    onDelete: (Conversation) -> Unit,
) {
    if (chats.isEmpty()) return
    item { SectionLabel(label) }
    items(chats, key = { it.id }) { chat ->
        ChatRow(chat, onRename = { onRename(chat) }, onDelete = { onDelete(chat) })
    }
}

@Composable
private fun ChatRow(chat: Conversation, onRename: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Ink.card)
            .clickable {
                GeminiChatManager.openConversation(chat.id)
                SentryNav.back()
            }
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
    ) {
        Column(Modifier.padding(end = 10.dp)) {
            Text(
                chat.title, color = Ink.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                chat.messages.lastOrNull()?.text.orEmpty().replace('\n', ' ').ifBlank { "Empty chat" },
                color = Ink.text2, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dateTime(chat.updatedAt), color = Ink.text2, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { ChatStore.setPinned(chat.id, !chat.pinned) }) {
                Icon(
                    Icons.Outlined.PushPin, contentDescription = if (chat.pinned) "Unpin" else "Pin",
                    tint = if (chat.pinned) Ink.accent else Ink.text2, modifier = Modifier.size(19.dp),
                )
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Outlined.Edit, contentDescription = "Rename", tint = Ink.text2, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = Ink.danger, modifier = Modifier.size(19.dp))
            }
        }
    }
}
