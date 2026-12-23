package com.aesterisks.sentry.data.gemini

import org.json.JSONObject

/** What a Gemini HTTP 429 body says about the limit that was hit. */
data class QuotaError(
    /** A per-day limit was reached, so retrying before the reset cannot work. */
    val daily: Boolean = false,
    /** The daily request limit, only when Google stated it. */
    val dailyRequestLimit: Int? = null,
    val retryDelayMs: Long? = null,
) {
    companion object {
        fun parse(body: String): QuotaError {
            val details = runCatching { JSONObject(body).getJSONObject("error").optJSONArray("details") }
                .getOrNull() ?: return QuotaError()
            var daily = false
            var limit: Int? = null
            var delay: Long? = null
            for (i in 0 until details.length()) {
                val d = details.optJSONObject(i) ?: continue
                val violations = d.optJSONArray("violations")
                if (violations != null) {
                    for (j in 0 until violations.length()) {
                        val v = violations.optJSONObject(j) ?: continue
                        val id = v.optString("quotaId")
                        if (!id.contains("PerDay", ignoreCase = true)) continue
                        daily = true
                        if (id.contains("Request", ignoreCase = true)) {
                            v.optString("quotaValue").toIntOrNull()?.let { limit = it }
                        }
                    }
                }
                Regex("""^(\d+(?:\.\d+)?)s$""").find(d.optString("retryDelay"))
                    ?.let { delay = (it.groupValues[1].toDouble() * 1000).toLong() }
            }
            return QuotaError(daily, limit, delay)
        }
    }
}
