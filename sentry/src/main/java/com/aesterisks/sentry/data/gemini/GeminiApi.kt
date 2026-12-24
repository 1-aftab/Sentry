package com.aesterisks.sentry.data.gemini

import android.util.Log
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.activity.QuotaLimit
import com.aesterisks.sentry.data.ai.Health
import com.aesterisks.sentry.data.ai.Http
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.ai.ReplyAi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.service.ProblemAlerts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Text requests to Gemini for auto-replies and Chat. Every HTTP attempt, including retries,
 * is recorded as its own event, because one reply can cost several requests.
 */
object GeminiApi {
    private const val TAG = "SentryGemini"
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    /** Google lists these with the text models, but they can't write replies. */
    private val NOT_FOR_TEXT = listOf("image", "tts", "audio", "robotics", "computer-use", "embedding")
    private const val KEY_REJECTED = "rejected the API key"
    private const val MISSING_FOR_MS = 6 * 3_600_000L

    /**
     * [error] can come with a [text] when a streamed answer was cut off. [asked] is false when no
     * request was made, and [resting] when that was only because every model has been failing.
     */
    data class Result(val text: String?, val model: String = "", val error: String = "", val asked: Boolean = true, val resting: Boolean = false)

    /** Limits and failures belong to a model and key. */
    fun healthKey(model: String, keyTag: String = ActivityLog.keyTag()): String = "gemini|$keyTag|$model"

    private class Reply(val status: Int, val body: String, val streamed: String? = null, val cutOff: Boolean = false)

    /** Models Google said it doesn't have, and when. They are skipped for a while, not on every reply. */
    private val missing = ConcurrentHashMap<String, Long>()

    /** Models that refuse to answer without reasoning, so the refusal costs one request, not one per reply. */
    private val needsThinking: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * @param budgetMs total time allowed, including every retry and model.
     * @param switchAfterMs how long to wait for a model while there is another one to try.
     * @param disableThinking asks the model to skip reasoning, which can otherwise use up the
     *   whole answer; dropped again when a model refuses the option.
     * @param hasBackup another provider can answer instead, so don't wait for a limit to end.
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
        hasBackup: Boolean = false,
        onText: ((String) -> Unit)? = null,
        payload: (thinking: JSONObject?) -> String,
    ): Result {
        val apiKey = Providers.cleanKey(SentryPreferences.liveApiKey.value)
        val keyTag = ActivityLog.keyTag(apiKey)
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val limits = runCatching { ActivityLog.dao.limits(keyTag) }.getOrDefault(emptyList())
        val all = GeminiModels.list()
        val models = all.filterNot { started - (missing[it] ?: 0L) < MISSING_FOR_MS }.ifEmpty { all }
        val today = QuotaClock.dayKey(started)
        val open = models.filterNot { m -> limits.any { it.model == m && it.exhaustedDay == today } }
        var usedUp = models.size - open.size
        var error = if (open.isEmpty()) "daily limit reached" else "no response"
        var attempt = 0
        var notFound = 0

        // An auto-reply is in a hurry, so it skips models that can't answer right now. Chat always tries.
        val quick = platform != ActivityLog.CHAT
        fun rest(model: String) = if (quick) Health.shared.rest(healthKey(model, keyTag)) else null
        val ready = open.filter { rest(it) == null }
        val failing = open.filter { rest(it)?.limit == false }
        // Without a backup, models that kept failing are still worth a try, after the others.
        val asked = if (hasBackup) ready else ready + failing
        if (asked.isEmpty() && open.isNotEmpty()) {
            if (failing.isNotEmpty()) return Result(null, error = "keeps failing", asked = false, resting = true)
            error = "limit reached"
        }

        for ((index, model) in asked.withIndex()) {
            val timeout = if (index < asked.lastIndex) minOf(switchAfterMs, attemptTimeoutMs) else attemptTimeoutMs
            val skipThinking = GeminiModels.skipThinking(model)
            var noThinking = disableThinking && skipThinking != null && model !in needsThinking
            var refusedNoThinking = false
            var retries = 0
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return Result(null, error = "timed out")
                attempt++
                val askedAt = System.currentTimeMillis()
                fun failed() {
                    if (quick) Health.shared.failed(healthKey(model, keyTag), error)
                }
                suspend fun record(outcome: String, status: Int, reason: String) = ActivityLog.record(
                    type = EventType.API_REQUEST, platform = platform, sender = sender, model = model,
                    attempt = attempt, outcome = outcome, httpStatus = status, reason = reason,
                    tookMs = System.currentTimeMillis() - askedAt,
                )

                val reply = try {
                    post(model, apiKey, payload(skipThinking.takeIf { noThinking }), minOf(left, timeout), onText)
                } catch (e: CancellationException) {
                    if (System.currentTimeMillis() - askedAt >= ReplyAi.NEXT_AFTER_MS) {
                        error = "too slow"
                        failed()
                    }
                    withContext(NonCancellable) { record(Outcome.CANCELLED, 0, "no longer needed") }
                    throw e
                } catch (e: IOException) {
                    val outcome = if (Http.neverSent(e)) Outcome.NO_CONNECTION else Outcome.FAILED
                    error = if (outcome == Outcome.NO_CONNECTION) "no internet" else "too slow or no connection"
                    record(outcome, 0, error)
                    if (outcome == Outcome.NO_CONNECTION) return Result(null, error = error)
                    failed()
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
                    record(if (reply.cutOff) Outcome.FAILED else Outcome.OK, reply.status, cut)
                    // The key works, so it no longer keeps the other models from being asked.
                    models.filter { rest(it)?.reason == KEY_REJECTED }.forEach { Health.shared.ok(healthKey(it, keyTag)) }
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
                record(Outcome.FAILED, reply.status, error)

                when {
                    isKeyError(reply) -> {
                        if (quick) {
                            ProblemAlerts.keyRejected(keyTag)
                            models.forEach { Health.shared.broken(healthKey(it, keyTag), KEY_REJECTED) }
                        }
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
                    reply.status == 429 || reply.status == 503 -> {
                        val wait = quota.retryDelayMs ?: (500L shl retries)
                        if (quick && reply.status == 429) {
                            error = "limit reached"
                            val until = System.currentTimeMillis() + (quota.retryDelayMs ?: 60_000L)
                            Health.shared.limited(healthKey(model, keyTag), until, error)
                        } else {
                            failed()
                        }
                        // Someone else can answer sooner than this model.
                        if (quick && (hasBackup || index < asked.lastIndex)) break
                        if (retries >= 2 || System.currentTimeMillis() + wait >= deadline) break
                        retries++
                        delay(wait)
                    }
                    else -> {
                        failed()
                        break
                    }
                }
            }
        }
        if (quick) {
            when (models.size) {
                notFound -> ProblemAlerts.modelsMissing(all)
                usedUp + notFound -> ProblemAlerts.quotaUsedUp()
            }
        }
        return Result(null, error = error, asked = attempt > 0)
    }

    private fun isKeyError(r: Reply) = r.status == 401 || r.status == 403 ||
        (r.status == 400 && r.body.contains("API_KEY_INVALID"))

    // ---------------------------------------------------------------- checking models

    /** Result of a model check. [others] lists models that would work when this one doesn't. */
    data class Check(val ok: Boolean, val message: String, val others: List<String> = emptyList())

    /** Asks Google whether a model exists for this key. This only reads the model list and writes nothing. */
    suspend fun check(slot: GeminiModels.Slot): Check {
        val apiKey = Providers.cleanKey(SentryPreferences.liveApiKey.value)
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
        Http.send(request, timeoutMs) {
            if (onText != null && it.isSuccessful) readStream(it, onText) else Reply(it.code, it.body?.string().orEmpty())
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
