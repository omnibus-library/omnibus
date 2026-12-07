package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.randomFinishedBook
import com.omnibus.omnibus.testing.randomInt
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class RecentlyFinishedTest : DescribeSpec({

    describe("the rows") {

        context("when the reader has finished more than four books") {

            it("lists the first four, in the server's order") {
                val books = List(randomInt(5..12)) { randomFinishedBook() }

                recentlyFinished(books).map { it.book } shouldContainExactly books.take(4)
            }
        }

        context("when the reader has finished up to four books") {

            it("lists them all, in the server's order, for each count from none to four") {
                checkAll(Exhaustive.of(0, 1, 2, 3, 4)) { count ->
                    val books = List(count) { randomFinishedBook() }

                    recentlyFinished(books).map { it.book } shouldContainExactly books
                }
            }
        }
    }

    describe("what a row shows at its end") {

        it("is the rating to the nearest half star, for each of these ratings") {
            checkAll(Exhaustive.of(1.5 to 1.5f, 4.0 to 4f, 5.0 to 5f, 0.5 to 0.5f, 4.3 to 4.5f, 7.0 to 5f)) { (rating, stars) ->
                finishedRow(randomFinishedBook().copy(rating = rating)).rating shouldBe FinishedRating.Stars(stars)
            }
        }

        context("when the reader hasn't rated the book") {

            it("is a dash") {
                finishedRow(randomFinishedBook().copy(rating = null)).rating shouldBe FinishedRating.Text("–")
            }
        }

        context("when the rating rounds to no stars or isn't a number") {

            it("is a dash, for each of these ratings") {
                checkAll(Exhaustive.of(0.0, 0.2, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) { rating ->
                    finishedRow(randomFinishedBook().copy(rating = rating)).rating shouldBe FinishedRating.Text("–")
                }
            }
        }
    }

    describe("what a screen reader says") {

        it("reads the title, the author and the rating") {
            val book = randomFinishedBook().copy(title = "The Hunger Games", author = "Suzanne Collins", rating = 4.0)

            finishedRow(book).description shouldBe "The Hunger Games, Suzanne Collins, rated 4 out of 5"
        }

        it("reads a half star as a decimal") {
            val book = randomFinishedBook().copy(title = "Dune", author = "Frank Herbert", rating = 4.5)

            finishedRow(book).description shouldBe "Dune, Frank Herbert, rated 4.5 out of 5"
        }

        context("when the reader hasn't rated the book") {

            it("says it is not rated") {
                val book = randomFinishedBook().copy(title = "Reaper", author = "Leigh Bardugo", rating = null)

                finishedRow(book).description shouldBe "Reaper, Leigh Bardugo, not rated"
            }
        }

        context("when the book has no author") {

            it("leaves the author out") {
                val book = randomFinishedBook().copy(title = "Beowulf", author = null, rating = 3.0)

                finishedRow(book).description shouldBe "Beowulf, rated 3 out of 5"
            }
        }
    }
})
