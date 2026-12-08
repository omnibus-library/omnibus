package com.omnibus.omnibus.feature.stats

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.stats.ACTIVITY_DAYS
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.calendarAt
import kotlin.math.floor

private const val DAYS_PER_WEEK = 7

/** The narrowest a spark bar can be. */
val SPARK_MIN_BAR = 8.dp

/** The space between spark bars. */
val SPARK_GAP = 2.dp

/**
 * The most weeks the spark shows: the days the reading activity holds. Only a header over 1,800dp wide would fit more.
 */
private const val SPARK_MAX_WEEKS = ACTIVITY_DAYS / DAYS_PER_WEEK

/**
 * The header's text for the reader's overall stats.
 *
 * @property kicker The line above the run, shown in capitals.
 * @property run The run, as "1 day" or "3 days", without the full stop that follows it.
 * @property longestLine How the run compares with the longest on record, or null with no run on record.
 * @property yearCount The books finished this year, or null when the server didn't send them.
 */
data class RunHeader(
    val kicker: String,
    val run: String,
    val longestLine: String?,
    val yearCount: YearCount?,
)

/**
 * The year's finished books.
 *
 * @property label "2026 so far", shown in capitals.
 * @property count The number, as "18".
 * @property unit "book" or "books".
 */
data class YearCount(val label: String, val count: String, val unit: String)

/** The header's text for [overall], the reader's overall summary. */
fun runHeader(overall: StatsSummary): RunHeader {
    val run = overall.currentRunDays.coerceAtLeast(0)
    val longest = overall.longestRunDays
    return RunHeader(
        kicker = if (run == 0) "No run right now" else "You are on a run",
        run = days(run),
        longestLine = when {
            longest <= 0 -> null
            run >= longest -> "That is the longest run you have recorded."
            else -> "Your longest ever is ${days(longest)}."
        },
        yearCount = overall.booksThisYear?.let { books ->
            YearCount(
                label = yearSoFar(overall.asOfDay),
                count = formatWholeNumber(books.toLong()),
                unit = if (books == 1) "book" else "books",
            )
        },
    )
}

/** "{yyyy} so far" for the year [today], a count of days since 1970-01-01, falls in. */
fun yearSoFar(today: Long): String = "${dayFormat("yyyy").format(calendarAt(today).time)} so far"

private fun days(count: Int): String = if (count == 1) "1 day" else "${formatWholeNumber(count.toLong())} days"

/**
 * How many whole weeks of bars fit in a spark [width] wide, each bar at least [SPARK_MIN_BAR] wide and [SPARK_GAP]
 * apart. At least one, and no more than the reading activity holds.
 */
fun sparkWeeks(width: Dp): Int {
    val days = floor((width + SPARK_GAP) / (SPARK_MIN_BAR + SPARK_GAP)).toInt()
    return (days / DAYS_PER_WEEK).coerceIn(1, SPARK_MAX_WEEKS)
}

/**
 * One day's bar in the spark.
 *
 * @property share The day's reading and listening time as a share of the busiest day the spark shows, from 0 to 1.
 * @property active Whether the reader read or listened that day. A day that isn't is drawn as a stub.
 * @property inRun Whether the day is an active day of the current run.
 */
data class SparkBar(val day: Long, val share: Float, val active: Boolean, val inRun: Boolean)

/** The spark's bars, oldest first and ending today, and how many of its days are active. */
data class Spark(val bars: List<SparkBar>) {

    /** Whole weeks the spark shows. */
    val weeks: Int get() = bars.size / DAYS_PER_WEEK

    /** Days the spark shows with any reading or listening. */
    val activeDays: Int get() = bars.count { it.active }
}

/**
 * The spark of [weeks] whole weeks ending on [activity]'s last day. The current run is the [runDays] days ending on the
 * last active day on or before that day, so a run that ended yesterday still shows.
 */
fun spark(activity: ReadingActivity, runDays: Int, weeks: Int): Spark {
    val today = activity.lastDay
    val days = (today - weeks.toLong() * DAYS_PER_WEEK + 1)..today
    val seconds = days.associateWith { activity.secondsByDay[it]?.coerceAtLeast(0L) ?: 0L }
    val busiest = seconds.values.maxOrNull() ?: 0L
    val lastActive = activity.secondsByDay.filter { (day, time) -> day <= today && time > 0 }.keys.maxOrNull()
    val run = if (runDays > 0 && lastActive != null) (lastActive - runDays + 1)..lastActive else LongRange.EMPTY
    return Spark(
        days.map { day ->
            val time = seconds.getValue(day)
            SparkBar(
                day = day,
                share = if (busiest > 0) time.toFloat() / busiest else 0f,
                active = time > 0,
                inRun = time > 0 && day in run,
            )
        },
    )
}

/** The label under the spark's left end: "1 week ago" or "{n} weeks ago". */
fun sparkStartLabel(weeks: Int): String = if (weeks == 1) "1 week ago" else "$weeks weeks ago"

/** What a screen reader says for [spark]. */
fun sparkSummary(spark: Spark): String {
    val weeks = if (spark.weeks == 1) "1 week" else "${spark.weeks} weeks"
    val active = if (spark.activeDays == 1) "1 active day" else "${spark.activeDays} active days"
    return "Daily reading, last $weeks. $active."
}
