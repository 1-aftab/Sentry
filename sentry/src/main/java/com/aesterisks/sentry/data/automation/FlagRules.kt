package com.aesterisks.sentry.data.automation

import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.json.JSONArray
import org.json.JSONObject

/** What Sentry does with a message. [id] is what the AI answers with. */
enum class FlagAction(val id: String, val label: String) {
    REPLY("reply", "Reply"),
    DEFLECT("deflect", "Deflect"),
    ALERT("ignore_and_alert", "Alert me"),
    ;

    companion object {
        fun of(id: String): FlagAction? = entries.firstOrNull { it.id == id }
    }
}

/** An example sentence from the owner. Gemini applies [action] to every message that means the same. */
data class FlagRule(val sentence: String, val action: FlagAction)

object FlagRules {
    const val MAX = 40
    const val MAX_CHARS = 200

    val current: List<FlagRule> get() = parse(SentryPreferences.flagRules.value)

    /** Examples to start with. They can be changed or deleted. */
    val DEFAULT: String = save(
        listOf(
            FlagRule("Tumhari salary kitni hai?", FlagAction.DEFLECT),
            FlagRule("What's your home address?", FlagAction.DEFLECT),
            FlagRule("500 rupaye udhaar de do", FlagAction.DEFLECT),
            FlagRule("Accident ho gaya, jaldi call karo", FlagAction.ALERT),
        ),
    )

    fun parse(json: String): List<FlagRule> {
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull(list::optJSONObject).mapNotNull { o ->
            val action = FlagAction.of(o.optString("action")) ?: return@mapNotNull null
            o.optString("text").trim().take(MAX_CHARS).ifEmpty { null }?.let { FlagRule(it, action) }
        }.take(MAX)
    }

    fun save(rules: List<FlagRule>): String = JSONArray().apply {
        rules.forEach { put(JSONObject().put("text", it.sentence.trim()).put("action", it.action.id)) }
    }.toString()
}

/**
 * The AI's answer: what to do, why, the text to send, and the one fact it is missing (only when the
 * owner's "Ask me" is on).
 */
class Decision(
    val action: FlagAction,
    val reason: String,
    val reply: String,
    /** A fact about the owner that would answer the message, in a few words. Empty when nothing is missing. */
    val needs: String = "",
) {
    companion object {
        /** Null when the answer can't be trusted: broken JSON, an unknown action, or a reply without text. */
        fun parse(answer: String): Decision? {
            // Some models put their reasoning first or wrap the JSON in a code block.
            val bare = answer.substringAfterLast("</think>").trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val json = runCatching { JSONObject(bare) }.getOrNull() ?: return null
            val action = FlagAction.of(json.optString("action")) ?: return null
            val reply = (json.opt("reply") as? String).orEmpty().trim().removeSurrounding("\"").trim().take(600)
            if (action == FlagAction.REPLY && reply.isEmpty()) return null
            val reason = SentryAutoReplyHelper.sanitizeText(json.opt("reason") as? String).take(120)
            val needs = SentryAutoReplyHelper.sanitizeText(json.opt("needs") as? String).take(120)
            return Decision(action, reason, reply, needs)
        }

        /** The same format as [schema], in the notation of OpenAI-compatible APIs. */
        fun jsonSchema(): JSONObject {
            fun text() = JSONObject().put("type", "string")
            return JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    JSONObject()
                        .put("action", text().put("enum", JSONArray(FlagAction.entries.map { it.id })))
                        .put("reason", text())
                        .put("reply", text())
                        .put("needs", text()),
                )
                .put("required", JSONArray(listOf("action", "reason", "reply", "needs")))
                .put("additionalProperties", false)
        }

        /** The answer format, enforced by Gemini. */
        fun schema(): JSONObject {
            fun text(description: String) = JSONObject().put("type", "STRING").put("description", description)
            return JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject()
                        .put("action", text("What to do").put("enum", JSONArray(FlagAction.entries.map { it.id })))
                        .put("reason", text("Why, in at most eight English words, without quoting the message"))
                        .put("reply", text("The exact text to send. Empty unless the action is reply"))
                        .put(
                            "needs",
                            text("A fact about the owner that is missing and would answer the message, in a few words. Empty when nothing is missing"),
                        ),
                )
                .put("required", JSONArray(listOf("action", "reason", "reply", "needs")))
                .put("propertyOrdering", JSONArray(listOf("action", "reason", "reply", "needs")))
        }
    }
}
