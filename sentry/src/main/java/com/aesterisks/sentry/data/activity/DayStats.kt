package com.aesterisks.sentry.data.activity

/** Factual counts for one quota day, taken straight from the event table. */
data class DayStats(
    val aiReplies: Int = 0,
    val aiRepliesByPlatform: Map<String, Int> = emptyMap(),
    val apiRequests: Int = 0,
    val failedAttempts: Int = 0,
    val fallbackReplies: Int = 0,
    val flagged: Int = 0,
    val safetyReplies: Int = 0,
    val safetyBlocked: Int = 0,
    val skipped: Int = 0,
    val sendFailed: Int = 0,
    val voiceCalls: Int = 0,
) {
    val isEmpty: Boolean get() = this == DayStats()

    companion object {
        fun from(rows: List<CountRow>): DayStats {
            fun sum(type: String) = rows.filter { it.type == type }.sumOf { it.count }
            val api = rows.filter { it.type == EventType.API_REQUEST }
            return DayStats(
                aiReplies = sum(EventType.AI_REPLY),
                aiRepliesByPlatform = rows.filter { it.type == EventType.AI_REPLY }
                    .groupBy { it.platform }
                    .mapValues { (_, r) -> r.sumOf { it.count } },
                apiRequests = api.filter { it.outcome != Outcome.NO_CONNECTION }.sumOf { it.count },
                failedAttempts = api
                    .filter { it.outcome == Outcome.FAILED || it.outcome == Outcome.NO_CONNECTION }
                    .sumOf { it.count },
                fallbackReplies = sum(EventType.FALLBACK_REPLY),
                flagged = sum(EventType.FLAGGED),
                safetyReplies = sum(EventType.SAFETY_REPLY),
                safetyBlocked = sum(EventType.SAFETY_BLOCKED),
                skipped = sum(EventType.SKIPPED),
                sendFailed = sum(EventType.SEND_FAILED),
                voiceCalls = sum(EventType.VOICE_CALL),
            )
        }
    }
}
