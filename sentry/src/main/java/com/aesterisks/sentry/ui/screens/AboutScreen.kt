package com.aesterisks.sentry.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.BuildConfig
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.NavRow
import com.aesterisks.sentry.ui.components.RowCard
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import java.util.Locale

/** About: version, releases, credits. */
@Composable
fun AboutScreen() {
    val context = LocalContext.current

    SubScreenScaffold(title = "About", onBack = { SentryNav.back() }) {
        SectionLabel("VERSION")
        RowCard {
            NavRow(
                icon = Icons.Outlined.Info,
                title = "Sentry v${BuildConfig.VERSION_NAME}",
                subtitle = "Build ${BuildConfig.VERSION_CODE}",
                trailing = { StatusPill("Latest", Ink.accent) },
            )
        }

        SectionLabel("UPDATES")
        RowCard {
            NavRow(
                icon = Icons.Outlined.OpenInNew,
                title = "Releases on GitHub",
                subtitle = "Download the newest APK when you update",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/1-aftab/Sentry/releases/latest")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
            )
        }

        SectionLabel("CREDITS")
        JCard {
            JHint(
                "Sentry is a standalone app built on Aesterisk's proven WhatsApp " +
                    "auto-reply and Gemini engines, with its own Ink-dark identity."
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                JHint("Gemini text · live voice · WhatsApp automation")
            }
        }

        SectionLabel("OPEN SOURCE")
        RowCard {
            NavRow(
                icon = Icons.Outlined.Code,
                title = "Source code",
                subtitle = "1-aftab/Sentry",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/1-aftab/Sentry")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
            )
        }
    }
}
