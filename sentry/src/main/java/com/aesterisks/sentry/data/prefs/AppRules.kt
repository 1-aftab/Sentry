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
            )
        }.toMap()
    }

    fun save(settings: Map<String, AppSettings>): String = JSONObject().apply {
        settings.forEach { (pkg, s) ->
            put(
                pkg,
                JSONObject().put("on", s.on).put("groups", s.groups).put("cooldown", s.cooldownSecs)
                    .put("tone", s.tone).put("handle", s.handle),
            )
        }
    }.toString()

    fun of(pkg: String, raw: String = SentryPreferences.appSettings.value): AppSettings = parse(raw)[pkg] ?: AppSettings()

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
