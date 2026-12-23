package com.aesterisks.sentry.data.chat

import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Multi-conversation Gemini chat (Parts 5-6).
 *
 * Each conversation has isolated context; the active conversation starts
 * fresh on launch (Part 5.1). Titles are derived locally from the first
 * meaningful message — no extra Gemini request (Part 5.3).
 * External WhatsApp/Telegram auto-reply contexts never touch this store.
 */
object GeminiChatManager {

    data class Msg(val role: String, val text: String)

    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private val MODELS = listOf("gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-flash-lite-latest")
    private const val HISTORY_LIMIT = 30

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10_000, TimeUnit.MILLISECONDS)
            .readTimeout(45_000, TimeUnit.MILLISECONDS)
            .writeTimeout(10_000, TimeUnit.MILLISECONDS)
            .build()
    }

    /** null = brand-new unsaved chat (launch default, Part 5.1). */
    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    private val _activeMessages = MutableStateFlow<List<Msg>>(emptyList())
    val messages: StateFlow<List<Msg>> = _activeMessages.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun init(context: android.content.Context) {
        ChatStore.init(context)
    }

    /** Clean new-chat interface — does not touch saved conversations. */
    fun startNewChat() {
        _activeId.value = null
        _activeMessages.value = emptyList()
    }

    fun openConversation(id: String) {
        val conv = ChatStore.get(id) ?: return
        _activeId.value = id
        _activeMessages.value = conv.messages.map { Msg(it.role, it.text) }
    }

    fun renameConversation(id: String, title: String) = ChatStore.rename(id, title)
    fun setPinned(id: String, pinned: Boolean) = ChatStore.setPinned(id, pinned)

    fun deleteConversation(id: String) {
        ChatStore.delete(id)
        if (_activeId.value == id) startNewChat()
    }

    fun search(query: String): List<Conversation> {
        val q = query.trim()
        val all = ChatStore.conversations.value
        if (q.isEmpty()) return all
        return all.filter { c ->
            c.title.contains(q, ignoreCase = true) ||
                c.messages.any { it.text.contains(q, ignoreCase = true) }
        }
    }

    /** Sends one user turn on the active conversation. Null = success, else error text. */
    suspend fun send(userText: String): String? = withContext(Dispatchers.IO) {
        val text = userText.trim()
        if (text.isEmpty()) return@withContext null
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        if (apiKey.isBlank()) {
            _lastError.value = "Add your Gemini API key in Settings → AI & Personality"
            return@withContext "Add your Gemini API key first (Settings → AI & Personality)."
        }

        var convId = _activeId.value
        if (convId == null) {
            val conv = ChatStore.create(deriveTitle(text))
            convId = conv.id
            _activeId.value = convId
        }

        _activeMessages.value = _activeMessages.value + Msg("user", text)
        ChatStore.appendMessage(convId, ChatMessage("user", text, System.currentTimeMillis()))

        _busy.value = true
        try {
            val history = _activeMessages.value
            val payload = buildPayload(history)
            var lastErr = "unknown error"
            for (model in MODELS) {
                val result = try {
                    val req = Request.Builder()
                        .url("$BASE_URL/$model:generateContent")
                        .header("x-goog-api-key", apiKey)
                        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string() ?: ""
                        if (!resp.isSuccessful) {
                            lastErr = "HTTP ${resp.code}"
                            null
                        } else {
                            parseReply(body)
                        }
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "network error"
                    null
                }
                if (result != null) {
                    _activeMessages.value = _activeMessages.value + Msg("model", result)
                    ChatStore.appendMessage(convId, ChatMessage("model", result, System.currentTimeMillis()))
                    _lastError.value = null
                    return@withContext null
                }
            }
            val err = "Gemini unreachable ($lastErr)"
            _lastError.value = err
            return@withContext err
        } finally {
            _busy.value = false
        }
    }

    // ---------------- message-level actions (Part 5.6) ----------------

    /** User message edit & resend: truncates after the edited message, then resends. */
    suspend fun editAndResend(index: Int, newText: String): String? {
        if (index !in _activeMessages.value.indices) return null
        val convId = _activeId.value ?: return null
        val kept = _activeMessages.value.subList(0, index)
        _activeMessages.value = kept
        ChatStore.replaceMessages(
            convId,
            kept.mapIndexed { i, m -> ChatMessage(m.role, m.text, System.currentTimeMillis() - (kept.size - i)) }
        )
        return send(newText)
    }

    /** Assistant regenerate: rolls back to before the prompting user message and re-asks. */
    suspend fun regenerate(index: Int): String? {
        val msgs = _activeMessages.value
        if (index !in msgs.indices || msgs[index].role != "model") return null
        val convId = _activeId.value ?: return null
        val userIdx = (0 until index).lastOrNull { msgs[it].role == "user" } ?: return null
        val kept = msgs.subList(0, userIdx)
        val prompt = msgs[userIdx].text
        _activeMessages.value = kept
        ChatStore.replaceMessages(convId, kept.map { ChatMessage(it.role, it.text, System.currentTimeMillis()) })
        return sendInternal(prompt, alreadyRecordedUser = false, convId = convId)
    }

    fun deleteMessage(index: Int) {
        val convId = _activeId.value ?: return
        if (index !in _activeMessages.value.indices) return
        val kept = _activeMessages.value.filterIndexed { i, _ -> i != index }
        _activeMessages.value = kept
        ChatStore.replaceMessages(convId, kept.map { ChatMessage(it.role, it.text, System.currentTimeMillis()) })
    }

    /** Lightweight local title from the first meaningful message (Part 5.3). */
    private fun deriveTitle(text: String): String {
        val cleaned = text
            .replace(Regex("[\\p{Punct}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val stopwords = setOf(
            "hi", "hello", "hey", "yo", "hola", "namaste", "sup", "ok", "okay",
            "good morning", "good night", "gm", "gn", "test",
        )
        val meaningful = cleaned.split(" ")
            .filter { it.length > 1 && !stopwords.contains(it.lowercase()) }
            .take(6)
            .joinToString(" ")
        return when {
            meaningful.isBlank() -> "General Discussion"
            else -> meaningful.replaceFirstChar { it.uppercase() }.take(48)
        }
    }

    private suspend fun sendInternal(
        userText: String,
        alreadyRecordedUser: Boolean,
        convId: String,
    ): String? = withContext(Dispatchers.IO) {
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        if (apiKey.isBlank()) return@withContext "Add your Gemini API key first."
        if (!alreadyRecordedUser) {
            _activeMessages.value = _activeMessages.value + Msg("user", userText)
            ChatStore.appendMessage(convId, ChatMessage("user", userText, System.currentTimeMillis()))
        }
        _busy.value = true
        try {
            val payload = buildPayload(_activeMessages.value)
            var lastErr = "unknown error"
            for (model in MODELS) {
                val result = try {
                    val req = Request.Builder()
                        .url("$BASE_URL/$model:generateContent")
                        .header("x-goog-api-key", apiKey)
                        .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string() ?: ""
                        if (!resp.isSuccessful) { lastErr = "HTTP ${resp.code}"; null } else parseReply(body)
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "network error"; null
                }
                if (result != null) {
                    _activeMessages.value = _activeMessages.value + Msg("model", result)
                    ChatStore.appendMessage(convId, ChatMessage("model", result, System.currentTimeMillis()))
                    return@withContext null
                }
            }
            return@withContext "Gemini unreachable ($lastErr)"
        } finally {
            _busy.value = false
        }
    }

    // ---------------- payload / parsing ----------------

    private fun buildPayload(history: List<Msg>): String {
        val persona = SentryPreferences.aiPersona.value.trim().take(300)
        val behaviour = SentryPreferences.personalityText.value.trim().take(300)
        val system = buildString {
            append("You are Sentry, a helpful assistant chatting with the owner of this phone. ")
            append("Answer naturally and helpfully, in the owner's language style (Hinglish or English). ")
            append("Keep replies concise unless asked for detail. No markdown unless useful.\n")
            if (persona.isNotBlank()) append("About the owner: ").append(persona).append('\n')
            if (behaviour.isNotBlank()) append("Behaviour: ").append(behaviour).append('\n')
            append("Never invent facts about the owner.")
        }
        val contents = JSONArray()
        history.takeLast(HISTORY_LIMIT).forEach { m ->
            contents.put(
                JSONObject().put("role", if (m.role == "user") "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text)))
            )
        }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.8).put("maxOutputTokens", 2048))
            .toString()
    }

    private fun parseReply(body: String): String? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val parts = json.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought")) continue
            val t = part.optString("text").trim()
            if (t.isNotBlank()) return t.take(4000)
        }
        return null
    }
}
