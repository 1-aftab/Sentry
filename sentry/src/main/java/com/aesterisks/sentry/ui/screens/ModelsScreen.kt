package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import kotlinx.coroutines.launch

/** Which Gemini models Sentry uses. */
@Composable
fun ModelsScreen() {
    val voiceName by SentryPreferences.voiceVoiceName.state.collectAsState()
    SubScreenScaffold(title = "Models", onBack = { SentryNav.back() }) {
        ModelsCard()
        SectionLabel("VOICE CALLS")
        JCard {
            JField("Voice name, e.g. Puck, Kore or Aoede", voiceName) { SentryPreferences.voiceVoiceName.set(it.take(40)) }
        }
    }
}

/** Google retires models from time to time. Changing the name here keeps Sentry working without an update. */
@Composable
private fun ModelsCard() {
    val scope = rememberCoroutineScope()
    val results = remember { mutableStateMapOf<GeminiModels.Slot, GeminiApi.Check>() }
    var testing by remember { mutableStateOf(false) }

    JCard {
        JHint("Leave these empty to use the built-in models. Change one if a test says Google no longer has it.")
        (GeminiModels.text + GeminiModels.voice).forEach { slot ->
            val name by slot.pref.state.collectAsState()
            JField(slot.label, name, placeholder = slot.default) {
                slot.pref.set(it.trim().take(80))
                results.remove(slot)
            }
            results[slot]?.let { result ->
                Text(
                    "${slot.current}: ${result.message}",
                    color = if (result.ok) Ink.success else Ink.danger, fontSize = 13.sp,
                )
                if (result.others.isNotEmpty()) JHint("Tap one of these to use it:")
                result.others.forEach { other ->
                    Text(
                        other, color = Ink.accent, fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                slot.pref.set(other)
                                results.remove(slot)
                            }
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
        ApprovalButton(if (testing) "Testing…" else "Test models") {
            if (!testing) {
                testing = true
                results.clear()
                scope.launch {
                    try {
                        (GeminiModels.text + GeminiModels.voice).forEach { results[it] = GeminiApi.check(it) }
                    } finally {
                        testing = false
                    }
                }
            }
        }
        JHint("The test uses none of your daily quota.")
    }
}
