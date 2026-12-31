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

    /** The five settings groups. */
    data object SettingsYou : SubScreen
    data object SettingsReplies : SubScreen
    data object SettingsAi : SubScreen
    data object SettingsSystem : SubScreen
    data object SettingsAdvanced : SubScreen

    data object Me : SubScreen
    data object Examples : SubScreen
    data object GeminiKey : SubScreen
    data object Alerts : SubScreen
    data object Models : SubScreen
    data object Providers : SubScreen

    /** One backup provider. */
    data class Provider(val id: String) : SubScreen
    data object SystemAuth : SubScreen
    data object DataBackup : SubScreen
    data object About : SubScreen

    // Replies tab
    data object LiveFeed : SubScreen
    data object People : SubScreen
    data object Apps : SubScreen

    /** Settings of one app. */
    data class AppPage(val pkg: String) : SubScreen
    data object ReplyMode : SubScreen
    /** One person's profile, note, style and switches. */
    data class PersonProfile(val key: String) : SubScreen
    data object Status : SubScreen
    data object Intros : SubScreen
    data object StopWords : SubScreen
    data object Summaries : SubScreen
    data object Corrections : SubScreen
    data object AskMe : SubScreen
    data object PlanFilter : SubScreen
    /** One switch for every feature: everyone when [scope] is empty, one app as "app:<package>". */
    data class Controls(val scope: String = "") : SubScreen
    data object Schedule : SubScreen
    data object FlaggedSentences : SubScreen

    // Stats subpages
    data object ActivityHistory : SubScreen
    data object ActivitySettings : SubScreen

    /** Records of one quota day. [report] is the daily report, which also shows today so far. */
    data class ActivityDay(val day: String, val report: Boolean) : SubScreen
}

private val REPLY_SCREENS = setOf(
    SubScreen.LiveFeed,
    SubScreen.People,
    SubScreen.Apps,
    SubScreen.ReplyMode,
    SubScreen.Schedule,
    SubScreen.FlaggedSentences,
    SubScreen.AskMe,
    SubScreen.PlanFilter,
)

/** Screens that open beside the Replies list on wide layouts. */
fun SubScreen.besideReplies(): Boolean = this in REPLY_SCREENS || this is SubScreen.AppPage || this is SubScreen.PersonProfile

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
                if (screen in REPLY_SCREENS) while (stack.lastOrNull()?.besideReplies() == true) stack.removeAt(stack.lastIndex)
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
