package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.series.SeriesProgress
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private fun book(uuid: String, seriesIndex: String?, title: String = randomString()): Book =
    randomBook().copy(uniqueIdentifier = uuid, seriesIndex = seriesIndex, title = title)

private fun series(
    books: List<Book>,
    next: String,
    read: Set<String> = emptySet(),
    started: Set<String> = emptySet(),
) = SeriesProgress(randomLong(), randomString(), books, read, started, next)

class SeriesWidgetTest : DescribeSpec({

    val one = book("a", "1")
    val two = book("b", "2", title = "Caliban's War")
    val three = book("c", "3")

    describe("a series' row") {

        it("has a segment for each book, the read ones filled") {
            seriesRow(series(listOf(one, two, three), next = "b", read = setOf("a", "c"))).segments shouldBe
                listOf(true, false, true)
        }

        it("names the next book by its number and title") {
            val row = seriesRow(series(listOf(one, two, three), next = "b"))

            listOf(row.nextNumber, row.nextTitle) shouldBe listOf("2", "Caliban's War")
        }

        it("numbers a next book with no series number by its place in the series") {
            val unnumbered = book("b", seriesIndex = null)

            seriesRow(series(listOf(one, unnumbered), next = "b")).nextNumber shouldBe "2"
        }

        context("when the next book hasn't been opened") {
            // Scenario: home-widgets › Next book not started
            it("offers Start") {
                seriesRow(series(listOf(one, two), next = "b", read = setOf("a"))).control shouldBe SeriesControl.Start
            }
        }

        context("when the next book has a position") {
            it("offers Resume") {
                seriesRow(series(listOf(one, two), next = "b", read = setOf("a"), started = setOf("a", "b"))).control shouldBe
                    SeriesControl.Resume
            }
        }

        it("keeps the next book, which the control opens") {
            seriesRow(series(listOf(one, two), next = "b")).nextBook shouldBe two
        }
    }

    describe("where the series control sends the reader") {
        fun withFormats(vararg formats: String) = randomBook().copy(formats = formats.toList(), bookFiles = emptyList())


        it("is the reader for a book with an epub, even when it has an audiobook too") {
            seriesOpenFor(withFormats("epub", "m4b")) shouldBe SeriesOpen.Reader
        }

        it("is the player for a book that is only an audiobook") {
            seriesOpenFor(withFormats("m4b")) shouldBe SeriesOpen.Player
        }

        it("is the player for a book whose only ebook is one the reader can't open, such as a pdf") {
            seriesOpenFor(withFormats("pdf", "m4b")) shouldBe SeriesOpen.Player
        }

        it("is the book's page for a book whose only format is one neither the reader nor the player opens") {
            seriesOpenFor(withFormats("cbz")) shouldBe SeriesOpen.BookDetail
        }

        it("is the book's page for a book with no format, such as one the library only wants") {
            seriesOpenFor(withFormats()) shouldBe SeriesOpen.BookDetail
        }
    }

    describe("the series a widget shows") {
        it("is one up to 3×1 and two at 2×2 and 3×2") {
            WidgetSize.entries.associateWith { seriesRowCount(it) } shouldBe mapOf(
                WidgetSize.OneByOne to 1,
                WidgetSize.TwoByOne to 1,
                WidgetSize.ThreeByOne to 1,
                WidgetSize.TwoByTwo to 2,
                WidgetSize.ThreeByTwo to 2,
            )
        }

        it("has the Start or Resume control at 3×1 and 3×2 only") {
            WidgetSize.entries.filter { showsSeriesControl(it) } shouldBe listOf(WidgetSize.ThreeByOne, WidgetSize.ThreeByTwo)
        }
    }
})
