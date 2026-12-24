package com.aesterisks.sentry.data.gemini

import android.util.Log
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.activity.QuotaLimit
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.service.ProblemAlerts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Text requests to Gemini for auto-replies and Chat. Every HTTP attempt, including retries,
 * is recorded as its own event, because one reply can cost several requests.
 */
object GeminiApi {
    private const val TAG = "SentryGemini"
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    /** Google lists these with the text models, but they can't write replies. */
    private val NOT_FOR_TEXT = listOf("image", "tts", "audio", "robotics", "computer-use", "embedding")
    private const val MISSING_FOR_MS = 6 * 3_600_000L

    /** [error] can come with a [text] when a streamed answer was cut off. */
    data class Result(val text: String?, val model: String = "", val error: String = "")

    private class Reply(val status: Int, val body: String, val streamed: String? = null, val cutOff: Boolean = false)

    /** Models Google said it doesn't have, and when. They are skipped for a while, not on every reply. */
    private val missing = ConcurrentHashMap<String, Long>()

    /** Models that refuse to answer without reasoning, so the refusal costs one request, not one per reply. */
    private val needsThinking: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * @param budgetMs total time allowed, including every retry and model.
     * @param switchAfterMs how long to wait for a model while there is another one to try.
     * @param disableThinking asks the model to skip reasoning, which can otherwise use up the
     *   whole answer; dropped again when a model refuses the option.
     * @param payload builds the request, with the given "thinkingConfig" when there is one.
     * @param onText streams the answer: called with everything written so far.
     */
    suspend fun generate(
        platform: String,
        sender: String = "",
        budgetMs: Long,
        attemptTimeoutMs: Long,
        switchAfterMs: Long = attemptTimeoutMs,
        disableThinking: Boolean,
        onText: ((String) -> Unit)? = null,
        payload: (thinking: JSONObject?) -> String,
    ): Result {
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        val keyTag = ActivityLog.keyTag(apiKey)
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val limits = runCatching { ActivityLog.dao.limits(keyTag) }.getOrDefault(emptyList())
        val all = GeminiModels.list()
        val models = all.filterNot { started - (missing[it] ?: 0L) < MISSING_FOR_MS }.ifEmpty { all }
        var error = "no response"
        var attempt = 0
        var usedUp = 0
        var notFound = 0

        for ((index, model) in models.withIndex()) {
            val today = QuotaClock.dayKey(System.currentTimeMillis())
            if (limits.any { it.model == model && it.exhaustedDay == today }) {
                error = "daily limit reached"
                usedUp++
                continue
            }
            val timeout = if (index < models.lastIndex) minOf(switchAfterMs, attemptTimeoutMs) else attemptTimeoutMs
            val skipThinking = GeminiModels.skipThinking(model)
            var noThinking = disableThinking && skipThinking != null && model !in needsThinking
            var refusedNoThinking = false
            var retries = 0
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return Result(null, error = "timed out")
                attempt++

                val reply = try {
                    post(model, apiKey, payload(skipThinking.takeIf { noThinking }), minOf(left, timeout), onText)
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        record(platform, sender, model, attempt, Outcome.CANCELLED, 0, "no longer needed")
                    }
                    throw e
                } catch (e: IOException) {
                    val outcome = if (neverSent(e)) Outcome.NO_CONNECTION else Outcome.FAILED
                    error = if (outcome == Outcome.NO_CONNECTION) "no internet" else "too slow or no connection"
                    record(platform, sender, model, attempt, outcome, 0, error)
                    if (outcome == Outcome.NO_CONNECTION) return Result(null, error = error)
                    break
                }

                val text = when {
                    reply.status !in 200..299 -> null
                    onText != null -> reply.streamed?.trim()?.ifEmpty { null }
                    else -> readText(reply.body)?.trim()?.ifEmpty { null }
                }
                if (text != null) {
                    if (refusedNoThinking) needsThinking += model
                    val cut = if (reply.cutOff) "the answer was cut off" else ""
                    record(platform, sender, model, attempt, if (reply.cutOff) Outcome.FAILED else Outcome.OK, reply.status, cut)
                    ProblemAlerts.clear(ProblemAlerts.Problem.GEMINI)
                    ProblemAlerts.clear(ProblemAlerts.Problem.QUOTA)
                    return Result(text, model, cut)
                }

                error = when {
                    reply.status in 200..299 -> "empty answer"
                    reply.status == 404 -> "$model is not available"
                    else -> "HTTP ${reply.status}"
                }
                Log.w(TAG, "$model attempt $attempt: $error")
                val quota = if (reply.status == 429) QuotaError.parse(reply.body) else QuotaError()
                if (quota.daily) error = "daily limit reached"
                record(platform, sender, model, attempt, Outcome.FAILED, reply.status, error)

                when {
                    isKeyError(reply) -> {
                        if (platform != ActivityLog.CHAT) ProblemAlerts.keyRejected(keyTag)
                        return Result(null, error = "Gemini rejected the API key")
                    }
                    quota.daily -> {
                        val known = limits.firstOrNull { it.model == model }
                        runCatching {
                            ActivityLog.dao.put(
                                QuotaLimit(
                                    model = model,
                                    keyTag = keyTag,
                                    dailyLimit = quota.dailyRequestLimit ?: known?.dailyLimit,
                                    fromGoogle = quota.dailyRequestLimit != null || known?.fromGoogle == true,
                                    updatedAt = System.currentTimeMillis(),
                                    exhaustedDay = today,
                                ),
                            )
                        }
                        usedUp++
                        break
                    }
                    reply.status == 404 -> {
                        missing[model] = System.currentTimeMillis()
                        notFound++
                        break
                    }
                    noThinking && (reply.status == 400 || reply.status in 200..299) -> {
                        refusedNoThinking = reply.status == 400
                        noThinking = false
                    }
                    (reply.status == 429 || reply.status == 503) && retries < 2 -> {
                        val wait = quota.retryDelayMs ?: (500L shl retries)
                        if (System.currentTimeMillis() + wait >= deadline) break
                        retries++
                        delay(wait)
                    }
                    else -> break
                }
            }
        }
        if (platform != ActivityLog.CHAT) {
            when (models.size) {
                notFound -> ProblemAlerts.modelsMissing(all)
                usedUp + notFound -> ProblemAlerts.quotaUsedUp()
            }
        }
        return Result(null, error = error)
    }

    private suspend fun record(
        platform: String, sender: String, model: String, attempt: Int,
        outcome: String, status: Int, reason: String,
    ) = ActivityLog.record(
        type = EventType.API_REQUEST, platform = platform, sender = sender, model = model,
        attempt = attempt, outcome = outcome, httpStatus = status, reason = reason,
    )

    private fun isKeyError(r: Reply) = r.status == 401 || r.status == 403 ||
        (r.status == 400 && r.body.contains("API_KEY_INVALID"))

    /** True when the connection failed before anything could reach Google. */
    private fun neverSent(e: IOException): Boolean =
        e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ||
            e.message?.startsWith("failed to connect", ignoreCase = true) == true

    // ---------------------------------------------------------------- checking models

    /** Result of a model check. [others] lists models that would work when this one doesn't. */
    data class Check(val ok: Boolean, val message: String, val others: List<String> = emptyList())

    /** Asks Google whether a model exists for this key. This only reads the model list and writes nothing. */
    suspend fun check(slot: GeminiModels.Slot): Check {
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        if (apiKey.isEmpty()) return Check(false, "Add your Gemini API key first")
        val model = slot.current
        val reply = try {
            execute(Request.Builder().url("$BASE_URL/$model").header("x-goog-api-key", apiKey).build(), 10_000, null)
        } catch (e: IOException) {
            return Check(false, "No connection to Google")
        }
        if (reply.status in 200..299) {
            missing.remove(model)
            val body = runCatching { JSONObject(reply.body) }.getOrNull() ?: return Check(false, "Unexpected answer. Is this Wi-Fi asking you to sign in?")
            if (slot.method in methods(body)) return Check(true, "Available")
            return Check(false, "This model can't be used here", available(slot.method, apiKey))
        }
        return when {
            isKeyError(reply) -> Check(false, "Google rejected the API key")
            reply.status == 404 -> Check(false, "Google doesn't have this model", available(slot.method, apiKey))
            else -> Check(false, "Google answered with error ${reply.status}")
        }
    }

    private suspend fun available(method: String, apiKey: String): List<String> = runCatching {
        val reply = execute(
            Request.Builder().url("$BASE_URL?pageSize=1000").header("x-goog-api-key", apiKey).build(), 10_000, null,
        )
        val list = JSONObject(reply.body).getJSONArray("models")
        (0 until list.length()).map(list::getJSONObject)
            .filter { method in methods(it) }
            .map { GeminiModels.clean(it.getString("name")) }
            // Newest first, as far as names can tell.
            .filter { name -> name.startsWith("gemini") && (method != "generateContent" || NOT_FOR_TEXT.none(name::contains)) }
            .sortedDescending().take(10)
    }.getOrDefault(emptyList())

    private fun methods(model: JSONObject): List<String> {
        val list = model.optJSONArray("supportedGenerationMethods") ?: return emptyList()
        return (0 until list.length()).map(list::getString)
    }

    // ---------------------------------------------------------------- HTTP

    private suspend fun post(
        model: String, apiKey: String, json: String, timeoutMs: Long, onText: ((String) -> Unit)?,
    ): Reply = execute(
        Request.Builder()
            .url(if (onText == null) "$BASE_URL/$model:generateContent" else "$BASE_URL/$model:streamGenerateContent?alt=sse")
            .header("x-goog-api-key", apiKey)
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build(),
        timeoutMs, onText,
    )

    private suspend fun execute(request: Request, timeoutMs: Long, onText: ((String) -> Unit)?): Reply =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(kotlin.Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val reply = response.use {
                            if (onText != null && it.isSuccessful) readStream(it, onText)
                            else Reply(it.code, it.body?.string().orEmpty())
                        }
                        if (cont.isActive) cont.resume(reply)
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWith(kotlin.Result.failure(e))
                    }
                }
            })
        }

    /** Reads server-sent events. A connection lost halfway keeps what was already written. */
    private fun readStream(response: Response, onText: (String) -> Unit): Reply {
        val text = StringBuilder()
        try {
            val source = response.body?.source()
            while (source != null) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val piece = readText(line.removePrefix("data:")) ?: continue
                text.append(piece)
                if (text.isNotBlank()) onText(text.toString())
            }
        } catch (e: IOException) {
            if (text.isBlank()) throw e
            return Reply(response.code, "", text.toString(), cutOff = true)
        }
        return Reply(response.code, "", text.toString())
    }

    /** The answer without the model's reasoning, or null when there is none. */
    internal fun readText(body: String): String? {
        val parts = runCatching {
            JSONObject(body).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
        }.getOrNull() ?: return null
        val text = (0 until parts.length()).mapNotNull(parts::optJSONObject)
            .filterNot { it.optBoolean("thought") }
            .joinToString("") { it.optString("text") }
        return text.ifEmpty { null }
    }
}
