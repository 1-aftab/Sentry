package com.aesterisks.sentry.data.chat

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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

    private const val HISTORY_LIMIT = 30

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

        ask(convId, text)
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
        if (SentryPreferences.liveApiKey.value.isBlank()) return "Add your Gemini API key first."
        return withContext(Dispatchers.IO) { ask(convId, prompt) }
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

    /** Adds the user's message, asks Gemini and stores the answer. Null = success, else error text. */
    private suspend fun ask(convId: String, text: String): String? {
        _activeMessages.value = _activeMessages.value + Msg("user", text)
        ChatStore.appendMessage(convId, ChatMessage("user", text, System.currentTimeMillis()))
        _busy.value = true
        try {
            val payload = buildPayload(_activeMessages.value)
            val result = GeminiApi.generate(
                platform = ActivityLog.CHAT,
                budgetMs = 90_000, attemptTimeoutMs = 45_000, disableThinking = false,
            ) { payload }
            val answer = result.text?.take(4000)
            if (answer == null) {
                _lastError.value = "Gemini unreachable (${result.error})"
                return _lastError.value
            }
            ChatStore.appendMessage(convId, ChatMessage("model", answer, System.currentTimeMillis()))
            // The user may have opened another conversation while waiting.
            if (_activeId.value == convId) _activeMessages.value = _activeMessages.value + Msg("model", answer)
            ActivityLog.record(EventType.AI_REPLY, ActivityLog.CHAT, model = result.model)
            _lastError.value = null
            return null
        } finally {
            _busy.value = false
        }
    }

    // ---------------- payload ----------------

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
}
