package com.aesterisks.sentry.data.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.live.GeminiLiveWebSocket
import com.aesterisks.sentry.data.prompt.ThoughtLeakFilter
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Live duplex voice call with Gemini — Sentry's slim replacement for Aesterisk's
 * AuraLiveVoiceManager (no phone-control tools, no wake word, no accessibility):
 * 16 kHz mic → WebSocket, 24 kHz model audio → speaker, half-duplex mic gate
 * (mic pauses while the model is audible to avoid echo loops is handled server-side
 * by VAD; local mute is supported).
 */
object SentryVoiceManager : GeminiLiveWebSocket.Listener {

    enum class Phase { IDLE, CONNECTING, ACTIVE }

    private const val TAG = "SentryVoice"
    private const val MIC_RATE = 16_000
    private const val PLAY_RATE = 24_000

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _status = MutableStateFlow("Idle")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ws: GeminiLiveWebSocket? = null
    @Volatile private var callCounted = false

    private val micRunning = AtomicBoolean(false)
    @Volatile private var micMuted = false
    private var micThread: Thread? = null

    private var audioTrack: AudioTrack? = null
    private var playThread: Thread? = null
    private val playQueue = LinkedBlockingQueue<ByteArray>(256)

    fun isLive(): Boolean = _phase.value != Phase.IDLE

    fun startCall() {
        if (_phase.value != Phase.IDLE) return
        val apiKey = SentryPreferences.liveApiKey.value.trim()
        if (apiKey.isBlank()) {
            _lastError.value = "Add your Gemini API key first, in Settings, AI and personality."
            return
        }
        _lastError.value = null
        _transcript.value = ""
        callCounted = false
        _phase.value = Phase.CONNECTING
        _status.value = "Connecting…"

        val persona = SentryPreferences.aiPersona.value.trim().take(300)
        val prompt = buildString {
            append("You are Sentry, a helpful voice assistant on the owner's phone. ")
            append("Speak naturally and briefly, in the owner's language (Hinglish or English). ")
            if (persona.isNotBlank()) append("About the owner: $persona. ")
            append("Never read out internal reasoning or meta-commentary.")
        }

        ws = GeminiLiveWebSocket(
            apiKey = apiKey,
            model = "models/${GeminiModels.voice.current}",
            voiceName = SentryPreferences.voiceVoiceName.value.ifBlank { "Puck" },
            systemPrompt = prompt,
            listener = this,
        ).also { it.connect(scope) }

        startMic()
        startPlayback()
    }

    fun stopCall() {
        if (_phase.value == Phase.IDLE) return
        stopMic()
        stopPlayback()
        runCatching { ws?.disconnect() }
        ws = null
        _phase.value = Phase.IDLE
        _status.value = "Idle"
        _lastError.value = null
    }

    fun toggleMute(): Boolean {
        micMuted = !micMuted
        return micMuted
    }

    fun isMuted(): Boolean = micMuted

    // ---------------- microphone (16 kHz mono PCM16) ----------------

    private fun startMic() {
        if (!micRunning.compareAndSet(false, true)) return
        micThread = Thread {
            val minBuf = AudioRecord.getMinBufferSize(
                MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = maxOf(minBuf, 3200)
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize
                )
            } catch (e: SecurityException) {
                _lastError.value = "Microphone permission missing — grant it in Android settings."
                _phase.value = Phase.IDLE
                micRunning.set(false)
                return@Thread
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                _lastError.value = "Could not open the microphone."
                _phase.value = Phase.IDLE
                micRunning.set(false)
                record.release()
                return@Thread
            }
            Log.i(TAG, "mic started")
            record.startRecording()
            val buf = ByteArray(bufSize)
            try {
                while (micRunning.get()) {
                    val n = record.read(buf, 0, buf.size)
                    if (n > 0 && !micMuted && ws != null) {
                        ws?.sendAudioChunk(buf.copyOf(n))
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                Log.i(TAG, "mic stopped")
            }
        }.apply {
            isDaemon = true
            name = "sentry-mic"
            start()
        }
    }

    private fun stopMic() {
        micRunning.set(false)
        micThread = null
        micMuted = false
    }

    // ---------------- playback (24 kHz mono PCM16) ----------------

    private fun startPlayback() {
        playQueue.clear()
        playThread = Thread {
            val minBuf = AudioTrack.getMinBufferSize(
                PLAY_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(PLAY_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf * 4, 9_600))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "AudioTrack init failed: ${e.message}")
                return@Thread
            }
            audioTrack = track
            try {
                track.play()
                while (playThread === Thread.currentThread()) {
                    val chunk = playQueue.take()
                    track.write(chunk, 0, chunk.size)
                }
            } catch (_: InterruptedException) {
                // stopping
            } finally {
                runCatching { track.stop() }
                track.release()
                if (audioTrack === track) audioTrack = null
            }
        }.apply {
            isDaemon = true
            name = "sentry-play"
            start()
        }
    }

    private fun stopPlayback() {
        playQueue.offer(ByteArray(0)) // wake the thread
        playThread = null
        audioTrack?.let { t -> runCatching { t.pause() } }
        // release happens in the playback thread's finally once it exits
    }

    private fun releaseTrackNow() {
        audioTrack?.let { t -> runCatching { t.stop(); t.release() } }
        audioTrack = null
    }

    // ---------------- GeminiLiveWebSocket.Listener ----------------

    override fun onConnectionStateChanged(status: String) {
        // The socket reports its state once more after a fatal error has already ended the call.
        if (_phase.value == Phase.IDLE) return
        _status.value = status
        when {
            status == "LIVE" -> {
                _phase.value = Phase.ACTIVE
                if (!callCounted) {
                    // Reconnecting during a call is still the same call.
                    callCounted = true
                    ActivityLog.recordAsync(EventType.VOICE_CALL, ActivityLog.VOICE)
                }
                _lastError.value = null
            }
            status == "OFFLINE" && _phase.value != Phase.IDLE -> {
                // the socket keeps retrying on its own; reflect it in the UI
                _phase.value = Phase.CONNECTING
            }
        }
    }

    override fun onAudioDataReceived(pcmData: ByteArray) {
        if (pcmData.isEmpty()) return
        playQueue.offer(pcmData) // drop oldest-load if the queue is full
    }

    override fun onAssistantTextReceived(textChunk: String) {
        if (ThoughtLeakFilter.isPureThoughtLeakChunk(textChunk)) return
        val clean = ThoughtLeakFilter.sanitizeVoiceTranscript(textChunk)
        if (clean.isBlank()) return
        _transcript.value = (_transcript.value + clean).takeLast(1200)
    }

    override fun onUserTextReceived(textChunk: String) {
        // user side of the duplex transcript — shown for context
        if (textChunk.isBlank()) return
        _transcript.value = (_transcript.value + "\nYOU: " + textChunk.trim()).takeLast(1200)
    }

    override fun onInterrupted() {
        playQueue.clear()
        runCatching { audioTrack?.flush() }
    }

    override fun onTurnCompleted() {
        // no-op: turn boundaries are implicit in the audio stream
    }

    override fun onError(message: String, isFatal: Boolean, errorCode: String?) {
        Log.e(TAG, "ws error fatal=$isFatal code=$errorCode msg=$message")
        if (isFatal) stopCall()
        _lastError.value = message
    }

    override fun onToolCall(callId: String, name: String, args: org.json.JSONObject) {
        // Sentry has no phone-control tools — reject politely so the model adapts.
        ws?.sendToolResponse(callId, name, org.json.JSONObject().put("ok", false).put("error", "not available"))
    }
}
