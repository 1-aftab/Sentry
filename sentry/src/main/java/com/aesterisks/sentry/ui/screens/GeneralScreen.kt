package com.aesterisks.sentry.ui.screens

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import com.aesterisks.sentry.BuildConfig
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.service.ProblemAlerts
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.NavRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Text

/** General: theme, notifications, startup behaviour. */
@Composable
fun GeneralScreen() {
    val context = LocalContext.current
    var notifOn by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }

    val alerts by SentryPreferences.problemAlerts.state.collectAsState()

    SubScreenScaffold(title = "General", onBack = { SentryNav.back() }) {
        SectionLabel("APPEARANCE")
        RowCard {
            NavRow(
                icon = Icons.Outlined.DarkMode,
                title = "Theme",
                subtitle = "Ink dark with purple accent — Sentry's identity",
                trailing = { StatusPill("Locked", Ink.text2) },
            )
        }

        SectionLabel("NOTIFICATIONS")
        RowCard {
            NavRow(
                icon = Icons.Outlined.Notifications,
                title = "App notifications",
                subtitle = "Daily report, problems and status",
                trailing = {
                    StatusPill(
                        if (notifOn) "On" else "Off",
                        if (notifOn) Ink.success else Ink.danger,
                    )
                },
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    notifOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
                },
            )
        }

        JCard {
            JSwitch(
                title = "Problem alerts",
                subtitle = "Tells you when Sentry can't see your messages, or when Gemini stops working or its daily quota runs out",
                checked = alerts,
            ) {
                SentryPreferences.problemAlerts.set(it)
                if (!it) ProblemAlerts.clearAll()
            }
        }

        SectionLabel("STARTUP")
        RowCard {
            NavRow(
                icon = Icons.Outlined.PowerSettingsNew,
                title = "Start with the phone",
                subtitle = "Sentry reconnects by itself after a restart",
                trailing = { StatusPill("Automatic", Ink.success) },
            )
        }

        JCard {
            JHint("Battery and other permissions are in Settings, System Authorizations.")
        }
    }
}
