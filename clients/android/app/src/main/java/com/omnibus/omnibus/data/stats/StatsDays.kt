package com.omnibus.omnibus.data.stats

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** How many days the reading activity chart covers, its last day included: 26 weeks. */
const val ACTIVITY_DAYS = 26 * 7

private const val MILLIS_PER_DAY = 86_400_000L

private val WIRE_DAY = Regex("""(\d{4})-(\d{2})-(\d{2})""")

/** A UTC Gregorian calendar, so no device time zone or calendar system can move a day. */
internal fun utcCalendar(): GregorianCalendar = GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US)

/** [day] as a count of days since 1970-01-01, or null when it isn't a real `YYYY-MM-DD` date. */
internal fun epochDayOf(day: String): Long? {
    val (year, month, dayOfMonth) = WIRE_DAY.matchEntire(day)?.destructured ?: return null
    val calendar = utcCalendar().apply {
        clear()
        isLenient = false
        set(year.toInt(), month.toInt() - 1, dayOfMonth.toInt())
    }
    return try {
        calendar.timeInMillis.floorDiv(MILLIS_PER_DAY)
    } catch (ex: IllegalArgumentException) {
        null
    }
}

/** The day it is in [zone] at [nowMillis], as a count of days since 1970-01-01. */
internal fun epochDayAt(nowMillis: Long, zone: TimeZone): Long =
    (nowMillis + zone.getOffset(nowMillis)).floorDiv(MILLIS_PER_DAY)

/** A UTC calendar set to the start of [epochDay]. */
internal fun calendarAt(epochDay: Long): Calendar =
    utcCalendar().apply { timeInMillis = epochDay * MILLIS_PER_DAY }
