package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.automation.PlanFilter
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/**
 * The owner's plan filter: the phrases that stop a drafted reply, checked on the phone.
 *
 * The built-in phrases can each be switched off, and the owner's own phrases can be added, changed and
 * removed here. A reply that matches is never sent: Sentry sends its holding line, tells the owner and
 * sends the owner's answer once.
 */
@Composable
fun PlanFilterScreen() {
    val enabled by SentryPreferences.planFilter.state.collectAsState()
    val offText by SentryPreferences.planFilterOff.state.collectAsState()
    val ownText by SentryPreferences.planFilterPhrases.state.collectAsState()
    val off = remember(offText) { PlanFilter.switchedOff(offText) }
    val own = remember(ownText) { PlanFilter.list(ownText) }

    var draft by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(-1) }

    fun setOff(phrase: String, keepOn: Boolean) {
        val next = if (keepOn) off - phrase else off + phrase
        SentryPreferences.planFilterOff.set(next.joinToString("\n"))
    }

    fun saveOwn(lines: List<String>) {
        SentryPreferences.planFilterPhrases.set(PlanFilter.save(lines))
        draft = ""
        editing = -1
    }

    SubScreenScaffold(title = "Plan filter", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Stop replies that promise a plan",
                subtitle = "A meeting, a time or money is never sent by AI without you",
                checked = enabled,
            ) { SentryPreferences.planFilter.set(it) }
            JHint(
                "It reads the reply AI drafted, on the phone. A match is not sent: the chat gets your " +
                    "holding line, you are told, and your answer goes out once. Codes, passwords and " +
                    "bank details are handled separately and always stopped.",
            )
        }

        if (enabled) {
            SectionLabel("BUILT-IN PHRASES")
            JCard {
                PlanFilter.BUILT_IN.forEachIndexed { i, phrase ->
                    if (i > 0) JDivider()
                    JSwitch(
                        title = phrase,
                        subtitle = if (phrase in off) "Off" else "On",
                        checked = phrase !in off,
                    ) { setOff(phrase, it) }
                }
            }

            SectionLabel("MY PHRASES")
            JCard {
                if (own.isEmpty()) {
                    JHint("Nothing of your own yet. Type a phrase below and add it.")
                } else {
                    own.forEachIndexed { i, phrase ->
                        if (i > 0) JDivider()
                        PlainRow(phrase, if (editing == i) "Changing" else "Change") {
                            draft = phrase
                            editing = i
                        }
                    }
                }
            }

            JCard {
                JField("Add a phrase", draft) { draft = it.take(PlanFilter.MAX_PHRASE) }
                JHint(
                    "Capitals, punctuation and extra spaces do not matter, and a phrase still matches " +
                        "inside a longer reply. ${own.size} of ${PlanFilter.MAX_PHRASES} of your own.",
                )
                ApprovalButton(
                    when {
                        draft.isBlank() -> "Write a phrase first"
                        editing >= 0 -> "Save the change"
                        else -> "Add this phrase"
                    },
                ) {
                    if (draft.isNotBlank()) {
                        val next = if (editing in own.indices) {
                            own.toMutableList().also { it[editing] = draft.trim() }
                        } else {
                            own + draft.trim()
                        }
                        saveOwn(next)
                    }
                }
                if (editing in own.indices) {
                    ApprovalButton("Remove this phrase", danger = true) {
                        saveOwn(own.toMutableList().also { it.removeAt(editing) })
                    }
                    ApprovalButton("Keep it as it was") {
                        draft = ""
                        editing = -1
                    }
                }
            }
        }
    }
}
