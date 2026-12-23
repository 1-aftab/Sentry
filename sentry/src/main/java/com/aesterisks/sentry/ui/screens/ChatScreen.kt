package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.R
import com.aesterisks.sentry.data.chat.ChatStore
import com.aesterisks.sentry.data.chat.Conversation
import com.aesterisks.sentry.data.chat.GeminiChatManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSearchField
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.platform.LocalConfiguration
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

@Composable
fun ChatScreen() {
    GeminiChatManager.init(LocalContext.current)

    val messages by GeminiChatManager.messages.collectAsState()
    val busy by GeminiChatManager.busy.collectAsState()
    val activeId by GeminiChatManager.activeId.collectAsState()
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val conversations by ChatStore.conversations.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var input by rememberSaveable { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    var selectedMessage by remember { mutableStateOf<Pair<Int, GeminiChatManager.Msg>?>(null) }
    var editingUser by remember { mutableStateOf<Pair<Int, String>?>(null) }
    val listState = rememberLazyListState()

    val activeTitle = remember(activeId, conversations) {
        conversations.firstOrNull { it.id == activeId }?.title
    }

    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    if (showHistory) {
        ConversationHistory(
            onDismiss = { showHistory = false },
            onOpen = {
                GeminiChatManager.openConversation(it)
                showHistory = false
            },
        )
        return
    }

    val startTexts = listOf("Draft a polite reply", "Summarise today’s replies", "Write a busy message")
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(
        Modifier
            .fillMaxSize()
            .then(if (wide) Modifier.widthIn(max = 860.dp) else Modifier),
    ) {
        // header: branding + current title + new chat + history (+ settings on wide)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.sentry_header_orb),
                contentDescription = null,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp)),
            )
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("Sentry", color = Ink.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (activeTitle != null) {
                    Text(activeTitle, color = Ink.text2, fontSize = 12.sp, maxLines = 1)
                }
            }
            Text(
                "New chat",
                color = Ink.text2,
                fontSize = 13.5.sp,
                modifier = Modifier
                    .clickable { GeminiChatManager.startNewChat(); input = "" }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Text(
                "History",
                color = Ink.text2,
                fontSize = 13.5.sp,
                modifier = Modifier
                    .clickable { showHistory = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            if (wide) {
                Text(
                    "Settings",
                    color = Ink.text2,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clickable { SentryNav.open(SubScreen.SettingsHub) }
                        .padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                )
            }
        }

        if (messages.isEmpty() && !busy) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        if (wide) "What can I help with?" else "What do you need?",
                        color = Ink.text,
                        fontSize = if (wide) 34.sp else 30.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                    )
                    if (apiKey.isBlank()) {
                        Text(
                            "Add your Gemini API key in Stats to get AI replies.",
                            color = Ink.text2,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(if (wide) 26.dp else 18.dp))
                    if (wide) {
                        Row(
                            Modifier.padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            startTexts.forEach { t ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Ink.fill)
                                        .clickable { input = t }
                                        .padding(vertical = 13.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(t, color = Ink.text, fontSize = 14.sp)
                                }
                            }
                        }
                    } else {
                        startTexts.forEachIndexed { i, t ->
                            if (i > 0) JDivider()
                            Text(
                                t,
                                color = Ink.text,
                                fontSize = 15.5.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { input = t }
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                            )
                        }
                        JDivider()
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(messages) { idx, m ->
                    ChatBubble(
                        text = m.text,
                        isUser = m.role == "user",
                        onClick = { selectedMessage = idx to m },
                    )
                }
                if (busy) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            CircularProgressIndicator(
                                color = Ink.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.padding(6.dp),
                            )
                        }
                    }
                }
            }
        }

        // input bar: rounded field + white Send pill
        val sendEnabled = input.isNotBlank() && !busy
        fun doSend() {
            val t = input
            if (t.isNotBlank() && !busy) {
                input = ""
                scope.launch { GeminiChatManager.send(t) }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .imePadding(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message Sentry…", color = Ink.text2) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { doSend() }),
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedTextColor = Ink.text,
                    unfocusedTextColor = Ink.text,
                    cursorColor = Ink.accent,
                    focusedContainerColor = Ink.fill,
                    unfocusedContainerColor = Ink.fill,
                ),
            )
            Text(
                "Send",
                color = Ink.bg,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (sendEnabled) Ink.text else Ink.fill)
                    .clickable(enabled = sendEnabled) { doSend() }
                    .padding(horizontal = 20.dp, vertical = 13.dp),
            )
        }
    }
    }

    // ---- message actions (Part 5.6) ----
    selectedMessage?.let { (idx, msg) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { selectedMessage = null },
            containerColor = Ink.card,
            title = { Text("Message", color = Ink.text, fontSize = 15.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    JHint(msg.text.take(300))
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ApprovalButton("Copy") {
                        clipboard.setText(AnnotatedString(msg.text))
                        selectedMessage = null
                    }
                    if (msg.role == "user") {
                        ApprovalButton("Edit") {
                            editingUser = idx to msg.text
                            selectedMessage = null
                        }
                    } else {
                        ApprovalButton("Regen") {
                            selectedMessage = null
                            scope.launch { GeminiChatManager.regenerate(idx) }
                        }
                    }
                    ApprovalButton("Delete", danger = true) {
                        GeminiChatManager.deleteMessage(idx)
                        selectedMessage = null
                    }
                }
            },
            dismissButton = {
                ApprovalButton("Cancel") { selectedMessage = null }
            },
        )
    }

    editingUser?.let { (idx, old) ->
        var edited by remember(old) { mutableStateOf(old) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editingUser = null },
            containerColor = Ink.card,
            title = { Text("Edit & resend", color = Ink.text, fontSize = 15.sp) },
            text = {
                OutlinedTextField(
                    value = edited,
                    onValueChange = { edited = it },
                    modifier = Modifier.fillMaxWidth(),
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
            },
            confirmButton = {
                ApprovalButton("Send") {
                    val body = edited
                    editingUser = null
                    if (body.isNotBlank()) {
                        scope.launch { GeminiChatManager.editAndResend(idx, body) }
                    }
                }
            },
            dismissButton = {
                ApprovalButton("Cancel") { editingUser = null }
            },
        )
    }
}

@Composable
private fun ChatBubble(text: String, isUser: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(
                    if (isUser) Ink.accent else Ink.card,
                    RoundedCornerShape(
                        topStart = 14.dp, topEnd = 14.dp,
                        bottomStart = if (isUser) 14.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 14.dp,
                    ),
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                text,
                color = if (isUser) Ink.onAccent else Ink.text,
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

/** Part 5.2 — pinned/recent history with search and per-item actions. */
@Composable
private fun ConversationHistory(
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val conversations by ChatStore.conversations.collectAsState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<Conversation?>(null) }
    var renaming by remember { mutableStateOf<Conversation?>(null) }

    val filtered = remember(conversations, query) {
        if (query.isBlank()) conversations
        else conversations.filter {
            it.title.contains(query, true) || it.messages.any { m -> m.text.contains(query, true) }
        }
    }
    val pinned = filtered.filter { it.pinned }
    val recent = filtered.filter { !it.pinned }

    Column(Modifier.fillMaxSize().background(Ink.bg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Ink.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ApprovalButton("Back") { onDismiss() }
            Spacer(Modifier.width(10.dp))
            Text("History", color = Ink.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            JSearchField(query) { query = it }
            if (filtered.isEmpty()) {
                JHint("No conversations yet.")
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (pinned.isNotEmpty()) {
                    item { SectionHeader("PINNED") }
                    items(pinned, key = { it.id }) { c -> HistoryRow(c, onOpen, { menuFor = it }, { renaming = it }) }
                }
                if (recent.isNotEmpty()) {
                    item { SectionHeader("RECENT") }
                    items(recent, key = { it.id }) { c -> HistoryRow(c, onOpen, { menuFor = it }, { renaming = it }) }
                }
            }
        }
    }

    menuFor?.let { conv ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = Ink.card,
            title = { Text(conv.title, color = Ink.text, fontSize = 15.sp, maxLines = 1) },
            confirmButton = {},
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ApprovalButton("Rename") { renaming = conv; menuFor = null }
                    ApprovalButton(if (conv.pinned) "Unpin" else "Pin") {
                        GeminiChatManager.setPinned(conv.id, !conv.pinned)
                        menuFor = null
                    }
                    ApprovalButton("Delete", danger = true) {
                        GeminiChatManager.deleteConversation(conv.id)
                        menuFor = null
                    }
                }
            },
        )
    }

    renaming?.let { conv ->
        var title by remember(conv.id) { mutableStateOf(conv.title) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = Ink.card,
            title = { Text("Rename conversation", color = Ink.text, fontSize = 15.sp) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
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
            },
            confirmButton = {
                ApprovalButton("Save") {
                    GeminiChatManager.renameConversation(conv.id, title)
                    renaming = null
                }
            },
            dismissButton = { ApprovalButton("Cancel") { renaming = null } },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        color = Ink.text2,
        fontSize = 12.sp,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
    )
}

@Composable
private fun HistoryRow(
    conv: Conversation,
    onOpen: (String) -> Unit,
    onMenu: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit,
) {
    val time = remember(conv.updatedAt) {
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(conv.updatedAt))
    }
    val preview = conv.messages.lastOrNull()?.text
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Ink.card, RoundedCornerShape(12.dp))
            .clickable { onOpen(conv.id) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (conv.pinned) {
                    Icon(
                        Icons.Outlined.PushPin, contentDescription = null,
                        tint = Ink.accent, modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(conv.title, color = Ink.text, fontSize = 14.5.sp, maxLines = 1, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                (preview ?: "Empty conversation").take(70),
                color = Ink.text2, fontSize = 12.sp, maxLines = 1,
            )
            Text(time, color = Ink.text2, fontSize = 11.sp)
        }
        IconButton(onClick = { onMenu(conv) }) {
            Icon(Icons.Outlined.History, contentDescription = "Actions", tint = Ink.text2, modifier = Modifier.size(18.dp))
        }
    }
}
