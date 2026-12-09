package com.omnibus.omnibus.feature.bookdetail.files.details

import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.BookFile
import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.library.randomBookFile
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.util.Locale
import java.util.TimeZone

private val WORDING = DetailsWording(
    seriesBook = { name, index -> "$name, book $index" },
    unknownLanguage = "Unknown",
)

/** A file of [format] named [stem], [ordinal] in its format. */
private fun file(stem: String, format: String, ordinal: Int = 0): BookFile =
    randomBookFile().copy(filename = stem, format = format, ordinal = ordinal)

/** A book with one file and none of the details the list reads. */
private fun bareBook(): Book = randomBook().copy(
    bookFiles = listOf(file("hound", "EPUB")),
    publisher = null,
    publishedDate = null,
    series = null,
    seriesIndex = null,
    language = null,
    isbn13 = null,
    addedAt = null,
)

private fun items(book: Book) = bookDetailItems(book, Locale.US, TimeZone.getTimeZone("UTC"), WORDING)

class BookDetailRowsTest : DescribeSpec({

    describe("which rows the Details list shows") {

        context("when the book has every detail") {
            it("#114 AC1/AC5: shows all seven rows in order, each with its own value") {
                val rows = items(
                    bareBook().copy(
                        publisher = "Spencer Blackett",
                        publishedDate = "1890-02-01",
                        series = "Sherlock Holmes",
                        seriesIndex = "2",
                        language = "en",
                        isbn13 = "9780141034357",
                        addedAt = "2026-10-02T09:30:00Z",
                    ),
                )

                rows.map { it.row } shouldBe DetailRow.entries.toList()
                rows.map { it.value } shouldBe listOf(
                    "Spencer Blackett",
                    "February 1, 1890",
                    "Sherlock Holmes, book 2",
                    "English",
                    "9780141034357",
                    "October 2, 2026",
                    "hound.epub",
                )
            }
        }

        context("when the book has no details") {
            it("#114 AC1/AC5: shows only the Files row") {
                items(bareBook()) shouldBe listOf(DetailItem(DetailRow.Files, "hound.epub"))
            }
        }

        context("when the details are blank") {
            it("#114 AC1: shows no rows") {
                val book = bareBook().copy(
                    bookFiles = listOf(file("  ", "EPUB")),
                    publisher = "  ",
                    publishedDate = "",
                    series = " ",
                    seriesIndex = "3",
                    language = " ",
                    isbn13 = "",
                    addedAt = "   ",
                )

                items(book) shouldBe emptyList()
            }
        }

        context("when a value has space around it") {
            it("#114 AC1: trims it") {
                items(bareBook().copy(publisher = "  Tor Books \n")).first().value shouldBe "Tor Books"
            }
        }
    }

    describe("the Files row") {

        fun files(vararg files: BookFile) =
            items(bareBook().copy(bookFiles = files.toList())).firstOrNull { it.row == DetailRow.Files }?.lines

        context("when the book holds an ebook and an audiobook") {
            it("lists both, EPUB first, each with its extension") {
                files(file("Piranesi", "M4B"), file("Piranesi", "EPUB")) shouldBe listOf("Piranesi.epub", "Piranesi.m4b")
            }
        }

        context("when an audiobook comes in parts") {
            it("lists them in part order") {
                files(file("Part 3", "MP3", 2), file("Part 1", "MP3", 0), file("Part 2", "MP3", 1)) shouldBe
                    listOf("Part 1.mp3", "Part 2.mp3", "Part 3.mp3")
            }
        }

        context("when formats differ only in case") {
            it("groups them together and lowercases the extension") {
                files(file("b", "Epub", 1), file("c", "PDF"), file("a", "epub", 0)) shouldBe
                    listOf("a.epub", "b.epub", "c.pdf")
            }
        }

        context("when the book has no file") {
            it("makes no row") {
                files() shouldBe null
            }
        }

        context("when the value is copied") {
            it("holds one name per line") {
                DetailItem(DetailRow.Files, listOf("a.epub", "a.m4b")).value shouldBe "a.epub\na.m4b"
            }
        }
    }

    describe("the series wording") {

        fun seriesValue(series: String?, index: String?) =
            items(bareBook().copy(series = series, seriesIndex = index)).firstOrNull { it.row == DetailRow.Series }?.value

        context("when the number is blank") {
            it("#114 AC5: reads as the name alone") {
                val series = randomString()

                seriesValue(series, "  ") shouldBe series
            }
        }

        context("when the series has no name") {
            it("#114 AC5: makes no row") {
                seriesValue(null, "2") shouldBe null
            }
        }
    }
})
