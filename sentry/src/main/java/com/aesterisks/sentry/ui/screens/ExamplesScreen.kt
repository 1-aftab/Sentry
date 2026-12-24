package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDialog
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Message and reply pairs that show the AI how the owner texts. */
@Composable
fun ExamplesScreen() {
    val raw by SentryPreferences.examplePairs.state.collectAsState()
    val examples = remember(raw) { OwnerProfile.parseExamples(raw) }
    // The index being edited. An index past the end adds a new one.
    var editing by remember { mutableStateOf<Int?>(null) }

    SubScreenScaffold(title = "Example replies", onBack = { SentryNav.back() }) {
        JHint(
            "Add real messages and how you answered them. 15 to 20 different ones work best: greetings, plans, jokes, " +
                "a no, a sorry. Sentry copies the style, not the facts.",
        )
        if (examples.size < OwnerProfile.EXAMPLES_MAX) {
            ApprovalButton("Add example") { editing = examples.size }
        } else {
            JHint("You have ${OwnerProfile.EXAMPLES_MAX}, which is the most Sentry can use.")
        }
        Column {
            examples.forEachIndexed { index, e ->
                Column(Modifier.fillMaxWidth().clickable { editing = index }.padding(vertical = 12.dp)) {
                    if (e.message.isNotEmpty()) JHint(e.message)
                    Text(e.reply, color = Ink.text, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                JDivider()
            }
        }
    }

    editing?.let { index ->
        val old = examples.getOrNull(index)
        var message by remember(index) { mutableStateOf(old?.message.orEmpty()) }
        var reply by remember(index) { mutableStateOf(old?.reply.orEmpty()) }
        fun save(list: List<OwnerProfile.Example>) {
            SentryPreferences.examplePairs.set(OwnerProfile.saveExamples(list))
            editing = null
        }
        JDialog(
            if (old == null) "New example" else "Edit example",
            onDismiss = { editing = null },
            confirm = "Save",
            onConfirm = {
                if (reply.isNotBlank()) {
                    val new = OwnerProfile.Example(message, reply)
                    save(if (old == null) examples + new else examples.mapIndexed { i, e -> if (i == index) new else e })
                }
            },
        ) {
            JField("They wrote", message, singleLine = false) { message = it.take(OwnerProfile.EXAMPLE_CHARS) }
            JField("You answered", reply, singleLine = false) { reply = it.take(OwnerProfile.EXAMPLE_CHARS) }
            if (old != null) {
                Text(
                    "Delete example", color = Ink.danger, fontSize = 14.sp,
                    modifier = Modifier.clickable { save(examples.filterIndexed { i, _ -> i != index }) }.padding(vertical = 8.dp),
                )
            }
        }
    }
}
