package com.aesterisks.sentry.data.prefs

import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import org.json.JSONArray
import org.json.JSONObject

/** What Sentry knows about its owner: the "About me" text, example replies and private contact notes. */
object OwnerProfile {
    /** Room for 300 to 500 words. */
    const val ABOUT_MAX = 3_500
    const val EXAMPLES_MAX = 20
    const val EXAMPLE_CHARS = 300

    /** A message someone sent and how the owner answered it. [message] can be empty for a loose sample. */
    data class Example(val message: String, val reply: String)

    /** Used in deflection lines, in groups to notice messages for the owner, and by the AI. */
    val name: String get() = SentryAutoReplyHelper.sanitizeText(SentryPreferences.ownerName.value)

    /** What people in a group call the owner: the name, the first name, and the @ of that app. */
    fun mentionNames(handle: String): List<String> =
        (handle.split(',', '\n') + name + name.substringBefore(' ')).map { it.trim().removePrefix("@") }
            .filter { it.length >= 2 }.distinctBy { it.lowercase() }

    /** Sent when someone asks something personal. "{name}" becomes the owner's name. */
    val DEFLECT_LINES = """
        That's personal, so {name} will answer you directly. I'm {name}'s AI agent.
        Not something I can answer. That's for {name}. I'm {name}'s AI agent and handle the rest.
        {name} will take that one personally. I'm {name}'s AI agent, so ask me anything else!
    """.trimIndent()

    fun deflectLines(text: String = SentryPreferences.deflectLines.value): List<String> =
        text.lines().map(SentryAutoReplyHelper::sanitizeText).filter { it.isNotEmpty() }
            .ifEmpty { DEFLECT_LINES.lines() }
            .map { it.replace("{name}", name.ifEmpty { "the owner" }, ignoreCase = true).take(300).replaceFirstChar(Char::uppercase) }

    val about: String get() = SentryPreferences.aiPersona.value.trim().take(ABOUT_MAX)

    val examples: List<Example> get() = parseExamples(SentryPreferences.examplePairs.value)

    /** The profile for any prompt, with the rule that belongs to it. Empty when nothing was written. */
    fun forPrompt(): String {
        val text = about
        val facts = if (text.isEmpty()) "" else "ABOUT THE OWNER, written by the owner:\n$text\n"
        return facts + "Never invent or guess facts about the owner. If something is not written above or said by \"me\" in the chat, you don't know it: " +
            "how the owner knows someone, whether they still play or use something, where they are, what they did, or what they plan. " +
            "Then don't answer yes or no and don't make up a story. Stay vague or ask back in a natural way, without saying that you don't know the owner.\n"
    }

    fun examplesForPrompt(): String = examples.joinToString("") { e ->
        (if (e.message.isEmpty()) "" else "Message: ${e.message}\n") + "Owner's reply: ${e.reply}\n"
    }

    fun parseExamples(json: String): List<Example> {
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull(list::optJSONObject)
            .map { Example(it.optString("in"), it.optString("out")) }
            .filter { it.reply.isNotBlank() }
            .take(EXAMPLES_MAX)
    }

    fun saveExamples(list: List<Example>): String = JSONArray().apply {
        list.filter { it.reply.isNotBlank() }.take(EXAMPLES_MAX)
            .forEach { put(JSONObject().put("in", it.message.trim()).put("out", it.reply.trim())) }
    }.toString()

    /** Up to 1.7.0 the examples were one text with a reply on each line. Nothing of it is dropped. */
    fun examplesFromText(old: String): List<Example> {
        val lines = old.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val perExample = (lines.size + EXAMPLES_MAX - 1) / EXAMPLES_MAX
        return lines.chunked(perExample).map { Example("", it.joinToString(" / ")) }
    }

    /**
     * The private note about a person, or null. Names count as the same whatever their emoji, capitals
     * or punctuation. Never use this for a group, where other people would read the reply.
     */
    fun noteFor(notesJson: String, name: String): String? {
        val notes = runCatching { JSONObject(notesJson) }.getOrNull() ?: return null
        val key = notes.keys().asSequence().firstOrNull { SentryAutoReplyHelper.isListed(listOf(it), name) } ?: return null
        return notes.optString(key).trim().take(300).ifEmpty { null }
    }
}
