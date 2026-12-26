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
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Which notifications Sentry may show, and where their sounds are set. */
@Composable
fun AlertsScreen() {
    val context = LocalContext.current
    val alerts by SentryPreferences.problemAlerts.state.collectAsState()

    SubScreenScaffold(title = "Alerts", onBack = { SentryNav.back() }) {
        JCard {
            JSwitch(
                title = "Problem alerts",
                subtitle = "When a message could not be answered, Sentry can't see your messages, " +
                    "or the AI stops working. Emergencies always notify you",
                checked = alerts,
            ) {
                SentryPreferences.problemAlerts.set(it)
                if (!it) ProblemAlerts.clearAll()
            }
            JHint(
                "Three kinds of alerts: urgent messages (loud), messages Sentry could not answer, " +
                    "and questions waiting for you.",
            )
        }
        RowCard {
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
            PlainRow("Ask me") { SentryNav.open(com.aesterisks.sentry.ui.nav.SubScreen.AskMe) }
        }
    }
}
