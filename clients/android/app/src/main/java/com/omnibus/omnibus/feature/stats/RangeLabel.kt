package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.calendarAt

private const val DAYS_PER_WEEK = 7

/** 1970-01-01 was a Thursday, three days after a Monday. */
private const val EPOCH_DAYS_AFTER_MONDAY = 3

/**
 * The label naming [range] in the time range recap, counted to [today], a count of days since 1970-01-01. A week starts
 * on Monday, as on the server.
 */
fun rangeLabel(range: StatsRange, today: Long): String = when (range) {
    StatsRange.Week -> {
        val monday = today - Math.floorMod(today + EPOCH_DAYS_AFTER_MONDAY, DAYS_PER_WEEK)
        "Week of ${formatDay(monday)} · to date"
    }
    StatsRange.Month -> "${dayFormat("MMMM yyyy").format(calendarAt(today).time)} · month to date"
    StatsRange.Year -> "${dayFormat("yyyy").format(calendarAt(today).time)} · year to date"
    StatsRange.Lifetime -> "Everything you have tracked"
}
