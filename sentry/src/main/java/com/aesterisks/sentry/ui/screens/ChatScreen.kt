package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.R
import com.aesterisks.sentry.data.chat.ChatMessage
import com.aesterisks.sentry.data.chat.ChatStore
import com.aesterisks.sentry.data.chat.GeminiChatManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

private val START_TEXTS = listOf("Draft a polite reply", "Summarise today’s replies", "Write a busy message")

@Composable
fun ChatScreen() {
    val context = LocalContext.current
    remember { ChatStore.init(context) }

    val activeId by GeminiChatManager.activeId.collectAsState()
    val conversations by ChatStore.conversations.collectAsState()
    val allWriting by GeminiChatManager.writing.collectAsState()
    val failures by GeminiChatManager.failures.collectAsState()
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()

    val active = conversations.firstOrNull { it.id == activeId }
    val writing = activeId?.let(allWriting::get)
    val failure = activeId?.let(failures::get)
    val messages = writing?.question ?: active?.messages.orEmpty()

    var input by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    val wide = LocalConfiguration.current.screenWidthDp >= 840

    fun send() {
        // The text only disappears once it is really on its way.
        if (GeminiChatManager.send(input)) input = ""
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().then(if (wide) Modifier.widthIn(max = 860.dp) else Modifier)) {
            Header(title = active?.let { if (it.temporary) "Not saved" else it.title }, wide = wide)

            if (messages.isEmpty()) {
                StartPage(wide, Modifier.weight(1f)) { input = it }
            } else {
                // Built from the bottom up, so the newest text stays in view while it is written.
                val list = rememberSaveable(activeId, saver = LazyListState.Saver) { LazyListState() }
                LaunchedEffect(activeId, messages.size) { list.scrollToItem(0) }
                LazyColumn(
                    state = list,
                    reverseLayout = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Top),
                ) {
                    if (failure != null) {
                        item { FailureRow(failure.message) }
                    }
                    if (writing != null) {
                        item {
                            if (writing.text.isBlank()) {
                                Row(Modifier.fillMaxWidth()) {
                                    CircularProgressIndicator(Modifier.padding(6.dp).size(22.dp), Ink.accent, 2.dp)
                                }
                            } else {
                                ChatBubble(writing.text, isUser = false, onClick = null)
                            }
                        }
                    }
                    items(messages.size) { fromEnd ->
                        val index = messages.lastIndex - fromEnd
                        val message = messages[index]
                        ChatBubble(
                            message.text, isUser = message.role == "user",
                            onClick = if (writing == null) ({ selected = index }) else null,
                        )
                    }
                }
            }

            if (apiKey.isBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Add your Gemini API key to chat.", color = Ink.warning, fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { SentryNav.open(SubScreen.AiPersonality) }) { Text("Add key", color = Ink.accent) }
                }
            }
            InputBar(
                input, onInput = { input = it }, canSend = input.isNotBlank() && apiKey.isNotBlank(),
                writing = writing != null, onSend = ::send,
            )
        }
    }

    val chosen = selected?.let { i -> messages.getOrNull(i)?.let { i to it } }
    if (chosen != null) {
        MessageActions(chosen.first, chosen.second, onEdit = { editing = chosen.first }) { selected = null }
    }
    val edited = editing?.let { i -> messages.getOrNull(i)?.let { i to it.text } }
    if (edited != null) {
        var text by remember(edited) { mutableStateOf(edited.second) }
        JDialog(
            "Edit and send again", onDismiss = { editing = null }, confirm = "Send",
            onConfirm = {
                if (text.isNotBlank()) {
                    GeminiChatManager.editAndResend(edited.first, text)
                    editing = null
                }
            },
        ) {
            JField("Message", text, singleLine = false) { text = it }
            JHint("The messages after it are replaced once the new answer is complete.")
        }
    }
}

@Composable
private fun Header(title: String?, wide: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.sentry_header_orb),
            contentDescription = null,
            modifier = Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)),
        )
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("Sentry", color = Ink.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (title != null) {
                Text(title, color = Ink.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HeaderButton(Icons.Outlined.AddComment, "New chat") { GeminiChatManager.startNewChat() }
        HeaderButton(Icons.Outlined.History, "Chat history") { SentryNav.open(SubScreen.ChatHistory) }
        if (wide) HeaderButton(Icons.Outlined.Settings, "Settings") { SentryNav.open(SubScreen.SettingsHub) }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = label, tint = Ink.text2, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun StartPage(wide: Boolean, modifier: Modifier, onPick: (String) -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                if (wide) "What can I help with?" else "What do you need?",
                color = Ink.text,
                fontSize = if (wide) 34.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Spacer(Modifier.height(if (wide) 26.dp else 18.dp))
            if (wide) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    START_TEXTS.forEach { t ->
                        Text(
                            t, color = Ink.text, fontSize = 14.sp, textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Ink.fill)
                                .clickable { onPick(t) }
                                .padding(vertical = 13.dp),
                        )
                    }
                }
            } else {
                START_TEXTS.forEachIndexed { i, t ->
                    if (i > 0) JDivider()
                    Text(
                        t, color = Ink.text, fontSize = 15.5.sp,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(t) }.padding(16.dp),
                    )
                }
                JDivider()
            }
        }
    }
}

@Composable
private fun FailureRow(message: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Ink.danger.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 2.dp),
    ) {
        Text(message, color = Ink.text, fontSize = 13.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(end = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { GeminiChatManager.dismissFailure() }) { Text("Dismiss", color = Ink.text2) }
            TextButton(onClick = { GeminiChatManager.retry() }) { Text("Try again", color = Ink.accent) }
        }
    }
}

@Composable
private fun InputBar(input: String, onInput: (String) -> Unit, canSend: Boolean, writing: Boolean, onSend: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().imePadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Message Sentry…", color = Ink.text2) },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend && !writing) onSend() }),
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = Ink.text,
                unfocusedTextColor = Ink.text,
                cursorColor = Ink.accent,
                focusedContainerColor = Ink.fill,
                unfocusedContainerColor = Ink.fill,
            ),
        )
        val enabled = canSend || writing
        Text(
            if (writing) "Stop" else "Send",
            color = if (enabled) Ink.bg else Ink.text2,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (enabled) Ink.text else Ink.fill)
                .clickable(enabled = enabled) { if (writing) GeminiChatManager.stopWriting() else onSend() }
                .padding(horizontal = 20.dp, vertical = 13.dp),
        )
    }
}

@Composable
private fun MessageActions(index: Int, message: ChatMessage, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    JDialog(if (message.role == "user") "Your message" else "Sentry's answer", onDismiss) {
        Text(message.text, color = Ink.text2, fontSize = 13.5.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
        Column {
            ActionRow(Icons.Outlined.ContentCopy, "Copy") {
                clipboard.setText(AnnotatedString(message.text))
                onDismiss()
            }
            if (message.role == "user") {
                ActionRow(Icons.Outlined.Edit, "Edit and send again") {
                    onEdit()
                    onDismiss()
                }
            } else {
                ActionRow(Icons.Outlined.Refresh, "Write a new answer") {
                    GeminiChatManager.regenerate(index)
                    onDismiss()
                }
            }
            ActionRow(Icons.Outlined.Delete, "Delete", Ink.danger) {
                GeminiChatManager.deleteMessage(index)
                onDismiss()
            }
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, color: Color = Ink.text, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(label, color = color, fontSize = 15.sp)
    }
}

@Composable
private fun ChatBubble(text: String, isUser: Boolean, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Text(
            text,
            color = if (isUser) Ink.onAccent else Ink.text,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 14.dp, topEnd = 14.dp,
                        bottomStart = if (isUser) 14.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 14.dp,
                    ),
                )
                .background(if (isUser) Ink.accent else Ink.card)
                .clickable(enabled = onClick != null) { onClick?.invoke() }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}
