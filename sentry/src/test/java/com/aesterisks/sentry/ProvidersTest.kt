package com.aesterisks.sentry

import com.aesterisks.sentry.data.ai.AiProvider
import com.aesterisks.sentry.data.ai.Attempt
import com.aesterisks.sentry.data.ai.Failure
import com.aesterisks.sentry.data.ai.OpenAiApi
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.ai.RetryTime
import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvidersTest {
    private val groq = AiProvider("a", "Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b", key = "gsk_secret")
    private val other = AiProvider("b", "Mine", "https://ai.example.com/v1/", "m", on = false, key = "k2")
    private val none: (String) -> String? = { null }

    @After fun reset() {
        SentryPreferences.aiProviders.set("[]")
        SentryPreferences.providerKeys.set("{}")
    }

    @Test fun `providers keep their order and settings, and keys are stored apart`() {
        val json = Providers.toJson(listOf(groq, other))
        val keys = Providers.keysJson(listOf(groq, other))
        assertFalse(json, "gsk_secret" in json || "k2" in json)
        assertEquals(listOf(groq, other), Providers.parse(json, keys))
        assertEquals(listOf("b", "a"), Providers.moved(listOf(groq, other), "b").map { it.id })
        assertEquals(listOf("a", "b"), Providers.moved(listOf(groq, other), "a").map { it.id })
        assertEquals(emptyList<AiProvider>(), Providers.parse("broken", keys))
        assertFalse(groq.toString(), "gsk_secret" in groq.toString())
    }

    @Test fun `a key never goes to another server`() {
        val keys = Providers.keysJson(listOf(groq))
        val moved = Providers.toJson(listOf(groq.copy(baseUrl = "https://evil.example.com/v1")))
        assertEquals("", Providers.parse(moved, keys).single().key)
    }

    @Test fun `an exported file holds the keys only when asked for`() {
        SentryPreferences.aiProviders.set(Providers.toJson(listOf(groq)))
        SentryPreferences.providerKeys.set(Providers.keysJson(listOf(groq)))
        assertFalse("gsk_secret" in SentryPreferences.backupJson(includeKey = false))
        assertTrue("gsk_secret" in SentryPreferences.backupJson(includeKey = true))
    }

    @Test fun `only complete providers that are on are used`() {
        val list = listOf(groq, other, groq.copy(id = "c", key = ""), groq.copy(id = "d", baseUrl = "http://api.groq.com/v1"))
        SentryPreferences.aiProviders.set(Providers.toJson(list))
        SentryPreferences.providerKeys.set(Providers.keysJson(list))
        assertEquals(listOf("a"), Providers.usable.map { it.id })
    }

    @Test fun `only https addresses are accepted`() {
        assertEquals("https://ai.example.com/v1", Providers.baseUrl(" https://ai.example.com/v1/ "))
        assertEquals("https://ai.example.com/v1", Providers.baseUrl("https://ai.example.com/v1/chat/completions"))
        listOf("http://ai.example.com/v1", "ai.example.com", "", "https://user:pw@example.com/v1", "https://example.com/v1?key=1")
            .forEach { assertNull(it, Providers.baseUrl(it)) }
    }

    @Test fun `the request carries the whole prompt, and a plain one leaves out the extras`() {
        val prompt = ReplyPrompt.Prompt("SYSTEM RULES", "{\"new_messages\":[]}")
        val full = JSONObject(OpenAiApi.payload("https://api.groq.com/openai/v1", "openai/gpt-oss-120b", prompt, plain = false))
        val messages = full.getJSONArray("messages")
        assertTrue(messages.getJSONObject(0).getString("content").startsWith("SYSTEM RULES"))
        assertEquals("{\"new_messages\":[]}", messages.getJSONObject(1).getString("content"))
        assertEquals("low", full.getString("reasoning_effort"))
        assertTrue(full.getJSONObject("response_format").getJSONObject("json_schema").getBoolean("strict"))
        val router = JSONObject(OpenAiApi.payload("https://openrouter.ai/api/v1", "openrouter/free", prompt, plain = false))
        assertEquals("low", router.getJSONObject("reasoning").getString("effort"))
        assertFalse(router.has("reasoning_effort"))
        val plain = JSONObject(OpenAiApi.payload("https://api.groq.com/openai/v1", "m", prompt, plain = true))
        assertEquals(setOf("model", "messages"), plain.keys().asSequence().toSet())
    }

    @Test fun `answers are read and checked like those of Gemini`() {
        fun content(text: String) = JSONObject()
            .put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", text)))).toString()
        val answer = OpenAiApi.read(200, content("{\"action\":\"reply\",\"reason\":\"\",\"reply\":\"haan bol\"}"), 0, none) as Attempt.Text
        assertEquals("haan bol", Decision.parse(answer.text)?.reply)
        assertEquals("hi", Decision.parse("```json\n{\"action\":\"reply\",\"reason\":\"\",\"reply\":\"hi\"}\n```")?.reply)
        assertEquals("hi", Decision.parse("<think>hm {</think>\n{\"action\":\"reply\",\"reply\":\"hi\"}")?.reply)
        assertNull(Decision.parse("sure, here you go"))
    }

    @Test fun `every kind of failure is recognised`() {
        fun failed(status: Int, body: String = "{}") = OpenAiApi.read(status, body, 0, none) as Attempt.Failed
        assertEquals(Failure.LIMIT, failed(429).failure)
        assertEquals(Failure.LIMIT, failed(402).failure)
        assertEquals(Failure.KEY, failed(401).failure)
        assertEquals(Failure.MODEL, failed(404).failure)
        assertEquals(Failure.ERROR, failed(503).failure)
        assertEquals(Failure.ERROR, failed(200, "<html>").failure)
        assertEquals(Failure.ERROR, failed(200, "{\"choices\":[{\"message\":{\"content\":null},\"finish_reason\":\"length\"}]}").failure)
        // OpenRouter reports some errors inside a successful answer.
        assertEquals(Failure.LIMIT, failed(200, "{\"error\":{\"code\":429,\"message\":\"slow down\"}}").failure)
        assertEquals(Failure.ERROR, failed(200, "{\"choices\":[{\"error\":{\"code\":502}}]}").failure)
    }

    @Test fun `the end of a limit is read from what the provider says`() {
        val now = 1_800_000_000_000L
        fun wait(body: String = "", status: Int = 429, vararg headers: Pair<String, String>) =
            RetryTime.of(status, body, now) { headers.toMap()[it] } - now
        assertEquals(7_000L, wait(headers = arrayOf("retry-after" to "7")))
        assertEquals(410_832L, wait("Limit 200000 tokens per day (TPD). Please try again in 6m50.832s. Need more?"))
        assertEquals(30_000L, wait(headers = arrayOf("x-ratelimit-reset" to "${now + 30_000}")))
        assertEquals(30_000L, wait(headers = arrayOf("x-ratelimit-reset" to "${now / 1000 + 30}")))
        assertEquals(179_560L, RetryTime.duration("2m59.56s"))
        assertEquals(60_000L, wait("too many requests"))
        assertEquals(3_600_000L, wait(status = 402))
        // Midnight UTC
        assertEquals(24 * 3_600_000L - now % (24 * 3_600_000L), wait("Rate limit exceeded: free-models-per-day"))
        assertTrue(wait(headers = arrayOf("retry-after" to "9999999")) <= 24 * 3_600_000L)
    }

    @Test fun `a changed key, model or address gives a fresh start`() {
        assertNotEquals(groq.tag, groq.copy(key = "x").tag)
        assertNotEquals(groq.tag, groq.copy(model = "x").tag)
        assertEquals(groq.tag, groq.copy(name = "x", on = false).tag)
        assertEquals("abc", Providers.cleanKey(" a\nb\u200Bc "))
    }
}
