package com.omnibus.omnibus.feature.stats

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.stats.StatsSummary
import kotlin.math.max

/** How far the busiest hour's tick reaches out from the dial's inner ring. */
val CLOCK_TICK_MAX_REACH = 40.dp

/** The shortest a tick is drawn, so an hour with little or no time is still a mark on the ring. */
val CLOCK_TICK_MIN_REACH = 5.dp

/** The weekday rows' names, Monday first, as the server counts them. */
private val WEEKDAY_LABELS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** The least unzoned time the footnote mentions, so it never reads "0 m". */
private const val UNZONED_NOTE_MIN_SECONDS = 60L

private const val HOT_SHARE = 0.7f
private const val WARM_SHARE = 0.35f
private const val COOL_SHARE = 0.05f

/**
 * A part of the day the sentence can name, the hours it covers, from [from] to [to] inclusive and wrapping past
 * midnight when [to] is before [from], and its copy. Listed in the order of the day, so a tie goes to the later part.
 */
private enum class DayPart(val from: Int, val to: Int, val lead: String, val span: String) {
    Early(5, 11, "You read early", "before noon"),
    Afternoon(12, 16, "Afternoons are yours", "between noon and 5pm"),
    Evening(17, 21, "Evenings are yours", "between 5pm and 10pm"),
    Late(22, 4, "You read late", "after 10pm"),
    ;

    operator fun contains(hour: Int): Boolean = if (from <= to) hour in from..to else hour >= from || hour <= to
}

/** How strongly a tick is colored, from the accent down to a neutral, by its hour's share of the busiest hour. */
enum class ClockTone { Hot, Warm, Cool, Idle }

/**
 * One hour's tick on the dial.
 *
 * @property hour The hour, from 0 for midnight to 23.
 * @property reach How far the tick reaches out from the dial's inner ring.
 */
data class ClockTick(val hour: Int, val reach: Dp, val tone: ClockTone)

/**
 * One weekday's row.
 *
 * @property label The day, as "Mon".
 * @property share The day's time as a share of the busiest day's, from 0 to 1.
 * @property busiest Whether no day has more time, which draws the bar in the accent.
 * @property time The day's time, as "3 h 48 m", or "—" for a day with none.
 */
data class WeekdayRow(val label: String, val share: Float, val busiest: Boolean, val time: String) {

    /** What a screen reader says for the row, as "Tue, 3 h 48 m". */
    val spoken: String get() = "$label, $time"
}

/**
 * The reading clock card's content for a range.
 *
 * @property peakHour The busiest hour, as "7am".
 * @property sentence Which part of the day has the most time, and its share.
 * @property ticks The 24 hours' ticks, midnight first.
 * @property weekdays The seven weekday rows, Monday first.
 */
data class ReadingClock(
    val peakHour: String,
    val sentence: String,
    val ticks: List<ClockTick>,
    val weekdays: List<WeekdayRow>,
) {

    /** What a screen reader says for the dial. */
    val dialSummary: String get() = "Reading clock. Peak hour $peakHour."
}

/** The reading clock for [summary]'s range, or null when none of its time has a recorded local hour. */
fun readingClock(summary: StatsSummary): ReadingClock? {
    val hours = summary.secondsByHour.map { it.coerceAtLeast(0L) }
    val total = hours.sum()
    if (total <= 0L) return null
    val busiest = hours.max()
    // The last of equal maxima, so a tie goes to the later hour.
    val peak = hours.lastIndexOf(busiest)
    val parts = DayPart.entries.map { part -> part to hours.filterIndexed { hour, _ -> hour in part }.sum() }
    val most = parts.maxOf { it.second }
    // The parts run through the day, so the last with the most is the later of a tie.
    val (part, partSeconds) = parts.last { it.second == most }
    return ReadingClock(
        peakHour = hourLabel(peak),
        sentence = "${part.lead} — ${partSeconds * 100 / total}% of your recorded time lands ${part.span}.",
        ticks = hours.mapIndexed { hour, seconds -> tick(hour, seconds.toFloat() / busiest) },
        weekdays = weekdayRows(summary.secondsByWeekday),
    )
}

/** [hour], from 0 to 23, on a 12-hour clock, as "7am", "12am" for midnight or "12pm" for noon. */
fun hourLabel(hour: Int): String {
    val twelve = if (hour % 12 == 0) 12 else hour % 12
    return "$twelve${if (hour < 12) "am" else "pm"}"
}

/** The card's footnote for [seconds] recorded without a time zone, or null for less than a minute. */
fun unzonedNote(seconds: Long): String? =
    if (seconds < UNZONED_NOTE_MIN_SECONDS) {
        null
    } else {
        "${formatDuration(seconds)} of activity was recorded without a timezone and isn't shown here."
    }

private fun tick(hour: Int, share: Float): ClockTick = ClockTick(
    hour = hour,
    reach = max(CLOCK_TICK_MAX_REACH.value * share, CLOCK_TICK_MIN_REACH.value).dp,
    tone = when {
        share > HOT_SHARE -> ClockTone.Hot
        share > WARM_SHARE -> ClockTone.Warm
        share > COOL_SHARE -> ClockTone.Cool
        else -> ClockTone.Idle
    },
)

private fun weekdayRows(secondsByWeekday: List<Long>): List<WeekdayRow> {
    val days = WEEKDAY_LABELS.indices.map { secondsByWeekday.getOrNull(it)?.coerceAtLeast(0L) ?: 0L }
    val busiest = days.max()
    return days.mapIndexed { index, seconds ->
        WeekdayRow(
            label = WEEKDAY_LABELS[index],
            share = if (busiest > 0) seconds.toFloat() / busiest else 0f,
            busiest = seconds > 0 && seconds == busiest,
            time = if (seconds > 0) formatDuration(seconds) else "—",
        )
    }
}
