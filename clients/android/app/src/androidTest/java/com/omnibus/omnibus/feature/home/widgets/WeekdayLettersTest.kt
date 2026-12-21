package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.stats.epochDayOf
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The letters under Stats' bars on a device, whose platform has a narrow name for each weekday that the JVM lacks. */
class WeekdayLettersTest {

    @Test
    fun aLanguageWhoseWeekdayNamesAllBeginAlikeStillGetsSevenDistinctLetters() {
        val letters = weekdayLetters(epochDayOf("2026-03-15")!!, Locale.CHINESE)

        assertEquals(7, letters.distinct().size)
    }
}
