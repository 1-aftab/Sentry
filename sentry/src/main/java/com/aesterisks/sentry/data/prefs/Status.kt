package com.aesterisks.sentry.data.prefs

import org.json.JSONArray

/**
 * What the owner is doing right now, so replies can use it as a fact instead of guessing. It ends by
 * itself, and a person can have their own.
 */
object Status {
    const val MAX_TEXT = 200
    const val MAX_PRESETS = 12

    /** "for the rest of today" and so on, for the prompt and the screen. */
    enum class Expiry(val id: String, val label: String, val hours: Int) {
        HOUR("1h", "1 hour", 1),
        HALF_DAY("8h", "8 hours", 8),
        DAY("today", "Today", 24),
        NEVER("never", "No end", 0),
        ;

        companion object {
            fun of(id: String): Expiry = entries.firstOrNull { it.id == id } ?: NEVER
        }
    }

    val DEFAULT_PRESETS: String = savePresets(
        listOf(
            "In class, will reply later",
            "Travelling today",
            "At home, free after 8",
            "Busy with exams this week",
            "Not keeping well, low phone",
        ),
    )

    fun presets(json: String): List<String> = runCatching { JSONArray(json) }
        .getOrNull()
        ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) } }
        ?.map { it.trim().take(MAX_TEXT) }
        ?.distinct()
        ?.take(MAX_PRESETS)
        .orEmpty()

    fun savePresets(list: List<String>): String = JSONArray().apply {
        list.map { it.trim().take(MAX_TEXT) }.filter { it.isNotEmpty() }.distinct().take(MAX_PRESETS).forEach(::put)
    }.toString()

    /** When a status picked at [now] ends. 0 = no end. */
    fun until(expiry: Expiry, now: Long): Long =
        if (expiry.hours == 0) 0L else now + expiry.hours * 3_600_000L

    /** The status that may be used now, or "" when it is off, empty or over. */
    fun active(text: String, until: Long, now: Long): String =
        text.trim().take(MAX_TEXT).takeIf { it.isNotEmpty() && (until == 0L || until > now) }.orEmpty()

    /** "Until 9:40 pm", "No end" or "" when it is over. */
    fun label(until: Long, now: Long): String = when {
        until <= 0L -> "No end"
        until <= now -> "Over"
        else -> "Until " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(until))
    }

    /** The owner's own status, or the person's when they have one. */
    fun forChat(
        person: Person?,
        text: String = SentryPreferences.statusText.value,
        until: Long = SentryPreferences.statusUntil.value,
        now: Long = System.currentTimeMillis(),
        on: Boolean = SentryPreferences.statusEnabled.value,
    ): String {
        if (!on) return ""
        if (person != null && person.status.isNotBlank()) return active(person.status, person.statusUntil, now)
        return active(text, until, now)
    }

    fun untilForChat(person: Person?, until: Long = SentryPreferences.statusUntil.value): Long =
        if (person != null && person.status.isNotBlank()) person.statusUntil else until
}
