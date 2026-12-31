package com.aesterisks.sentry.data.prefs

import kotlinx.coroutines.flow.StateFlow

/**
 * Every thing Sentry does that can be switched off.
 *
 * One switch, three scopes: for everyone (the preference below), for one app, and for one person.
 * [Policy] answers which of the three wins. The [id] is the key written for an app and for a person,
 * so an id must never change once it has shipped — the wording around it can.
 */
enum class Feature(val id: String, val label: String, val note: String) {
    AI(People.AI, "AI replies", "The written reply, in your voice"),
    FALLBACK(People.FALLBACK, "Fallback replies", "Your own lines when AI cannot answer"),
    INTRO(People.INTRO, "Intro messages", "The greeting when someone writes first"),
    STOP(People.STOP, "Know when to stop", "\"ok\" and a thumbs up need no answer"),
    ASK(People.ASK_ME, "Ask me", "Ask you instead of guessing"),
    CORRECTIONS(People.CORRECTIONS, "Corrections", "Use what you would have said instead"),
    PLAN("plan", "Plan filter", "Never promise a meeting, a time or money"),
    SUMMARY("summary", "Chat summaries", "Give AI a short recap of the chat"),
    STATUS("status", "Status", "Tell AI what you are up to"),
    SCHEDULE("schedule", "Quiet hours", "Send nothing in your quiet hours"),
    ;

    /** What everyone gets, until an app or a person says otherwise. */
    fun everyone(): Boolean = when (this) {
        AI -> SentryPreferences.aiDraft.value
        FALLBACK -> SentryPreferences.fallbackEnabled.value
        INTRO -> SentryPreferences.introEnabled.value
        STOP -> SentryPreferences.stopWordsEnabled.value
        ASK -> SentryPreferences.askMeEnabled.value
        CORRECTIONS -> SentryPreferences.correctionsEnabled.value
        PLAN -> SentryPreferences.planFilter.value
        SUMMARY -> SentryPreferences.summaryEnabled.value
        STATUS -> SentryPreferences.statusEnabled.value
        SCHEDULE -> SentryPreferences.scheduleEnabled.value
    }

    fun setEveryone(on: Boolean) = when (this) {
        AI -> SentryPreferences.aiDraft.set(on)
        FALLBACK -> SentryPreferences.fallbackEnabled.set(on)
        INTRO -> SentryPreferences.introEnabled.set(on)
        STOP -> SentryPreferences.stopWordsEnabled.set(on)
        ASK -> SentryPreferences.askMeEnabled.set(on)
        CORRECTIONS -> SentryPreferences.correctionsEnabled.set(on)
        PLAN -> SentryPreferences.planFilter.set(on)
        SUMMARY -> SentryPreferences.summaryEnabled.set(on)
        STATUS -> SentryPreferences.statusEnabled.set(on)
        SCHEDULE -> SentryPreferences.scheduleEnabled.set(on)
    }

    /** The switch as Compose can follow it, so a row redraws the moment it changes. */
    fun prefState(): StateFlow<Boolean> = when (this) {
        AI -> SentryPreferences.aiDraft.state
        FALLBACK -> SentryPreferences.fallbackEnabled.state
        INTRO -> SentryPreferences.introEnabled.state
        STOP -> SentryPreferences.stopWordsEnabled.state
        ASK -> SentryPreferences.askMeEnabled.state
        CORRECTIONS -> SentryPreferences.correctionsEnabled.state
        PLAN -> SentryPreferences.planFilter.state
        SUMMARY -> SentryPreferences.summaryEnabled.state
        STATUS -> SentryPreferences.statusEnabled.state
        SCHEDULE -> SentryPreferences.scheduleEnabled.state
    }

    companion object {
        /** The feature with this stored id, or null for an id from a newer version. */
        fun of(id: String?): Feature? = entries.firstOrNull { it.id == id }

        /** The ids in the order they are shown, used by the tests to prove they never change. */
        fun ids(): List<String> = entries.map { it.id }
    }
}
