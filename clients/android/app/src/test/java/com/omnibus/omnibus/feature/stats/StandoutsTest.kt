package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.BookRecord
import com.omnibus.omnibus.data.stats.DayRecord
import com.omnibus.omnibus.data.stats.RankedTime
import com.omnibus.omnibus.data.stats.StatsRecords
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.epochDayOf
import com.omnibus.omnibus.data.stats.randomBookRecord
import com.omnibus.omnibus.data.stats.randomDayRecord
import com.omnibus.omnibus.data.stats.randomRankedTime
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.checkAll

private val NO_RECORDS = StatsRecords(null, null, null, null, null)

private fun day(day: String): Long = checkNotNull(epochDayOf(day))

/** A random summary with no standouts, which a test adds the ones it needs to. */
private fun bareSummary(): StatsSummary = randomStatsSummary().copy(
    records = NO_RECORDS,
    busiestWeekStartDay = null,
    topAuthors = emptyList(),
    topSubjects = emptyList(),
)

private fun withRecords(records: StatsRecords): StatsSummary = bareSummary().copy(records = records)

/** A book record with time enough for every rule. */
private fun book(title: String = randomString(), value: Long = randomLong(60L..20_000L)) =
    randomBookRecord().copy(title = title, value = value)

private fun StatsSummary.kinds(): List<Standout> = standouts(this).tiles.map { it.standout }

private fun StatsSummary.tile(standout: Standout): StandoutTile =
    standouts(this).tiles.singleOrNull { it.standout == standout }.shouldNotBeNull()

class StandoutsTest : DescribeSpec({

    describe("the order") {

        it("runs from the book records to the time records to the rankings") {
            val summary = bareSummary().copy(
                records = StatsRecords(
                    longestBook = book(value = 897L),
                    shortestBook = book(value = 112L),
                    fastestRead = book(),
                    longestSitting = book(),
                    biggestDay = randomDayRecord().copy(seconds = 7_740L),
                ),
                busiestWeekStartDay = day("2026-11-16"),
                busiestWeekSeconds = 19_800L,
                topAuthors = listOf(RankedTime("Le Guin", 7_200L)),
                topSubjects = listOf(RankedTime("Fantasy", 3_600L)),
            )

            summary.kinds() shouldContainExactly Standout.entries
        }
    }

    describe("a book standout") {

        it("shows the book's title") {
            withRecords(NO_RECORDS.copy(longestBook = book(title = "Dune"))).tile(Standout.LongestBook).headline shouldBe
                "Dune"
        }

        it("shows a length in pages") {
            withRecords(NO_RECORDS.copy(longestBook = book(value = 897L))).tile(Standout.LongestBook).detail shouldBe
                "897 pages"
        }

        it("separates a length's thousands with commas") {
            withRecords(NO_RECORDS.copy(longestBook = book(value = 1_040L))).tile(Standout.LongestBook).detail shouldBe
                "1,040 pages"
        }

        context("when the book has one page") {

            it("shows 1 page") {
                withRecords(NO_RECORDS.copy(shortestBook = book(value = 1L))).tile(Standout.ShortestBook).detail shouldBe
                    "1 page"
            }
        }

        it("shows the shortest book's title and length") {
            val tile = withRecords(NO_RECORDS.copy(shortestBook = book(title = "Animal Farm", value = 112L)))
                .tile(Standout.ShortestBook)

            (tile.headline to tile.detail) shouldBe ("Animal Farm" to "112 pages")
        }

        it("shows the fastest read's title") {
            withRecords(NO_RECORDS.copy(fastestRead = book(title = "The Hunger Games"))).tile(Standout.FastestRead)
                .headline shouldBe "The Hunger Games"
        }

        it("shows the fastest read's days") {
            withRecords(NO_RECORDS.copy(fastestRead = book(value = 3L))).tile(Standout.FastestRead).detail shouldBe
                "in 3 days"
        }

        context("when the fastest read took one day") {

            it("shows in a day") {
                withRecords(NO_RECORDS.copy(fastestRead = book(value = 1L))).tile(Standout.FastestRead).detail shouldBe
                    "in a day"
            }
        }

        it("shows the longest sitting's book and duration") {
            val tile = withRecords(NO_RECORDS.copy(longestSitting = book(title = "Piranesi", value = 7_740L)))
                .tile(Standout.LongestSitting)

            (tile.headline to tile.detail) shouldBe ("Piranesi" to "2 h 9 m")
        }
    }

    describe("a time standout") {

        it("shows the biggest day and its time") {
            val tile = withRecords(NO_RECORDS.copy(biggestDay = DayRecord(day("2026-11-17"), 7_740L)))
                .tile(Standout.BiggestDay)

            (tile.headline to tile.detail) shouldBe ("17 Nov 2026" to "2 h 9 m")
        }

        it("shows the busiest week from its Monday, and its time") {
            val tile = bareSummary().copy(busiestWeekStartDay = day("2026-11-16"), busiestWeekSeconds = 19_800L)
                .tile(Standout.BusiestWeek)

            (tile.headline to tile.detail) shouldBe ("Week of 16 Nov 2026" to "5 h 30 m")
        }

        it("shows the top author and their time") {
            val tile = bareSummary().copy(topAuthors = listOf(RankedTime("Le Guin", 7_200L), RankedTime("Atwood", 9_000L)))
                .tile(Standout.TopAuthor)

            (tile.headline to tile.detail) shouldBe ("Le Guin" to "2 h")
        }

        it("shows the top subject and its time") {
            val tile = bareSummary().copy(topSubjects = listOf(RankedTime("Fantasy", 2_520L), RankedTime("Horror", 60L)))
                .tile(Standout.TopSubject)

            (tile.headline to tile.detail) shouldBe ("Fantasy" to "42 m")
        }
    }

    describe("which standouts show") {

        context("when the range has none") {

            it("shows no tiles") {
                standouts(bareSummary()).tiles.shouldBeEmpty()
            }
        }

        context("when the shortest book is the longest book") {

            it("leaves out Shortest book") {
                val longest = book().copy(bookId = "dune")

                withRecords(NO_RECORDS.copy(longestBook = longest, shortestBook = longest.copy(value = longest.value - 1)))
                    .kinds() shouldNotContain Standout.ShortestBook
            }

            it("keeps Longest book") {
                val longest = book().copy(bookId = "dune")

                withRecords(NO_RECORDS.copy(longestBook = longest, shortestBook = longest.copy(value = longest.value - 1)))
                    .kinds() shouldContainExactly listOf(Standout.LongestBook)
            }
        }

        context("when the shortest book has as many pages as the longest") {

            it("leaves out Shortest book") {
                val longest = book()

                withRecords(NO_RECORDS.copy(longestBook = longest, shortestBook = book(value = longest.value)))
                    .kinds() shouldNotContain Standout.ShortestBook
            }
        }

        context("when the shortest book is another, shorter book") {

            it("shows both") {
                withRecords(NO_RECORDS.copy(longestBook = book(value = 897L), shortestBook = book(value = 112L)))
                    .kinds() shouldContainExactly listOf(Standout.LongestBook, Standout.ShortestBook)
            }
        }

        context("when the longest sitting is under a minute") {

            it("leaves it out") {
                withRecords(NO_RECORDS.copy(longestSitting = book(value = randomLong(0L..59L)))).kinds().shouldBeEmpty()
            }
        }

        context("when the longest sitting is a minute") {

            it("shows it") {
                withRecords(NO_RECORDS.copy(longestSitting = book(value = 60L))).kinds() shouldBe
                    listOf(Standout.LongestSitting)
            }
        }

        context("when the biggest day is under a minute") {

            it("leaves it out") {
                withRecords(NO_RECORDS.copy(biggestDay = randomDayRecord().copy(seconds = randomLong(0L..59L))))
                    .kinds().shouldBeEmpty()
            }
        }

        context("when the biggest day is a minute") {

            it("shows it") {
                withRecords(NO_RECORDS.copy(biggestDay = randomDayRecord().copy(seconds = 60L))).kinds() shouldBe
                    listOf(Standout.BiggestDay)
            }
        }

        context("when the busiest week has no time") {

            it("leaves it out") {
                bareSummary().copy(busiestWeekStartDay = randomLong(10_957L..32_872L), busiestWeekSeconds = 0L)
                    .kinds().shouldBeEmpty()
            }
        }

        context("when the busiest week starts before the range") {

            it("shows Busiest week from that Monday") {
                bareSummary().copy(
                    asOfDay = day("2026-12-15"),
                    busiestWeekStartDay = day("2026-11-30"),
                    busiestWeekSeconds = randomLong(1L..200_000L),
                ).tile(Standout.BusiestWeek).headline shouldBe "Week of 30 Nov 2026"
            }
        }

        context("when the busiest week has no Monday") {

            it("leaves it out") {
                bareSummary().copy(busiestWeekStartDay = null, busiestWeekSeconds = randomLong(1L..200_000L))
                    .kinds().shouldBeEmpty()
            }
        }

        context("when the top author has no time") {

            it("leaves out Most-read author") {
                bareSummary().copy(topAuthors = listOf(RankedTime("Le Guin", 0L), RankedTime("Atwood", 600L)))
                    .kinds().shouldBeEmpty()
            }
        }

        context("when the top subject has no time") {

            it("leaves out Most-read subject") {
                bareSummary().copy(topSubjects = listOf(RankedTime("Fantasy", 0L), randomRankedTime()))
                    .kinds().shouldBeEmpty()
            }
        }
    }

    describe("the lead") {

        it("is only the first tile shown, whichever standouts the range has") {
            checkAll(seeded(), arbitrary { randomStatsSummary() }) { summary ->
                val tiles = standouts(summary).tiles

                tiles.map { it.lead } shouldBe tiles.indices.map { it == 0 }
            }
        }

        context("when the range has no longest or shortest book") {

            it("is Fastest read") {
                val tiles = withRecords(NO_RECORDS.copy(fastestRead = book(), longestSitting = book())).let(::standouts).tiles

                tiles.single { it.lead }.standout shouldBe Standout.FastestRead
            }
        }
    }

    describe("the Fastest read note") {

        context("when Fastest read is shown") {

            it("is needed") {
                standouts(withRecords(NO_RECORDS.copy(fastestRead = book()))).fastestReadNote.shouldBeTrue()
            }
        }

        context("when Fastest read is not shown") {

            it("is not needed") {
                standouts(randomStatsSummary().let { it.copy(records = it.records.copy(fastestRead = null)) })
                    .fastestReadNote.shouldBeFalse()
            }
        }
    }
})
