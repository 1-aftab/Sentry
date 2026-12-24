package com.aesterisks.sentry.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.service.ProblemAlerts
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** Gemini, permissions, notifications and data. */
@Composable
fun SystemScreen() {
    val context = LocalContext.current
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val alerts by SentryPreferences.problemAlerts.state.collectAsState()

    SubScreenScaffold(title = "System", onBack = { SentryNav.back() }) {
        SectionLabel("GEMINI")
        JCard {
            JField("Gemini API key (AI Studio)", apiKey, secret = true) { SentryPreferences.liveApiKey.set(it.trim()) }
            JHint("Used for replies, chat and voice calls.")
        }
        RowCard {
            PlainRow("Models") { SentryNav.open(SubScreen.Models) }
            JDivider()
            PlainRow("Backup providers") { SentryNav.open(SubScreen.Providers) }
        }

        SectionLabel("NOTIFICATIONS")
        JCard {
            JSwitch(
                title = "Problem alerts",
                subtitle = "When a message could not be answered, Sentry can't see your messages, or Gemini stops working. " +
                    "Emergencies always notify you",
                checked = alerts,
            ) {
                SentryPreferences.problemAlerts.set(it)
                if (!it) ProblemAlerts.clearAll()
            }
        }

        SectionLabel("THIS PHONE")
        RowCard {
            PlainRow("Permissions") { SentryNav.open(SubScreen.SystemAuth) }
            JDivider()
            PlainRow("Notification sounds") {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            JDivider()
            PlainRow("Backup") { SentryNav.open(SubScreen.DataBackup) }
            JDivider()
            PlainRow("Report, quota and records") { SentryNav.open(SubScreen.ActivitySettings) }
            JDivider()
            PlainRow("About") { SentryNav.open(SubScreen.About) }
        }
    }
}
