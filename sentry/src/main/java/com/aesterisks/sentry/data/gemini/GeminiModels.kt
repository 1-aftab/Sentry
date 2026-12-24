package com.aesterisks.sentry.data.gemini

import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.prefs.SentryPreferences.Pref
import org.json.JSONObject

/**
 * Which Gemini models Sentry uses. They can be changed in Settings, because Google retires old
 * models and Sentry must keep working without an app update.
 */
object GeminiModels {
    const val DEFAULT_VOICE = "gemini-3.8-live"

    class Slot(
        val label: String,
        val default: String,
        /** Empty means [default], so a later version of the app can bring a newer one. */
        val pref: Pref<String>,
        /** What Google must list the model for. */
        val method: String = "generateContent",
    ) {
        val current: String get() = clean(pref.value).ifEmpty { default }
    }

    /** The main model answers fast and has the largest free limit. The others have limits of their own. */
    val text = listOf(
        Slot("Main model", "gemini-3.5-flash-lite", SentryPreferences.modelMain),
        Slot("Second model, used when the main one is slow", "gemini-3.6-flash", SentryPreferences.modelFast),
        Slot("Backup model", "gemini-flash-lite-latest", SentryPreferences.modelBackup),
    )
    val voice = Slot("Voice model", DEFAULT_VOICE, SentryPreferences.modelVoice, "bidiGenerateContent")

    /** Text models in the order they are tried. */
    fun list(): List<String> = text.map { it.current }.distinct()

    /**
     * The setting that makes a model answer without reasoning first, or null to leave it out. Flash-Lite
     * already works that way and refuses the setting, and so does every model from Gemini 4 on.
     */
    fun skipThinking(model: String): JSONObject? =
        if (Regex("gemini-[23](\\.\\d+)?-flash(?!-lite).*").matches(model)) JSONObject().put("thinkingBudget", 0) else null

    /** Accepts names pasted with a "models/" prefix or stray spaces. */
    fun clean(raw: String): String =
        raw.trim().removePrefix("models/").filter { it.isLetterOrDigit() || it in "-._" }.take(80)
}
