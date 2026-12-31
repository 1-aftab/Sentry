package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.data.prefs.AppRules
import com.aesterisks.sentry.data.prefs.Feature
import com.aesterisks.sentry.data.prefs.Policy
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/**
 * One switch for every feature, in one place.
 *
 * Opened for everyone (Settings → Replies → Controls) or for one app (Apps → an app → Every
 * feature). A person's copy is on their own page, under "What Sentry does here". The closest switch
 * wins: a person's choice, then the app's, then everyone's — [Policy] is the only thing that decides.
 */
@Composable
fun ControlsScreen(scope: String) {
    val pkg = scope.removePrefix(APP_PREFIX).takeIf { scope.startsWith(APP_PREFIX) }.orEmpty()
    if (pkg.isNotEmpty()) AppControlsScreen(pkg) else EveryoneControlsScreen()
}

/** The prefix used in [SubScreen.Controls] for one app rather than everyone. */
const val APP_PREFIX = "app:"

@Composable
private fun EveryoneControlsScreen() {
    SubScreenScaffold(title = "Controls", onBack = { SentryNav.back() }) {
        JCard {
            JHint(
                "Every switch Sentry has, in one place. These are for everyone: an app or a person can " +
                    "take one over on their own page, and the closest one wins.",
            )
        }

        SectionLabel("WHAT SENTRY DOES")
        JCard {
            Feature.entries.forEachIndexed { i, feature ->
                if (i > 0) JDivider()
                // Read through the flow, or the switch would keep showing what it was.
                val on by feature.prefState().collectAsState()
                JSwitch(title = feature.label, subtitle = feature.note, checked = on) { feature.setEveryone(it) }
            }
        }

        SectionLabel("ONE APP OR ONE PERSON")
        JCard {
            PlainRow("An app's own switches", "Choose an app") { SentryNav.open(SubScreen.Apps) }
            JDivider()
            PlainRow("A person's own switches", "Choose a person") { SentryNav.open(SubScreen.People) }
            JHint(
                "Open an app or a person from here, then choose what they answer differently. Everything " +
                    "you leave alone follows the switches above.",
            )
        }

        JCard {
            JHint(
                "Codes, passwords, bank details and urgent messages are stopped for everyone, everywhere. " +
                    "They have no switch.",
            )
        }
    }
}

@Composable
private fun AppControlsScreen(pkg: String) {
    val app = ChatApps.find(pkg) ?: return
    val raw by SentryPreferences.appSettings.state.collectAsState()
    val settings = AppRules.of(pkg, raw)

    SubScreenScaffold(title = app.name, onBack = { SentryNav.back() }) {
        JCard {
            JHint(
                "What ${app.name} does differently from everyone else. A switch you leave alone follows " +
                    "the setting for everyone.",
            )
        }

        SectionLabel("WHAT SENTRY DOES HERE")
        JCard {
            Feature.entries.forEachIndexed { i, feature ->
                if (i > 0) JDivider()
                val own = settings.features[feature.id]
                JSwitch(
                    title = feature.label,
                    subtitle = when (own) {
                        null -> "Follows everyone: ${if (feature.everyone()) "on" else "off"}"
                        else -> "${if (own) "On" else "Off"} · just for ${app.name}"
                    },
                    checked = Policy.isOn(feature, null, settings),
                ) { on -> Policy.setApp(feature, pkg, on) }
            }
            if (settings.features.isNotEmpty()) {
                JDivider()
                ApprovalButton("Follow everyone again in ${app.name}") {
                    AppRules.set(pkg, settings.copy(features = emptyMap()))
                }
            }
        }

        JCard {
            JHint(
                "One person can still go further than this app: People → their name → What Sentry does " +
                    "here.",
            )
        }
    }
}
