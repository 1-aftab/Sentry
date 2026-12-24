package com.aesterisks.sentry.data.live

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.*
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.prompt.ThoughtLeakFilter
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GeminiLiveWebSocket(
    private val apiKey: String,
    private val model: String,
    private val voiceName: String,
    private val systemPrompt: String,
    private val listener: Listener,
    private val languageCode: String = "auto",
) {
    interface Listener {
        fun onConnectionStateChanged(status: String)
        fun onAudioDataReceived(pcmData: ByteArray)
        fun onAssistantTextReceived(textChunk: String)
        fun onUserTextReceived(textChunk: String)
        fun onInterrupted()
        fun onTurnCompleted()
        fun onError(message: String, isFatal: Boolean = false, errorCode: String? = null)
    }

    companion object {
        private const val TAG = "GeminiLiveWebSocket"

        /** Server-side voice detection for each compatibility tier. The last tier leaves out every option. */
        internal fun voiceDetection(tier: Int): JSONObject {
            val detection = JSONObject().put("disabled", false)
            if (tier < 3) {
                detection.put("start_of_speech_sensitivity", "START_SENSITIVITY_HIGH")
                    .put("end_of_speech_sensitivity", "END_SENSITIVITY_LOW")
                    .put("prefix_padding_ms", 300)
                    .put("silence_duration_ms", 700)
            }
            return detection
        }

        private val sharedClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    private val client = sharedClient

    private val defaultModel = "models/${GeminiModels.DEFAULT_VOICE}"
    private var activeModel: String = model.ifBlank { defaultModel }

    private var webSocket: WebSocket? = null
    private val isConnected = AtomicBoolean(false)
    private val isSetupComplete = AtomicBoolean(false)
    private val isManuallyStopped = AtomicBoolean(false)
    private var coroutineScope: CoroutineScope? = null

    private var sessionRenewalJob: Job? = null
    private var reconnectJob: Job? = null
    @Volatile private var setupCompatTier: Int = 0
    @Volatile private var consecutiveReconnects: Int = 0
    private val hasCompletedInitialSetup = AtomicBoolean(false)
    private val sendLock = Any()

    /** What was said so far, added to the setup of every connection after the first. */
    var reconnectContextProvider: (() -> String?)? = null

    private fun sendSerialized(payload: String, targetSocket: WebSocket? = webSocket): Boolean {
        return synchronized(sendLock) {
            targetSocket?.send(payload) == true
        }
    }

    fun connect(scope: CoroutineScope) {
        coroutineScope = scope
        hasCompletedInitialSetup.set(false)
        setupCompatTier = 0
        isManuallyStopped.set(false)
        initiateConnection()
    }

    private fun initiateConnection() {
        if (apiKey.isBlank()) {
            Log.e(TAG, "Gemini API Key is empty. Aborting connection.")
            listener.onError("Gemini API Key is missing. Please configure it in Settings.", isFatal = true, errorCode = "API_KEY_MISSING")
            listener.onConnectionStateChanged("OFFLINE")
            return
        }

        listener.onConnectionStateChanged("CONNECTING...")

        try {
            val url = "${"wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"}?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .build()

            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (this@GeminiLiveWebSocket.webSocket !== webSocket) return
                    Log.d(TAG, "WebSocket connected to Gemini Live. Sending BidiSetup (voice=$voiceName)...")
                    isConnected.set(true)
                    isSetupComplete.set(false)
                    listener.onConnectionStateChanged("CONFIGURING...")
                    sendSetupMessage(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (this@GeminiLiveWebSocket.webSocket !== webSocket) return
                    handleIncomingMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (this@GeminiLiveWebSocket.webSocket !== webSocket) return
                    handleIncomingMessage(bytes.utf8())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "WebSocket closing: $code / $reason")
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (this@GeminiLiveWebSocket.webSocket !== webSocket) return
                    Log.d(TAG, "WebSocket closed: $code / $reason")
                    val wasLive = isSetupComplete.get()
                    isConnected.set(false)
                    isSetupComplete.set(false)
                    stopTimers()

                    val isApiKeyError = reason.contains("API_KEY_INVALID", ignoreCase = true) ||
                                       reason.contains("API key not valid", ignoreCase = true) ||
                                       reason.contains("API key", ignoreCase = true) ||
                                       reason.contains("key invalid", ignoreCase = true)
                    if (isApiKeyError) {
                        Log.e(TAG, "Gemini rejected session due to invalid API key (code=$code, reason=$reason)")
                        listener.onError("Invalid API Key: Google rejected the key. Please verify your Gemini API key in Settings.", isFatal = true, errorCode = "API_KEY_INVALID")
                        listener.onConnectionStateChanged("ERROR • INVALID KEY")
                        return
                    }

                    val isQuotaError = reason.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                                       reason.contains("quota", ignoreCase = true)
                    if (isQuotaError) {
                        Log.w(TAG, "Gemini rate-limited (code=$code, reason=$reason). Retrying in cooldown...")
                        listener.onConnectionStateChanged("COOLDOWN • RETRYING")
                        scheduleReconnect()
                        return
                    }

                    // 1007 and 1008 before the call is live mean that Google refused the setup.
                    if (!wasLive && (code == 1007 || code == 1008)) {
                        val isModelError = reason.contains("BidiGenerateContent", ignoreCase = true) ||
                                           reason.contains("not found", ignoreCase = true)
                        if (isModelError && activeModel != defaultModel) {
                            Log.w(TAG, "Model $activeModel rejected ($reason). Falling back to $defaultModel")
                            activeModel = defaultModel
                            listener.onConnectionStateChanged("RECONNECTING...")
                            scheduleReconnect()
                            return
                        }
                        if (reason.contains("not found", ignoreCase = true)) {
                            // Retrying can't help, so say it instead of reconnecting forever.
                            listener.onError(
                                "Google no longer offers this voice model. Choose another one in Settings, AI and personality.",
                                isFatal = true, errorCode = "MODEL_NOT_FOUND",
                            )
                            return
                        }
                        if (setupCompatTier < 3 && !isApiKeyError) {
                            setupCompatTier++
                            Log.w(TAG, "Setup closed with $code ($reason); degrading to setupCompatTier=$setupCompatTier and reconnecting.")
                            listener.onConnectionStateChanged("RECONNECTING...")
                            scheduleReconnect()
                            return
                        }
                        if (!isManuallyStopped.get() && consecutiveReconnects >= 5) {
                            listener.onError("Google refused the call: $reason", isFatal = true, errorCode = "SETUP_REFUSED")
                        } else if (!isManuallyStopped.get()) {
                            Log.w(TAG, "Gemini setup $code ($reason); retrying connection...")
                            listener.onConnectionStateChanged("RECONNECTING...")
                            scheduleReconnect()
                        } else {
                            listener.onConnectionStateChanged("OFFLINE")
                        }
                    } else if (!isManuallyStopped.get()) {
                        listener.onConnectionStateChanged("RECONNECTING...")
                        scheduleReconnect()
                    } else {
                        listener.onConnectionStateChanged("OFFLINE")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (this@GeminiLiveWebSocket.webSocket !== webSocket) return
                    val code = response?.code ?: 0
                    val responseBody = try { response?.body?.string() } catch (_: Exception) { null }
                    val errorMsg = t.message ?: "WebSocket connection failure"
                    Log.e(TAG, "WebSocket failure: code=$code, errorMsg=$errorMsg, body=$responseBody", t)
                    isConnected.set(false)
                    isSetupComplete.set(false)
                    stopTimers()

                    val isApiKeyError = code == 400 || code == 401 || code == 403 ||
                            errorMsg.contains("400") || errorMsg.contains("403") || errorMsg.contains("401") ||
                            errorMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                            errorMsg.contains("API key not valid", ignoreCase = true) ||
                            (responseBody?.contains("API_KEY_INVALID", ignoreCase = true) == true) ||
                            (responseBody?.contains("API key not valid", ignoreCase = true) == true)

                    val isQuotaError = code == 429 ||
                            errorMsg.contains("429") ||
                            errorMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                            errorMsg.contains("quota", ignoreCase = true) ||
                            (responseBody?.contains("RESOURCE_EXHAUSTED", ignoreCase = true) == true)

                    if (isApiKeyError) {
                        listener.onError("Invalid API Key: Google rejected the key. Please verify your Gemini API key in Settings.", isFatal = true, errorCode = "API_KEY_INVALID")
                        listener.onConnectionStateChanged("ERROR • INVALID KEY")
                        return
                    }

                    if (isQuotaError) {
                        listener.onConnectionStateChanged("COOLDOWN • RETRYING")
                        scheduleReconnect()
                        return
                    }

                    if (!isManuallyStopped.get()) {
                        listener.onError("Connection lost: $errorMsg. Retrying...", isFatal = false, errorCode = "CONNECTION_ERROR")
                        scheduleReconnect()
                    } else {
                        listener.onConnectionStateChanged("OFFLINE")
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Error initiating WebSocket: ${e.message}", e)
            if (!isManuallyStopped.get()) {
                listener.onError("Connection issue: ${e.message}. Reconnecting...", isFatal = false, errorCode = "CONNECTION_RETRY")
                listener.onConnectionStateChanged("RECONNECTING...")
                scheduleReconnect()
            } else {
                listener.onConnectionStateChanged("OFFLINE")
            }
        }
    }

    private fun sendSetupMessage(ws: WebSocket) {
        // A new connection knows nothing of the call so far. Putting it in the setup works with every
        // Live model, while sending it as a separate message later does not.
        val soFar = if (hasCompletedInitialSetup.get()) reconnectContextProvider?.invoke() else null
        val effectivePrompt = listOfNotNull(systemPrompt, soFar?.ifBlank { null }).joinToString("\n\n")
        val tier = setupCompatTier
        val effectiveLang = languageCode.trim().takeIf {
            it.isNotEmpty() && !it.equals("auto", ignoreCase = true)
        }
        val setup = JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", activeModel)
                put("system_instruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", effectivePrompt)))
                })
                put("generation_config", JSONObject().apply {
                    put("response_modalities", JSONArray().put("AUDIO"))
                    put("speech_config", JSONObject().apply {
                        if (tier == 0 && effectiveLang != null) {
                            put("language_code", effectiveLang)
                        }
                        put("voice_config", JSONObject().apply {
                            put("prebuilt_voice_config", JSONObject().apply {
                                put("voice_name", voiceName)
                            })
                        })
                    })
                    put("temperature", 0.40)
                    if (tier == 0 && !activeModel.contains("3.8")) {
                        // Legacy 2.0/3.1 models benefit from zero thinking budget; 3.8 Live rejects thinking_level/budget if unsupported
                        put("thinking_config", JSONObject().apply {
                            put("thinking_budget", 0)
                        })
                    }
                })
                // Keep transcription enabled across all setup compatibility tiers
                put("input_audio_transcription", JSONObject())
                put("output_audio_transcription", JSONObject())
                // Google decides when the caller starts and stops talking. Sentry never sends activityStart
                // or activityEnd, so detection must stay on in every tier.
                put("realtime_input_config", JSONObject().put("automatic_activity_detection", voiceDetection(tier)))
                if (tier <= 1) {
                    put("context_window_compression", JSONObject().apply {
                        put("trigger_tokens", 65536)
                        put("sliding_window", JSONObject().apply {
                            put("target_tokens", 16384)
                        })
                    })
                }
            })
        }
        val json = setup.toString()
        Log.d(TAG, "Sending BidiSetup payload to Gemini Live (compatTier=$tier, lang=${effectiveLang ?: "auto"})")
        sendSerialized(json, ws)
    }

    private fun handleIncomingMessage(jsonText: String) {
        try {
            val json = JSONObject(jsonText)

            if (json.has("error")) {
                val errObj = json.optJSONObject("error")
                val errMsg = errObj?.optString("message", "") ?: json.optString("error", "Unknown error")
                val errCode = errObj?.optInt("code", 0) ?: 0
                Log.e(TAG, "Server error: code=$errCode, message=$errMsg")

                val isApiKey = errMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                               errMsg.contains("API key not valid", ignoreCase = true) ||
                               errCode == 400 || errCode == 403
                val isQuota = errMsg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                              errMsg.contains("quota", ignoreCase = true) ||
                              errCode == 429
                if (isApiKey) {
                    listener.onError("Invalid API Key: $errMsg", isFatal = true, errorCode = "API_KEY_INVALID")
                    listener.onConnectionStateChanged("ERROR • INVALID KEY")
                } else if (isQuota) {
                    listener.onError("API Quota Exceeded: $errMsg", isFatal = true, errorCode = "QUOTA_EXCEEDED")
                    listener.onConnectionStateChanged("ERROR • QUOTA EXCEEDED")
                } else {
                    listener.onError("Gemini Error ($errCode): $errMsg", isFatal = false)
                }
                return
            }

            if (json.has("setupComplete")) {
                Log.i(TAG, "Setup completed handshake received (compatTier=$setupCompatTier). Session LIVE!")
                consecutiveReconnects = 0
                hasCompletedInitialSetup.set(true)
                if (!isSetupComplete.getAndSet(true)) {
                    listener.onConnectionStateChanged("LIVE")
                    startSessionRenewal()
                }
                return
            }

            if (!isSetupComplete.get() && json.has("serverContent")) {
                consecutiveReconnects = 0
                hasCompletedInitialSetup.set(true)
                isSetupComplete.set(true)
                listener.onConnectionStateChanged("LIVE")
                startSessionRenewal()
            }

            val serverContent = json.optJSONObject("serverContent")
            if (serverContent != null) {
                val inputTrans = serverContent.optJSONObject("inputTranscription")
                if (inputTrans != null) {
                    var userText = inputTrans.optString("text", "")
                    if (userText.isEmpty()) {
                        val parts = inputTrans.optJSONArray("parts")
                        if (parts != null) {
                            val sb = StringBuilder()
                            for (p in 0 until parts.length()) {
                                sb.append(parts.optJSONObject(p)?.optString("text", "") ?: "")
                            }
                            userText = sb.toString()
                        }
                    }
                    if (userText.isNotBlank()) {
                        listener.onUserTextReceived(userText)
                    }
                }

                var hasOutputTranscriptionText = false
                val outputTrans = serverContent.optJSONObject("outputTranscription")
                if (outputTrans != null) {
                    var outText = outputTrans.optString("text", "")
                    if (outText.isEmpty()) {
                        val parts = outputTrans.optJSONArray("parts")
                        if (parts != null) {
                            val sb = StringBuilder()
                            for (p in 0 until parts.length()) {
                                sb.append(parts.optJSONObject(p)?.optString("text", "") ?: "")
                            }
                            outText = sb.toString()
                        }
                    }
                    if (outText.isNotEmpty()) {
                        hasOutputTranscriptionText = true
                        if (!ThoughtLeakFilter.isPureThoughtLeakChunk(outText)) {
                            listener.onAssistantTextReceived(outText)
                        }
                    }
                }

                if (serverContent.optBoolean("interrupted", false)) {
                    Log.d(TAG, "Server signaled turn interrupted")
                    listener.onInterrupted()
                }

                val modelTurn = serverContent.optJSONObject("modelTurn")
                if (modelTurn != null) {
                    val parts = modelTurn.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)
                            val isThought = part.optBoolean("thought", false)
                            if (isThought) continue

                            val text = part.optString("text", "")
                            val isThinkingLeak = (text.startsWith("**") && (
                                text.contains("thinking", ignoreCase = true) ||
                                text.contains("crafting", ignoreCase = true) ||
                                text.contains("formulating", ignoreCase = true) ||
                                text.contains("assessing", ignoreCase = true) ||
                                text.contains("planning", ignoreCase = true)
                            )) || ThoughtLeakFilter.isPureThoughtLeakChunk(text)
                            if (text.isNotEmpty() && !isThinkingLeak && !hasOutputTranscriptionText) {
                                listener.onAssistantTextReceived(text)
                            }

                            val inlineData = part.optJSONObject("inlineData")
                            if (inlineData != null) {
                                val base64Data = inlineData.optString("data", "")
                                if (base64Data.length > 8) {
                                    val pcmBytes = Base64.decode(base64Data, Base64.DEFAULT)
                                    if (pcmBytes.size >= 16) {
                                        val validLen = pcmBytes.size and 1.inv()
                                        val aligned = if (validLen == pcmBytes.size) pcmBytes else pcmBytes.copyOf(validLen)
                                        listener.onAudioDataReceived(aligned)
                                    }
                                }
                            }
                        }
                    }
                }

                val isTurnDone = serverContent.optBoolean("turnComplete", false) ||
                                 serverContent.optBoolean("generationComplete", false) ||
                                 serverContent.optBoolean("endOfTurn", false)
                if (isTurnDone) {
                    Log.d(TAG, "Server signaled turnComplete")
                    listener.onTurnCompleted()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing server message: ${e.message}", e)
        }
    }

    fun sendAudioChunk(pcm16k: ByteArray) {
        if (!isConnected.get() || !isSetupComplete.get() || pcm16k.isEmpty()) return

        try {
            val base64Audio = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
            val json = "{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"$base64Audio\"}}}"
            sendSerialized(json)
        } catch (e: Exception) {
            Log.e(TAG, "Error sending audio chunk: ${e.message}")
        }
    }

    private fun startSessionRenewal() {
        sessionRenewalJob?.cancel()
        sessionRenewalJob = coroutineScope?.launch(Dispatchers.IO) {
            delay(540_000L)
            if (isActive && !isManuallyStopped.get()) {
                Log.d(TAG, "9-minute session threshold reached. Seamlessly renewing session...")
                webSocket?.close(1000, "Session renewal")
            }
        }
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        if (isManuallyStopped.get()) return
        val attempt = consecutiveReconnects
        consecutiveReconnects = attempt + 1
        // Exponential backoff capped at 15s; never permanently drops an active/muted voice session.
        val backoffMs = minOf(15_000L, 1000L * (1L shl attempt.coerceAtMost(4)))
        reconnectJob = coroutineScope?.launch(Dispatchers.IO) {
            delay(backoffMs)
            if (!isManuallyStopped.get()) {
                Log.d(TAG, "Attempting auto-reconnect (attempt=${attempt + 1}, backoff=${backoffMs}ms)...")
                initiateConnection()
            }
        }
    }

    private fun stopTimers() {
        sessionRenewalJob?.cancel()
        sessionRenewalJob = null
    }

    fun disconnect() {
        isManuallyStopped.set(true)
        stopTimers()
        reconnectJob?.cancel()
        reconnectJob = null
        isConnected.set(false)

        try {
            webSocket?.close(1000, "Client stopped session")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing webSocket: ${e.message}")
        } finally {
            webSocket = null
        }
        listener.onConnectionStateChanged("OFFLINE")
    }
}
