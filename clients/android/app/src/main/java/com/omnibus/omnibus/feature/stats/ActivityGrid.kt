package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.ACTIVITY_DAYS
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.calendarAt
import com.omnibus.omnibus.data.stats.utcCalendar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val DAYS_PER_COLUMN = 7

/** The opacity of the accent on the quietest active day, so any activity shows. */
private const val MIN_OPACITY = 0.25f

/**
 * One day of the chart.
 *
 * @property day Days since 1970-01-01.
 * @property opacity The accent's opacity, from 0.25 up to 1, or zero for a day with no activity.
 */
data class ActivityCell(val day: Long, val opacity: Float)

/**
 * Seven consecutive days, top to bottom. A column starts on whatever weekday the chart's first day falls on, not on a
 * fixed one.
 *
 * @property monthLabel The English month to write above the column, or null for none.
 */
data class ActivityColumn(val cells: List<ActivityCell>, val monthLabel: String?)

/**
 * The reading activity chart's layout.
 *
 * @property columns Oldest first. The last cell of the last column is the activity's last day.
 * @property activeDays How many days in the chart have any activity.
 */
data class ActivityGrid(val columns: List<ActivityColumn>, val activeDays: Int) {

    /** Whether no day in the chart has any activity, which the card says in a line under the legend. */
    val isEmpty: Boolean get() = activeDays == 0
}

/** The shade of a day with [seconds] of activity: how far it is towards [busiestDaySeconds], from [MIN_OPACITY] to 1. */
internal fun activityOpacity(seconds: Long, busiestDaySeconds: Long): Float {
    if (seconds <= 0) return 0f
    val share = (seconds.toFloat() / busiestDaySeconds.coerceAtLeast(1)).coerceAtMost(1f)
    return MIN_OPACITY + (1f - MIN_OPACITY) * share
}

/** Lays [activity] out as the chart. */
fun activityGrid(activity: ReadingActivity): ActivityGrid {
    // English whatever the device's language, like the rest of the app's copy.
    val monthName = SimpleDateFormat("MMM", Locale.US).apply { calendar = utcCalendar() }
    val columns = (activity.lastDay - ACTIVITY_DAYS + 1..activity.lastDay)
        .chunked(DAYS_PER_COLUMN)
    return ActivityGrid(
        columns = columns.mapIndexed { index, days ->
            val first = calendarAt(days.first())
            // The first column never has a label: it is usually part of a month that is labelled again soon after.
            val turnsOver = index > 0 &&
                first[Calendar.MONTH] != calendarAt(columns[index - 1].first())[Calendar.MONTH]
            ActivityColumn(
                cells = days.map { day ->
                    ActivityCell(day, activityOpacity(activity.secondsByDay[day] ?: 0L, activity.busiestDaySeconds))
                },
                monthLabel = if (turnsOver) monthName.format(first.time) else null,
            )
        },
        activeDays = columns.sumOf { days -> days.count { (activity.secondsByDay[it] ?: 0L) > 0 } },
    )
}
