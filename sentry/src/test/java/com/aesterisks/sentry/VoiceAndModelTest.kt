package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.live.GeminiLiveWebSocket
import com.aesterisks.sentry.data.voice.CallMemory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndModelTest {

    @Test
    fun googleDetectsSpeechInEverySetup() {
        for (tier in 0..3) assertFalse(GeminiLiveWebSocket.voiceDetection(tier).getBoolean("disabled"))
        assertEquals("START_SENSITIVITY_HIGH", GeminiLiveWebSocket.voiceDetection(0).getString("start_of_speech_sensitivity"))
        // The last attempt sends nothing that Google could refuse.
        assertEquals(1, GeminiLiveWebSocket.voiceDetection(3).length())
    }

    @Test
    fun reconnectedCallKeepsWhatWasSaid() {
        val memory = CallMemory()
        assertNull(memory.context())
        memory.add(fromCaller = true, " My train")
        memory.add(fromCaller = true, " is at nine.")
        memory.add(fromCaller = false, "Got it,")
        memory.add(fromCaller = false, " nine.")
        val context = memory.context()!!
        assertTrue(context.endsWith("Caller: My train is at nine.\nYou: Got it, nine."))
        assertEquals("YOU: My train is at nine.\nGot it, nine.", memory.transcript())
        memory.clear()
        assertNull(memory.context())
    }

    @Test
    fun longCallKeepsTheNewestPart() {
        val memory = CallMemory()
        repeat(200) { memory.add(fromCaller = it % 2 == 0, "sentence number $it ".repeat(4)) }
        val context = memory.context()!!
        assertTrue(context.contains("number 199"))
        assertFalse(context.contains("number 1 "))
        assertTrue(context.length < 6_000)
    }

    /** Flash-Lite answered every first request with an error, because it refuses this setting. */
    @Test
    fun thinkingSettingIsOnlySentWhereItIsAccepted() {
        for (model in listOf("gemini-3.5-flash", "gemini-3.6-flash", "gemini-3.8-flash", "gemini-2.5-flash")) {
            assertNotNull(model, GeminiModels.skipThinking(model))
        }
        for (model in listOf("gemini-3.5-flash-lite", "gemini-flash-lite-latest", "gemini-4-hydrogen", "gemini-helium", "gemini-3.1-pro-preview")) {
            assertNull(model, GeminiModels.skipThinking(model))
        }
        val plain = JSONObject(ReplyPrompt.payload(ReplyPrompt.Prompt("rules", "hi"), null)).getJSONObject("generationConfig")
        assertFalse(plain.has("thinkingConfig"))
    }
}
