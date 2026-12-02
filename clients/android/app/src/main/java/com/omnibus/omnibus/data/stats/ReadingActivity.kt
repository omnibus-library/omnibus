package com.omnibus.omnibus.data.stats

/**
 * What the reading activity chart draws. Days are counts since 1970-01-01 on the reader's calendar.
 *
 * @property lastDay The chart's last day: today, when the activity was loaded.
 * @property busiestDaySeconds The most time read and listened on any day on record, which may be older than the chart.
 *   Zero when there is none.
 * @property secondsByDay Seconds read and listened on each of the [ACTIVITY_DAYS] days ending on [lastDay] that had
 *   any. Every value is above zero.
 */
data class ReadingActivity(
    val lastDay: Long,
    val busiestDaySeconds: Long,
    val secondsByDay: Map<Long, Long>,
)
