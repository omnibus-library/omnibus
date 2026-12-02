package com.omnibus.omnibus.data.stats

import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong

/** An activity ending on a random day between 2000 and 2060, with up to 20 active days inside the chart. */
fun randomReadingActivity(): ReadingActivity {
    val lastDay = randomLong(10_957L..32_872L)
    val secondsByDay = List(randomInt(0..20)) { lastDay - randomInt(0 until ACTIVITY_DAYS) to randomLong(1L..86_400L) }
        .toMap()
    val busiestInChart = secondsByDay.values.maxOrNull() ?: 0L
    return ReadingActivity(
        lastDay = lastDay,
        busiestDaySeconds = busiestInChart + randomLong(0L..3_600L),
        secondsByDay = secondsByDay,
    )
}
