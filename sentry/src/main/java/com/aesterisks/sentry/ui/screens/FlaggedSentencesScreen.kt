package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.FlagAction
import com.aesterisks.sentry.data.automation.FlagRule
import com.aesterisks.sentry.data.automation.FlagRules
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Example sentences and what Sentry does when a message means the same. */
@Composable
fun FlaggedSentencesScreen() {
    val raw by SentryPreferences.flagRules.state.collectAsState()
    val rules = remember(raw) { FlagRules.parse(raw) }
    val lines by SentryPreferences.deflectLines.state.collectAsState()
    // Read so the preview below follows a changed name.
    val name by SentryPreferences.ownerName.state.collectAsState()
    var editing by remember { mutableStateOf<Int?>(null) }

    SubScreenScaffold(title = "Flagged sentences", onBack = { SentryNav.back() }) {
        JHint(
            "Write a message the way people send it and choose what happens. The AI compares the meaning, so other " +
                "words and languages count too. Everything else is judged by the AI on its own.",
        )
        if (rules.size < FlagRules.MAX) ApprovalButton("Add sentence") { editing = rules.size }
        Column {
            rules.forEachIndexed { index, rule ->
                Row(
                    Modifier.fillMaxWidth().clickable { editing = index }.padding(vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        rule.sentence, color = Ink.text, fontSize = 15.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    StatusPill(
                        rule.action.label,
                        when (rule.action) {
                            FlagAction.REPLY -> Ink.success
                            FlagAction.DEFLECT -> Ink.accent
                            FlagAction.ALERT -> Ink.warning
                        },
                    )
                }
                JDivider()
            }
        }

        SectionLabel("DEFLECTION REPLIES")
        JCard {
            JField("One per line, sent in turn. {name} becomes your name", lines, singleLine = false) {
                SentryPreferences.deflectLines.set(it.take(1_500))
            }
            JHint("Example: " + remember(lines, name) { OwnerProfile.deflectLines().first() })
            if (name.isBlank()) JHint("Your name is not set. Add it in Settings, Me.")
        }

        SectionLabel("ALWAYS ON")
        JCard {
            JHint(
                "One-time codes, passwords, and card or bank details are recognised on this phone. They get no reply, are " +
                    "never sent to any AI, and their text is not saved.",
            )
            JHint("Emergencies are never answered. You get a loud notification instead.")
            JHint("If no AI can answer, or its reply is not safe, a fallback reply is sent. You choose how often in AI replies.")
            JHint("Sentry never sends promises, money, confirmed meetings or codes.")
        }
    }

    editing?.let { index ->
        val old = rules.getOrNull(index)
        var sentence by remember(index) { mutableStateOf(old?.sentence.orEmpty()) }
        var action by remember(index) { mutableStateOf(old?.action ?: FlagAction.DEFLECT) }
        fun save(list: List<FlagRule>) {
            SentryPreferences.flagRules.set(FlagRules.save(list))
            editing = null
        }
        JDialog(
            if (old == null) "New sentence" else "Edit sentence",
            onDismiss = { editing = null },
            confirm = "Save",
            onConfirm = {
                if (sentence.isNotBlank()) {
                    val new = FlagRule(sentence, action)
                    save(if (old == null) rules + new else rules.mapIndexed { i, r -> if (i == index) new else r })
                }
            },
        ) {
            JField("When a message means", sentence, singleLine = false) { sentence = it.take(FlagRules.MAX_CHARS) }
            SegmentedRow(FlagAction.entries.map { it.id to it.label }, action.id) { id ->
                FlagAction.of(id)?.let { action = it }
            }
            JHint(
                when (action) {
                    FlagAction.REPLY -> "Sentry answers normally."
                    FlagAction.DEFLECT -> "Sentry sends one of your deflection replies."
                    FlagAction.ALERT -> "Sentry sends nothing and notifies you at once."
                },
            )
            if (old != null) {
                Text(
                    "Delete sentence", color = Ink.danger, fontSize = 14.sp,
                    modifier = Modifier.clickable { save(rules.filterIndexed { i, _ -> i != index }) }.padding(vertical = 8.dp),
                )
            }
        }
    }
}
