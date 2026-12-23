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
import androidx.compose.runtime.getValue
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JExpander
import com.aesterisks.sentry.ui.components.JField
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.JSwitch
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** AI provider key, personality, tone and writing style. */
@Composable
fun AiPersonalityScreen() {
    val apiKey by SentryPreferences.liveApiKey.state.collectAsState()
    val persona by SentryPreferences.aiPersona.state.collectAsState()
    val styleExamples by SentryPreferences.styleExamples.state.collectAsState()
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

        SectionLabel("PERSONALITY")
        JCard {
            JField("About you (facts the AI may use)", persona) {
                SentryPreferences.aiPersona.set(it.take(300))
            }
            JHint("Truth-sheet: “single, college student, lives in Jammu” — never invented.")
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
            JField(
                "Paste 3-5 of your real replies",
                styleExamples,
                singleLine = false,
            ) { SentryPreferences.styleExamples.set(it.take(600)) }
            JHint("The AI imitates these when drafting. Blank = its own style.")
        }

        JExpander(title = "Advanced — voice name") {
            JField("Live-call voice (e.g. Puck, Kore, Aoede)", voiceName) {
                SentryPreferences.voiceVoiceName.set(it.take(40))
            }
            JHint("Applies to the Voice tab's live call.")
        }
    }
}
