package com.aesterisks.sentry.data.ai

import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.ReplyPrompt
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Why a request led to nothing. */
enum class Failure {
    /** Quota used up, too many requests or no credit. */
    LIMIT,
    KEY,
    MODEL,
    OFFLINE,
    /** Slow, broken or unreadable. Trying again later can help. */
    ERROR,
}

sealed interface Attempt {
    class Text(val text: String, val requests: Int = 1) : Attempt

    /** @param until when the limit ends. */
    class Failed(
        val failure: Failure, val reason: String, val status: Int = 0, val until: Long? = null, val requests: Int = 1,
    ) : Attempt
}

/** One reply request to a provider with an OpenAI-compatible API. It logs nothing, because it handles keys. */
object OpenAiApi {
    /** Providers that refuse the extra settings, so the refusal costs one request, not one per reply. */
    private val plainOnly: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun ask(provider: AiProvider, prompt: ReplyPrompt.Prompt, timeoutMs: Long): Attempt {
        val started = System.currentTimeMillis()
        if (provider.tag in plainOnly) return once(provider, prompt, timeoutMs, plain = true)
        val first = once(provider, prompt, timeoutMs, plain = false)
        // Not every model accepts a fixed answer format or a reasoning level.
        val left = timeoutMs - (System.currentTimeMillis() - started)
        if (first !is Attempt.Failed || first.status !in listOf(400, 422) || left < 500) return first
        return when (val second = once(provider, prompt, left, plain = true)) {
            is Attempt.Text -> {
                plainOnly += provider.tag
                Attempt.Text(second.text, requests = 2)
            }
            is Attempt.Failed -> Attempt.Failed(second.failure, second.reason, second.status, second.until, requests = 2)
        }
    }

    /** A plain answer without a fixed format, such as a chat summary. */
    suspend fun askText(provider: AiProvider, prompt: ReplyPrompt.Prompt, timeoutMs: Long): Attempt =
        once(provider, prompt, timeoutMs, plain = true)

    private suspend fun once(provider: AiProvider, prompt: ReplyPrompt.Prompt, timeoutMs: Long, plain: Boolean): Attempt {
        val base = Providers.baseUrl(provider.baseUrl) ?: return Attempt.Failed(Failure.ERROR, "the address must start with https://")
        val request = Request.Builder()
            .url("$base/chat/completions")
            .header("Authorization", "Bearer ${Providers.cleanKey(provider.key)}")
            .post(payload(base, provider.model.trim(), prompt, plain).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return try {
            Http.send(request, timeoutMs) { r ->
                read(r.code, r.body?.string().orEmpty(), System.currentTimeMillis()) { r.header(it) }
            }
        } catch (e: IOException) {
            if (Http.neverSent(e)) Attempt.Failed(Failure.OFFLINE, "no connection") else Attempt.Failed(Failure.ERROR, "too slow or no connection")
        }
    }

    /** @param plain leaves out everything that is not part of every OpenAI-compatible API. */
    internal fun payload(base: String, model: String, prompt: ReplyPrompt.Prompt, plain: Boolean): String {
        fun message(role: String, text: String) = JSONObject().put("role", role).put("content", text)
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(message("system", prompt.system + FORMAT)).put(message("user", prompt.chat)))
        if (plain) return body.toString()
        body.put("temperature", 0.8).put("max_tokens", 2_048).put(
            "response_format",
            JSONObject().put("type", "json_schema").put(
                "json_schema", JSONObject().put("name", "reply").put("strict", true).put("schema", Decision.jsonSchema()),
            ),
        )
        // Long reasoning makes the reply slow and can use up the whole answer.
        when {
            "openrouter.ai/" in base -> body.put("reasoning", JSONObject().put("effort", "low"))
            "api.groq.com/" in base && "gpt-oss" in model -> body.put("reasoning_effort", "low")
        }
        return body.toString()
    }

    private const val FORMAT = "\nAnswer with one JSON object and nothing else: " +
        "{\"action\": \"reply\" or \"deflect\" or \"ignore_and_alert\", \"reason\": \"at most eight English words\", " +
        "\"reply\": \"the text to send, empty unless the action is reply\", " +
        "\"needs\": \"the fact about the owner you are missing, or an empty string\"}\n"

    internal fun read(status: Int, body: String, now: Long, header: (String) -> String?): Attempt {
        val json = runCatching { JSONObject(body) }.getOrNull()
        // OpenRouter can report an error inside a successful answer.
        val inside = json?.optJSONObject("error") ?: json?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("error")
        val code = if (status in 200..299 && inside != null) inside.optInt("code", 500) else status
        if (code !in 200..299) {
            return when (code) {
                429, 402 -> Attempt.Failed(
                    Failure.LIMIT, if (code == 402) "no credit left" else "limit reached", code, RetryTime.of(code, body, now, header),
                )
                401, 403 -> Attempt.Failed(Failure.KEY, "rejected the API key", code)
                404 -> Attempt.Failed(Failure.MODEL, "doesn't have this model", code)
                else -> Attempt.Failed(Failure.ERROR, "error $code", code)
            }
        }
        val text = when (val content = json?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")) {
            is String -> content
            is JSONArray -> (0 until content.length()).joinToString("") { content.optJSONObject(it)?.optString("text").orEmpty() }
            else -> ""
        }
        return if (text.isBlank()) Attempt.Failed(Failure.ERROR, "empty answer", code) else Attempt.Text(text)
    }
}

/** When a provider that refused a request because of a limit can be asked again. */
object RetryTime {
    private const val DAY_MS = 24 * 3_600_000L

    fun of(status: Int, body: String, now: Long, header: (String) -> String?): Long {
        // Credit doesn't come back by itself, but the owner may add some.
        val wait = if (status == 402) 3_600_000L else fromHeaders(now, header) ?: fromText(body, now) ?: 60_000L
        return now + wait.coerceIn(1_000L, DAY_MS)
    }

    private fun fromHeaders(now: Long, header: (String) -> String?): Long? {
        header("retry-after")?.let(::duration)?.let { return it }
        val reset = header("x-ratelimit-reset") ?: return null
        val number = reset.trim().toDoubleOrNull()
        return when {
            number == null -> duration(reset)
            number > 1e11 -> number.toLong() - now
            number > 1e9 -> (number * 1000).toLong() - now
            else -> (number * 1000).toLong()
        }?.takeIf { it > 0 }
    }

    private fun fromText(body: String, now: Long): Long? {
        Regex("""try again in ((?:[\d.]+(?:ms|[hms]))+)""", RegexOption.IGNORE_CASE).find(body)
            ?.let { duration(it.groupValues[1]) }?.let { return it }
        val daily = Regex("""per[- ]day|daily|\bRPD\b|\bTPD\b""", RegexOption.IGNORE_CASE).containsMatchIn(body)
        // Days are counted in UTC by the services that don't say more.
        return if (daily) DAY_MS - now % DAY_MS else null
    }

    /** "2", "7.66s" or "2m59.56s" in milliseconds. */
    internal fun duration(text: String): Long? {
        val t = text.trim().lowercase()
        t.toDoubleOrNull()?.let { return if (it >= 0) (it * 1000).toLong() else null }
        if (!Regex("""(?:[\d.]+(?:ms|[hms]))+""").matches(t)) return null
        return Regex("""([\d.]+)(ms|[hms])""").findAll(t).sumOf { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: return null
            (n * when (m.groupValues[2]) { "h" -> 3_600_000.0; "m" -> 60_000.0; "s" -> 1_000.0; else -> 1.0 }).toLong()
        }
    }
}
