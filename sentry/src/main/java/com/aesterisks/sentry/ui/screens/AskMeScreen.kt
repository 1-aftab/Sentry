package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.OpenQuestionRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.automation.AskMe
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.launch

/** The facts Sentry asked the owner for. The answer goes to the right chat exactly once. */
@Composable
fun AskMeScreen() {
    val on by SentryPreferences.askMeEnabled.state.collectAsState()
    val line by SentryPreferences.askMeLine.state.collectAsState()
    val hinglish by SentryPreferences.askMeLineHinglish.state.collectAsState()
    val hindi by SentryPreferences.askMeLineHindi.state.collectAsState()
    val scope = rememberCoroutineScope()
    val rows by remember { ActivityLog.dao.watchQuestions() }.collectAsState(emptyList())
    var messages by remember { mutableStateOf(mapOf<Long, String>()) }
    var results by remember { mutableStateOf(mapOf<Long, String>()) }

    SubScreenScaffold(title = "Ask me", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Ask me when a fact is missing",
                subtitle = "Instead of asking the person back, Sentry tells them it will check",
                checked = on,
            ) { SentryPreferences.askMeEnabled.set(it) }
            JField("Line sent to them (English)", line) { SentryPreferences.askMeLine.set(it.take(AskMe.MAX_LINE)) }
            JField("Line in Hinglish", hinglish) { SentryPreferences.askMeLineHinglish.set(it.take(AskMe.MAX_LINE)) }
            JField("Line in Hindi", hindi) { SentryPreferences.askMeLineHindi.set(it.take(AskMe.MAX_LINE)) }
            JHint(
                "Sentry picks the line that matches the language of the message. " +
                    "You get one notification per question. Write the answer below and tap Send: it goes to that chat once.",
            )
        }
        if (on) {
            SectionLabel("WAITING FOR YOU — ${rows.size}")
            if (rows.isEmpty()) JHint("Nothing waiting.")
            rows.forEach { row ->
                QuestionCard(
                    row = row,
                    value = messages[row.id].orEmpty(),
                    result = results[row.id],
                    onChange = { messages = messages + (row.id to it) },
                    onSend = {
                        val question = AskMe.Question(
                            row.id, row.chatKey, row.packageName, row.chatName, row.notificationKey,
                            row.theirMessage?.let(SecretBox::decrypt).orEmpty(), "", row.askedAt,
                        )
                        scope.launch {
                            val result = SentryAutoReplyManager.answerQuestion(question, messages[row.id].orEmpty())
                            results = results + (row.id to result.message)
                            if (result.ok) messages = messages - row.id
                        }
                    },
                    canAnswer = SentryAutoReplyManager.canAnswer(row.chatKey, row.notificationKey),
                )
            }
        }
    }
}

@Composable
private fun QuestionCard(
    row: OpenQuestionRow,
    value: String,
    result: String?,
    canAnswer: Boolean,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    val their = row.theirMessage?.let(SecretBox::decrypt).orEmpty()
    val missing = row.missing?.let(SecretBox::decrypt).orEmpty()
    JCard {
        JHint("${row.chatName.ifBlank { "A chat" }} · ${clockTime(row.askedAt)}")
        if (their.isNotBlank()) JHint("They wrote: ${their.take(120)}")
        if (missing.isNotBlank()) JHint("Sentry needs: $missing")
        if (canAnswer) {
            JField("Your answer", value) { onChange(it.take(500)) }
            ApprovalButton(if (value.isBlank()) "Write the answer first" else "Send to ${row.chatName.ifBlank { "chat" }}") {
                if (value.isNotBlank()) onSend()
            }
        } else {
            JHint("That chat can no longer be replied to from here. Open ${row.chatName.ifBlank { "it" }} and answer there.")
        }
        result?.let { JHint(it) }
    }
}
