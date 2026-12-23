package com.aesterisks.sentry.ui.nav

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Full-screen destinations opened on top of the four bottom tabs. */
sealed interface SubScreen {
    data object None : SubScreen

    // Settings hub sections
    data object SettingsHub : SubScreen
    data object General : SubScreen
    data object AiPersonality : SubScreen
    data object AutoReplySettings : SubScreen
    data object SystemAuth : SubScreen
    data object DataBackup : SubScreen
    data object About : SubScreen

    // Auto-Reply dashboard subpages
    data object WhoGetsReplies : SubScreen
    data object AppsGroups : SubScreen
    data object AiReplyBehaviour : SubScreen
    data object SchedulesCooldown : SubScreen
    data object ApprovalSafety : SubScreen
}

/** Single source of truth for which sub-screen (if any) is open. */
object SentryNav {
    private val _current = MutableStateFlow<SubScreen>(SubScreen.None)
    val current: StateFlow<SubScreen> = _current.asStateFlow()

    fun open(screen: SubScreen) {
        _current.value = screen
    }

    fun back() {
        _current.value = SubScreen.None
    }
}
