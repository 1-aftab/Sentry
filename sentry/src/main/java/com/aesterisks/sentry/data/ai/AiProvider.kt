package com.aesterisks.sentry.data.ai

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.prefs.SentryPreferences
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

/** A service with an OpenAI-compatible API that answers when Gemini can't. */
data class AiProvider(
    val id: String,
    val name: String,
    /** Everything before "/chat/completions". */
    val baseUrl: String,
    val model: String,
    val on: Boolean = true,
    val key: String = "",
) {
    val ready: Boolean get() = Providers.baseUrl(baseUrl) != null && model.isNotBlank() && Providers.cleanKey(key).isNotEmpty()

    /** Changes with the address, model or key, so a corrected provider starts without old problems. */
    val tag: String get() = ActivityLog.hash("$baseUrl|$model|$key").take(16)

    /** Never contains the key, in case this ends up in a log. */
    override fun toString(): String = "AiProvider($name, $model)"
}

/**
 * The owner's backup providers in the order they are tried. The keys are stored apart from the rest, in
 * the same private file as the Gemini key.
 */
object Providers {
    const val MAX = 8

    val PRESETS = listOf(
        AiProvider("", "Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b"),
        AiProvider("", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/free"),
    )

    val all: List<AiProvider> get() = parse(SentryPreferences.aiProviders.value, SentryPreferences.providerKeys.value)

    /** Switched on and complete. */
    val usable: List<AiProvider> get() = all.filter { it.on && it.ready }

    fun parse(json: String, keysJson: String): List<AiProvider> {
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val keys = runCatching { JSONObject(keysJson) }.getOrElse { JSONObject() }
        return (0 until list.length()).mapNotNull(list::optJSONObject).mapNotNull { o ->
            val id = o.optString("id").ifEmpty { return@mapNotNull null }
            val url = o.optString("url")
            AiProvider(
                id = id, name = o.optString("name"), baseUrl = url, model = o.optString("model"),
                on = o.optBoolean("on", true), key = keys.optString(keyName(id, url)),
            )
        }.distinctBy { it.id }.take(MAX)
    }

    fun toJson(list: List<AiProvider>): String = JSONArray().apply {
        list.forEach {
            put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.baseUrl).put("model", it.model).put("on", it.on))
        }
    }.toString()

    fun keysJson(list: List<AiProvider>): String = JSONObject().apply {
        list.filter { it.key.isNotEmpty() }.forEach { put(keyName(it.id, it.baseUrl), it.key) }
    }.toString()

    /** A key belongs to one server. A changed address, for example from a backup file, never gets it. */
    private fun keyName(id: String, url: String) = "$id@${url.trim().toHttpUrlOrNull()?.host.orEmpty()}"

    @Synchronized
    private fun save(list: List<AiProvider>) {
        SentryPreferences.providerKeys.set(keysJson(list))
        SentryPreferences.aiProviders.set(toJson(list))
    }

    /** Returns the id of the new provider, or null when the list is full. */
    fun add(from: AiProvider): String? {
        val list = all
        if (list.size >= MAX) return null
        val id = System.currentTimeMillis().toString(36)
        save(list + from.copy(id = id))
        return id
    }

    fun update(provider: AiProvider) = save(all.map { if (it.id == provider.id) provider else it })

    fun remove(id: String) = save(all.filterNot { it.id == id })

    fun moveUp(id: String) = save(moved(all, id))

    internal fun moved(list: List<AiProvider>, id: String): List<AiProvider> {
        val i = list.indexOfFirst { it.id == id }
        return if (i <= 0) list else list.toMutableList().apply { add(i - 1, removeAt(i)) }
    }

    /** The address in a clean form, or null when it can't be used. Only HTTPS, because it carries the key and messages. */
    fun baseUrl(raw: String): String? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
        return url.toString().trimEnd('/').removeSuffix("/chat/completions")
    }

    /** Characters that can't be in a key would make the request fail with an error that quotes the key. */
    fun cleanKey(raw: String): String = raw.filter { it in '!'..'~' }
}
