package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.automation.FallbackRule
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSearchField
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** The five groups. Every setting lives in exactly one of them. */
private class Section(val title: String, val subtitle: String, val screen: SubScreen)

private val SECTIONS = listOf(
    Section("You", "Me, example replies, status, corrections", SubScreen.SettingsYou),
    Section("Replies", "Apps, people, AI replies, intros, limits", SubScreen.SettingsReplies),
    Section("AI", "Gemini key, models, backup providers", SubScreen.SettingsAi),
    Section("System", "Permissions, alerts, records, backup, about", SubScreen.SettingsSystem),
    Section("Advanced", "Rarely used options", SubScreen.SettingsAdvanced),
)

/** Every page with the words people may look for. */
private class Page(val title: String, val words: String, val screen: SubScreen)

private val PAGES = listOf(
    Page("You", "me profile yourself writing style settings group", SubScreen.SettingsYou),
    Page("Me", "name profile about personality behaviour humour length formality emoji language instructions", SubScreen.Me),
    Page("Example replies", "examples how i text writing style", SubScreen.Examples),
    Page("Current status", "status busy away today travelling what i am doing", SubScreen.Status),
    Page("Corrections", "correction what i would have said examples", SubScreen.Corrections),

    Page("Replies", "replies auto reply settings group", SubScreen.SettingsReplies),
    Page("Apps", "groups mention handle @ username tone cooldown gap", SubScreen.Apps),
    Page("People", "exclude contacts vip notes who gets replies nickname tone language link names", SubScreen.People),
    Page("AI replies", "fallback template without ai time gap minutes", SubScreen.ReplyMode),
    Page("Intro messages", "intro greeting hello first message assistant", SubScreen.Intros),
    Page("Know when to stop", "ok hmm stop words acknowledgement ignore short", SubScreen.StopWords),
    Page("Quiet hours and limit", "schedule night pause time hourly limit slider bot loop", SubScreen.Schedule),
    Page("Flagged sentences", "safety sensitive deflect alert emergency otp code password", SubScreen.FlaggedSentences),
    Page("Chat summaries", "summary memory topics questions asked context retention", SubScreen.Summaries),
    Page("Ask me", "missing fact ask me check question answer notify holding line", SubScreen.AskMe),
    Page("Plan filter", "plan meeting time promise money paise phrases block drafted reply", SubScreen.PlanFilter),
    Page("Controls", "control switch every feature on off one place app person overrides", SubScreen.Controls()),

    Page("AI", "ai gemini providers models settings group", SubScreen.SettingsAi),
    Page("Gemini key", "gemini api key ai studio paste", SubScreen.GeminiKey),
    Page("Models", "gemini model test text fast backup voice name", SubScreen.Models),
    Page("Backup providers", "groq openrouter openai other ai api key order test", SubScreen.Providers),

    Page("System", "system permissions alerts backup records about settings group", SubScreen.SettingsSystem),
    Page("Permissions", "battery microphone contacts notification access autostart", SubScreen.SystemAuth),
    Page("Alerts", "problem alerts notifications sounds question", SubScreen.Alerts),
    Page("Report and records", "daily report activity retention delete history quota", SubScreen.ActivitySettings),
    Page("Backup", "export import restore data file", SubScreen.DataBackup),
    Page("About", "version updates releases credits", SubScreen.About),

    Page("Advanced", "advanced rare fallback gap time save chats voice name instagram", SubScreen.SettingsAdvanced),
) + ChatApps.all.map { Page(it.name, "app groups tone cooldown", SubScreen.AppPage(it.pkg)) }

/** Five groups, and a search over every page in them. */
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
                    PlainRow(s.title, s.subtitle) { SentryNav.open(s.screen) }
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

/** One group page: the same row, the same divider, short plain labels. */
@Composable
private fun GroupPage(title: String, rows: List<Pair<String, () -> Unit>>, footer: String? = null) {
    SubScreenScaffold(title = title, onBack = { SentryNav.back() }) {
        RowCard {
            rows.forEachIndexed { i, (label, open) ->
                if (i > 0) JDivider()
                PlainRow(label) { open() }
            }
        }
        if (footer != null) JHint(footer)
    }
}

@Composable
fun SettingsYouScreen() = GroupPage(
    "You",
    listOf(
        "Me" to { SentryNav.open(SubScreen.Me) },
        "Example replies" to { SentryNav.open(SubScreen.Examples) },
        "Current status" to { SentryNav.open(SubScreen.Status) },
        "Corrections" to { SentryNav.open(SubScreen.Corrections) },
    ),
)

@Composable
fun SettingsRepliesScreen() = GroupPage(
    "Replies",
    listOf(
        "Apps" to { SentryNav.open(SubScreen.Apps) },
        "People" to { SentryNav.open(SubScreen.People) },
        "Controls" to { SentryNav.open(SubScreen.Controls()) },
        "AI replies" to { SentryNav.open(SubScreen.ReplyMode) },
        "Intro messages" to { SentryNav.open(SubScreen.Intros) },
        "Know when to stop" to { SentryNav.open(SubScreen.StopWords) },
        "Quiet hours and limit" to { SentryNav.open(SubScreen.Schedule) },
        "Flagged sentences" to { SentryNav.open(SubScreen.FlaggedSentences) },
        "Chat summaries" to { SentryNav.open(SubScreen.Summaries) },
        "Ask me" to { SentryNav.open(SubScreen.AskMe) },
        "Plan filter" to { SentryNav.open(SubScreen.PlanFilter) },
    ),
)

@Composable
fun SettingsAiScreen() {
    val key by com.aesterisks.sentry.data.prefs.SentryPreferences.liveApiKey.state.collectAsState()
    GroupPage(
        "AI",
        listOf(
            "Gemini key" to { SentryNav.open(SubScreen.GeminiKey) },
            "Models" to { SentryNav.open(SubScreen.Models) },
            "Backup providers" to { SentryNav.open(SubScreen.Providers) },
        ),
        footer = if (key.isBlank()) "No Gemini key yet, so only fallback replies can be sent." else null,
    )
}

@Composable
fun SettingsSystemScreen() = GroupPage(
    "System",
    listOf(
        "Permissions" to { SentryNav.open(SubScreen.SystemAuth) },
        "Alerts" to { SentryNav.open(SubScreen.Alerts) },
        "Report and records" to { SentryNav.open(SubScreen.ActivitySettings) },
        "Backup" to { SentryNav.open(SubScreen.DataBackup) },
        "About" to { SentryNav.open(SubScreen.About) },
    ),
)

/**
 * The options that are set once and left alone. Each one used to sit on a busier page; nothing
 * was removed, only moved here so the other pages stay short.
 */
@Composable
fun SettingsAdvancedScreen() {
    val gap by SentryPreferences.fallbackGapMins.state.collectAsState()
    val save by SentryPreferences.saveChats.state.collectAsState()
    val voice by SentryPreferences.voiceVoiceName.state.collectAsState()
    val names by SentryPreferences.instagramUsernames.state.collectAsState()

    SubScreenScaffold(title = "Advanced", onBack = { SentryNav.back() }) {
        SectionLabel("TIME BETWEEN FALLBACK REPLIES")
        JCard {
            SegmentedRow(FallbackRule.GAPS.map { "$it" to if (it == 0) "Off" else "$it min" }, "$gap") {
                SentryPreferences.fallbackGapMins.set(it.toInt())
            }
            JHint(
                if (gap == 0) "A fallback reply is sent every time, even several in a row to the same person."
                else "Each chat gets at most one fallback reply in $gap minutes. Until then nothing is sent.",
            )
        }

        SectionLabel("AI CHAT")
        JCard {
            JSwitch(
                title = "Save chats",
                subtitle = "Off: new chats are forgotten when Sentry closes",
                checked = save,
            ) { SentryPreferences.saveChats.set(it) }
        }

        SectionLabel("VOICE CALLS")
        JCard {
            JField("Voice name, e.g. Puck, Kore or Aoede", voice) { SentryPreferences.voiceVoiceName.set(it.take(40)) }
        }

        SectionLabel("INSTAGRAM")
        JCard {
            JHint(
                if (names.isBlank()) "No names learned yet. Sentry learns your Instagram username from its own replies."
                else "Learned from Sentry's own replies: " + names.split('\n').filter { it.isNotBlank() }.joinToString(", "),
            )
            if (names.isNotBlank()) {
                ApprovalButton("Forget these names", danger = true) { SentryPreferences.instagramUsernames.set("") }
            }
        }
    }
}
