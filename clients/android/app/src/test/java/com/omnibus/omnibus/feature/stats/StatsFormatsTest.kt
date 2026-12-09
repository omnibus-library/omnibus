package com.omnibus.omnibus.feature.stats

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.Locale

/** Runs [block] with the device's language set to [locale], and restores it afterwards. */
private inline fun <T> inLocale(locale: Locale, block: () -> T): T {
    val before = Locale.getDefault()
    Locale.setDefault(locale)
    return try {
        block()
    } finally {
        Locale.setDefault(before)
    }
}

class StatsFormatsTest : DescribeSpec({

    describe("a duration") {

        it("reads as hours and minutes, leaving out a part that is zero") {
            checkAll(
                Exhaustive.of(
                    42L * 60 to "42 m",
                    3L * 3_600 to "3 h",
                    3L * 3_600 + 20 * 60 to "3 h 20 m",
                    0L to "0 m",
                ),
            ) { (seconds, text) ->
                formatDuration(seconds) shouldBe text
            }
        }

        it("rounds down to the whole minute") {
            formatDuration(42L * 60 + 59) shouldBe "42 m"
        }

        context("when it is under a minute") {

            it("reads as 0 m") {
                formatDuration(59L) shouldBe "0 m"
            }
        }
    }

    describe("a day") {

        it("reads as its day, short month and year") {
            formatDay(20_774L) shouldBe "17 Nov 2026"
        }

        context("when the device's language is German") {

            it("still reads in English") {
                inLocale(Locale.GERMANY) { formatDay(20_774L) } shouldBe "17 Nov 2026"
            }
        }
    }

    describe("a whole number") {

        it("separates its thousands with commas") {
            checkAll(Exhaustive.of(0L to "0", 999L to "999", 1_167L to "1,167", 1_234_567L to "1,234,567")) { (n, text) ->
                formatWholeNumber(n) shouldBe text
            }
        }

        context("when the device's language is German") {

            it("still separates its thousands with commas") {
                inLocale(Locale.GERMANY) { formatWholeNumber(1_167L) } shouldBe "1,167"
            }
        }
    }
})
