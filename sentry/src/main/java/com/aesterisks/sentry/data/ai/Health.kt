package com.aesterisks.sentry.data.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Remembers who can't answer right now, so a reply doesn't lose time on them. A provider rests until its
 * limit ends, or for a growing while when it fails again and again.
 */
class Health(private val now: () -> Long = System::currentTimeMillis) {
    /** @param limit true for a quota or rate limit, where asking earlier is pointless. */
    data class Rest(val until: Long, val reason: String, val limit: Boolean)

    private data class State(val failures: Int = 0, val rest: Rest? = null)

    private val states = MutableStateFlow<Map<String, State>>(emptyMap())
    private val _changes = MutableStateFlow(0)
    /** Counts up with every change, for the screens that show it. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Why [key] is skipped now, or null when it can be asked. */
    fun rest(key: String): Rest? = states.value[key]?.rest?.takeIf { it.until > now() }

    fun limited(key: String, until: Long, reason: String) = set(key) { State(it.failures, Rest(until, reason, limit = true)) }

    /** For problems that only the owner can solve, such as a rejected key. */
    fun broken(key: String, reason: String) = set(key) { State(it.failures, Rest(now() + BROKEN_MS, reason, limit = false)) }

    fun failed(key: String, reason: String) = set(key) {
        val failures = it.failures + 1
        val pause = if (failures < TOLERATED) null else Rest(now() + pauseAfter(failures), reason, limit = false)
        State(failures, pause ?: it.rest)
    }

    fun ok(key: String) {
        if (key in states.value) set(key) { null }
    }

    private fun set(key: String, change: (State) -> State?) {
        states.update { all -> change(all[key] ?: State())?.let { all + (key to it) } ?: (all - key) }
        _changes.update { it + 1 }
    }

    companion object {
        /** For the whole app. */
        val shared = Health()

        private const val TOLERATED = 3
        private const val BROKEN_MS = 10 * 60_000L

        /** 1, 2, 4, 8 and at most 15 minutes. */
        internal fun pauseAfter(failures: Int): Long =
            minOf(60_000L shl (failures - TOLERATED).coerceIn(0, 10), 15 * 60_000L)
    }
}
