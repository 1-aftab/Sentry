package com.aesterisks.sentry

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.service.ProblemAlerts
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.theme.SentryTheme
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import com.aesterisks.sentry.ui.nav.besideReplies
import com.aesterisks.sentry.ui.screens.AboutScreen
import com.aesterisks.sentry.ui.screens.ActivityDayScreen
import com.aesterisks.sentry.ui.screens.ActivityHistoryScreen
import com.aesterisks.sentry.ui.screens.ActivitySettingsScreen
import com.aesterisks.sentry.ui.screens.AppPageScreen
import com.aesterisks.sentry.ui.screens.AppsScreen
import com.aesterisks.sentry.ui.screens.AutoReplyScreen
import com.aesterisks.sentry.ui.screens.ChatHistoryScreen
import com.aesterisks.sentry.data.service.AttentionAlerts
import com.aesterisks.sentry.ui.screens.AskMeScreen
import com.aesterisks.sentry.ui.screens.ChatScreen
import com.aesterisks.sentry.ui.screens.ControlsScreen
import com.aesterisks.sentry.ui.screens.CorrectionsScreen
import com.aesterisks.sentry.ui.screens.IntrosScreen
import com.aesterisks.sentry.ui.screens.PersonProfileScreen
import com.aesterisks.sentry.ui.screens.StatusScreen
import com.aesterisks.sentry.ui.screens.StopWordsScreen
import com.aesterisks.sentry.ui.screens.SummariesScreen
import com.aesterisks.sentry.ui.screens.DashboardScreen
import com.aesterisks.sentry.ui.screens.DataBackupScreen
import com.aesterisks.sentry.ui.screens.ExamplesScreen
import com.aesterisks.sentry.ui.screens.FlaggedSentencesScreen
import com.aesterisks.sentry.ui.screens.LiveFeedScreen
import com.aesterisks.sentry.ui.screens.MeScreen
import com.aesterisks.sentry.ui.screens.ModelsScreen
import com.aesterisks.sentry.ui.screens.PeopleScreen
import com.aesterisks.sentry.ui.screens.PlanFilterScreen
import com.aesterisks.sentry.ui.screens.ProviderScreen
import com.aesterisks.sentry.ui.screens.ProvidersScreen
import com.aesterisks.sentry.ui.screens.ReplyModeScreen
import com.aesterisks.sentry.ui.screens.AlertsScreen
import com.aesterisks.sentry.ui.screens.GeminiKeyScreen
import com.aesterisks.sentry.ui.screens.SettingsAdvancedScreen
import com.aesterisks.sentry.ui.screens.SettingsAiScreen
import com.aesterisks.sentry.ui.screens.SettingsRepliesScreen
import com.aesterisks.sentry.ui.screens.SettingsSystemScreen
import com.aesterisks.sentry.ui.screens.SettingsYouScreen
import com.aesterisks.sentry.ui.screens.ScheduleScreen
import com.aesterisks.sentry.ui.screens.SettingsHubScreen
import com.aesterisks.sentry.ui.screens.SystemAuthScreen
import com.aesterisks.sentry.ui.screens.VoiceScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SentryPreferences.init(applicationContext)
        if (savedInstanceState == null) openFrom(intent)
        // The app is always dark, so the clock and icons must be light even in the phone's light theme.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            SentryTheme {
                SentryRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Opens the screen a notification is about. */
    private fun openFrom(intent: Intent) {
        intent.getStringExtra(DailyReport.EXTRA_DAY)?.let {
            SentryNav.openFresh(SubScreen.ActivityDay(it, report = true))
        }
        when (intent.getStringExtra(ProblemAlerts.EXTRA_SCREEN)) {
            ProblemAlerts.SCREEN_PERMISSIONS -> SentryNav.openFresh(SubScreen.SystemAuth)
            ProblemAlerts.SCREEN_AI -> SentryNav.openFresh(SubScreen.GeminiKey)
            AttentionAlerts.SCREEN_ASK -> SentryNav.openFresh(SubScreen.AskMe)
        }
    }
}

private enum class Tab(val label: String) {
    CHAT("Chat"),
    AUTOREPLY("Replies"),
    VOICE("Voice"),
    STATS("Stats"),
}

@Composable
private fun SentryRoot() {
    var tab by rememberSaveable { mutableStateOf(Tab.CHAT.name) }
    val current = Tab.valueOf(tab)
    val sub by SentryNav.current.collectAsState()
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val twoPane = wide && sub.besideReplies()

    fun select(t: Tab) {
        // A tab tap always returns to that tab — close any open sub-screen.
        SentryNav.open(SubScreen.None)
        tab = t.name
    }

    Scaffold(
        containerColor = Ink.bg,
        bottomBar = { if (!wide) PhoneNavBar(current, ::select) },
    ) { padding ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(padding)
                // So the keyboard only pushes the screen up by what the bars don't already take.
                .consumeWindowInsets(padding),
        ) {
            if (wide) {
                NavRail(current, ::select)
                JDividerVertical()
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                // Each tab keeps what was typed and where it was scrolled.
                val saved = rememberSaveableStateHolder()
                when {
                    twoPane -> Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            AutoReplyScreen()
                        }
                        JDividerVertical()
                        Box(Modifier.weight(1.4f).fillMaxHeight()) {
                            SubScreenContent(sub)
                        }
                    }

                    else -> Crossfade(if (sub == SubScreen.None) current else sub, animationSpec = tween(160)) { shown ->
                        if (shown is SubScreen) {
                            SubScreenContent(shown)
                        } else {
                            saved.SaveableStateProvider(shown) {
                                when (shown as Tab) {
                                    Tab.CHAT -> ChatScreen()
                                    Tab.AUTOREPLY -> AutoReplyScreen()
                                    Tab.VOICE -> VoiceScreen()
                                    Tab.STATS -> DashboardScreen()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubScreenContent(sub: SubScreen) {
    when (sub) {
        SubScreen.None -> Unit
        SubScreen.SettingsHub -> SettingsHubScreen()
        SubScreen.SettingsYou -> SettingsYouScreen()
        SubScreen.SettingsReplies -> SettingsRepliesScreen()
        SubScreen.SettingsAi -> SettingsAiScreen()
        SubScreen.SettingsSystem -> SettingsSystemScreen()
        SubScreen.SettingsAdvanced -> SettingsAdvancedScreen()
        SubScreen.Me -> MeScreen()
        SubScreen.Examples -> ExamplesScreen()
        SubScreen.GeminiKey -> GeminiKeyScreen()
        SubScreen.Alerts -> AlertsScreen()
        SubScreen.Models -> ModelsScreen()
        SubScreen.Providers -> ProvidersScreen()
        is SubScreen.Provider -> ProviderScreen(sub.id)
        SubScreen.SystemAuth -> SystemAuthScreen()
        SubScreen.DataBackup -> DataBackupScreen()
        SubScreen.About -> AboutScreen()
        SubScreen.ChatHistory -> ChatHistoryScreen()
        SubScreen.LiveFeed -> LiveFeedScreen()
        SubScreen.People -> PeopleScreen()
        SubScreen.Apps -> AppsScreen()
        is SubScreen.AppPage -> AppPageScreen(sub.pkg)
        SubScreen.ReplyMode -> ReplyModeScreen()
        SubScreen.Schedule -> ScheduleScreen()
        is SubScreen.PersonProfile -> PersonProfileScreen(sub.key)
        SubScreen.Status -> StatusScreen()
        SubScreen.Intros -> IntrosScreen()
        SubScreen.StopWords -> StopWordsScreen()
        SubScreen.Summaries -> SummariesScreen()
        SubScreen.Corrections -> CorrectionsScreen()
        SubScreen.AskMe -> AskMeScreen()
        SubScreen.PlanFilter -> PlanFilterScreen()
        is SubScreen.Controls -> ControlsScreen(sub.scope)
        SubScreen.FlaggedSentences -> FlaggedSentencesScreen()
        SubScreen.ActivityHistory -> ActivityHistoryScreen()
        SubScreen.ActivitySettings -> ActivitySettingsScreen()
        is SubScreen.ActivityDay -> ActivityDayScreen(sub)
    }
}

/** Phone bottom bar: text-only tabs, purple indicator over the selected one. */
@Composable
private fun PhoneNavBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Ink.bg)
            .navigationBarsPadding(),
    ) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(t) }
                    .padding(top = 0.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .height(2.5.dp)
                        .width(56.dp)
                        .background(
                            if (selected) Ink.accent else Color.Transparent,
                            RoundedCornerShape(2.dp),
                        ),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    t.label,
                    color = if (selected) Ink.text else Ink.text2,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun JDividerVertical() {
    Box(
        Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(Ink.divider),
    )
}

/** Tablet side rail: text-only tabs, purple pill on the selected one. */
@Composable
private fun NavRail(current: Tab, onSelect: (Tab) -> Unit) {
    Column(
        Modifier
            .width(104.dp)
            .fillMaxHeight()
            .background(Ink.bg)
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Text(
                t.label,
                color = if (selected) Ink.text else Ink.text2,
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Ink.accent.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 20.dp, vertical = 11.dp),
            )
        }
    }
}
