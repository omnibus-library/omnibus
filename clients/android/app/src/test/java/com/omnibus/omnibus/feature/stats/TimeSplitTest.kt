package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.data.stats.randomGenreShare
import com.omnibus.omnibus.data.stats.randomStatsSummary
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.seeded
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.ints

/** A random summary whose genres are [shares], as name to books. */
private fun genresOf(vararg shares: Pair<String, Int>): StatsSummary =
    randomStatsSummary().copy(genreShares = shares.map { (name, books) -> GenreShare(name, books) })

private fun slicesOf(vararg shares: Pair<String, Int>) = timeSplit(genresOf(*shares)).slices

class TimeSplitTest : DescribeSpec({

    describe("the slices") {

        context("when there are four genres or fewer") {

            it("has one slice per genre, for one to four genres") {
                checkAll(Exhaustive.ints(1..DONUT_GENRES)) { count ->
                    val shares = List(count) { randomGenreShare() }

                    timeSplit(randomStatsSummary().copy(genreShares = shares)).slices.size shouldBe count
                }
            }

            it("has no Other slice") {
                checkAll(Exhaustive.ints(1..DONUT_GENRES)) { count ->
                    val shares = List(count) { randomGenreShare() }

                    timeSplit(randomStatsSummary().copy(genreShares = shares)).slices.map { it.rank } shouldNotContain null
                }
            }
        }

        context("when there are more than four genres") {

            it("shows the four largest, then Other holding the rest") {
                val slices = slicesOf(
                    "Romance" to 1,
                    "Fantasy" to 5,
                    "Horror" to 2,
                    "Mystery" to 3,
                    "Dystopian" to 1,
                    "Science fiction" to 4,
                )

                slices.map { it.name to it.books } shouldContainExactly listOf(
                    "Fantasy" to 5,
                    "Science fiction" to 4,
                    "Mystery" to 3,
                    "Horror" to 2,
                    "Other" to 2,
                )
            }

            it("marks only the last slice as Other") {
                val slices = slicesOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "E" to 1)

                slices.map { it.rank } shouldContainExactly listOf(0, 1, 2, 3, null)
            }
        }

        it("puts the largest genre first") {
            slicesOf("Horror" to 2, "Fantasy" to 5, "Mystery" to 3).map { it.name } shouldContainExactly
                listOf("Fantasy", "Mystery", "Horror")
        }

        context("when genres tie") {

            it("orders them by name") {
                slicesOf("mystery" to 2, "Horror" to 2, "Fantasy" to 5, "dystopian" to 2).map { it.name } shouldContainExactly
                    listOf("Fantasy", "dystopian", "Horror", "mystery")
            }

            it("folds the later names into Other") {
                val slices = slicesOf("E" to 1, "D" to 1, "C" to 1, "B" to 1, "A" to 1)

                slices.map { it.name } shouldContainExactly listOf("A", "B", "C", "D", "Other")
            }
        }

        it("leaves out a genre with no books") {
            slicesOf("Fantasy" to 3, "Horror" to 0).map { it.name } shouldContainExactly listOf("Fantasy")
        }

        it("gives each slice its books over the total across all genres") {
            // 10 books in all: 4, 3, 1, 1 and the fold's 1.
            val slices = slicesOf("A" to 4, "B" to 3, "C" to 1, "D" to 1, "E" to 1)

            slices.map { it.percent } shouldContainExactly listOf(40, 30, 10, 10, 10)
        }

        context("when no genre has any books") {

            it("has none") {
                timeSplit(randomStatsSummary().copy(genreShares = emptyList())).slices shouldBe emptyList()
            }
        }
    }

    describe("whole percents") {

        it("add up to exactly 100, whatever the counts") {
            checkAll(seeded(), Arb.list(Arb.long(0L..1_000_000L), 1..8)) { counts ->
                val percents = wholePercents(counts + randomLong(1L..1_000L))

                percents.sum() shouldBe 100
            }
        }

        context("when three counts are equal") {

            it("gives the leftover point to the first") {
                wholePercents(listOf(1L, 1L, 1L)) shouldContainExactly listOf(34, 33, 33)
            }
        }

        it("gives the leftover points to the largest remainders") {
            // 16.6, 33.3 and 50.1 round down to 16, 33 and 50; the 0.6 is the largest remainder.
            wholePercents(listOf(166L, 333L, 501L)) shouldContainExactly listOf(17, 33, 50)
        }

        context("when the total is zero") {

            it("is zero for each count") {
                wholePercents(listOf(0L, 0L)) shouldContainExactly listOf(0, 0)
            }
        }
    }

    describe("the tagged count") {

        it("is the range's books with a genre, with thousands separated") {
            timeSplit(randomStatsSummary().copy(genreTaggedBooks = 1_167)).tagged shouldBe "1,167"
        }
    }

    describe("the untagged note") {

        it("counts the active books without a genre") {
            timeSplit(randomStatsSummary().copy(booksActive = 8, genreTaggedBooks = 6)).untaggedNote shouldBe
                "+2 books without a genre"
        }

        context("when one book has no genre") {

            it("counts it in the singular") {
                timeSplit(randomStatsSummary().copy(booksActive = 7, genreTaggedBooks = 6)).untaggedNote shouldBe
                    "+1 book without a genre"
            }
        }

        context("when every active book has a genre") {

            it("is not shown, however many more tagged books than active ones there are") {
                checkAll(seeded(iterations = 10), Arb.int(0..50)) { extra ->
                    val active = randomInt(0..50)

                    timeSplit(randomStatsSummary().copy(booksActive = active, genreTaggedBooks = active + extra))
                        .untaggedNote.shouldBeNull()
                }
            }
        }
    }

    describe("the reading and listening split") {

        it("shares the time out in whole percents") {
            // 36 minutes read and 9 hours 24 minutes listened.
            timeSplit(randomStatsSummary().copy(readingSeconds = 2_160L, listeningSeconds = 33_840L)).split shouldBe
                ReadListenSplit(read = 6, listened = 94)
        }

        context("when the range has only reading") {

            it("is all reading") {
                timeSplit(randomStatsSummary().copy(readingSeconds = randomLong(1L..100_000L), listeningSeconds = 0L))
                    .split shouldBe ReadListenSplit(read = 100, listened = 0)
            }
        }

        context("when the range has no time") {

            it("is not shown") {
                timeSplit(randomStatsSummary().copy(readingSeconds = 0L, listeningSeconds = 0L)).split.shouldBeNull()
            }
        }
    }

    describe("the donut's summary") {

        it("counts the tagged books and reads each slice with its share") {
            val split = timeSplit(genresOf("Horror" to 3, "Fantasy" to 3).copy(genreTaggedBooks = 6))

            split.donutSummary shouldBe "Genres of 6 tagged books. Fantasy 50%, Horror 50%."
        }

        context("when one book is tagged") {

            it("counts it in the singular") {
                val split = timeSplit(genresOf("Fantasy" to 1).copy(genreTaggedBooks = 1))

                split.donutSummary shouldBe "Genres of 1 tagged book. Fantasy 100%."
            }
        }
    }
})
