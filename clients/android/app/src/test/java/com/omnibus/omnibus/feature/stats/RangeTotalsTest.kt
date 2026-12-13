package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.PagesDetail
import com.omnibus.omnibus.data.stats.PeriodTotals
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.randomPeriodTotals
import com.omnibus.omnibus.data.stats.randomStatsSummary
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** The ranges that compare with the stretch before. */
private val COMPARED = arrayOf(StatsRange.Week, StatsRange.Month, StatsRange.Year)

private fun StatsSummary.tile(total: RangeTotal, range: StatsRange = StatsRange.Month): RangeTotalTile =
    rangeTotals(this, range).single { it.total == total }

/** A summary with [previous] to compare with. */
private fun compared(previous: PeriodTotals = randomPeriodTotals()) = randomStatsSummary().copy(previous = previous)

class RangeTotalsTest : DescribeSpec({

    describe("the tiles") {

        it("come in the order Finished, Pages read, Listening, How you rated") {
            rangeTotals(randomStatsSummary(), StatsRange.Month).map { it.total } shouldContainExactly
                listOf(RangeTotal.Finished, RangeTotal.PagesRead, RangeTotal.Listening, RangeTotal.HowYouRated)
        }
    }

    describe("Finished") {

        it("reads the books finished") {
            val tile = randomStatsSummary().copy(booksFinished = 18).tile(RangeTotal.Finished)

            tile.value to tile.unit shouldBe ("18" to "books")
        }

        context("when one book was finished") {

            it("reads book") {
                randomStatsSummary().copy(booksFinished = 1).tile(RangeTotal.Finished).unit shouldBe "book"
            }
        }

        it("compares the count in whole books") {
            checkAll(Exhaustive.of(18 to 0 to "+18", 3 to 5 to "−2", 4 to 4 to "flat")) { (counts, badge) ->
                val (now, before) = counts
                val summary = compared(randomPeriodTotals().copy(booksFinished = before)).copy(booksFinished = now)

                summary.tile(RangeTotal.Finished).comparison?.badge shouldBe badge
            }
        }
    }

    describe("Pages read") {

        it("separates thousands") {
            val tile = randomStatsSummary().copy(pagesRead = 1_167L).tile(RangeTotal.PagesRead)

            tile.value to tile.unit shouldBe ("1,167" to "pages")
        }

        context("when one page was read") {

            it("reads page") {
                randomStatsSummary().copy(pagesRead = 1L).tile(RangeTotal.PagesRead).unit shouldBe "page"
            }
        }

        context("when the server has no estimate") {

            it("reads a dash with no unit") {
                val tile = randomStatsSummary()
                    .copy(pagesRead = null, pagesDetail = PagesDetail(measuredBooks = 0, unmeasuredBooks = 2, audioBooks = 1))
                    .tile(RangeTotal.PagesRead)

                tile.value to tile.unit shouldBe ("—" to "")
            }

            context("when every book was an audiobook") {

                it("reads 0 pages") {
                    val tile = randomStatsSummary()
                        .copy(pagesRead = null, pagesDetail = PagesDetail(measuredBooks = 0, unmeasuredBooks = 0, audioBooks = 3))
                        .tile(RangeTotal.PagesRead)

                    tile.value to tile.unit shouldBe ("0" to "pages")
                }
            }
        }

        it("compares as a whole percent") {
            val summary = compared(randomPeriodTotals().copy(pagesRead = 1_000L)).copy(pagesRead = 880L)

            summary.tile(RangeTotal.PagesRead).comparison?.badge shouldBe "−12%"
        }
    }

    describe("Listening") {

        it("reads whole minutes, rounded down, under an hour") {
            val tile = randomStatsSummary().copy(listeningSeconds = 42L * 60 + 50).tile(RangeTotal.Listening)

            tile.value to tile.unit shouldBe ("42" to "min")
        }

        it("reads hours to one decimal, rounded down, from one hour and under ten") {
            checkAll(
                Exhaustive.of(3_600L to "1.0", 3L * 3_600 + 59 * 60 to "3.9", 9L * 3_600 + 58 * 60 to "9.9"),
            ) { (seconds, value) ->
                val tile = randomStatsSummary().copy(listeningSeconds = seconds).tile(RangeTotal.Listening)

                tile.value to tile.unit shouldBe (value to "hours")
            }
        }

        it("reads whole hours, rounded down, from ten hours") {
            val tile = randomStatsSummary().copy(listeningSeconds = 10L * 3_600 + 40 * 60).tile(RangeTotal.Listening)

            tile.value to tile.unit shouldBe ("10" to "hours")
        }
    }

    describe("How you rated") {

        it("reads the average to one decimal, rounded half up") {
            checkAll(Exhaustive.of(3.25 to "3.3", 4.35 to "4.4", 4.0 to "4.0", 2.04 to "2.0")) { (stars, value) ->
                val tile = randomStatsSummary().copy(averageStars = stars).tile(RangeTotal.HowYouRated)

                tile.value to tile.unit shouldBe (value to "★ avg")
            }
        }

        context("when nothing was rated") {

            it("reads a dash with no unit") {
                val tile = randomStatsSummary().copy(averageStars = null).tile(RangeTotal.HowYouRated)

                tile.value to tile.unit shouldBe ("—" to "")
            }

            it("has no badge") {
                compared().copy(averageStars = null).tile(RangeTotal.HowYouRated).comparison?.badge.shouldBeNull()
            }

            it("keeps its bar") {
                compared().copy(averageStars = null).tile(RangeTotal.HowYouRated).comparison?.fill.shouldNotBeNull()
            }
        }

        it("compares the change in stars, to one decimal") {
            checkAll(
                Exhaustive.of(4.5 to 3.5 to "+1.0", 3.0 to 3.25 to "−0.3", 4.0 to 4.04 to "flat", 3.0 to null to "new"),
            ) { (stars, badge) ->
                val (now, before) = stars
                val summary = compared(randomPeriodTotals().copy(averageStars = before)).copy(averageStars = now)

                summary.tile(RangeTotal.HowYouRated).comparison?.badge shouldBe badge
            }
        }
    }

    describe("a percent badge") {

        it("is flat under half a percent either way") {
            checkAll(Exhaustive.of(1_004L, 996L, 1_000L)) { pages ->
                val summary = compared(randomPeriodTotals().copy(pagesRead = 1_000L)).copy(pagesRead = pages)

                summary.tile(RangeTotal.PagesRead).comparison?.badge shouldBe "flat"
            }
        }

        it("rounds to a whole percent") {
            val summary = compared(randomPeriodTotals().copy(listeningSeconds = 1_000L)).copy(listeningSeconds = 1_125L)

            summary.tile(RangeTotal.Listening).comparison?.badge shouldBe "+13%"
        }

        context("when the stretch before has none") {

            it("is new when the range has some") {
                val summary = compared(randomPeriodTotals().copy(listeningSeconds = 0L)).copy(listeningSeconds = 36_000L)

                summary.tile(RangeTotal.Listening).comparison?.badge shouldBe "new"
            }

            it("is flat when the range has none") {
                val summary = compared(randomPeriodTotals().copy(listeningSeconds = 0L)).copy(listeningSeconds = 0L)

                summary.tile(RangeTotal.Listening).comparison?.badge shouldBe "flat"
            }
        }
    }

    describe("a badge's tone") {

        it("follows the change") {
            checkAll(Exhaustive.of(5 to BadgeTone.Up, 1 to BadgeTone.Down, 3 to BadgeTone.Flat)) { (books, tone) ->
                val summary = compared(randomPeriodTotals().copy(booksFinished = 3)).copy(booksFinished = books)

                summary.tile(RangeTotal.Finished).comparison?.tone shouldBe tone
            }
        }

        context("when the badge is new") {

            it("is a rise") {
                val summary = compared(randomPeriodTotals().copy(pagesRead = 0L)).copy(pagesRead = 12L)

                summary.tile(RangeTotal.PagesRead).comparison?.tone shouldBe BadgeTone.Up
            }
        }
    }

    describe("a bar") {

        it("fills to the range's share of the stretch before") {
            val summary = compared(randomPeriodTotals().copy(pagesRead = 1_000L)).copy(pagesRead = 880L)

            summary.tile(RangeTotal.PagesRead).comparison?.fill shouldBe (0.88f plusOrMinus 0.0001f)
        }

        it("is full when the range is past the stretch before") {
            val summary = compared(randomPeriodTotals().copy(booksFinished = 2)).copy(booksFinished = 5)

            summary.tile(RangeTotal.Finished).comparison?.fill shouldBe 1f
        }

        context("when the stretch before has none") {

            it("is full when the range has some, and empty when not") {
                checkAll(Exhaustive.of(0L to 0f, 60L to 1f)) { (seconds, fill) ->
                    val summary = compared(randomPeriodTotals().copy(listeningSeconds = 0L)).copy(listeningSeconds = seconds)

                    summary.tile(RangeTotal.Listening).comparison?.fill shouldBe fill
                }
            }
        }

        context("when it is the rating's") {

            it("fills to the average out of 5") {
                val summary = compared().copy(averageStars = 4.0)

                summary.tile(RangeTotal.HowYouRated).comparison?.fill shouldBe (0.8f plusOrMinus 0.0001f)
            }
        }
    }

    describe("what a screen reader says for a tile") {

        it("reads the label, the value with its unit, and the badge") {
            val summary = compared(randomPeriodTotals().copy(booksFinished = 4)).copy(booksFinished = 4)

            summary.tile(RangeTotal.Finished).spoken("Finished") shouldBe "Finished, 4 books, flat"
        }

        // Scenario: stats-range-totals › TalkBack
        it("reads Listening, 10 hours, new for ten hours from nothing") {
            val summary = compared(randomPeriodTotals().copy(listeningSeconds = 0L)).copy(listeningSeconds = 36_000L)

            summary.tile(RangeTotal.Listening).spoken("Listening") shouldBe "Listening, 10 hours, new"
        }

        context("when the tile has no unit and no badge") {

            it("reads the label and the value alone") {
                val summary = compared().copy(averageStars = null)

                summary.tile(RangeTotal.HowYouRated).spoken("How you rated") shouldBe "How you rated, —"
            }
        }

        context("when the range is Lifetime") {

            it("reads no badge") {
                val summary = compared().copy(booksFinished = 4)

                summary.tile(RangeTotal.Finished, StatsRange.Lifetime).spoken("Finished") shouldBe "Finished, 4 books"
            }
        }
    }

    describe("Lifetime") {

        it("has no badges or bars on any tile") {
            rangeTotals(compared(), StatsRange.Lifetime).map { it.comparison } shouldBe listOf(null, null, null, null)
        }
    }

    describe("a range compared with the stretch before") {

        it("has a comparison on every tile, whichever range it is") {
            checkAll(Exhaustive.of(*COMPARED)) { range ->
                rangeTotals(compared(), range).forEach { it.comparison.shouldNotBeNull() }
            }
        }

        context("when the server sent no stretch before") {

            it("has no badges or bars") {
                rangeTotals(randomStatsSummary().copy(previous = null), StatsRange.Month).map { it.comparison } shouldBe
                    listOf(null, null, null, null)
            }
        }
    }
})
