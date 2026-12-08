package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.testing.TEST_SEED
import com.omnibus.omnibus.testing.randomInt
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.ranges.shouldBeIn
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

/** 3 December 2026, so the window runs from January to December 2026. */
private val DECEMBER = day("2026-12-03")

/** 15 March 2026, so the window runs from April 2025 to March 2026. */
private val MARCH = day("2026-03-15")

/** [books] finished in each month of the 12 ending with December 2026, January first. */
private fun year2026(vararg books: Int): List<MonthBooks> {
    check(books.size == 12)
    return books.mapIndexed { index, count -> MonthBooks(2026, index + 1, count) }
}

/** Random counts for the 12 months ending with December 2026. */
private fun random2026(): List<MonthBooks> = year2026(*IntArray(12) { randomInt(0..20) })

class BooksByMonthTest : DescribeSpec({

    describe("the columns") {

        context("when the server sends all 12 months") {

            it("has one column per month") {
                booksByMonth(DECEMBER, random2026()).columns shouldHaveSize 12
            }

            it("counts each month's books, oldest first") {
                val months = random2026()

                booksByMonth(DECEMBER, months).columns.map { it.books } shouldContainExactly months.map { it.books }
            }
        }

        context("when the server leaves months out") {

            it("still has 12 columns") {
                booksByMonth(DECEMBER, listOf(MonthBooks(2026, 11, 3))).columns shouldHaveSize 12
            }

            it("counts the missing months as 0, ending with the as-of day's month") {
                val months = listOf(MonthBooks(2026, 3, 2), MonthBooks(2026, 11, 5))

                booksByMonth(DECEMBER, months).columns.map { it.books } shouldContainExactly
                    listOf(0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 5, 0)
            }
        }

        context("when the server sends no months") {

            it("has 12 columns of 0") {
                booksByMonth(DECEMBER, emptyList()).columns.map { it.books } shouldContainExactly List(12) { 0 }
            }
        }

        context("when the server sends a negative count") {

            it("counts the month as 0") {
                booksByMonth(DECEMBER, listOf(MonthBooks(2026, 12, -2))).columns.last().books shouldBe 0
            }
        }
    }

    describe("the initials") {

        it("are the months' initials, January to December") {
            booksByMonth(DECEMBER, random2026()).columns.map { it.initial } shouldContainExactly
                listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
        }

        context("when the window crosses a year") {

            it("runs on from December to January") {
                booksByMonth(MARCH, emptyList()).columns.map { it.initial } shouldContainExactly
                    listOf("A", "M", "J", "J", "A", "S", "O", "N", "D", "J", "F", "M")
            }
        }
    }

    describe("the bars") {

        it("are each month's books over the busiest month's") {
            val months = year2026(0, 1, 2, 4, 0, 0, 0, 0, 0, 0, 0, 3)

            booksByMonth(DECEMBER, months).columns.map { it.share } shouldContainExactly
                listOf(0f, 0.25f, 0.5f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0.75f)
        }

        context("when every month is 0") {

            it("are all 0") {
                booksByMonth(DECEMBER, year2026(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)).columns.map { it.share } shouldContainExactly
                    List(12) { 0f }
            }
        }

        it("reach from 0 to 1, whatever the 12 months' counts") {
            checkAll(PropTestConfig(seed = TEST_SEED), Arb.list(Arb.int(0..1_000), 12..12)) { books ->
                booksByMonth(DECEMBER, year2026(*books.toIntArray())).columns.forEach { it.share shouldBeIn 0f..1f }
            }
        }
    }

    describe("the highlighted months") {

        it("marks the current month as current") {
            booksByMonth(DECEMBER, random2026()).columns.last().tone shouldBe MonthTone.Current
        }

        context("when an earlier month is the busiest") {

            it("marks it as the peak, and no other month") {
                val months = year2026(1, 2, 0, 0, 0, 0, 0, 0, 0, 0, 9, 3)

                booksByMonth(DECEMBER, months).columns.map { it.tone } shouldContainExactly
                    List(10) { MonthTone.Plain } + MonthTone.Peak + MonthTone.Current
            }
        }

        context("when earlier months tie for the busiest") {

            it("marks the latest of them as the peak") {
                val months = year2026(6, 0, 0, 6, 0, 0, 6, 0, 0, 0, 0, 3)

                booksByMonth(DECEMBER, months).columns.indexOfFirst { it.tone == MonthTone.Peak } shouldBe 6
            }
        }

        context("when the current month is the busiest") {

            it("marks no peak") {
                val months = year2026(1, 2, 0, 0, 0, 0, 0, 0, 0, 0, 3, 7)

                booksByMonth(DECEMBER, months).columns.count { it.tone == MonthTone.Peak } shouldBe 0
            }
        }

        context("when the current month ties an earlier one for the busiest") {

            it("marks no peak") {
                val months = year2026(5, 2, 0, 0, 0, 0, 0, 0, 0, 0, 3, 5)

                booksByMonth(DECEMBER, months).columns.count { it.tone == MonthTone.Peak } shouldBe 0
            }
        }

        context("when every month is 0") {

            it("marks no peak") {
                booksByMonth(DECEMBER, emptyList()).columns.count { it.tone == MonthTone.Peak } shouldBe 0
            }
        }
    }

    describe("the average") {

        it("is the mean over the 12 months to one decimal") {
            val months = year2026(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 18, 0)

            booksByMonth(DECEMBER, months).average shouldBe "avg 1.5 / month"
        }

        context("when the server leaves months out") {

            it("still divides by 12") {
                booksByMonth(DECEMBER, listOf(MonthBooks(2026, 11, 6))).average shouldBe "avg 0.5 / month"
            }
        }

        it("rounds half up, for each of these totals") {
            checkAll(Exhaustive.of(1 to "0.1", 3 to "0.3", 9 to "0.8", 15 to "1.3", 23 to "1.9", 120 to "10.0")) { (total, average) ->
                val months = listOf(MonthBooks(2026, 12, total))

                booksByMonth(DECEMBER, months).average shouldBe "avg $average / month"
            }
        }

        context("when every month is 0") {

            it("is 0.0") {
                booksByMonth(DECEMBER, emptyList()).average shouldBe "avg 0.0 / month"
            }
        }
    }

    describe("what a screen reader says") {

        it("reads the total and the busiest month") {
            val months = year2026(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 18, 0)

            booksByMonth(DECEMBER, months).summary shouldBe "Books finished, last 12 months. 18 in total, most in November."
        }

        context("when the current month is the busiest") {

            it("names the current month") {
                val months = year2026(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 4)

                booksByMonth(DECEMBER, months).summary shouldBe "Books finished, last 12 months. 5 in total, most in December."
            }
        }

        context("when months tie for the busiest") {

            it("names the latest of them") {
                val months = year2026(3, 0, 3, 0, 0, 0, 0, 0, 0, 0, 0, 1)

                booksByMonth(DECEMBER, months).summary shouldBe "Books finished, last 12 months. 7 in total, most in March."
            }
        }

        context("when every month is 0") {

            it("says none were finished") {
                booksByMonth(DECEMBER, emptyList()).summary shouldBe "Books finished, last 12 months. None finished."
            }
        }
    }
})
