package com.aesterisks.sentry.data.prefs

import android.content.Context
import android.content.SharedPreferences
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

    /** One persisted value with a live flow. */
    class Pref<T : Any>(val key: String, val default: T) {
        private val flow = MutableStateFlow(default)
        val state: StateFlow<T> get() = flow
        val value: T get() = flow.value

        fun set(v: T) {
            flow.value = v
            val e = sp?.edit() ?: return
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
    private fun <T : Any> pref(key: String, default: T): Pref<T> = Pref(key, default).also { all += it }

    fun init(context: Context) {
        if (sp != null) return
        val p = context.getSharedPreferences("sentry_prefs", Context.MODE_PRIVATE)
        sp = p
        all.forEach { it.load(p) }
    }

    // ---- master
    val autoReplyEnabled = pref("auto_reply_enabled", false)
    /** "direct" = reply automatically to saved contacts, "confirm" = queue for approval. */
    val replyMode = pref("reply_mode", "confirm")
    val directSavedContacts = pref("direct_saved_contacts", true)
    val cooldownSecs = pref("cooldown_secs", 120)
    val onlyAllowedContacts = pref("only_allowed_contacts", false)
    val allowedContacts = pref("allowed_contacts", "")
    val excludedContacts = pref("excluded_contacts", "")
    /** Packages the engine listens to (WhatsApp on by default). */
    val appsEnabled = pref("apps_enabled", "com.whatsapp,com.whatsapp.w4b")
    /** Reply in group chats only when the message is clearly directed at us. */
    val groupReplyMode = pref("group_reply_mode", "directed")

    // ---- AI drafting
    val aiDraft = pref("ai_draft", true)
    val liveApiKey = pref("live_api_key", "")
    val aiPersona = pref("ai_persona", "")
    /** casual | balanced | formal — injected into the reply prompt. */
    val tone = pref("tone", "casual")
    val autoReplyTemplate = pref("auto_reply_template", "Abhi busy hoon, thodi der mein baat karta hoon.")
    val fallback2 = pref("fallback_2", "")
    val fallback3 = pref("fallback_3", "")
    val fallback4 = pref("fallback_4", "")
    /** Style examples: a few of the user's real replies, used as few-shot in the prompt. */
    val styleExamples = pref("style_examples", "")

    // ---- approvals / safety
    /** Everyone | allowlist — who can trigger a Smart Confirm approval notification. */
    val approvalScope = pref("approval_scope", "everyone")
    val otpGuard = pref("otp_guard", true)

    // ---- schedule (quiet hours)
    val scheduleEnabled = pref("schedule_enabled", false)
    val scheduleStart = pref("schedule_start", 22)   // hour 0..23 (inclusive)
    val scheduleEnd = pref("schedule_end", 7)        // hour 0..23 (exclusive)

    // ---- VIP (bypass cooldown + approval, always instant)
    val vipContacts = pref("vip_contacts", "")

    // ---- quota dashboard (local counters, reset at the daily Gemini reset ~13:30 IST)
    val quotaDateKey = pref("quota_date_key", "")
    val quotaAiOk = pref("quota_ai_ok", 0)
    val quotaAiFail = pref("quota_ai_fail", 0)
    val quotaFallback = pref("quota_fallback", 0)

    // ---- chat (text chatbot screen)
    val chatHistory = pref("chat_history", "")
    val chatSystem = pref("chat_system", "")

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

    // ---- Part 9: activity counters (bumped exactly once per message) ----
    val statSent = pref("stat_sent", 0)
    val statHeld = pref("stat_held", 0)
    val statApproved = pref("stat_approved", 0)
    val statRejected = pref("stat_rejected", 0)
    val statIgnored = pref("stat_ignored", 0)
    val statBlocked = pref("stat_blocked", 0)

    // ---- Parts 1-3: persistent approval state ----
    /** Serialized pending approval queue — survives process restarts. */
    val pendingQueueJson = pref("pending_queue_json", "")
    /** Message ids already acted on (approve/reject) — double-send protection. */
    val actedMessageIds = pref("acted_message_ids", "")
    /** Rotating index so reject fallbacks never repeat back-to-back. */
    val rejectFallbackIdx = pref("reject_fallback_idx", 0)

    /** Serialize every setting into a shareable JSON backup. */
    fun backupJson(): String {
        val arr = JSONArray()
        all.forEach { p ->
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
            val target = all.firstOrNull { it.key == key } ?: continue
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
        return n
    }
}
