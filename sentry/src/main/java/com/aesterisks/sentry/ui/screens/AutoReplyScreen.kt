package com.aesterisks.sentry.ui.screens

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.BorderStroke
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen
import kotlinx.coroutines.delay

/** Replies tab: On/Off status, Pause/Resume, setup problems, setting rows and the live feed. */
@Composable
fun AutoReplyScreen() {
    val context = LocalContext.current
    val enabled by SentryPreferences.autoReplyEnabled.state.collectAsState()
    val listenerConnected by SentryAutoReplyManager.listenerConnected.collectAsState()
    val appsRaw by SentryPreferences.appsEnabled.state.collectAsState()
    val cooldownSecs by SentryPreferences.cooldownSecs.state.collectAsState()
    val excludedRaw by SentryPreferences.excludedContacts.state.collectAsState()
    val aiDraft by SentryPreferences.aiDraft.state.collectAsState()
    val scheduleEnabled by SentryPreferences.scheduleEnabled.state.collectAsState()

    val pm = remember(context) { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var batteryOk by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName)) }
    var listenerEnabled by remember { mutableStateOf(SentryAutoReplyManager.isNotificationListenerEnabled(context)) }
    // Both can change while the user is in Android's settings.
    LifecycleResumeEffect(context) {
        batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)
        listenerEnabled = SentryAutoReplyManager.isNotificationListenerEnabled(context)
        onPauseOrDispose { }
    }
    // Connecting right after the app starts takes a moment, which is not a problem to show.
    var slowToConnect by remember { mutableStateOf(false) }
    LaunchedEffect(listenerConnected) {
        slowToConnect = false
        if (!listenerConnected) {
            delay(8_000)
            slowToConnect = true
        }
    }

    val appNames = remember(appsRaw) {
        appsRaw.split(',').mapNotNull { pkg ->
            when (pkg.trim()) {
                "com.whatsapp" -> "WhatsApp"
                "com.whatsapp.w4b" -> "Business"
                "org.telegram.messenger" -> "Telegram"
                "com.instagram.android" -> "Instagram"
                else -> null
            }
        }
    }

    val cooldownLabel = when {
        cooldownSecs == 0 -> if (scheduleEnabled) "Quiet hours on" else "Off"
        cooldownSecs < 60 -> "${cooldownSecs}s"
        else -> "${cooldownSecs / 60} min"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // header
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Replies", color = Ink.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Settings",
                color = Ink.text2,
                fontSize = 15.sp,
                modifier = Modifier
                    .clickable { SentryNav.open(SubScreen.SettingsHub) }
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
            )
        }

        Spacer(Modifier.height(22.dp))

        // only when something is actually wrong
        when {
            !listenerEnabled -> SetupCard(
                "Finish setup to start replying",
                "Sentry needs notification access to see your messages.", Ink.danger,
            )
            enabled && slowToConnect -> SetupCard(
                "Not connected to your notifications",
                "Sentry keeps trying. If this stays, turn its notification access off and on again.", Ink.warning,
            )
            !batteryOk -> SetupCard(
                "Allow unrestricted battery",
                "Sentry replies without it, but your phone may stop it when the screen is off.", Ink.warning,
            )
        }

        // large status
        Text(
            if (enabled) "On" else "Off",
            color = Ink.text,
            fontSize = 46.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (enabled) if (appNames.isEmpty()) "No apps selected" else "Listening to ${appNames.joinToString(", ")}" else "Paused — nothing will be sent",
            color = Ink.text2,
            fontSize = 14.5.sp,
        )

        Spacer(Modifier.height(16.dp))

        // Pause / Resume — same autoReplyEnabled master switch
        Text(
            if (enabled) "Pause" else "Resume",
            color = Ink.text,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Ink.fill)
                .clickable { SentryPreferences.setAutoReply(!enabled) }
                .padding(horizontal = 26.dp, vertical = 12.dp),
        )

        Spacer(Modifier.height(22.dp))
        JDivider()

        // plain setting rows
        PlainRow(
            title = "Who gets replies",
            value = SentryAutoReplyHelper.parseContacts(excludedRaw).size.let {
                if (it == 0) "Everyone" else "Everyone except $it"
            },
            onClick = { SentryNav.open(SubScreen.WhoGetsReplies) },
        )
        JDivider()
        PlainRow(
            title = "Apps and groups",
            value = if (appNames.isEmpty()) "None" else appNames.joinToString(", "),
            onClick = { SentryNav.open(SubScreen.AppsGroups) },
        )
        JDivider()
        PlainRow(
            title = "Reply style",
            value = if (aiDraft) "AI" else "Fallback",
            onClick = { SentryNav.open(SubScreen.AiReplyBehaviour) },
        )
        JDivider()
        PlainRow(
            title = "Cooldown and quiet hours",
            value = cooldownLabel,
            onClick = { SentryNav.open(SubScreen.SchedulesCooldown) },
        )
        JDivider()
        PlainRow(
            title = "Flagged sentences",
            onClick = { SentryNav.open(SubScreen.FlaggedSentences) },
        )
        JDivider()

        LivePreview()

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SetupCard(title: String, text: String, color: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .border(BorderStroke(1.dp, color.copy(alpha = 0.4f)), RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = Ink.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
        JHint(text)
        ApprovalButton("Open permissions") { SentryNav.open(SubScreen.SystemAuth) }
    }
    Spacer(Modifier.height(18.dp))
}

/** The latest messages and what Sentry did with them. */
@Composable
private fun LivePreview() {
    val items by LiveFeed.items.collectAsState()
    Spacer(Modifier.height(18.dp))
    SectionLabel("LIVE")
    if (items.isEmpty()) {
        Spacer(Modifier.height(8.dp))
        JHint("New messages show up here as they arrive, with what Sentry did and why.")
        Spacer(Modifier.height(8.dp))
    }
    items.take(4).forEach {
        LiveRow(it)
        JDivider()
    }
    PlainRow("All recent messages") { SentryNav.open(SubScreen.LiveFeed) }
}
