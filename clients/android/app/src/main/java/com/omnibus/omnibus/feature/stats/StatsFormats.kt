package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.calendarAt
import com.omnibus.omnibus.data.stats.utcCalendar
import java.text.SimpleDateFormat
import java.util.Locale

// The page's shared formats. English whatever the device's language, like the rest of the app's copy.

private const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60L

/** [seconds] as "3 h 20 m", in whole minutes rounded down. A part that is zero is left out, except in "0 m". */
fun formatDuration(seconds: Long): String {
    val minutes = seconds.coerceAtLeast(0) / SECONDS_PER_MINUTE
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    return when {
        hours == 0L -> "$rest m"
        rest == 0L -> "$hours h"
        else -> "$hours h $rest m"
    }
}

/** [epochDay], a count of days since 1970-01-01, as "17 Nov 2026". */
fun formatDay(epochDay: Long): String = dayFormat("d MMM yyyy").format(calendarAt(epochDay).time)

/** [value] with its thousands separated by commas, as "1,167". */
fun formatWholeNumber(value: Long): String = String.format(Locale.US, "%,d", value)

/** A formatter for [pattern] on the UTC Gregorian calendar the stats days are counted on. */
internal fun dayFormat(pattern: String): SimpleDateFormat =
    SimpleDateFormat(pattern, Locale.US).apply { calendar = utcCalendar() }
