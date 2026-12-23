package com.aesterisks.sentry.data.chat

import android.content.Context
import android.util.Log
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** One chat message. role: "user" | "model" */
data class ChatMessage(val role: String, val text: String, val ts: Long = System.currentTimeMillis())

data class Conversation(
    val id: String,
    val title: String,
    val pinned: Boolean,
    val updatedAt: Long,
    val messages: List<ChatMessage>,
    /** Started while "Save chat history" was off: never written to storage and not listed in History. */
    val temporary: Boolean = false,
)

/** Conversations of the Chat tab, kept in one JSON file in the app's private storage. */
object ChatStore {
    private const val TAG = "SentryChat"
    private const val MAX_CONVERSATIONS = 50
    private const val MAX_MESSAGES_PER_CONV = 200

    private var file: File? = null

    /** One writer, so an older state can never overwrite a newer one. */
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "sentry-chat-store").apply { isDaemon = true } }

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val dir = File(context.applicationContext.filesDir, "sentry_chat").apply { mkdirs() }
        val store = File(dir, "conversations.json")
        file = store
        if (store.exists()) {
            runCatching { _conversations.value = parse(store.readText()) }.onFailure {
                Log.e(TAG, "chats could not be read, keeping a copy", it)
                store.copyTo(File(dir, "conversations.damaged.json"), overwrite = true)
            }
        } else {
            importOldChat()
        }
        // It used to come back whenever every chat had been deleted. Emptied after the import is written.
        writer.execute { if (SentryPreferences.chatHistory.value.isNotEmpty()) SentryPreferences.chatHistory.set("") }
    }

    /** Versions before 1.3 had a single conversation, stored in the settings. */
    private fun importOldChat() {
        val messages = runCatching {
            val list = JSONArray(SentryPreferences.chatHistory.value)
            (0 until list.length()).mapNotNull(list::optJSONObject).map { ChatMessage(it.optString("r"), it.optString("t")) }
        }.getOrDefault(emptyList())
        if (messages.isEmpty()) return
        _conversations.value = listOf(
            Conversation(UUID.randomUUID().toString(), "Old chat", false, System.currentTimeMillis(), messages),
        )
        save()
    }

    fun create(title: String, first: ChatMessage): Conversation {
        val conversation = Conversation(
            id = UUID.randomUUID().toString(),
            title = title,
            pinned = false,
            updatedAt = System.currentTimeMillis(),
            messages = listOf(first),
            temporary = !SentryPreferences.saveChats.value,
        )
        change { listOf(conversation) + it }
        return conversation
    }

    fun get(id: String): Conversation? = _conversations.value.firstOrNull { it.id == id }

    fun setMessages(id: String, messages: List<ChatMessage>) = edit(id) {
        it.copy(messages = messages.takeLast(MAX_MESSAGES_PER_CONV), updatedAt = System.currentTimeMillis())
    }

    fun rename(id: String, title: String) = edit(id) { it.copy(title = title.trim().take(60).ifBlank { it.title }) }

    fun setPinned(id: String, pinned: Boolean) = edit(id) { it.copy(pinned = pinned) }

    fun delete(id: String) = change { list -> list.filterNot { it.id == id } }

    fun deleteAll() = change { emptyList() }

    private fun edit(id: String, transform: (Conversation) -> Conversation) =
        change { list -> list.map { if (it.id == id) transform(it) else it } }

    private fun change(transform: (List<Conversation>) -> List<Conversation>) {
        _conversations.update { list ->
            val sorted = transform(list).sortedByDescending { it.updatedAt }
            // Pinned chats are never dropped to make room.
            val keep = (sorted.filter { it.pinned } + sorted.filterNot { it.pinned }).take(MAX_CONVERSATIONS).toSet()
            sorted.filter { it in keep }
        }
        save()
    }

    private fun save() {
        val target = file ?: return
        writer.execute {
            runCatching {
                // Written next to the real file first, so a crash can't leave half a file.
                val temp = File(target.path + ".new")
                temp.writeText(serialize(_conversations.value.filterNot { it.temporary }))
                check(temp.renameTo(target)) { "rename failed" }
            }.onFailure { Log.e(TAG, "chats could not be saved", it) }
        }
    }

    internal fun serialize(conversations: List<Conversation>): String {
        val list = JSONArray()
        conversations.forEach { c ->
            val messages = JSONArray()
            c.messages.forEach { messages.put(JSONObject().put("r", it.role).put("t", it.text).put("ts", it.ts)) }
            list.put(
                JSONObject().put("id", c.id).put("title", c.title).put("pinned", c.pinned)
                    .put("updated", c.updatedAt).put("msgs", messages),
            )
        }
        return JSONObject().put("convs", list).toString()
    }

    internal fun parse(raw: String): List<Conversation> {
        val list = JSONObject(raw).optJSONArray("convs") ?: return emptyList()
        return (0 until list.length()).mapNotNull(list::optJSONObject).map { o ->
            val messages = o.optJSONArray("msgs") ?: JSONArray()
            Conversation(
                id = o.optString("id"),
                title = o.optString("title").ifBlank { "New chat" },
                pinned = o.optBoolean("pinned"),
                updatedAt = o.optLong("updated"),
                messages = (0 until messages.length()).mapNotNull(messages::optJSONObject)
                    .map { ChatMessage(it.optString("r"), it.optString("t"), it.optLong("ts")) },
            )
        }.filter { it.id.isNotBlank() }.sortedByDescending { it.updatedAt }
    }
}
