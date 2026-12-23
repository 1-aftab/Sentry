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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.BorderStroke
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/**
 * Replies tab: large On/Off status, Pause/Resume, plain setting rows, and a
 * setup warning card that only appears when the listener or battery
 * optimisation is actually missing.
 */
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
    val lastAi by SentryAutoReplyManager.lastAiStatus.collectAsState()

    val pm = remember(context) { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var batteryOk by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName)) }
    val listenerEnabled = SentryAutoReplyManager.isNotificationListenerEnabled(context)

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
                .background(Ink.fill, RoundedCornerShape(999.dp))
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
            title = "Safety Shield",
            onClick = { SentryNav.open(SubScreen.ApprovalSafety) },
        )
        JDivider()

        // setup warning — only when something is actually wrong
        if (!listenerEnabled || !batteryOk) {
            Spacer(Modifier.height(18.dp))
            val broken = buildList {
                if (!listenerEnabled) add("notification access")
                if (!batteryOk) add("unrestricted battery")
            }.joinToString(" and ")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1B1114), RoundedCornerShape(14.dp))
                    .border(BorderStroke(1.dp, Ink.danger.copy(alpha = 0.45f)), RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Finish setup to start replying",
                    color = Ink.text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Sentry needs $broken before it can reply. Fix setup opens the right page.",
                    color = Color(0xFFE8A0A8),
                    fontSize = 13.5.sp,
                )
                Row {
                    ApprovalButton("Fix setup") { SentryNav.open(SubScreen.SystemAuth) }
                }
            }
        }

        lastAi?.let {
            Spacer(Modifier.height(14.dp))
            JHint("Last AI attempt: $it")
        }

        if (listenerEnabled && !listenerConnected) {
            Spacer(Modifier.height(12.dp))
            JHint("Waiting for the notification listener to connect…")
        }

        Spacer(Modifier.height(8.dp))
    }
}
