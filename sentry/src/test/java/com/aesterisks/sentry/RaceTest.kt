package com.aesterisks.sentry

import com.aesterisks.sentry.data.ai.Health
import com.aesterisks.sentry.data.ai.Race
import com.aesterisks.sentry.data.ai.Trace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs on simulated time, so the seconds here are exact. */
@OptIn(ExperimentalCoroutinesApi::class)
class RaceTest {
    private val log = mutableListOf<String>()

    /** A provider that answers [end] after [takes] milliseconds. */
    private fun TestScope.provider(name: String, takes: Long, end: Race.End<String> = Race.Won(name)): suspend () -> Race.End<String> = {
        log += "$name asked at $currentTime"
        try {
            delay(takes)
            log += "$name done"
            end
        } catch (e: CancellationException) {
            log += "$name stopped"
            throw e
        }
    }

    private suspend fun race(vararg runners: suspend () -> Race.End<String>) = Race.first(runners.toList(), 3_000, 10_000)

    @Test fun `a quick Gemini answer asks nobody else`() = runTest {
        assertEquals("gemini", race(provider("gemini", 2_900), provider("groq", 100)))
        assertEquals(listOf("gemini asked at 0", "gemini done"), log)
    }

    @Test fun `after three seconds the first backup is asked too, and the first answer wins`() = runTest {
        assertEquals("groq", race(provider("gemini", 6_000), provider("groq", 800), provider("router", 1)))
        assertEquals(3_800L, currentTime)
        advanceUntilIdle()
        assertEquals(listOf("gemini asked at 0", "groq asked at 3000", "groq done", "gemini stopped"), log)
    }

    @Test fun `a slow Gemini can still win`() = runTest {
        assertEquals("gemini", race(provider("gemini", 3_500), provider("groq", 2_000)))
        assertEquals(3_500L, currentTime)
        assertTrue("groq stopped" in log)
    }

    @Test fun `two answers at the same moment give one result`() = runTest {
        assertNotNull(race(provider("gemini", 4_000), provider("groq", 1_000)))
        advanceUntilIdle()
        assertEquals(4_000L, currentTime)
    }

    /** What the reply queue does with a result: send it once. */
    @Test fun `answers that come in at any time never cause a second reply`() = runTest {
        for (gemini in 2_500L..4_500L step 100) for (groq in listOf(1L, 500L, 1_000L, 1_500L)) {
            val sent = mutableListOf<String>()
            race(provider("gemini", gemini), provider("groq", groq), provider("router", 1))?.let { sent += it }
            advanceUntilIdle()
            assertEquals("gemini $gemini, groq $groq", 1, sent.size)
        }
    }

    @Test fun `a provider that can't be stopped has no effect any more`() = runTest {
        val stubborn: suspend () -> Race.End<String> = { withContext(NonCancellable) { delay(3_600); Race.Won("late") } }
        assertEquals("groq", race(stubborn, provider("groq", 100)))
    }

    @Test fun `a new message stops every request`() = runTest {
        val sent = mutableListOf<String>()
        val job = launch { race(provider("gemini", 6_000), provider("groq", 5_000))?.let { sent += it } }
        delay(3_500)
        job.cancel()
        joinAll(job)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), sent)
        assertTrue("gemini stopped" in log && "groq stopped" in log)
    }

    @Test fun `a failure asks the next one at once`() = runTest {
        assertEquals("router", race(provider("gemini", 200, Race.Lost), provider("groq", 300, Race.Lost), provider("router", 400)))
        assertEquals(900L, currentTime)
    }

    @Test fun `when the backup fails while Gemini works, the next one helps and Gemini may still win`() = runTest {
        assertEquals("gemini", race(provider("gemini", 5_000), provider("groq", 500, Race.Lost), provider("router", 3_000)))
        assertTrue("router asked at 3500" in log)
    }

    @Test fun `a crash counts as a failure`() = runTest {
        assertEquals("groq", race({ error("broken") }, provider("groq", 100)))
    }

    @Test fun `it ends after ten seconds`() = runTest {
        assertNull(race(provider("gemini", 60_000), provider("groq", 60_000)))
        assertEquals(10_000L, currentTime)
        assertNull(Race.first(emptyList<suspend () -> Race.End<String>>(), 1, 1))
    }

    @Test fun `an unsafe reply asks nobody new, but one already asked can win`() = runTest {
        assertEquals("unsafe", race(provider("gemini", 500, Race.Refused("unsafe")), provider("groq", 100)))
        assertEquals(listOf("gemini asked at 0", "gemini done"), log)
        assertEquals("groq", race(provider("gemini", 3_200, Race.Refused("unsafe")), provider("groq", 1_000), provider("router", 1)))
        assertEquals("unsafe", race(provider("gemini", 3_200, Race.Refused("unsafe")), provider("groq", 90_000)))
    }

    @Test fun `chats don't wait for each other`() = runTest {
        val slow = async { race(provider("a", 2_000)) }
        val fast = async { race(provider("b", 100)) }
        assertEquals("b", fast.await())
        assertEquals(100L, currentTime)
        assertEquals("a", slow.await())
    }

    // ---------------------------------------------------------------- skipping

    @Test fun `a used up provider is skipped until its limit ends`() {
        var now = 0L
        val health = Health { now }
        health.limited("groq", 60_000, "limit reached")
        assertEquals("limit reached", health.rest("groq")?.reason)
        assertNull(health.rest("router"))
        now = 60_000
        assertNull(health.rest("groq"))
    }

    @Test fun `a provider that keeps failing rests for longer and longer`() {
        var now = 0L
        val health = Health { now }
        repeat(2) { health.failed("groq", "error 500") }
        assertNull(health.rest("groq"))
        health.failed("groq", "error 500")
        assertEquals(60_000L, health.rest("groq")?.until)
        now = 60_000
        health.failed("groq", "error 500")
        assertEquals(now + 120_000L, health.rest("groq")?.until)
        assertEquals(15 * 60_000L, Health.pauseAfter(50))
        health.ok("groq")
        assertNull(health.rest("groq"))
        health.failed("groq", "error 500")
        assertNull(health.rest("groq"))
    }

    // ---------------------------------------------------------------- times

    @Test fun `the live feed shows who was asked and how long it took`() {
        var now = 0L
        val trace = Trace { now }
        val gemini = trace.start("Gemini")
        now = 3_000
        val groq = trace.start("Groq")
        now = 3_840
        groq.end()
        gemini.end("stopped")
        gemini.end("again")
        trace.skipped("OpenRouter", "limit reached")
        assertEquals("Gemini 3.8 s, stopped → Groq 0.8 s → OpenRouter skipped, limit reached", trace.toString())
        assertEquals("Gemini: stopped, OpenRouter: limit reached", trace.problems())
    }
}
