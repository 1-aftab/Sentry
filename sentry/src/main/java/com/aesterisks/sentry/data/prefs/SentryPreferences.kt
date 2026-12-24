package com.aesterisks.sentry.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.aesterisks.sentry.data.activity.TotalName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sentry settings. One SharedPreferences file, every value a live StateFlow so the
 * Compose screens update instantly. Reads are safe from any thread.
 */
object SentryPreferences {
    private var sp: SharedPreferences? = null

    /** The API key has its own file, which is left out of Android's cloud backup. */
    private var secrets: SharedPreferences? = null

    /** One persisted value with a live flow. */
    class Pref<T : Any>(val key: String, val default: T, internal val secret: Boolean = false) {
        private val flow = MutableStateFlow(default)
        val state: StateFlow<T> get() = flow
        val value: T get() = flow.value

        fun set(v: T) {
            flow.value = v
            val e = (if (secret) secrets else sp)?.edit() ?: return
            when (v) {
                is Boolean -> e.putBoolean(key, v)
                is Int -> e.putInt(key, v)
                is Long -> e.putLong(key, v)
                is Float -> e.putFloat(key, v)
                is String -> e.putString(key, v)
                else -> {}
            }
            e.apply()
        }

        @Suppress("UNCHECKED_CAST")
        internal fun load(p: SharedPreferences) {
            val d = default
            flow.value = when (d) {
                is Boolean -> p.getBoolean(key, d)
                is Int -> p.getInt(key, d)
                is Long -> p.getLong(key, d)
                is Float -> p.getFloat(key, d)
                is String -> p.getString(key, d) ?: d
                else -> d
            } as T
        }

        /** Restores one value from a backup entry (types: b/i/l/f/s). */
        fun restoreRaw(type: String, v: Any): Boolean {
            @Suppress("UNCHECKED_CAST")
            when (type) {
                "b" -> set(v as T)
                "i" -> set(v as T)
                "l" -> set(v as T)
                "f" -> set(v as T)
                "s" -> set(v as T)
                else -> return false
            }
            return true
        }
    }

    private val all = mutableListOf<Pref<*>>()
    private fun <T : Any> pref(key: String, default: T, secret: Boolean = false): Pref<T> =
        Pref(key, default, secret).also { all += it }

    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("sentry_prefs", Context.MODE_PRIVATE)
        val s = context.getSharedPreferences("sentry_secret", Context.MODE_PRIVATE)
        moveKey(from = p, to = s)
        sp = p
        secrets = s
        all.forEach { it.load(if (it.secret) s else p) }
        // Settings from older versions. The old approval queue held message text in plain form.
        val stale = OLD_KEYS.filter(p::contains)
        if (stale.isNotEmpty()) p.edit().apply { stale.forEach(::remove) }.apply()
        convertOldSettings()
        val now = System.currentTimeMillis()
        if (ignoreBefore.value == 0L) ignoreBefore.set(now)
        if (reportSince.value == 0L) reportSince.set(now)
    }

    /** Up to 1.6.1 the key was stored with the other settings. It is only removed there once it is saved here. */
    private fun moveKey(from: SharedPreferences, to: SharedPreferences) {
        val old = from.getString("live_api_key", null) ?: return
        if (to.contains("live_api_key") || to.edit().putString("live_api_key", old).commit()) {
            from.edit().remove("live_api_key").commit()
        }
    }

    /** Moves settings of older versions to where they are now. Also runs after restoring an old backup. */
    private fun convertOldSettings() {
        if (styleExamples.value.isNotBlank()) {
            if (OwnerProfile.examples.isEmpty()) {
                examplePairs.set(OwnerProfile.saveExamples(OwnerProfile.examplesFromText(styleExamples.value)))
            }
            styleExamples.set("")
        }
    }

    private val OLD_KEYS = listOf(
        "reply_mode", "direct_saved_contacts", "only_allowed_contacts", "allowed_contacts",
        "approval_scope", "otp_guard", "quota_date_key", "quota_ai_ok", "quota_ai_fail",
        "quota_fallback", "stat_approved", "stat_rejected", "pending_queue_json",
        "acted_message_ids", "reject_fallback_idx", "pause_mins", "chat_system",
    )

    // ---- master
    val autoReplyEnabled = pref("auto_reply_enabled", false)
    /** When auto-reply was last switched on. Older messages are not answered on a catch-up. */
    val enabledAt = pref("enabled_at", 0L)
    /** Gap between replies to one person. 0 = off. */
    val cooldownSecs = pref("cooldown_secs", 0)
    val excludedContacts = pref("excluded_contacts", "")
    /** Packages the engine listens to (WhatsApp on by default). */
    val appsEnabled = pref("apps_enabled", "com.whatsapp,com.whatsapp.w4b")
    /** The owner's Instagram usernames, one per line, learned from Sentry's own replies. */
    val instagramUsernames = pref("instagram_usernames", "")
    /** Reply in group chats only when the message is clearly directed at us. */
    val groupReplyMode = pref("group_reply_mode", "directed")

    // ---- AI drafting
    val aiDraft = pref("ai_draft", true)
    val liveApiKey = pref("live_api_key", "", secret = true)
    /** Empty = the built-in model. See GeminiModels. */
    val modelMain = pref("model_main", "")
    val modelFast = pref("model_fast", "")
    val modelBackup = pref("model_backup", "")
    val modelVoice = pref("model_voice", "")
    val aiPersona = pref("ai_persona", "")
    /** casual | balanced | formal — injected into the reply prompt. */
    val tone = pref("tone", "casual")
    val autoReplyTemplate = pref("auto_reply_template", "Abhi busy hoon, thodi der mein baat karta hoon.")
    val fallback2 = pref("fallback_2", "")
    val fallback3 = pref("fallback_3", "")
    val fallback4 = pref("fallback_4", "")
    /** Example replies as JSON. See OwnerProfile. */
    val examplePairs = pref("example_pairs", "[]")
    /** The examples of versions before 1.7.1. Moved to [examplePairs], then emptied. */
    private val styleExamples = pref("style_examples", "")

    // ---- schedule (quiet hours)
    val scheduleEnabled = pref("schedule_enabled", false)
    val scheduleStart = pref("schedule_start", 22)   // hour 0..23 (inclusive)
    val scheduleEnd = pref("schedule_end", 7)        // hour 0..23 (exclusive)

    // ---- VIP (bypass cooldown)
    val vipContacts = pref("vip_contacts", "")

    // ---- activity records and daily report
    val reportEnabled = pref("report_enabled", true)
    /** Minutes after local midnight. */
    val reportTime = pref("report_time", 21 * 60)
    /** When the report was switched on or moved, so an earlier slot is not sent late. */
    val reportSince = pref("report_since", 0L)
    /** 7 | 30 | 90 days, or 0 = keep forever. */
    val retentionDays = pref("retention_days", 30)
    /** Messages older than this were handled by an older version, or their records were deleted. */
    val ignoreBefore = pref("ignore_before", 0L)

    // ---- chat (text chatbot screen)
    /** The single conversation of versions before 1.3. Imported once by ChatStore, then emptied. */
    val chatHistory = pref("chat_history", "")
    /** Off: new conversations are forgotten when Sentry closes. */
    val saveChats = pref("save_chats", true)

    // ---- problems and live feed
    val problemAlerts = pref("problem_alerts", true)
    /** Problems already announced, as JSON. See ProblemAlerts. */
    val openAlerts = pref("open_alerts", "{}")
    /** When the last message was seen in each app, as JSON {app name: time}. */
    val lastSeen = pref("last_seen", "{}")

    // ---- voice call
    val voiceVoiceName = pref("voice_voice", "Puck")

    // ---- backup
    val schemaVersion = pref("schema_version", 1)

    /** Per-contact private notes as JSON {senderKey: note} — injected into AI drafts. */
    val contactNotes = pref("contact_notes", "{}")

    // ---- Part 4: personality & behaviour (no forced defaults) ----
    /** Custom behaviour description — the Personality field. */
    val personalityText = pref("personality_text", "")
    /** auto | casual | formal | professional | friendly | reserved | custom */
    val commStyle = pref("comm_style", "auto")
    /** off | subtle | frequent */
    val humour = pref("humour", "off")
    /** short | balanced | detailed */
    val responseLength = pref("response_length", "balanced")
    /** 0..100 — lower = casual, higher = formal (only nudged when != 50). */
    val formalityLevel = pref("formality_level", 50)
    /** never | minimal | normal */
    val emojiUsage = pref("emoji_usage", "minimal")
    /** auto | preferred */
    val languageMode = pref("language_mode", "auto")
    val preferredLanguage = pref("preferred_language", "Hinglish")
    /** Free-form behavioural instructions appended to every draft prompt. */
    val customInstructions = pref("custom_instructions", "")

    // ---- all-time counters from before 1.6.0, imported once into the activity database
    private val statSent = pref("stat_sent", 0)
    private val statHeld = pref("stat_held", 0)
    private val statIgnored = pref("stat_ignored", 0)
    private val statBlocked = pref("stat_blocked", 0)

    fun legacyTotals(): Map<String, Long> = mapOf(
        TotalName.WA_AUTO_SENT to statSent.value.toLong(),
        TotalName.WA_SAFETY to statHeld.value.toLong(),
        TotalName.WA_SKIPPED to (statIgnored.value + statBlocked.value).toLong(),
    )

    fun setAutoReply(on: Boolean) {
        if (on) enabledAt.set(System.currentTimeMillis())
        autoReplyEnabled.set(on)
    }

    /** State of this phone rather than a setting, so it stays out of backup files. */
    private val deviceOnly: Set<Pref<*>> by lazy {
        setOf(
            enabledAt, reportSince, ignoreBefore, statSent, statHeld, statIgnored, statBlocked,
            chatHistory, openAlerts, lastSeen,
        )
    }

    /** Every setting as a shareable JSON backup. The API key is only in it when asked for. */
    fun backupJson(includeKey: Boolean): String {
        val arr = JSONArray()
        all.forEach { p ->
            if (p in deviceOnly || (p.secret && !includeKey)) return@forEach
            val o = JSONObject().put("k", p.key)
            when (val v = p.value) {
                is Boolean -> o.put("t", "b").put("v", v)
                is Int -> o.put("t", "i").put("v", v)
                is Long -> o.put("t", "l").put("v", v)
                is Float -> o.put("t", "f").put("v", v.toDouble())
                is String -> o.put("t", "s").put("v", v)
                else -> return@forEach
            }
            arr.put(o)
        }
        return JSONObject().put("app", "sentry").put("prefs", arr).toString()
    }

    /** Restores a backup produced by [backupJson]. Returns count applied, -1 if not ours. */
    fun restoreJson(json: String): Int {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return -1
        if (root.optString("app") != "sentry") return -1
        val arr = root.optJSONArray("prefs") ?: return -1
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("k")
            val type = o.optString("t")
            val target = all.firstOrNull { it.key == key && it !in deviceOnly } ?: continue
            val v: Any = when (type) {
                "b" -> o.optBoolean("v")
                "i" -> o.optInt("v")
                "l" -> o.optLong("v")
                "f" -> o.optDouble("v").toFloat()
                "s" -> o.optString("v")
                else -> continue
            }
            if (target.restoreRaw(type, v)) n++
        }
        convertOldSettings()
        return n
    }
}
