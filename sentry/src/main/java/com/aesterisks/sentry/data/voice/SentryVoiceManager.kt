package com.aesterisks.sentry.data.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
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
 * Live voice call with Gemini: 16 kHz microphone to the WebSocket, 24 kHz answers to the speaker.
 * Google detects when the caller starts and stops talking, and the phone's echo cancellation keeps
 * Sentry from hearing itself. Mute sends silence.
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
    private val memory = CallMemory()

    private val micRunning = AtomicBoolean(false)
    @Volatile private var micMuted = false
    private var micThread: Thread? = null

    private var audioTrack: AudioTrack? = null
    private var playThread: Thread? = null
    private val playQueue = LinkedBlockingQueue<ByteArray>()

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
        memory.clear()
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
        ).also {
            it.reconnectContextProvider = memory::context
            it.connect(scope)
        }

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
        val thread = Thread {
            val record = openMic()
            if (micThread !== Thread.currentThread()) {
                // The call ended while the microphone was still opening.
                runCatching { record?.stop() }
                record?.release()
                return@Thread
            }
            if (record == null) {
                micFailed("Could not open the microphone. Another app may be using it, or Sentry has no microphone permission.")
                return@Thread
            }
            val echo = runCatching {
                if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId)?.also { it.enabled = true } else null
            }.getOrNull()
            Log.i(TAG, "mic started")
            val buf = ByteArray(record.bufferSizeInFrames.coerceIn(1_600, 8_000) * 2)
            var lost = false
            try {
                while (micRunning.get() && micThread === Thread.currentThread()) {
                    val n = record.read(buf, 0, buf.size)
                    if (n < 0) {
                        lost = true
                        break
                    }
                    // Muted calls send silence. Google hangs up on a call that sends nothing for two minutes.
                    if (n > 0) ws?.sendAudioChunk(if (micMuted) ByteArray(n) else buf.copyOf(n))
                }
            } finally {
                runCatching { echo?.release() }
                runCatching { record.stop() }
                record.release()
                Log.i(TAG, "mic stopped")
            }
            if (lost && micThread === Thread.currentThread()) micFailed("The microphone stopped working, so the call ended.")
        }.apply {
            isDaemon = true
            name = "sentry-mic"
        }
        micThread = thread
        thread.start()
    }

    /** A recording microphone, or null. The first choice removes the echo of Sentry's own voice. */
    @SuppressLint("MissingPermission")
    private fun openMic(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.VOICE_RECOGNITION)) {
            val record = runCatching {
                AudioRecord(source, MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 3_200))
            }.onFailure { Log.w(TAG, "mic: ${it.message}") }.getOrNull() ?: continue
            runCatching { if (record.state == AudioRecord.STATE_INITIALIZED) record.startRecording() }
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) return record
            record.release()
        }
        return null
    }

    /** Ends the call, so the connection to Google is closed too, and says why. */
    private fun micFailed(message: String) {
        Log.e(TAG, message)
        stopCall()
        _lastError.value = message
    }

    private fun stopMic() {
        micRunning.set(false)
        micThread = null
        micMuted = false
    }

    // ---------------- playback (24 kHz mono PCM16) ----------------

    private fun startPlayback() {
        playQueue.clear()
        val thread = Thread {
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
        }
        playThread = thread
        thread.start()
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
        playQueue.offer(pcmData)
    }

    override fun onAssistantTextReceived(textChunk: String) {
        if (ThoughtLeakFilter.isPureThoughtLeakChunk(textChunk)) return
        val clean = ThoughtLeakFilter.sanitizeVoiceTranscript(textChunk)
        // The filter trims, but the spaces around a piece separate it from its neighbours.
        memory.add(fromCaller = false, if (clean == textChunk.trim()) textChunk else " $clean ")
        _transcript.value = memory.transcript()
    }

    override fun onUserTextReceived(textChunk: String) {
        memory.add(fromCaller = true, textChunk)
        _transcript.value = memory.transcript()
    }

    override fun onInterrupted() {
        playQueue.clear()
        // Only a paused track can be emptied.
        audioTrack?.let { track -> runCatching { track.pause(); track.flush(); track.play() } }
    }

    override fun onTurnCompleted() {
        // no-op: turn boundaries are implicit in the audio stream
    }

    override fun onError(message: String, isFatal: Boolean, errorCode: String?) {
        Log.e(TAG, "ws error fatal=$isFatal code=$errorCode msg=$message")
        if (isFatal) stopCall()
        _lastError.value = message
    }
}
