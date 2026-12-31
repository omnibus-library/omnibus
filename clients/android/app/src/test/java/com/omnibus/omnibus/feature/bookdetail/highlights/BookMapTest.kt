package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.bookprogress.ChapterListEntry
import com.omnibus.omnibus.data.bookprogress.listeningRecord
import com.omnibus.omnibus.data.bookprogress.readingRecord
import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.randomHighlight
import com.omnibus.omnibus.data.library.ProgressRecord
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

private fun entry(title: String, spine: Int, percent: Number): MapChapter =
    randomMapChapter().copy(title = title, percent = percent.toDouble(), spineIndex = spine, anchorPath = null)

private fun epub(vararg entries: MapChapter) = BookStructure(MapFormat.Epub, entries.toList())

private fun outline(vararg entries: MapChapter) = BookStructure(MapFormat.Pdf, entries.toList())

private fun list(spineCount: Int, vararg chapters: Pair<String, Int>) = BookChapterListResult.Success(
    hasText = true,
    spineCount = spineCount,
    chapters = chapters.map { (title, spine) -> ChapterListEntry(title, spine) },
)

private fun aHighlight(id: Long, location: String? = null, spine: Int? = null): Highlight =
    randomHighlight().copy(id = id, location = location, spineIndex = spine, createdAtMillis = id)

/** A highlight in spine document [spine], [at] steps into it. */
private fun onSpine(id: Long, spine: Int, at: Int = 2): Highlight =
    aHighlight(id, "epubcfi(/6/${(spine + 1) * 2}!/4/$at,/1:0,/1:5)", spine)

private fun onPage(id: Long, page: Int): Highlight = aHighlight(id, "pdf:$page", page)

private fun List<Highlight>.ids() = map { it.id }

/** The structure of a PDF whose outline the server lists out of page order, the Index first. */
private val unorderedOutline = list(300, "Index" to 290, "Chapter I" to 10, "Chapter II" to 100)

private fun mapOfUnorderedOutline(highlights: List<Highlight>): BookMap {
    val structure = bookStructure(toc = null, list = unorderedOutline, hasEbook = false)
    return buildBookMap(highlights, checkNotNull(structure) { "the outline should give a structure" })
}

/** A 40-chapter map holding `counts[i]` highlights in chapter `i`, plus [unplaced] outside the columns. */
private fun aMap(counts: Map<Int, Int>, unplaced: Int = 0): BookMap {
    fun some(n: Int, base: Long) = List(n) { aHighlight(base + it) }
    return BookMap(
        columns = List(40) { index ->
            MapColumn(index, "Chapter ${index + 1}", weight = 2.5, highlights = some(counts[index] ?: 0, index * 1000L))
        },
        marks = MapMarks.Dots,
        unplaced = some(unplaced, 99_000),
        pdfPages = emptyList(),
    )
}

class BookMapTest : DescribeSpec({

    describe("choosing the book's structure") {
        context("when the alignment gives a table of contents of two or more entries") {
            it("uses it, in a book with a PDF too") {
                val chapters = listOf(entry("One", 0, 0), entry("Two", 4, 50))

                bookStructure(chapters, list(300), hasEbook = true) shouldBe BookStructure(MapFormat.Epub, chapters)
            }

            it("needs no chapter list") {
                val chapters = listOf(entry("One", 0, 0), entry("Two", 4, 50))

                bookStructure(chapters, list = null, hasEbook = true) shouldBe BookStructure(MapFormat.Epub, chapters)
            }
        }

        context("when the alignment has none") {
            it("uses the chapters route's table of contents") {
                val structure = bookStructure(null, list(10, "One" to 0, "Two" to 5), hasEbook = true)

                structure?.format shouldBe MapFormat.Epub
                structure?.chapters?.map { it.title } shouldBe listOf("One", "Two")
            }

            it("falls back to one equal section per spine document") {
                val structure = checkNotNull(bookStructure(emptyList(), list(12), hasEbook = true))

                structure.format shouldBe MapFormat.Epub
                structure.chapters.map { it.title } shouldBe (1..12).map { "Section $it" }
                structure.chapters.map { it.spineIndex } shouldBe (0..11).toList()
                structure.chapters[6].percent shouldBe 50.0
                structure.chapters[11].percent shouldBe (91.67 plusOrMinus 0.01)
            }
        }

        context("when the EPUB table of contents has one entry") {
            it("falls back to sections") {
                val structure = checkNotNull(bookStructure(listOf(entry("Book", 0, 0)), list(8), hasEbook = true))

                structure.format shouldBe MapFormat.Epub
                structure.chapters.size shouldBe 8
                structure.chapters[0].title shouldBe "Section 1"
            }
        }

        context("when the book is a PDF") {
            it("uses its outline") {
                val structure = bookStructure(
                    toc = null,
                    list = list(200, "Cover" to 0, "Chapter I" to 50, "Chapter II" to 150),
                    hasEbook = false,
                )

                structure shouldBe outline(entry("Cover", 0, 0), entry("Chapter I", 50, 25), entry("Chapter II", 150, 75))
            }

            it("orders the outline by page") {
                val structure = bookStructure(null, unorderedOutline, hasEbook = false)

                structure?.chapters?.map { it.title } shouldBe listOf("Chapter I", "Chapter II", "Index")
            }

            it("uses 25-page ranges without an outline") {
                val structure = checkNotNull(bookStructure(null, list(210), hasEbook = false))

                structure.format shouldBe MapFormat.Pdf
                structure.chapters.size shouldBe 9
                structure.chapters[0].title shouldBe "Pages 1–25"
                structure.chapters[0].spineIndex shouldBe 0
                structure.chapters[1].title shouldBe "Pages 26–50"
                structure.chapters[8].title shouldBe "Pages 201–210"
                structure.chapters[8].spineIndex shouldBe 200
            }

            it("falls back to page ranges for an outline with one entry") {
                val structure = checkNotNull(bookStructure(null, list(300, "Book" to 0), hasEbook = false))

                structure.format shouldBe MapFormat.Pdf
                structure.chapters.size shouldBe 12
                structure.chapters[0].title shouldBe "Pages 1–25"
            }
        }

        context("when the book has no text") {
            it("gives no structure") {
                val noText = BookChapterListResult.Success(hasText = false, spineCount = 0, chapters = emptyList())

                bookStructure(null, noText, hasEbook = false) shouldBe null
            }
        }

        context("when the book is one document") {
            it("gives no structure, for a one-section EPUB and a 20-page PDF alike") {
                checkAll(Exhaustive.of(list(1) to true, list(20) to false)) { (chapters, hasEbook) ->
                    bookStructure(emptyList(), chapters, hasEbook) shouldBe null
                }
            }
        }
    }

    describe("placing highlights on the map") {
        it("puts a highlight before the first entry in the first column") {
            val map = buildBookMap(listOf(onSpine(1, 0)), epub(entry("A", 4, 0), entry("B", 8, 50)))

            map.columns[0].highlights.ids() shouldBe listOf(1L)
            map.unplaced shouldBe emptyList()
        }

        it("splits one spine document's width evenly between its entries") {
            val structure = epub(entry("A", 1, 0), entry("B", 2, 40), entry("C", 2, 40), entry("D", 3, 80))

            buildBookMap(emptyList(), structure).columns.map { it.weight } shouldBe listOf(40.0, 20.0, 20.0, 20.0)
        }

        it("titles an untitled entry by its section") {
            val map = buildBookMap(emptyList(), epub(entry("A", 0, 0), entry("   ", 6, 50)))

            map.columns.map { it.title } shouldBe listOf("A", "Section 7")
        }

        it("keeps each column's highlights in book order") {
            val map = buildBookMap(listOf(onSpine(1, 2, 10), onSpine(2, 2, 2)), epub(entry("A", 2, 0), entry("B", 6, 50)))

            map.columns[0].highlights.ids() shouldBe listOf(2L, 1L)
        }

        it("lists a PDF highlight in an EPUB book under PDF pages") {
            val map = buildBookMap(listOf(onPage(1, 3)), epub(entry("A", 0, 0), entry("B", 4, 50)))

            map.pdfPages.ids() shouldBe listOf(1L)
            map.columns.flatMap { it.highlights } shouldBe emptyList()
        }

        context("when a highlight has no readable place") {
            it("lists it under unplaced, with no anchor or an unreadable one") {
                checkAll(Exhaustive.of(aHighlight(1), aHighlight(1, "chapter 4, paragraph 2"))) { highlight ->
                    val map = buildBookMap(listOf(highlight), epub(entry("A", 0, 0), entry("B", 4, 50)))

                    map.unplaced.ids() shouldBe listOf(1L)
                    map.columns.flatMap { it.highlights } shouldBe emptyList()
                }
            }
        }

        context("when the map is a PDF's") {
            it("places a highlight in the outline entry covering its page") {
                val structure = outline(entry("Cover", 0, 0), entry("Chapter I", 5, 25), entry("Chapter II", 9, 50))

                val map = buildBookMap(listOf(onPage(1, 7), onPage(2, 9)), structure)

                map.columns[1].highlights.ids() shouldBe listOf(1L)
                map.columns[2].highlights.ids() shouldBe listOf(2L)
            }

            it("places a highlight before the first outline entry in the first column") {
                val map = buildBookMap(
                    listOf(onPage(1, 2)),
                    outline(entry("Chapter I", 5, 25), entry("Chapter II", 9, 50)),
                )

                map.columns[0].highlights.ids() shouldBe listOf(1L)
            }

            it("lists an EPUB anchor under unplaced") {
                val map = buildBookMap(
                    listOf(onSpine(1, 3)),
                    outline(entry("Chapter I", 0, 0), entry("Chapter II", 9, 50)),
                )

                map.unplaced.ids() shouldBe listOf(1L)
            }
        }

        context("when the outline was listed out of page order") {
            it("places a highlight in the last entry") {
                val map = mapOfUnorderedOutline(listOf(onPage(1, 295)))

                map.columns.single { it.highlights.isNotEmpty() }.title shouldBe "Index"
            }

            it("gives every column a share of the map") {
                mapOfUnorderedOutline(emptyList()).columns.all { it.weight > 0 } shouldBe true
            }
        }
    }

    describe("choosing dots or bars") {
        val structure = epub(entry("A", 0, 0), entry("B", 4, 50))
        fun crowd(n: Int) = List(n) { onSpine(it + 1L, 0) }

        context("when the busiest column holds the limit") {
            it("draws dots") {
                buildBookMap(crowd(DOT_LIMIT), structure).marks shouldBe MapMarks.Dots
            }
        }

        context("when the busiest column holds one more than the limit") {
            it("draws bars") {
                buildBookMap(crowd(DOT_LIMIT + 1), structure).marks shouldBe MapMarks.Bars
            }
        }

        context("when only unplaced highlights are crowded") {
            it("draws dots") {
                val unplaced = List(DOT_LIMIT + 5) { aHighlight(it + 1L) }

                buildBookMap(unplaced, structure).marks shouldBe MapMarks.Dots
            }
        }
    }

    describe("choosing which chapters start open") {
        // The reader is in chapter 28, column 27; highlights sit in chapters 27 and 29.
        val reader = 27

        context("when the book has 29 highlights") {
            it("opens every chapter with highlights") {
                initialOpenChapters(aMap(mapOf(26 to 15, 28 to 14)), reader) shouldBe setOf(26, 28)
            }
        }

        context("when the book has 30 or more highlights") {
            it("opens only the nearest chapter at or before the reader") {
                checkAll(Exhaustive.of(30, 31)) { total ->
                    initialOpenChapters(aMap(mapOf(26 to 15, 28 to total - 15)), reader) shouldBe setOf(26)
                }
            }

            context("when every highlight is after the reader") {
                it("opens the first chapter with highlights") {
                    initialOpenChapters(aMap(mapOf(30 to 20, 35 to 15)), reader) shouldBe setOf(30)
                }
            }

            context("when the position is unknown") {
                it("opens the first chapter with highlights") {
                    initialOpenChapters(aMap(mapOf(26 to 15, 28 to 15)), null) shouldBe setOf(26)
                }
            }

            it("counts unplaced highlights toward 30") {
                initialOpenChapters(aMap(mapOf(26 to 10, 28 to 10), unplaced = 10), reader) shouldBe setOf(26)
            }

            context("when no chapter holds highlights") {
                it("opens nothing") {
                    initialOpenChapters(aMap(emptyMap(), unplaced = 40), reader) shouldBe emptySet()
                }
            }
        }
    }

    describe("listing the chapter rows") {
        it("leads with the open chapter and folds the rest in book order") {
            val rows = chapterRows(aMap((0 until 28).associateWith { 2 }), setOf(27))

            rows.lead.map { it.index } shouldBe listOf(27)
            rows.folded.map { it.index } shouldBe (0..26).toList()
        }

        context("when every chapter is open") {
            val rows = chapterRows(aMap(mapOf(2 to 3, 5 to 3, 9 to 3)), setOf(2, 5, 9))

            it("lists every chapter in book order") {
                rows.lead.map { it.index } shouldBe listOf(2, 5, 9)
            }

            it("folds nothing") {
                rows.folded shouldBe emptyList()
            }
        }
    }

    describe("placing the reader's marker") {
        val spread = epub(entry("One", 0, 0), entry("Two", 1, 25), entry("Three", 2, 50), entry("Four", 3, 75))
        fun listening(percent: Double?, clock: Long): ProgressRecord =
            listeningRecord(10.0, clock).copy(progressPercent = percent)

        it("puts the marker in the chapter the reading position's CFI is in") {
            val records = listOf(readingRecord(62.5, 1, cfi = "epubcfi(/6/6!/4/2)"))

            readerMark(spread, records) shouldBe ReaderMark(column = 2, fill = 50.0, percent = 63)
        }

        context("when nothing was read") {
            it("puts the marker in the column a listening percent falls in") {
                readerMark(spread, listOf(listening(40.0, 1))) shouldBe ReaderMark(column = 1, fill = 60.0, percent = 40)
            }
        }

        context("when listening is newer than the reading CFI") {
            it("places the marker by the listening percent, after or before the CFI's chapter") {
                checkAll(
                    Exhaustive.of(
                        90.0 to ReaderMark(column = 3, fill = 60.0, percent = 90),
                        10.0 to ReaderMark(column = 0, fill = 40.0, percent = 10),
                    ),
                ) { (percent, mark) ->
                    val records = listOf(readingRecord(55.0, 1, cfi = "epubcfi(/6/6!/4/2)"), listening(percent, 2))

                    readerMark(spread, records) shouldBe mark
                }
            }
        }

        context("when reading is newer than listening") {
            it("places the marker by the reading CFI") {
                val records = listOf(readingRecord(62.5, 2, cfi = "epubcfi(/6/6!/4/2)"), listening(10.0, 1))

                readerMark(spread, records) shouldBe ReaderMark(column = 2, fill = 50.0, percent = 63)
            }
        }

        context("when the CFI's chapter is not the one the percent falls in") {
            it("keeps the fill within 0 to 100") {
                checkAll(Exhaustive.of("epubcfi(/6/8!/4/2)" to 0.0, "epubcfi(/6/4!/4/2)" to 100.0)) { (cfi, fill) ->
                    readerMark(spread, listOf(readingRecord(60.0, 1, cfi = cfi)))?.fill shouldBe fill
                }
            }
        }

        context("when no position has a percent") {
            it("gives no marker, with no records or a record without a percent") {
                checkAll(Exhaustive.of(emptyList(), listOf(readingRecord(null, 1)))) { records ->
                    readerMark(spread, records) shouldBe null
                }
            }
        }
    }

    describe("numbering the map's columns") {
        it("numbers every column of a map of up to 12") {
            numberedColumns(listOf(30.0, 12.0, 15.0, 11.0, 14.0, 9.0, 9.0)) shouldBe (0..6).toSet()
        }

        context("when a column is too narrow to hold its number") {
            it("leaves it without one") {
                numberedColumns(listOf(40.0, 2.0, 30.0, 28.0)) shouldBe setOf(0, 2, 3)
            }
        }

        it("always numbers the first and last columns, however narrow") {
            numberedColumns(listOf(1.0, 2.0, 96.0, 1.0)) shouldBe setOf(0, 2, 3)
        }

        it("gives a two-digit number twice the room") {
            val narrow = List(12) { 6.0 }
            val roomy = narrow.mapIndexed { i, w -> if (i == 9) 8.0 else w }

            (9 in numberedColumns(narrow)) shouldBe false
            (9 in numberedColumns(roomy)) shouldBe true
        }

        it("numbers only the first and last columns of a map of more than 12") {
            numberedColumns(List(13) { 100.0 / 13 }) shouldBe setOf(0, 12)
        }
    }

    describe("mixing the colours of a chapter's highlights") {
        it("counts each colour in the palette's order and leaves out the unused ones") {
            val colors = listOf(
                HighlightColor.Blue, HighlightColor.Amber, HighlightColor.Blue,
                HighlightColor.Violet, HighlightColor.Amber, HighlightColor.Blue,
            )

            colorMix(colors.mapIndexed { i, color -> aHighlight(i.toLong()).copy(color = color) }) shouldBe listOf(
                ColorCount(HighlightColor.Amber, 2),
                ColorCount(HighlightColor.Blue, 3),
                ColorCount(HighlightColor.Violet, 1),
            )
        }
    }
})
