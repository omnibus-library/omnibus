package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.stats.epochDayOf
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The letters under Stats' bars on a device, whose platform has a narrow name for each weekday that the JVM lacks. */
class WeekdayLettersTest {

    private fun assertSevenDistinctNames(languageTag: String) {
        val letters = weekdayLetters(epochDayOf("2026-03-15")!!, Locale.forLanguageTag(languageTag))

        assertEquals("$languageTag reads $letters", 7, letters.distinct().size)
    }

    @Test
    fun aLanguageWhoseWeekdayNamesAllBeginAlikeStillGetsSevenDistinctLetters() = assertSevenDistinctNames("zh")

    @Test
    fun vietnameseKeepsItsTwoCharacterNarrowNamesWhole() = assertSevenDistinctNames("vi")

    @Test
    fun thaiKeepsItsMultiLetterNarrowNamesWhole() = assertSevenDistinctNames("th")

    @Test
    fun hindiKeepsItsNarrowNamesWhole() = assertSevenDistinctNames("hi")
}
