package com.aesterisks.sentry.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.runtime.Composable
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.NavRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** Settings → Auto-Reply: index of the five configuration subpages. */
@Composable
fun AutoReplySettingsScreen() {
    SubScreenScaffold(title = "Auto-Reply", onBack = { SentryNav.back() }) {
        SectionLabel("CONFIGURATION")
        RowCard {
            NavRow(
                icon = Icons.Outlined.Contacts,
                title = "Who Gets Replies",
                subtitle = "Auto-send, allowlist, exclude, VIP",
                onClick = { SentryNav.open(SubScreen.WhoGetsReplies) },
            )
            JDivider()
            NavRow(
                icon = Icons.Outlined.Apps,
                title = "Apps & Groups",
                subtitle = "Supported apps and group mode",
                onClick = { SentryNav.open(SubScreen.AppsGroups) },
            )
            JDivider()
            NavRow(
                icon = Icons.Outlined.SmartToy,
                title = "AI Reply Behaviour",
                subtitle = "AI drafts and fallback replies",
                onClick = { SentryNav.open(SubScreen.AiReplyBehaviour) },
            )
            JDivider()
            NavRow(
                icon = Icons.Outlined.Schedule,
                title = "Schedules & Cooldown",
                subtitle = "Pacing and quiet hours",
                onClick = { SentryNav.open(SubScreen.SchedulesCooldown) },
            )
            JDivider()
            NavRow(
                icon = Icons.Outlined.HealthAndSafety,
                title = "Safety Shield",
                subtitle = "Auto-answers personal questions, skips OTP",
                onClick = { SentryNav.open(SubScreen.ApprovalSafety) },
            )
        }
    }
}
