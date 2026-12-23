package com.aesterisks.sentry.data.activity

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Gemini's daily quota resets at midnight Pacific Time. Everything called a "day" in Stats
 * and the daily report is one of these quota days, named by its Pacific date (yyyy-MM-dd).
 *
 * The local reset time moves with US daylight saving, so it is always calculated.
 */
object QuotaClock {
    private val PACIFIC: TimeZone get() = TimeZone.getTimeZone("America/Los_Angeles")

    private fun midnight(atMs: Long): GregorianCalendar =
        GregorianCalendar(PACIFIC, Locale.US).apply {
            timeInMillis = atMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    fun dayStart(nowMs: Long): Long = midnight(nowMs).timeInMillis

    /** The next reset. Adds a calendar day, so 23 and 25 hour days come out right. */
    fun nextReset(nowMs: Long): Long =
        midnight(nowMs).apply { add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis

    fun dayKey(atMs: Long): String = format(midnight(atMs))

    /** The last quota day that has fully finished. */
    fun lastCompletedDay(nowMs: Long): String =
        format(midnight(nowMs).apply { add(Calendar.DAY_OF_MONTH, -1) })

    /** Start and end of a quota day, or null when [dayKey] is not a valid date. */
    fun range(dayKey: String): LongRange? {
        val parts = dayKey.split('-').mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return null
        val start = GregorianCalendar(PACIFIC, Locale.US).apply {
            clear()
            set(parts[0], parts[1] - 1, parts[2])
        }.timeInMillis
        return start until nextReset(start)
    }

    private fun format(c: Calendar): String = String.format(
        Locale.US, "%04d-%02d-%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
    )
}
