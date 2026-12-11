package com.omnibus.omnibus.feature.stats

import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.stats.HOURS_PER_DAY
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.WEEKDAYS
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** A random summary whose time by hour is [hours], hour to seconds, and nothing at any other hour. */
private fun hoursOf(vararg hours: Pair<Int, Long>): StatsSummary {
    val byHour = hours.toMap()
    return randomStatsSummary().copy(secondsByHour = List(HOURS_PER_DAY) { byHour[it] ?: 0L })
}

/** A random summary with some local time, whose time by weekday, Monday first, is [days]. */
private fun weekdaysOf(vararg days: Long): StatsSummary =
    hoursOf(7 to randomLong(1L..86_400L)).copy(secondsByWeekday = days.toList())

private fun clockOf(summary: StatsSummary): ReadingClock = readingClock(summary).shouldNotBeNull()

class ReadingClockTest : DescribeSpec({

    describe("a range with no local time") {

        it("has no clock, whatever its weekdays and unzoned time") {
            checkAll(seeded(iterations = 10), Arb.long(0L..100_000L)) { unzoned ->
                val summary = randomStatsSummary().copy(
                    secondsByHour = List(HOURS_PER_DAY) { 0L },
                    unzonedSeconds = unzoned,
                )

                readingClock(summary).shouldBeNull()
            }
        }
    }

    describe("the peak hour") {

        it("is the busiest hour") {
            clockOf(hoursOf(7 to 3_600L, 21 to 600L)).peakHour shouldBe "7am"
        }

        context("when two hours tie") {

            it("is the later one") {
                clockOf(hoursOf(7 to 3_600L, 21 to 3_600L, 22 to 60L)).peakHour shouldBe "9pm"
            }
        }
    }

    describe("an hour's label") {

        it("reads on a 12-hour clock, midnight and noon as 12") {
            checkAll(
                Exhaustive.of(
                    0 to "12am",
                    1 to "1am",
                    7 to "7am",
                    11 to "11am",
                    12 to "12pm",
                    13 to "1pm",
                    23 to "11pm",
                ),
            ) { (hour, label) ->
                hourLabel(hour) shouldBe label
            }
        }
    }

    describe("the sentence") {

        it("names the part of the day with the most time") {
            checkAll(
                Exhaustive.of(
                    5 to "You read early — 100% of your recorded time lands before noon.",
                    11 to "You read early — 100% of your recorded time lands before noon.",
                    12 to "Afternoons are yours — 100% of your recorded time lands between noon and 5pm.",
                    16 to "Afternoons are yours — 100% of your recorded time lands between noon and 5pm.",
                    17 to "Evenings are yours — 100% of your recorded time lands between 5pm and 10pm.",
                    21 to "Evenings are yours — 100% of your recorded time lands between 5pm and 10pm.",
                    22 to "You read late — 100% of your recorded time lands after 10pm.",
                    4 to "You read late — 100% of your recorded time lands after 10pm.",
                ),
            ) { (hour, sentence) ->
                clockOf(hoursOf(hour to randomLong(1L..86_400L))).sentence shouldBe sentence
            }
        }

        it("rounds the share down") {
            // 487 of 1,000 seconds, 48.7%, fall in the morning.
            clockOf(hoursOf(8 to 487L, 13 to 300L, 19 to 213L)).sentence shouldBe
                "You read early — 48% of your recorded time lands before noon."
        }

        it("counts the late part across midnight") {
            // 23:00 and 02:00 together outweigh the evening's 19:00.
            clockOf(hoursOf(23 to 400L, 2 to 400L, 19 to 600L)).sentence shouldBe
                "You read late — 57% of your recorded time lands after 10pm."
        }

        context("when two parts tie") {

            it("names the later one") {
                clockOf(hoursOf(8 to 500L, 18 to 500L)).sentence shouldBe
                    "Evenings are yours — 50% of your recorded time lands between 5pm and 10pm."
            }
        }
    }

    describe("the ticks") {

        it("are the 24 hours, midnight first") {
            clockOf(hoursOf(7 to 60L)).ticks.map { it.hour } shouldContainExactly (0 until HOURS_PER_DAY).toList()
        }

        it("reach out by the hour's share of the busiest hour") {
            val ticks = clockOf(hoursOf(7 to 4_000L, 8 to 2_000L, 9 to 1_000L)).ticks

            ticks.filter { it.hour in 7..9 }.map { it.reach.value } shouldContainExactly listOf(40f, 20f, 10f)
        }

        it("reach out at least 5dp, however little their hour's time") {
            checkAll(Exhaustive.of(0L, 1L, 499L)) { seconds ->
                clockOf(hoursOf(7 to 4_000L, 8 to seconds)).ticks[8].reach shouldBe 5.dp
            }
        }

        it("take their tone from the hour's share of the busiest hour") {
            checkAll(
                Exhaustive.of(
                    10_000L to ClockTone.Hot,
                    7_001L to ClockTone.Hot,
                    7_000L to ClockTone.Warm,
                    3_501L to ClockTone.Warm,
                    3_500L to ClockTone.Cool,
                    501L to ClockTone.Cool,
                    500L to ClockTone.Idle,
                    0L to ClockTone.Idle,
                ),
            ) { (seconds, tone) ->
                clockOf(hoursOf(7 to 10_000L, 8 to seconds)).ticks[8].tone shouldBe tone
            }
        }
    }

    describe("the weekday rows") {

        it("are Monday to Sunday") {
            clockOf(weekdaysOf(1L, 2L, 3L, 4L, 5L, 6L, 7L)).weekdays.map { it.label } shouldContainExactly
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        }

        it("fill by the day's share of the busiest day") {
            val days = clockOf(weekdaysOf(3_600L, 13_680L, 0L, 6_840L, 0L, 0L, 0L)).weekdays

            days.map { it.share }.zip(listOf(3_600f / 13_680f, 1f, 0f, 0.5f, 0f, 0f, 0f)).forEach { (share, expected) ->
                share shouldBe (expected plusOrMinus 0.0001f)
            }
        }

        it("mark the busiest day") {
            clockOf(weekdaysOf(3_600L, 13_680L, 0L, 6_840L, 0L, 0L, 0L)).weekdays.map { it.busiest } shouldContainExactly
                listOf(false, true, false, false, false, false, false)
        }

        it("read each day's time") {
            clockOf(weekdaysOf(60L, 13_680L, 10_800L, 0L, 0L, 0L, 0L)).weekdays.map { it.time } shouldContainExactly
                listOf("1 m", "3 h 48 m", "3 h", "—", "—", "—", "—")
        }

        it("read aloud as the day and its time") {
            clockOf(weekdaysOf(0L, 13_680L, 0L, 0L, 0L, 0L, 0L)).weekdays[1].spoken shouldBe "Tue, 3 h 48 m"
        }

        context("when no weekday has time") {

            it("are all empty") {
                clockOf(weekdaysOf(*LongArray(WEEKDAYS))).weekdays.map { it.share to it.busiest } shouldContainExactly
                    List(WEEKDAYS) { 0f to false }
            }
        }
    }

    describe("the dial's summary") {

        it("names the peak hour") {
            clockOf(hoursOf(7 to 3_600L)).dialSummary shouldBe "Reading clock. Peak hour 7am."
        }
    }

    describe("the footnote") {

        it("reads the time recorded without a time zone") {
            unzonedNote(3_900L) shouldBe "1 h 5 m of activity was recorded without a timezone and isn't shown here."
        }

        it("shows from one minute") {
            unzonedNote(60L) shouldBe "1 m of activity was recorded without a timezone and isn't shown here."
        }

        context("when there is less than a minute") {

            it("is not shown") {
                checkAll(Exhaustive.of(0L, 1L, 40L, 59L)) { seconds ->
                    unzonedNote(seconds).shouldBeNull()
                }
            }
        }
    }
})
