package com.aesterisks.sentry.data.prefs

import com.aesterisks.sentry.data.automation.ChatApp
import com.aesterisks.sentry.data.automation.ChatApps
import org.json.JSONObject

/** The owner's settings for one app. */
data class AppSettings(
    val on: Boolean = false,
    /** off | directed | always */
    val groups: String = "directed",
    /** Gap between replies to one person. 0 = off. */
    val cooldownSecs: Int = 0,
    /** Empty = the style chosen under Me. */
    val tone: String = "",
    /** The owner's @ in this app. Several can be separated by commas. */
    val handle: String = "",
    /**
     * The features this app answers differently from everyone else, by [Feature.id]. A feature that
     * is not here follows the setting for everyone.
     */
    val features: Map<String, Boolean> = emptyMap(),
)

/** Reads and saves [AppSettings], kept as JSON by package name in one preference. */
object AppRules {
    const val DEFAULT = """{"com.whatsapp":{"on":true},"com.whatsapp.w4b":{"on":true}}"""

    fun parse(raw: String): Map<String, AppSettings> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val standard = AppSettings()
        return root.keys().asSequence().mapNotNull { pkg ->
            val o = root.optJSONObject(pkg) ?: return@mapNotNull null
            pkg to AppSettings(
                on = o.optBoolean("on", standard.on),
                groups = o.optString("groups", standard.groups),
                cooldownSecs = o.optInt("cooldown", standard.cooldownSecs),
                tone = o.optString("tone", standard.tone),
                handle = o.optString("handle", standard.handle),
                features = keyedBools(o.optJSONObject("features")),
            )
        }.toMap()
    }

    fun save(settings: Map<String, AppSettings>): String = JSONObject().apply {
        settings.forEach { (pkg, s) ->
            val o = JSONObject().put("on", s.on).put("groups", s.groups).put("cooldown", s.cooldownSecs)
                .put("tone", s.tone).put("handle", s.handle)
            // Only what this app took over; an app that follows everyone writes nothing extra.
            if (s.features.isNotEmpty()) {
                o.put("features", JSONObject().apply { s.features.forEach { (id, on) -> put(id, on) } })
            }
            put(pkg, o)
        }
    }.toString()

    /** Reads one of the small maps stored beside an app, ignoring anything of a newer version. */
    private fun keyedBools(o: JSONObject?): Map<String, Boolean> {
        if (o == null) return emptyMap()
        val out = mutableMapOf<String, Boolean>()
        o.keys().asSequence().forEach { k -> if (o.has(k)) out[k] = o.optBoolean(k) }
        return out
    }

    fun of(pkg: String, raw: String = SentryPreferences.appSettings.value): AppSettings = parse(raw)[pkg] ?: AppSettings()

    /** Gives one feature an answer for one app, or takes it back when [on] is null. */
    fun setFeature(pkg: String, id: String, on: Boolean?) {
        val now = parse(SentryPreferences.appSettings.value)
        val app = now[pkg] ?: AppSettings()
        val next = if (on == null) app.features - id else app.features + (id to on)
        if (next == app.features) return
        set(pkg, app.copy(features = next))
    }

    fun set(pkg: String, settings: AppSettings) {
        SentryPreferences.appSettings.set(save(parse(SentryPreferences.appSettings.value) + (pkg to settings)))
    }

    fun switchedOn(raw: String): List<ChatApp> = parse(raw).let { all -> ChatApps.all.filter { all[it.pkg]?.on == true } }

    /**
     * Up to 1.7.0 one group mode and one cooldown applied to all apps. Null means the owner never changed
     * that setting, so it stays as it is in [raw].
     */
    fun fromOldSettings(raw: String, apps: String?, groups: String?, cooldownSecs: Int?): String {
        val now = parse(raw)
        val on = apps?.split(',')?.map { it.trim() }
        return save(
            now + ChatApps.all.associate { app ->
                val s = now[app.pkg] ?: AppSettings()
                app.pkg to s.copy(
                    on = on?.contains(app.pkg) ?: s.on,
                    groups = groups ?: s.groups,
                    cooldownSecs = cooldownSecs ?: s.cooldownSecs,
                )
            },
        )
    }
}
