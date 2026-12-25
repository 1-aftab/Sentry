package com.aesterisks.sentry.data.prefs

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.PersonProfileRow
import com.aesterisks.sentry.data.activity.SecretBox
import com.aesterisks.sentry.data.automation.SentryAutoReplyHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * What Sentry knows about one person: their note, nickname, tone, language, their own status and which
 * features apply to them. Names are linked by the owner only, never automatically.
 */
data class Person(
    val key: String,
    val name: String,
    val nickname: String = "",
    val note: String = "",
    /** Empty = the style of this app. */
    val tone: String = "",
    /** Empty = the general language setting. */
    val language: String = "",
    /** Other names this person uses, linked by the owner. */
    val aliases: List<String> = emptyList(),
    /** Only the features that differ from the app-wide setting. */
    val switches: Map<String, Boolean> = emptyMap(),
    val status: String = "",
    val statusUntil: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /** The app-wide setting, unless this person has their own. */
    fun on(feature: String, global: Boolean): Boolean = switches[feature] ?: global

    /** Every name that belongs to this person. */
    fun names(): List<String> = (listOf(name, key) + aliases).filter { it.isNotBlank() }.distinct()

    fun toJson(): String = JSONObject()
        .put("nickname", nickname)
        .put("note", note)
        .put("tone", tone)
        .put("language", language)
        .put("aliases", JSONArray(aliases))
        .apply { if (switches.isNotEmpty()) put("switches", JSONObject(switches as Map<*, *>)) }
        .put("status", status)
        .put("statusUntil", statusUntil)
        .toString()

    companion object {
        fun fromJson(key: String, name: String, json: String, updatedAt: Long = 0L): Person {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return Person(key, name)
            val aliases = o.optJSONArray("aliases")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) } }.orEmpty()
            val switches = o.optJSONObject("switches")?.let { s ->
                s.keys().asSequence().associateWith { s.optBoolean(it) }
            }.orEmpty()
            return Person(
                key = key,
                name = name,
                nickname = o.optString("nickname"),
                note = o.optString("note").take(People.NOTE_MAX),
                tone = o.optString("tone"),
                language = o.optString("language"),
                aliases = aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(People.ALIASES_MAX),
                switches = switches,
                status = o.optString("status").take(Status.MAX_TEXT),
                statusUntil = o.optLong("statusUntil"),
                updatedAt = updatedAt,
            )
        }
    }
}

/** Reads and saves [Person]s. Their notes are encrypted with the same key as the records. */
object People {
    const val NOTE_MAX = 300
    const val ALIASES_MAX = 10

    const val AI = "ai"
    const val INTRO = "intro"
    const val ASK_ME = "ask"
    const val STOP = "stop"
    const val FALLBACK = "fallback"
    const val CORRECTIONS = "corrections"

    /** The switches a person can have, with their wording. */
    val FEATURES = listOf(
        AI to "AI replies",
        INTRO to "Intro messages",
        ASK_ME to "Asks you for facts",
        STOP to "Knows when to stop",
        FALLBACK to "Fallback replies",
    )

    /** Tone choices that only apply to this person. "" follows the app. */
    val TONES = listOf("" to "Same as app", "casual" to "Casual", "friendly" to "Friendly", "formal" to "Formal", "professional" to "Professional", "reserved" to "Reserved")

    /** "" follows the setting under Me. */
    val LANGUAGES = listOf("" to "Same as app", "English" to "English", "Hinglish" to "Hinglish", "Hindi" to "Hindi")

    fun normalize(name: String?): String = SentryAutoReplyHelper.normalizeSenderKey(name)

    /** The person this name belongs to, if the owner linked it. */
    fun find(people: List<Person>, name: String): Person? {
        val wanted = normalize(name)
        if (wanted.isEmpty()) return null
        return people.firstOrNull { person -> person.names().any { normalize(it) == wanted } }
    }

    /** Adds a name to a person, keeping the first name as the main one. */
    fun withAlias(person: Person, alias: String): Person {
        val clean = alias.trim().take(60)
        if (clean.isEmpty()) return person
        val known = (listOf(person.name) + person.aliases).map(::normalize)
        if (normalize(clean) in known) return person
        return person.copy(aliases = (person.aliases + clean).take(ALIASES_MAX))
    }

    /**
     * Turns the old private notes (one JSON object of name → note) into profiles. Nothing is
     * overwritten: a person who already has a note keeps it.
     */
    fun mergeNotes(existing: List<Person>, notesJson: String): List<Person> {
        val notes = runCatching { JSONObject(notesJson) }.getOrNull() ?: return existing
        val out = existing.toMutableList()
        notes.keys().forEach { name ->
            val note = notes.optString(name).trim().take(NOTE_MAX)
            if (note.isEmpty()) return@forEach
            val known = find(out, name)
            if (known != null) {
                if (known.note.isBlank()) out[out.indexOf(known)] = known.copy(note = note)
            } else {
                out += Person(key = name.trim(), name = name.trim(), note = note)
            }
        }
        return out.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    suspend fun all(): List<Person> = ActivityLog.dao.people().map(::load)

    /** The profile of this chat's person, or null when nobody saved one. */
    suspend fun of(name: String): Person? = find(all(), name)

    suspend fun save(person: Person) {
        val key = person.key.trim().ifEmpty { person.name.trim() }
        if (key.isEmpty()) return
        val name = person.name.trim().ifEmpty { key }
        val blob = SecretBox.encrypt(person.copy(key = key, name = name).toJson())
        ActivityLog.dao.putPerson(PersonProfileRow(key, name, blob, System.currentTimeMillis()))
    }

    suspend fun delete(key: String) = ActivityLog.dao.deletePerson(key)

    /** Copies the notes of older versions in, once, without touching profiles that exist. */
    suspend fun importOldNotes(): Int {
        val json = SentryPreferences.contactNotes.value
        if ((runCatching { JSONObject(json) }.getOrNull()?.length() ?: 0) == 0) return 0
        val before = all()
        val after = mergeNotes(before, json)
        val added = after.filter { person -> before.none { it.key == person.key } }
        added.forEach { save(it) }
        return added.size
    }

    private fun load(row: PersonProfileRow): Person {
        val json = SecretBox.decrypt(row.profile).orEmpty()
        return Person.fromJson(row.personKey, row.name, json, row.updatedAt)
    }
}
