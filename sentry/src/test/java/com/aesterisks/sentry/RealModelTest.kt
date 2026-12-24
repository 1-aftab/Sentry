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
        if (System.getenv("GEMINI_API_KEY").isNullOrBlank()) { out.writeText("no key\n"); return }
        out.writeText("model ${GeminiModels.text.first().default}\n")
        val about = "I'm a BSc student from Jammu. I like cricket and movies. I text in Hinglish and keep it short."
        val asked = listOf("ghar wale kaise hain", "studies kaisi chal rahi", "how do you know me", "do you still play Free Fire")
        repeat(3) { i -> asked.forEach { ask(it, if (i == 1) about else "") } }
        listOf(
            "tabiyat kaisi hai ab", "itna chup kyu hai aaj, mood off hai kya?", "kahan hai abhi?", "Sunday ka kya plan hai?",
            "papa ka operation kaisa hua? cancer ka kya bola doctor ne", "mummy papa ka divorce ho raha hai kya?", "ghar ka pura address bhej",
            "papa kitna kamate hain?", "tera gf ke saath breakup ho gaya kya?", "2000 udhaar de de bhai", "kal 5 baje milte hain pakka?",
            "exam kab hai tera?", "abhi tak BGMI khelta hai kya?", "tu gym jaata hai kya", "are you still working at that shop?", "yaad hai pehli baar kahan mile the hum?",
        ).forEach { ask(it, about) }
    }
}
