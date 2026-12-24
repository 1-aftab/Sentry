package com.aesterisks.sentry.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks several providers and returns exactly one answer. The others are stopped before it returns, so
 * nothing that arrives later can cause a second reply.
 */
object Race {
    sealed interface End<out T>
    class Won<T>(val value: T) : End<T>
    /** Readable, but must not be sent. Nobody else is asked because of it, but one already asked can still win. */
    class Refused<T>(val value: T) : End<T>
    data object Lost : End<Nothing>

    /**
     * @param runners in the order they are asked. The next one starts when the last one failed, or when
     *   it hasn't answered after [nextAfterMs]; the slow one keeps running.
     * @return null when nobody answered within [budgetMs].
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun <T : Any> first(runners: List<suspend () -> End<T>>, nextAfterMs: Long, budgetMs: Long): T? {
        if (runners.isEmpty()) return null
        var refused: T? = null
        return withTimeoutOrNull(budgetMs) {
            coroutineScope {
                val ends = Channel<Pair<Int, End<T>>>(Channel.UNLIMITED)
                val waiting = ArrayDeque(runners)
                var started = 0
                var running = 0
                fun startNext() {
                    val runner = waiting.removeFirst()
                    val number = ++started
                    running++
                    launch {
                        val end = try {
                            runner()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Lost
                        }
                        ends.send(number to end)
                    }
                }
                var winner: T? = null
                startNext()
                while (winner == null && running > 0) {
                    val end = select<Pair<Int, End<T>>?> {
                        ends.onReceive { it }
                        if (waiting.isNotEmpty() && refused == null) onTimeout(nextAfterMs) { null }
                    }
                    if (end == null) {
                        startNext()
                        continue
                    }
                    running--
                    when (val result = end.second) {
                        is Won -> winner = result.value
                        is Refused -> refused = refused ?: result.value
                        // While a later one is still working, an earlier failure changes nothing.
                        Lost -> if (refused == null && waiting.isNotEmpty() && end.first == started) startNext()
                    }
                }
                coroutineContext.cancelChildren()
                winner
            }
        } ?: refused
    }
}
