package com.aesterisks.sentry.data.gemini

import android.util.Log
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.activity.QuotaLimit
import com.aesterisks.sentry.data.prefs.SentryPreferences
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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Text requests to Gemini for auto-replies and Chat. Every HTTP attempt, including retries,
 * is recorded as its own event, because one reply can cost several requests.
 */
object GeminiApi {
    private const val TAG = "SentryGemini"
    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"

    /** Tried in order. */
    val MODELS = listOf("gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-flash-lite-latest")

    data class Result(val text: String?, val model: String = "", val error: String = "")

    private class Reply(val status: Int, val body: String)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * @param budgetMs total time allowed, including every retry and model.
     * @param disableThinking asks the model to skip reasoning, which can otherwise use up the
     *   whole answer; dropped again when a model refuses the option.
     */
    suspend fun generate(
        platform: String,
        sender: String = "",
        budgetMs: Long,
        attemptTimeoutMs: Long,
        disableThinking: Boolean,
        payload: (disableThinking: Boolean) -> String,
    ): Result {
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        val keyTag = ActivityLog.keyTag(apiKey)
        val deadline = System.currentTimeMillis() + budgetMs
        val limits = runCatching { ActivityLog.dao.limits(keyTag) }.getOrDefault(emptyList())
        var error = "no response"
        var attempt = 0

        for (model in MODELS) {
            val today = QuotaClock.dayKey(System.currentTimeMillis())
            if (limits.any { it.model == model && it.exhaustedDay == today }) {
                error = "daily limit reached"
                continue
            }
            var noThinking = disableThinking
            var retries = 0
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return Result(null, error = "timed out")
                attempt++

                val reply = try {
                    post(model, apiKey, payload(noThinking), minOf(left, attemptTimeoutMs))
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        record(platform, sender, model, attempt, Outcome.CANCELLED, 0, "newer message arrived")
                    }
                    throw e
                } catch (e: IOException) {
                    val outcome = if (neverSent(e)) Outcome.NO_CONNECTION else Outcome.FAILED
                    error = if (outcome == Outcome.NO_CONNECTION) "no internet" else "network error"
                    record(platform, sender, model, attempt, outcome, 0, error)
                    if (outcome == Outcome.NO_CONNECTION) return Result(null, error = error)
                    break
                }

                val text = if (reply.status in 200..299) readText(reply.body) else null
                if (text != null) {
                    record(platform, sender, model, attempt, Outcome.OK, reply.status, "")
                    return Result(text, model)
                }

                error = if (reply.status in 200..299) "empty answer" else "HTTP ${reply.status}"
                Log.w(TAG, "$model attempt $attempt: $error")
                val quota = if (reply.status == 429) QuotaError.parse(reply.body) else QuotaError()
                if (quota.daily) error = "daily limit reached"
                record(platform, sender, model, attempt, Outcome.FAILED, reply.status, error)

                when {
                    isKeyError(reply) -> return Result(null, error = "Gemini rejected the API key")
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
                        break
                    }
                    noThinking && (reply.status == 400 || reply.status in 200..299) -> noThinking = false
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

    private suspend fun post(model: String, apiKey: String, json: String, timeoutMs: Long): Reply =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(
                Request.Builder()
                    .url("$BASE_URL/$model:generateContent")
                    .header("x-goog-api-key", apiKey)
                    .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build(),
            )
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(kotlin.Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val reply = response.use { Reply(it.code, it.body?.string().orEmpty()) }
                        if (cont.isActive) cont.resume(reply)
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWith(kotlin.Result.failure(e))
                    }
                }
            })
        }

    /** First non-reasoning text part, or null when the answer has none. */
    private fun readText(body: String): String? {
        val parts = runCatching {
            JSONObject(body).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
        }.getOrNull() ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought")) continue
            part.optString("text").trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }
}
