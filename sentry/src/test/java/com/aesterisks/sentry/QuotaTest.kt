package com.aesterisks.sentry

import com.aesterisks.sentry.data.activity.CountRow
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.activity.DayStats
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.gemini.QuotaError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class QuotaTest {
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test fun `reset is midnight Pacific in winter and summer`() {
        // 1:30 PM in India in winter, 12:30 PM in summer.
        assertEquals(at("2026-12-23T08:00:00Z"), QuotaClock.nextReset(at("2026-12-22T09:00:00Z")))
        assertEquals(at("2026-07-02T07:00:00Z"), QuotaClock.nextReset(at("2026-07-01T09:00:00Z")))
    }

    @Test fun `a new day starts exactly at the reset`() {
        assertEquals("2026-12-21", QuotaClock.dayKey(at("2026-12-22T07:59:59Z")))
        assertEquals("2026-12-22", QuotaClock.dayKey(at("2026-12-22T08:00:00Z")))
        assertEquals("2026-12-21", QuotaClock.lastCompletedDay(at("2026-12-22T08:00:00Z")))
    }

    @Test fun `days with a clock change have 23 and 25 hours`() {
        fun hours(day: String) = QuotaClock.range(day)!!.let { (it.last + 1 - it.first) / 3_600_000 }
        assertEquals(23, hours("2026-03-08"))
        assertEquals(25, hours("2026-11-01"))
        assertEquals(24, hours("2026-12-22"))
        assertNull(QuotaClock.range("nonsense"))
    }

    @Test fun `report slots follow the local clock`() {
        val india = TimeZone.getTimeZone("Asia/Kolkata")
        val now = at("2026-12-22T14:00:00Z") // 7:30 PM in India
        assertEquals(at("2026-12-22T15:30:00Z"), DailyReport.nextSlot(now, 21 * 60, india))
        assertEquals(at("2026-12-21T15:30:00Z"), DailyReport.lastSlot(now, 21 * 60, india))
        val exact = at("2026-12-22T15:30:00Z")
        assertEquals(exact, DailyReport.lastSlot(exact, 21 * 60, india))
        assertEquals(at("2026-12-23T15:30:00Z"), DailyReport.nextSlot(exact, 21 * 60, india))
    }

    @Test fun `reads a daily limit from a 429`() {
        val e = QuotaError.parse(
            """{"error":{"code":429,"details":[
              {"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[
                {"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier","quotaValue":"20"}]},
              {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"12.5s"}]}}""",
        )
        assertTrue(e.daily)
        assertEquals(20, e.dailyRequestLimit)
        assertEquals(12_500L, e.retryDelayMs)
    }

    @Test fun `does not guess a daily limit`() {
        val minute = QuotaError.parse(
            """{"error":{"details":[{"violations":[
              {"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier","quotaValue":"5"}]}]}}""",
        )
        assertFalse(minute.daily)
        assertNull(minute.dailyRequestLimit)
        val tokens = QuotaError.parse(
            """{"error":{"details":[{"violations":[
              {"quotaId":"GenerateContentInputTokensPerModelPerDay-FreeTier","quotaValue":"250000"}]}]}}""",
        )
        assertTrue(tokens.daily)
        assertNull(tokens.dailyRequestLimit)
        assertEquals(QuotaError(), QuotaError.parse("not json"))
    }

    @Test fun `requests, replies and failures are counted separately`() {
        fun row(type: String, count: Int, outcome: String = "", platform: String = "WhatsApp") =
            CountRow("2026-12-22", type, outcome, platform, count)
        val s = DayStats.from(
            listOf(
                row(EventType.AI_REPLY, 3), row(EventType.AI_REPLY, 2, platform = "Chat"),
                row(EventType.API_REQUEST, 5, Outcome.OK), row(EventType.API_REQUEST, 4, Outcome.FAILED),
                row(EventType.API_REQUEST, 1, Outcome.CANCELLED), row(EventType.API_REQUEST, 2, Outcome.NO_CONNECTION),
                row(EventType.AUTO_SENT, 3),
            ),
        )
        assertEquals(5, s.aiReplies)
        assertEquals(mapOf("WhatsApp" to 3, "Chat" to 2), s.aiRepliesByPlatform)
        assertEquals(10, s.apiRequests)
        assertEquals(6, s.failedAttempts)
        assertEquals("No activity recorded.", DailyReport.summary(DayStats()))
        assertEquals("1 AI reply · 2 API requests · 1 left for you · 3 not answered", DailyReport.summary(DayStats(aiReplies = 1, apiRequests = 2, safetyBlocked = 1, sendFailed = 3)))
    }
}
