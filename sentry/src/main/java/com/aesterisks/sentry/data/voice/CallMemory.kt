package com.aesterisks.sentry.data.voice

/**
 * What was said in the current call. A call uses a new connection after a network problem and every
 * nine minutes, and each new connection starts knowing nothing, so it is told what came before.
 * Kept in memory only, and emptied when the next call starts.
 */
class CallMemory {
    private class Turn(val fromCaller: Boolean, val text: StringBuilder)

    private val turns = ArrayDeque<Turn>()

    @Synchronized
    fun clear() = turns.clear()

    /** Speech arrives in small pieces. Pieces from the same speaker belong to one turn. */
    @Synchronized
    fun add(fromCaller: Boolean, piece: String) {
        if (piece.isBlank()) return
        val last = turns.lastOrNull()
        if (last?.fromCaller == fromCaller) last.text.append(piece) else turns.add(Turn(fromCaller, StringBuilder(piece.trimStart())))
        while (turns.size > 1 && turns.sumOf { it.text.length } > MAX_CHARS) turns.removeFirst()
    }

    /** For the setup of the next connection, or null when nothing was said yet. */
    @Synchronized
    fun context(): String? {
        if (turns.isEmpty()) return null
        return "The connection was renewed in the middle of this call. This was said so far. Continue naturally, " +
            "don't greet the caller again and don't mention the connection.\n" +
            turns.joinToString("\n") { (if (it.fromCaller) "Caller: " else "You: ") + clean(it.text).takeLast(MAX_CHARS) }
    }

    /** For the screen. */
    @Synchronized
    fun transcript(): String =
        turns.joinToString("\n") { (if (it.fromCaller) "YOU: " else "") + clean(it.text) }.takeLast(1_200)

    private fun clean(text: CharSequence) = text.replace(Regex("\\s+"), " ").trim()

    private companion object {
        const val MAX_CHARS = 4_000
    }
}
