package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.ai.AiProvider
import com.aesterisks.sentry.data.ai.Health
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.ai.ReplyAi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDialog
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
import kotlinx.coroutines.launch

@Composable
private fun rememberProviders(): List<AiProvider> {
    val json by SentryPreferences.aiProviders.state.collectAsState()
    val keys by SentryPreferences.providerKeys.state.collectAsState()
    return remember(json, keys) { Providers.parse(json, keys) }
}

/** The services that answer when Gemini can't, in the order they are tried. */
@Composable
fun ProvidersScreen() {
    val providers = rememberProviders()
    SubScreenScaffold(title = "Backup providers", onBack = { SentryNav.back() }) {
        JHint(
            "Gemini always comes first. When it can't answer a message, Sentry asks these in order. " +
                "Voice calls and Chat stay on Gemini.",
        )
        if (providers.isNotEmpty()) {
            RowCard {
                providers.forEachIndexed { i, p ->
                    if (i > 0) JDivider()
                    PlainRow("${i + 1}. ${p.name.ifBlank { "Unnamed" }}", stateOf(p, resting(p))) { SentryNav.open(SubScreen.Provider(p.id)) }
                }
            }
        }

        if (providers.size < Providers.MAX) {
            SectionLabel("ADD")
            RowCard {
                (Providers.PRESETS + AiProvider("", "", "", "")).forEachIndexed { i, preset ->
                    if (i > 0) JDivider()
                    PlainRow(preset.name.ifEmpty { "Other service" }) {
                        Providers.add(preset)?.let { SentryNav.open(SubScreen.Provider(it)) }
                    }
                }
            }
            JHint("Any service with an OpenAI-compatible API works.")
        }
        JHint(
            "These services then receive the same messages and profile text as Gemini, under their own privacy terms. " +
                "Codes, passwords, card and bank messages are never sent to any of them.",
        )
    }
}

/** Follows limits and failures while the screen is open. */
@Composable
private fun resting(p: AiProvider): Health.Rest? {
    Health.shared.changes.collectAsState().value
    return Health.shared.rest(p.tag)
}

private fun stateOf(p: AiProvider, rest: Health.Rest? = null): String = when {
    !p.on -> "Off"
    !p.ready -> "Not finished"
    rest != null -> "Skipped until ${clockTime(rest.until)}"
    else -> "On"
}

@Composable
fun ProviderScreen(id: String) {
    val providers = rememberProviders()
    val provider = providers.firstOrNull { it.id == id }
    if (provider == null) {
        LaunchedEffect(id) { SentryNav.back() }
        return
    }
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    // Belongs to the settings that were tested, so it disappears when they change.
    var result by remember(provider.tag) { mutableStateOf<ReplyAi.Test?>(null) }
    var askRemove by remember { mutableStateOf(false) }

    SubScreenScaffold(title = provider.name.ifBlank { "Backup provider" }, onBack = { SentryNav.back() }) {
        JCard {
            JSwitch("Use this provider", stateOf(provider).takeIf { provider.on && !provider.ready }?.let { "Add the address, key and model first" }, provider.on) {
                Providers.update(provider.copy(on = it))
            }
            resting(provider)?.let {
                Text("Skipped until ${clockTime(it.until)}: ${it.reason}", color = Ink.warning, fontSize = 13.sp)
            }
            JField("Name", provider.name) { Providers.update(provider.copy(name = it.take(30))) }
            JField("Address", provider.baseUrl, placeholder = "https://api.example.com/v1") {
                Providers.update(provider.copy(baseUrl = it.trim().take(200)))
            }
            if (provider.baseUrl.isNotEmpty() && Providers.baseUrl(provider.baseUrl) == null) {
                Text("The address must be complete and start with https://", color = Ink.danger, fontSize = 13.sp)
            }
            JField("API key", provider.key, secret = true) { Providers.update(provider.copy(key = Providers.cleanKey(it).take(400))) }
            JField("Model", provider.model) { Providers.update(provider.copy(model = it.trim().take(120))) }
            KEY_PAGES[Providers.baseUrl(provider.baseUrl)]?.let { JHint("Create a key at $it.") }
        }

        JCard {
            result?.let { Text(it.message, color = if (it.ok) Ink.success else Ink.danger, fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ApprovalButton(if (testing) "Testing…" else "Test") {
                    if (!testing && !provider.ready) {
                        result = ReplyAi.Test(false, "Add the address, key and model first.")
                    } else if (!testing) {
                        testing = true
                        result = null
                        scope.launch {
                            try {
                                result = ReplyAi.test(provider)
                            } finally {
                                testing = false
                            }
                        }
                    }
                }
            }
            JHint("The test sends one short made-up message and uses one or two requests.")
        }

        Column {
            if (providers.first().id != id) {
                Text(
                    "Move up", color = Ink.accent, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().clickable { Providers.moveUp(id) }.padding(vertical = 14.dp),
                )
                JDivider()
            }
            Text(
                "Remove", color = Ink.danger, fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().clickable { askRemove = true }.padding(vertical = 14.dp),
            )
        }
        JHint("Position ${providers.indexOf(provider) + 1} of ${providers.size}.")
    }
    if (askRemove) {
        JDialog("Remove ${provider.name.ifBlank { "this provider" }}?", { askRemove = false }, confirm = "Remove", danger = true, onConfirm = {
            askRemove = false
            Providers.remove(id)
        }) { JHint("Its key is deleted from this phone.") }
    }
}

private val KEY_PAGES = mapOf(
    "https://api.groq.com/openai/v1" to "console.groq.com/keys",
    "https://openrouter.ai/api/v1" to "openrouter.ai/keys",
)
