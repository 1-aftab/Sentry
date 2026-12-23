package com.aesterisks.sentry.data.chat

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * The Chat tab's conversations with Gemini. Answers are written in the app's own scope, so leaving
 * the tab or opening another conversation never loses one.
 */
object GeminiChatManager {
    private const val HISTORY_LIMIT = 30

    /** An answer being written. Until it is done, [question] is shown instead of the saved messages. */
    data class Writing(val question: List<ChatMessage>, val text: String = "")

    /** Why the last answer failed. [question] is sent again by [retry]. */
    data class Failure(val message: String, val question: List<ChatMessage>)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    /** null = a new conversation that has no messages yet. */
    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    /** By conversation id. */
    private val _writing = MutableStateFlow<Map<String, Writing>>(emptyMap())
    val writing: StateFlow<Map<String, Writing>> = _writing.asStateFlow()

    private val _failures = MutableStateFlow<Map<String, Failure>>(emptyMap())
    val failures: StateFlow<Map<String, Failure>> = _failures.asStateFlow()

    fun startNewChat() {
        _activeId.value = null
    }

    fun openConversation(id: String) {
        if (ChatStore.get(id) != null) _activeId.value = id
    }

    fun deleteConversation(id: String) {
        stop(id)
        ChatStore.delete(id)
        if (_activeId.value == id) startNewChat()
    }

    fun deleteAll() {
        jobs.keys.forEach(::stop)
        ChatStore.deleteAll()
        startNewChat()
    }

    /** Returns false, and changes nothing, when it can't be sent now. The typed text must then stay. */
    fun send(userText: String): Boolean {
        val text = userText.trim()
        val id = _activeId.value
        if (text.isEmpty() || SentryPreferences.liveApiKey.value.isBlank()) return false
        if (id != null && id in _writing.value) return false
        val message = ChatMessage("user", text)
        val conversation = id?.let(ChatStore::get)
        if (conversation == null) {
            val created = ChatStore.create(titleFor(text), message)
            _activeId.value = created.id
            ask(created.id, created.messages)
        } else {
            val question = conversation.messages + message
            ChatStore.setMessages(conversation.id, question)
            ask(conversation.id, question)
        }
        return true
    }

    /** Asks again with a changed message. The old answer stays saved until the new one is complete. */
    fun editAndResend(index: Int, newText: String) {
        val conversation = _activeId.value?.let(ChatStore::get) ?: return
        if (index !in conversation.messages.indices || newText.isBlank()) return
        ask(conversation.id, conversation.messages.take(index) + ChatMessage("user", newText.trim()))
    }

    /** Writes a new answer to the question before [index]. The old one stays saved until it is complete. */
    fun regenerate(index: Int) {
        val conversation = _activeId.value?.let(ChatStore::get) ?: return
        val asked = conversation.messages.take(index).indexOfLast { it.role == "user" }
        if (asked >= 0) ask(conversation.id, conversation.messages.take(asked + 1))
    }

    fun retry() {
        val id = _activeId.value ?: return
        _failures.value[id]?.let { ask(id, it.question) }
    }

    fun dismissFailure() {
        _activeId.value?.let { id -> _failures.update { it - id } }
    }

    fun deleteMessage(index: Int) {
        val conversation = _activeId.value?.let(ChatStore::get) ?: return
        if (conversation.id in _writing.value) return
        ChatStore.setMessages(conversation.id, conversation.messages.filterIndexed { i, _ -> i != index })
        dismissFailure()
    }

    /** Stops writing. What is there so far is kept, unless it would replace a complete older answer. */
    fun stopWriting() {
        val id = _activeId.value ?: return
        val writing = _writing.value[id]
        stop(id)
        if (writing != null && writing.text.isNotBlank() && ChatStore.get(id)?.messages == writing.question) {
            ChatStore.setMessages(id, writing.question + ChatMessage("model", writing.text.trim()))
        }
    }

    private fun stop(id: String) {
        jobs.remove(id)?.cancel()
        _writing.update { it - id }
        _failures.update { it - id }
    }

    private fun ask(id: String, question: List<ChatMessage>) {
        stop(id)
        val writing = Writing(question)
        _writing.update { it + (id to writing) }
        jobs[id] = scope.launch {
            val result = try {
                val payload = payload(question)
                GeminiApi.generate(
                    platform = ActivityLog.CHAT,
                    budgetMs = 120_000, attemptTimeoutMs = 60_000, disableThinking = false,
                    onText = { text ->
                        // A late piece must not bring back an answer that was stopped.
                        _writing.update { all -> if (all[id]?.question === question) all + (id to Writing(question, text)) else all }
                    },
                ) { payload }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GeminiApi.Result(null, error = e.message ?: "unknown error")
            }
            if (_writing.value[id]?.question !== question) return@launch

            val complete = result.error.isEmpty()
            val replacesOldAnswer = ChatStore.get(id)?.messages != question
            if (result.text != null && (complete || !replacesOldAnswer)) {
                ChatStore.setMessages(id, question + ChatMessage("model", result.text))
                ActivityLog.record(EventType.AI_REPLY, ActivityLog.CHAT, model = result.model)
            }
            if (!complete) {
                _failures.update { it + (id to Failure(explain(result), question)) }
            }
            _writing.update { it - id }
        }
    }

    private fun explain(result: GeminiApi.Result): String = when {
        result.text != null -> "The connection dropped before the answer was complete."
        result.error == "no internet" -> "No internet connection."
        result.error == "daily limit reached" -> "Today's Gemini quota is used up."
        result.error == "Gemini rejected the API key" -> "Google rejected your API key. Check it in Settings, AI and personality."
        result.error.endsWith("is not available") -> "This Gemini model is not available. Choose another in Settings, AI and personality."
        else -> "Gemini didn't answer (${result.error})."
    }

    /** A short title from the first message, without another Gemini request. */
    fun titleFor(text: String): String {
        val words = text.replace(Regex("[^\\p{L}\\p{N}'’\\s]+"), " ").trim().split(Regex("\\s+"))
        return words.take(6).joinToString(" ").take(48).trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { text.trim().take(20) }
    }

    private suspend fun payload(messages: List<ChatMessage>): String {
        val persona = SentryPreferences.aiPersona.value.trim().take(300)
        val behaviour = SentryPreferences.personalityText.value.trim().take(300)
        val recent = messages.takeLast(HISTORY_LIMIT)
        // Follow-up questions like "and yesterday?" still need the records.
        val records = if (recent.filter { it.role == "user" }.takeLast(3).any { ChatRecords.isAbout(it.text) }) {
            runCatching { ChatRecords.today() }.getOrNull()
        } else {
            null
        }
        val system = buildString {
            append("You are Sentry, a helpful assistant chatting with the owner of this phone. ")
            append("Sentry also answers the owner's messages in other apps automatically. ")
            append("Answer naturally and helpfully, in the owner's language style (Hinglish or English). ")
            append("Keep replies concise unless asked for detail. Use plain text, with simple lists when they help.\n")
            if (persona.isNotBlank()) append("About the owner: ").append(persona).append('\n')
            if (behaviour.isNotBlank()) append("Behaviour: ").append(behaviour).append('\n')
            append("Never invent facts about the owner.\n")
            append(records ?: "You have no records of the owner's messages in this chat, so never claim to know who wrote or what was replied.")
        }
        val contents = JSONArray()
        recent.forEach { m ->
            contents.put(
                JSONObject().put("role", if (m.role == "user") "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text))),
            )
        }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.8).put("maxOutputTokens", 8192))
            .toString()
    }
}
