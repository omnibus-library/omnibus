package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.data.stats.randomReadingActivity
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.TimeZone

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

/** An activity ending on [lastDay] with no activity at all. */
private fun quietActivityEnding(lastDay: String): ReadingActivity =
    ReadingActivity(lastDay = day(lastDay), busiestDaySeconds = 0L, secondsByDay = emptyMap())

private fun ActivityGrid.cells(): List<ActivityCell> = columns.flatMap { it.cells }

/** Each labelled column's index and its label. */
private fun ActivityGrid.labels(): List<Pair<Int, String>> =
    columns.mapIndexedNotNull { index, column -> column.monthLabel?.let { index to it } }

class ActivityGridTest : DescribeSpec({

    describe("the days of the chart") {

        it("are 26 columns of 7") {
            val grid = activityGrid(randomReadingActivity())

            grid.columns shouldHaveSize 26
            grid.columns.map { it.cells.size }.distinct() shouldBe listOf(7)
        }

        it("run oldest first, one day apart, and end on the last day") {
            val activity = randomReadingActivity()

            val days = activityGrid(activity).cells().map { it.day }

            days shouldBe (activity.lastDay - 181..activity.lastDay).toList()
        }

        it("include a leap day") {
            val days = activityGrid(quietActivityEnding("2028-03-01")).cells().map { it.day }

            days.takeLast(3) shouldBe listOf(day("2028-02-28"), day("2028-02-29"), day("2028-03-01"))
        }

        it("carry on across a new year") {
            val days = activityGrid(quietActivityEnding("2027-01-03")).cells().map { it.day }

            days.takeLast(4) shouldBe
                listOf(day("2026-12-31"), day("2027-01-01"), day("2027-01-02"), day("2027-01-03"))
        }

        it("stay where they are in every device time zone") {
            val activity = randomReadingActivity()
            val original = TimeZone.getDefault()
            try {
                TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
                val expected = activityGrid(activity)

                checkAll(
                    Exhaustive.of("Pacific/Kiritimati", "Pacific/Pago_Pago", "America/Santiago", "Asia/Kolkata"),
                ) { zone ->
                    TimeZone.setDefault(TimeZone.getTimeZone(zone))

                    activityGrid(activity) shouldBe expected
                }
            } finally {
                TimeZone.setDefault(original)
            }
        }
    }

    describe("the shade of a day") {

        it("goes on the cell of its own day") {
            val activity = ReadingActivity(
                lastDay = day("2026-03-15"),
                busiestDaySeconds = 100L,
                secondsByDay = mapOf(day("2026-03-10") to 100L),
            )

            activityGrid(activity).cells().filter { it.opacity > 0f }.map { it.day } shouldBe listOf(day("2026-03-10"))
        }

        context("when the day has no activity") {

            it("is empty") {
                activityOpacity(seconds = 0L, busiestDaySeconds = randomLong(0L..86_400L)) shouldBe 0f
            }
        }

        context("when the day is the busiest") {

            it("is solid") {
                val busiest = randomLong(1L..86_400L)

                activityOpacity(busiest, busiest) shouldBe 1f
            }
        }

        context("when the day has a quarter of the busiest day's time") {

            it("is a quarter of the way from the faintest shade to solid") {
                activityOpacity(3_600L, 14_400L) shouldBe (0.4375f plusOrMinus 0.0001f)
            }
        }

        it("is at least a quarter opaque for any active day, however short beside the busiest") {
            checkAll(seeded(), Arb.long(1L..86_400L), Arb.long(1L..86_400L)) { seconds, busiest ->
                activityOpacity(seconds, busiest) shouldBeGreaterThanOrEqual 0.25f
            }
        }

        it("is measured against the busiest day on record, not the busiest in the chart") {
            val activity = ReadingActivity(
                lastDay = day("2026-03-15"),
                busiestDaySeconds = 200L,
                secondsByDay = mapOf(day("2026-03-15") to 100L),
            )

            activityGrid(activity).cells().last().opacity shouldBe (0.625f plusOrMinus 0.0001f)
        }
    }

    describe("the month labels") {

        it("go on each column whose top day is in a new month") {
            activityGrid(quietActivityEnding("2026-03-15")).labels() shouldBe
                listOf(3 to "Oct", 7 to "Nov", 11 to "Dec", 16 to "Jan", 20 to "Feb", 24 to "Mar")
        }

        it("leave the first column bare, even when it starts a month") {
            // 181 days before 2026-03-01 is 2025-09-01.
            activityGrid(quietActivityEnding("2026-03-01")).columns.first().monthLabel shouldBe null
        }

        context("when a month starts partway down a column") {

            it("label the next column") {
                // 1 March 2026 is the bottom cell of column 23.
                val grid = activityGrid(quietActivityEnding("2026-03-15"))

                grid.columns[23].cells.last().day shouldBe day("2026-03-01")
                grid.columns[23].monthLabel shouldBe null
                grid.columns[24].monthLabel shouldBe "Mar"
            }
        }
    }

    describe("the number of active days") {

        it("counts the days with activity") {
            val activity = randomReadingActivity()

            activityGrid(activity).activeDays shouldBe activity.secondsByDay.size
        }

        context("when the chart has no activity") {

            it("is zero, whatever the busiest day on record") {
                val activity = quietActivityEnding("2026-03-15").copy(busiestDaySeconds = randomLong(0L..86_400L))

                activityGrid(activity).activeDays shouldBe 0
            }
        }
    }

    describe("the empty chart") {

        context("when a day in the chart has activity") {

            it("is not empty") {
                val activity = randomReadingActivity().let { it.copy(secondsByDay = it.secondsByDay + (it.lastDay to 60L)) }

                activityGrid(activity).isEmpty shouldBe false
            }
        }

        context("when only days before the chart have activity") {

            it("is empty, which the card says") {
                val activity = quietActivityEnding("2026-03-15").let {
                    it.copy(secondsByDay = mapOf(it.lastDay - 200 to 3_600L), busiestDaySeconds = 3_600L)
                }

                activityGrid(activity).isEmpty shouldBe true
            }
        }
    }
})
