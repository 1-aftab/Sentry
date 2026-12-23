package com.aesterisks.sentry.ui.screens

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/**
 * Stats tab: one large number (today's AI replies), simple rows beneath it,
 * and an all-time block. The old "Manage" pill lived in a Row next to a
 * heightless hint and got clipped on phones — it is a full row now.
 */
@Composable
fun DashboardScreen() {
    val listenerEnabled = SentryAutoReplyManager.isNotificationListenerEnabled(
        androidx.compose.ui.platform.LocalContext.current,
    )
    val listenerConnected by SentryAutoReplyManager.listenerConnected.collectAsState()
    val autoReply by SentryPreferences.autoReplyEnabled.state.collectAsState()
    val quotaAiOk by SentryPreferences.quotaAiOk.state.collectAsState()
    val quotaAiFail by SentryPreferences.quotaAiFail.state.collectAsState()
    val quotaFallback by SentryPreferences.quotaFallback.state.collectAsState()
    val statSent by SentryPreferences.statSent.state.collectAsState()
    val statHeld by SentryPreferences.statHeld.state.collectAsState()
    val statIgnored by SentryPreferences.statIgnored.state.collectAsState()
    val statBlocked by SentryPreferences.statBlocked.state.collectAsState()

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
            Text("Stats", color = Ink.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Settings",
                color = Ink.text2,
                fontSize = 15.sp,
                modifier = Modifier
                    .clickable { SentryNav.open(SubScreen.SettingsHub) }
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
            )
        }

        Spacer(Modifier.height(26.dp))

        // the one large number
        Text(
            quotaAiOk.toString(),
            color = Ink.text,
            fontSize = 58.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(2.dp))
        Text("AI replies sent today", color = Ink.text, fontSize = 15.5.sp)
        Text(
            "chat, voice and WhatsApp — resets with Gemini's daily free quota (~1:30 PM IST)",
            color = Ink.text2,
            fontSize = 12.5.sp,
        )

        Spacer(Modifier.height(24.dp))
        JDivider()

        PlainRow("Failed attempts", quotaAiFail.toString(),
            valueColor = if (quotaAiFail > 0) Ink.warning else Ink.text2)
        JDivider()
        PlainRow("Fallback replies", quotaFallback.toString())

        Spacer(Modifier.height(18.dp))
        SectionLabel("ALL TIME — WHATSAPP")
        PlainRow("Auto-sent", statSent.toString(), valueColor = Ink.text)
        JDivider()
        PlainRow("Safety shielded", statHeld.toString(), valueColor = Ink.text)
        JDivider()
        PlainRow(
            "Ignored or skipped",
            (statIgnored + statBlocked).toString(),
            valueColor = Ink.text,
        )

        Spacer(Modifier.height(10.dp))
        JHint(
            "The big number counts every AI reply today across chat, voice and WhatsApp " +
                "(resets with the Gemini quota day). Auto-sent counts WhatsApp replies since install.",
        )

        Spacer(Modifier.height(10.dp))
        JDivider()
        PlainRow(
            title = "Gemini API key",
            value = "Manage",
            onClick = { SentryNav.open(SubScreen.AiPersonality) },
        )
        JDivider()
        PlainRow(
            title = "Notification listener",
            value = when {
                !listenerEnabled -> "Not granted"
                listenerConnected -> "Connected"
                else -> "Waiting"
            },
            valueColor = when {
                !listenerEnabled -> Ink.danger
                listenerConnected -> Ink.success
                else -> Ink.warning
            },
        )
        JDivider()
        PlainRow(
            title = "Auto-reply",
            value = if (autoReply) "On" else "Off",
            valueColor = if (autoReply) Ink.success else Ink.text2,
        )
        JDivider()
        PlainRow(
            title = "Sentry",
            value = "v${com.aesterisks.sentry.BuildConfig.VERSION_NAME}",
        )

        Spacer(Modifier.height(16.dp))
    }
}
