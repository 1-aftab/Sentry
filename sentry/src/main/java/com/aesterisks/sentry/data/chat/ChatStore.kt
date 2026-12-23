package com.aesterisks.sentry.data.chat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One chat message. role: "user" | "model" */
data class ChatMessage(val role: String, val text: String, val ts: Long)

/** An isolated conversation (Part 5): own id, own history, own title. */
data class Conversation(
    val id: String,
    val title: String,
    val pinned: Boolean,
    val updatedAt: Long,
    val messages: List<ChatMessage>,
)

/**
 * Persistent multi-conversation store (Part 5.4). Single JSON file in app
 * storage — real persistence, no cloud, no new dependencies. All writes run
 * off the main thread; in-memory state drives the UI.
 */
object ChatStore {

    private const val MAX_CONVERSATIONS = 50
    private const val MAX_MESSAGES_PER_CONV = 200

    private var file: File? = null

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (file != null) return
        val dir = File(context.applicationContext.filesDir, "sentry_chat")
        dir.mkdirs()
        file = File(dir, "conversations.json")
        if (!loaded) {
            loaded = true
            val raw = runCatching { file?.readText() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                runCatching { _conversations.value = parse(raw) }
            }
            if (_conversations.value.isEmpty()) {
                migrateLegacy(context)
            }
        }
    }

    /** One-time import of the pre-1.3 single-history pref so data is preserved. */
    private fun migrateLegacy(context: Context) {
        val legacy = runCatching {
            context.getSharedPreferences("sentry_prefs", Context.MODE_PRIVATE)
                .getString("chat_history", "") ?: ""
        }.getOrDefault("")
        if (legacy.isBlank()) return
        runCatching {
            val arr = JSONArray(legacy)
            val msgs = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ChatMessage(o.optString("r"), o.optString("t"), System.currentTimeMillis())
            }
            if (msgs.isEmpty()) return
            val conv = Conversation(
                id = UUID.randomUUID().toString(),
                title = "General Discussion",
                pinned = false,
                updatedAt = System.currentTimeMillis(),
                messages = msgs,
            )
            _conversations.value = listOf(conv)
            persistAsync()
        }
    }

    fun create(title: String): Conversation {
        val conv = Conversation(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "New chat" },
            pinned = false,
            updatedAt = System.currentTimeMillis(),
            messages = emptyList(),
        )
        _conversations.value = (listOf(conv) + _conversations.value).take(MAX_CONVERSATIONS)
        persistAsync()
        return conv
    }

    fun get(id: String): Conversation? = _conversations.value.firstOrNull { it.id == id }

    fun appendMessage(convId: String, msg: ChatMessage) {
        val list = _conversations.value
        val idx = list.indexOfFirst { it.id == convId }
        if (idx < 0) return
        val old = list[idx]
        val updated = old.copy(
            messages = (old.messages + msg).takeLast(MAX_MESSAGES_PER_CONV),
            updatedAt = System.currentTimeMillis(),
        )
        _conversations.value = list.toMutableList().apply { this[idx] = updated }
        persistAsync()
    }

    fun replaceMessages(convId: String, messages: List<ChatMessage>) {
        val list = _conversations.value
        val idx = list.indexOfFirst { it.id == convId }
        if (idx < 0) return
        val old = list[idx]
        _conversations.value = list.toMutableList().apply {
            this[idx] = old.copy(
                messages = messages.takeLast(MAX_MESSAGES_PER_CONV),
                updatedAt = System.currentTimeMillis(),
            )
        }
        persistAsync()
    }

    fun rename(id: String, title: String) {
        update(id) { it.copy(title = title.trim().take(60).ifBlank { it.title }) }
    }

    fun setPinned(id: String, pinned: Boolean) {
        update(id) { it.copy(pinned = pinned) }
    }

    fun delete(id: String) {
        _conversations.value = _conversations.value.filterNot { it.id == id }
        persistAsync()
    }

    private fun update(id: String, transform: (Conversation) -> Conversation) {
        val list = _conversations.value
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        _conversations.value = list.toMutableList().apply { this[idx] = transform(list[idx]) }
        persistAsync()
    }

    private fun persistAsync() {
        val snapshot = _conversations.value
        val f = file ?: return
        Thread {
            runCatching { f.writeText(serialize(snapshot)) }
        }.start()
    }

    private fun serialize(convs: List<Conversation>): String {
        val arr = JSONArray()
        convs.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id); put("title", c.title); put("pinned", c.pinned)
                put("updated", c.updatedAt)
                val msgs = JSONArray()
                c.messages.forEach { m ->
                    msgs.put(JSONObject().put("r", m.role).put("t", m.text).put("ts", m.ts))
                }
                put("msgs", msgs)
            })
        }
        return JSONObject().put("convs", arr).toString()
    }

    private fun parse(raw: String): List<Conversation> {
        val arr = JSONObject(raw).optJSONArray("convs") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val msgsArr = o.optJSONArray("msgs") ?: JSONArray()
            val msgs = (0 until msgsArr.length()).mapNotNull { j ->
                val m = msgsArr.optJSONObject(j) ?: return@mapNotNull null
                ChatMessage(m.optString("r"), m.optString("t"), m.optLong("ts"))
            }
            Conversation(
                id = o.optString("id"),
                title = o.optString("title").ifBlank { "New chat" },
                pinned = o.optBoolean("pinned"),
                updatedAt = o.optLong("updated"),
                messages = msgs,
            )
        }.filter { it.id.isNotBlank() }
    }
}
