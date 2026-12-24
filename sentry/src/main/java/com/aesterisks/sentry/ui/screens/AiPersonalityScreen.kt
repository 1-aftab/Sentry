package com.aesterisks.sentry.ui.screens

import com.aesterisks.sentry.theme.Ink
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.gemini.GeminiModels
import kotlinx.coroutines.launch
import com.aesterisks.sentry.data.prefs.OwnerProfile
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JExpander
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.PlainRow
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import com.aesterisks.sentry.ui.nav.SubScreen

/** AI provider key, personality, tone and writing style. */
@Composable
fun AiPersonalityScreen() {
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val persona by SentryPreferences.aiPersona.state.collectAsState()
    val examples by SentryPreferences.examplePairs.state.collectAsState()
    val voiceName by SentryPreferences.voiceVoiceName.state.collectAsState()
    val behaviour by SentryPreferences.personalityText.state.collectAsState()
    val style by SentryPreferences.commStyle.state.collectAsState()
    val humour by SentryPreferences.humour.state.collectAsState()
    val length by SentryPreferences.responseLength.state.collectAsState()
    val formality by SentryPreferences.formalityLevel.state.collectAsState()
    val emoji by SentryPreferences.emojiUsage.state.collectAsState()
    val langMode by SentryPreferences.languageMode.state.collectAsState()
    val preferredLang by SentryPreferences.preferredLanguage.state.collectAsState()
    val custom by SentryPreferences.customInstructions.state.collectAsState()

    SubScreenScaffold(title = "AI & Personality", onBack = { SentryNav.back() }) {
        SectionLabel("PROVIDER")
        JCard {
            JField("Gemini API key (AI Studio)", apiKey, secret = true) {
                SentryPreferences.liveApiKey.set(it.trim())
            }
            JHint("Shared by auto-reply, chat and voice calls.")
        }

        SectionLabel("MODELS")
        ModelsCard()

        SectionLabel("PERSONALITY")
        JCard {
            JField("About me", persona, singleLine = false) {
                SentryPreferences.aiPersona.set(it.take(OwnerProfile.ABOUT_MAX))
            }
            JHint(
                "${persona.length} of ${OwnerProfile.ABOUT_MAX} characters. Write 300 to 500 words about yourself. Replies, " +
                    "Chat and voice calls use it, so leave out anything your contacts shouldn't know.",
            )
        }

        SectionLabel("BEHAVIOUR")
        JCard {
            JField("How should Sentry behave?", behaviour) {
                SentryPreferences.personalityText.set(it.take(400))
            }
            JHint("e.g. calm and professional · witty · reserved. Neutral if empty.")
        }

        SectionLabel("COMMUNICATION STYLE")
        JCard {
            SegmentedRow(
                options = listOf(
                    "auto" to "Auto",
                    "casual" to "Casual",
                    "formal" to "Formal",
                    "custom" to "Custom",
                ),
                selected = style,
            ) { SentryPreferences.commStyle.set(it) }
            SegmentedRow(
                options = listOf(
                    "professional" to "Professional",
                    "friendly" to "Friendly",
                    "reserved" to "Reserved",
                ),
                selected = style,
            ) { SentryPreferences.commStyle.set(it) }
            JHint("Auto = neutral, adapt to the conversation.")
        }

        SectionLabel("HUMOUR")
        JCard {
            SegmentedRow(
                options = listOf(
                    "off" to "Off",
                    "subtle" to "Subtle",
                    "frequent" to "Frequent",
                ),
                selected = humour,
            ) { SentryPreferences.humour.set(it) }
        }

        SectionLabel("RESPONSE LENGTH")
        JCard {
            SegmentedRow(
                options = listOf(
                    "short" to "Short",
                    "balanced" to "Balanced",
                    "detailed" to "Detailed",
                ),
                selected = length,
            ) { SentryPreferences.responseLength.set(it) }
        }

        SectionLabel("FORMALITY")
        JCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Relaxed", color = Ink.text2, fontSize = 13.sp)
                Text("$formality / 100", color = Ink.accent, fontSize = 13.sp)
                Text("Formal", color = Ink.text2, fontSize = 13.sp)
            }
            Slider(
                value = formality.toFloat(),
                onValueChange = { SentryPreferences.formalityLevel.set(it.toInt()) },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = Ink.accent,
                    activeTrackColor = Ink.accent,
                    inactiveTrackColor = Ink.fill,
                ),
            )
        }

        SectionLabel("EMOJIS")
        JCard {
            SegmentedRow(
                options = listOf(
                    "never" to "Never",
                    "minimal" to "Minimal",
                    "normal" to "Normal",
                ),
                selected = emoji,
            ) { SentryPreferences.emojiUsage.set(it) }
        }

        SectionLabel("LANGUAGE")
        JCard {
            SegmentedRow(
                options = listOf(
                    "auto" to "Match theirs",
                    "preferred" to "Preferred",
                ),
                selected = langMode,
            ) { SentryPreferences.languageMode.set(it) }
            if (langMode == "preferred") {
                JField("Preferred language", preferredLang) {
                    SentryPreferences.preferredLanguage.set(it.take(40))
                }
            } else {
                JHint("Follows Hinglish/English of whoever is texting.")
            }
        }

        SectionLabel("CUSTOM INSTRUCTIONS")
        JCard {
            JField("Extra behavioural rules", custom, singleLine = false) {
                SentryPreferences.customInstructions.set(it.take(400))
            }
            JHint("Appended to every draft. Cannot override safety rules.")
        }

        SectionLabel("WRITING STYLE")
        JCard {
            PlainRow("Example replies", "${OwnerProfile.parseExamples(examples).size} of ${OwnerProfile.EXAMPLES_MAX}") {
                SentryNav.open(SubScreen.Examples)
            }
        }

        JExpander(title = "Advanced — voice name") {
            JField("Live-call voice (e.g. Puck, Kore, Aoede)", voiceName) {
                SentryPreferences.voiceVoiceName.set(it.take(40))
            }
            JHint("Applies to the Voice tab's live call.")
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
