package com.aesterisks.sentry.ui.nav

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Full-screen destinations opened on top of the four bottom tabs. */
sealed interface SubScreen {
    data object None : SubScreen

    // Chat
    data object ChatHistory : SubScreen

    // Settings
    data object SettingsHub : SubScreen
    data object General : SubScreen
    data object AiPersonality : SubScreen
    data object Examples : SubScreen
    data object SystemAuth : SubScreen
    data object DataBackup : SubScreen
    data object About : SubScreen

    // Replies tab
    data object LiveFeed : SubScreen
    data object WhoGetsReplies : SubScreen
    data object AppsGroups : SubScreen
    data object AiReplyBehaviour : SubScreen
    data object SchedulesCooldown : SubScreen
    data object FlaggedSentences : SubScreen

    // Stats subpages
    data object ActivityHistory : SubScreen
    data object ActivitySettings : SubScreen

    /** Records of one quota day. [report] is the daily report, which also shows today so far. */
    data class ActivityDay(val day: String, val report: Boolean) : SubScreen
}

/** Screens that open beside the Replies list on wide layouts. */
val REPLY_SCREENS = setOf(
    SubScreen.LiveFeed,
    SubScreen.WhoGetsReplies,
    SubScreen.AppsGroups,
    SubScreen.AiReplyBehaviour,
    SubScreen.SchedulesCooldown,
    SubScreen.FlaggedSentences,
)

/** The open sub-screens. Back returns to the one before, or to the tab. */
object SentryNav {
    private val stack = ArrayDeque<SubScreen>()
    private val _current = MutableStateFlow<SubScreen>(SubScreen.None)
    val current: StateFlow<SubScreen> = _current.asStateFlow()

    /** [SubScreen.None] closes everything. */
    fun open(screen: SubScreen) {
        when {
            screen == SubScreen.None -> stack.clear()
            // Opening a screen that is already underneath goes back to it.
            screen in stack -> while (stack.last() != screen) stack.removeAt(stack.lastIndex)
            else -> {
                // On a wide layout these sit side by side with their list, so they replace each other.
                if (screen in REPLY_SCREENS && stack.lastOrNull() in REPLY_SCREENS) stack.removeAt(stack.lastIndex)
                stack.add(screen)
            }
        }
        _current.value = stack.lastOrNull() ?: SubScreen.None
    }

    /** Opens a screen from outside the app, with only the tab behind it. */
    fun openFresh(screen: SubScreen) {
        stack.clear()
        open(screen)
    }

    fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        _current.value = stack.lastOrNull() ?: SubScreen.None
    }
}
