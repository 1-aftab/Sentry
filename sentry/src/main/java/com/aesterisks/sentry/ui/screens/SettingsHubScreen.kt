package com.aesterisks.sentry.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSearchField
import com.aesterisks.sentry.ui.components.NavRow
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

private class Section(val title: String, val subtitle: String, val icon: ImageVector, val screen: SubScreen)

private val SECTIONS = listOf(
    Section("Me", "Name, profile, example replies", Icons.Outlined.SmartToy, SubScreen.Me),
    Section("Apps", "Where Sentry replies, groups, tone", Icons.Outlined.Layers, SubScreen.Apps),
    Section("Rules", "Flagged sentences, people, quiet hours", Icons.Outlined.Lock, SubScreen.Rules),
    Section("System", "API keys, models, permissions, backup", Icons.Outlined.Settings, SubScreen.System),
)

/** Every page with the words people may look for. */
private class Page(val title: String, val words: String, val screen: SubScreen)

private val PAGES = listOf(
    Page("Me", "name profile about personality behaviour style humour length formality emoji language instructions", SubScreen.Me),
    Page("Example replies", "examples how i text writing style", SubScreen.Examples),
    Page("Apps", "groups mention handle @ username tone cooldown gap", SubScreen.Apps),
    Page("Flagged sentences", "safety sensitive deflect alert emergency otp code password", SubScreen.FlaggedSentences),
    Page("People", "exclude contacts vip notes who gets replies nickname tone language link names", SubScreen.People),
    Page("Quiet hours and limit", "schedule night pause time hourly limit slider bot loop", SubScreen.Schedule),
    Page("AI replies", "fallback template without ai time gap minutes", SubScreen.ReplyMode),
    Page("System", "gemini api key problem alerts notifications", SubScreen.System),
    Page("Models", "gemini model test voice name", SubScreen.Models),
    Page("Backup providers", "groq openrouter openai other ai api key order test", SubScreen.Providers),
    Page("Permissions", "battery microphone contacts notification access autostart", SubScreen.SystemAuth),
    Page("Backup", "export import restore data", SubScreen.DataBackup),
    Page("Report, quota and records", "daily report activity retention delete history", SubScreen.ActivitySettings),
    Page("Current status", "status busy away today travelling what i am doing", SubScreen.Status),
    Page("Intro messages", "intro greeting hello first message assistant", SubScreen.Intros),
    Page("Know when to stop", "ok hmm stop words acknowledgement ignore short", SubScreen.StopWords),
    Page("Chat summaries", "summary memory topics questions asked context retention", SubScreen.Summaries),
    Page("Corrections", "correction what i would have said examples", SubScreen.Corrections),
    Page("Ask me", "missing fact ask me check question answer notify", SubScreen.AskMe),
    Page("About", "version updates releases", SubScreen.About),
) + ChatApps.all.map { Page(it.name, "app groups tone cooldown", SubScreen.AppPage(it.pkg)) }

/** Four sections, and a search over every page in them. */
@Composable
fun SettingsHubScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    val search = query.trim()

    SubScreenScaffold(title = "Settings", onBack = { SentryNav.back() }) {
        JSearchField(query) { query = it }
        if (search.isEmpty()) {
            RowCard {
                SECTIONS.forEachIndexed { i, s ->
                    if (i > 0) JDivider()
                    NavRow(icon = s.icon, title = s.title, subtitle = s.subtitle, onClick = { SentryNav.open(s.screen) })
                }
            }
        } else {
            val found = PAGES.filter { it.title.contains(search, ignoreCase = true) || it.words.contains(search, ignoreCase = true) }
            if (found.isEmpty()) JHint("Nothing found for “$search”.")
            RowCard {
                found.forEachIndexed { i, page ->
                    if (i > 0) JDivider()
                    PlainRow(page.title) { SentryNav.open(page.screen) }
                }
            }
        }
    }
}
