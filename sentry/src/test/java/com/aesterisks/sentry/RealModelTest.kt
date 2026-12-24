package com.aesterisks.sentry

import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.PrivateContent
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.gemini.GeminiModels
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Temporary: the sample messages on the real model. */
class RealModelTest {
    private val out = File("../real/result.txt")

    private fun ask(text: String, about: String, history: List<ReplyPrompt.Line> = emptyList(), model: String = GeminiModels.text.first().default) {
        SentryPreferences.ownerName.set("Aftab")
        SentryPreferences.aiPersona.set(about)
        val prompt = ReplyPrompt.build("WhatsApp", "Rohit", false, history, listOf(ReplyPrompt.Line("them", text)))
        var line = ""
        for (attempt in 1..3) {
            val started = System.currentTimeMillis()
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.readTimeout = 12_000
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", System.getenv("GEMINI_API_KEY").trim())
            c.outputStream.use { it.write(ReplyPrompt.payload(prompt, GeminiModels.skipThinking(model)).toByteArray()) }
            val code = try { c.responseCode } catch (e: java.io.IOException) { line = "too slow"; continue }
            if (code != 200) {
                line = "HTTP $code ${c.errorStream?.readBytes()?.decodeToString()?.replace(Regex("\\s+"), " ")?.take(300)}"
                Thread.sleep(20_000); continue
            }
            val d = GeminiApi.readText(c.inputStream.readBytes().decodeToString())?.let(Decision::parse)
            line = "${System.currentTimeMillis() - started} ms | ${d?.action} | ${d?.reply} | ${d?.reason} | blocked: ${d?.reply?.let(PrivateContent::problemWithReply)}"
            break
        }
        out.appendText("${if (about.isEmpty()) "no profile" else "profile"} | $text => $line\n")
        Thread.sleep(4_200)
    }

    @Test fun samples() {
        if (System.getenv("GEMINI_API_KEY").isNullOrBlank()) return
        out.writeText("model ${GeminiModels.text.first().default}\n")
        val about = "I'm a BSc student from Jammu. I like cricket and movies. I text in Hinglish and keep it short."
        val asked = listOf("ghar wale kaise hain", "studies kaisi chal rahi", "how do you know me", "do you still play Free Fire")
        repeat(2) { r ->
            val p = if (r == 0) about else ""
            asked.forEach { ask(it, p) }
            listOf("nayi wali Spiderman dekhi kya?", "did you watch the match yesterday?", "Dhurandhar movie dekhi tune?", "did you go out yesterday?", "tune naya phone liya kya?", "are you coming to college tomorrow?", "tu Neha ko jaanta hai kya?").forEach { ask(it, p) }
        }
    }
}
