package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.stats.StatsRange

/**
 * The figure the Stats widget shows as its headline. [key] is the value stored in the widget's `figure` option, and
 * [range] the one call that figure needs: the streak, the year's books, today's minutes and the week's days don't depend
 * on the range, so only hours this month asks for more than the week.
 */
enum class StatsFigure(val key: String, val range: StatsRange) {
    Streak("streak", StatsRange.Week),
    BooksThisYear("books_this_year", StatsRange.Week),
    MinutesToday("minutes_today", StatsRange.Week),
    HoursThisMonth("hours_this_month", StatsRange.Month),
    SessionsThisWeek("sessions_this_week", StatsRange.Week),
    ;

    companion object {

        /** The figure stored as [raw], or minutes today when it is missing or unknown. */
        fun fromKey(raw: String?): StatsFigure = entries.firstOrNull { it.key == raw } ?: MinutesToday
    }
}
