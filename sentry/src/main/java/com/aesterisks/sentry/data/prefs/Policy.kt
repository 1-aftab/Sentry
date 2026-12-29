package com.aesterisks.sentry.data.prefs

/**
 * Which switch wins for one chat: the person's own, then the app's, then everyone's.
 *
 * Every screen and every gate in the reply engine asks here, so a switch means the same thing
 * wherever it was set. A person or an app only stores what it overrides, so a later change to
 * "everyone" still reaches everyone who never chose.
 */
object Policy {
    /** Where an answer came from. */
    enum class From(val label: String) {
        PERSON("just for this person"),
        APP("just for this app"),
        EVERYONE("everyone"),
    }

    fun from(feature: Feature, person: Person?, app: AppSettings?): From = when {
        person != null && person.switches.containsKey(feature.id) -> From.PERSON
        app != null && app.features.containsKey(feature.id) -> From.APP
        else -> From.EVERYONE
    }

    /** The answer for this chat: is the feature on? */
    fun isOn(feature: Feature, person: Person?, app: AppSettings?): Boolean = when (from(feature, person, app)) {
        From.PERSON -> person!!.switches.getValue(feature.id)
        From.APP -> app!!.features.getValue(feature.id)
        From.EVERYONE -> feature.everyone()
    }

    /** The same question when the app is only known by its package name. */
    fun isOn(feature: Feature, person: Person?, pkg: String?): Boolean =
        isOn(feature, person, pkg?.let { AppRules.of(it) })

    /** What this app alone says. Null means it follows everyone. */
    fun appValue(feature: Feature, pkg: String?): Boolean? = pkg?.let { AppRules.of(it).features[feature.id] }

    /** What this person alone says. Null means they follow the app. */
    fun personValue(feature: Feature, person: Person?): Boolean? = person?.switches?.get(feature.id)

    /** Sets the app's own answer. Null drops the override, so the app follows everyone again. */
    fun setApp(feature: Feature, pkg: String, on: Boolean?) = AppRules.setFeature(pkg, feature.id, on)

    /** The person with this feature set, or set back to following the app when [on] is null. */
    fun setPerson(person: Person, feature: Feature, on: Boolean?): Person = person.copy(
        switches = if (on == null) person.switches - feature.id else person.switches + (feature.id to on),
    )

    /**
     * One line under a switch, saying what it is doing and where it came from — for example
     * "On · everyone" or "Off · just for this app, everyone has it on".
     */
    fun reads(feature: Feature, person: Person?, app: AppSettings?): String {
        val on = if (isOn(feature, person, app)) "On" else "Off"
        return when (from(feature, person, app)) {
            From.EVERYONE -> on
            From.APP -> "$on · just for this app, everyone has it ${if (feature.everyone()) "on" else "off"}"
            From.PERSON -> "$on · just for this person"
        }
    }

    /** How many features this app has taken over, for the row that opens it. */
    fun countForApp(pkg: String): Int = AppRules.of(pkg).features.size

    /** How many features this person has taken over, for the row that opens them. */
    fun countForPerson(person: Person): Int = person.switches.size
}
