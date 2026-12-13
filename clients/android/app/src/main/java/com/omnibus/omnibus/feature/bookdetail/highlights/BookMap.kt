package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.feature.bookdetail.progress.newestRecord
import kotlin.math.roundToInt

/** The map draws dots until a column holds more highlights than this, then bars. */
internal const val DOT_LIMIT = 12

/** Under this many highlights in a book, every chapter that has some starts open. */
internal const val OPEN_ALL_BELOW = 30

/** The pages in one column of a PDF without an outline. */
internal const val PAGES_PER_RANGE = 25

/** A map needs at least this many columns; fewer is a single-document book. */
private const val MIN_COLUMNS = 2

/** Up to this many columns each is numbered where its number fits; past it only the first and last are. */
private const val NUMBER_EVERY_COLUMN_UP_TO = 12

/** How much of the map, in percent, each digit of a column's number needs under it. */
private const val WEIGHT_PER_DIGIT = 4

/** Which book file the map's columns come from. */
enum class MapFormat { Epub, Pdf }

/**
 * One source of a column.
 *
 * @property percent Where the entry starts in the book, 0 to 100.
 * @property spineIndex The spine document (an EPUB) or page (a PDF) the entry starts in.
 * @property anchorPath The CFI step path of the start inside that document, set when another entry shares it.
 */
data class MapChapter(val title: String, val percent: Double, val spineIndex: Int, val anchorPath: String?)

/** The book's columns, every fallback already turned into entries. */
data class BookStructure(val format: MapFormat, val chapters: List<MapChapter>)

/**
 * One column of the map.
 *
 * @property index The 0-based column, the key for open state.
 * @property weight This column's share of the map; every column's weight sums to 100.
 * @property highlights The column's highlights in book order.
 */
data class MapColumn(val index: Int, val title: String, val weight: Double, val highlights: List<Highlight>)

/** How the map marks its columns: a dot per highlight, or a bar per column. */
enum class MapMarks { Dots, Bars }

/**
 * The map with every highlight placed.
 *
 * @property unplaced Highlights with no readable place, in book order.
 * @property pdfPages PDF-anchored highlights in a book whose map is the EPUB's, in book order.
 */
data class BookMap(
    val columns: List<MapColumn>,
    val marks: MapMarks,
    val unplaced: List<Highlight>,
    val pdfPages: List<Highlight>,
)

/**
 * Where the reader is on the map.
 *
 * @property column The 0-based column the position is in.
 * @property fill How far through that column the marker sits, 0 to 100.
 * @property percent The whole-book percent, rounded, for "You · N%".
 */
data class ReaderMark(val column: Int, val fill: Double, val percent: Int)

/** The chapter rows to list: [lead] open at the top, and [folded] behind one expandable row. */
data class ChapterRowsSplit(val lead: List<MapColumn>, val folded: List<MapColumn>)

/** How many highlights have [color]. */
data class ColorCount(val color: HighlightColor, val count: Int)

// shortcut: the generated titles are English, as the web's; move them to resources when the app is translated.
private fun entry(title: String, spineIndex: Int, spineCount: Int) =
    MapChapter(title, spineIndex.toDouble() / spineCount * 100, spineIndex, anchorPath = null)

private fun sections(count: Int) = List(count) { entry("Section ${it + 1}", it, count) }

private fun pageRanges(pageCount: Int): List<MapChapter> =
    List((pageCount + PAGES_PER_RANGE - 1) / PAGES_PER_RANGE) { range ->
        val first = range * PAGES_PER_RANGE
        entry("Pages ${first + 1}–${minOf(first + PAGES_PER_RANGE, pageCount)}", first, pageCount)
    }

/**
 * The columns for a book: the alignment's table of contents [toc], else the chapters route's table of contents or
 * outline from [list], else one section per spine document (an EPUB) or 25-page ranges (a PDF). Each needs two entries to
 * count. Null for a book with no text or a single document, which gets no map. [list] is null when [toc] made reading
 * it unnecessary.
 */
internal fun bookStructure(toc: List<MapChapter>?, list: BookChapterListResult.Success?, hasEbook: Boolean): BookStructure? {
    if (toc != null && toc.size >= MIN_COLUMNS) return BookStructure(MapFormat.Epub, toc)
    if (list == null || !list.hasText) return null
    // The server prefers the EPUB, so a book with one has the EPUB's list; an outline may arrive out of page order.
    val listed = list.chapters.sortedBy { it.spineIndex }.map { entry(it.title, it.spineIndex, list.spineCount) }
    val fallback = if (hasEbook) sections(list.spineCount) else pageRanges(list.spineCount)
    val chapters = if (listed.size >= MIN_COLUMNS) listed else fallback
    if (chapters.size < MIN_COLUMNS) return null
    return BookStructure(if (hasEbook) MapFormat.Epub else MapFormat.Pdf, chapters)
}

private data class Segment(val weight: Double, val fill: Double)

/**
 * One segment per chapter, weighted by its length, with [percent] of the book read. A first chapter that opens late
 * still starts at the start of the book.
 */
private fun chapterSegments(chapters: List<MapChapter>, percent: Double): List<Segment> {
    val starts = chapters.mapIndexed { i, c -> if (i == 0) 0.0 else c.percent }
    val current = if (percent >= 100) -1 else starts.indexOfLast { it <= percent }
    return starts.mapIndexed { i, start ->
        val weight = (starts.getOrNull(i + 1) ?: 100.0) - start
        when {
            percent >= 100 || i < current -> Segment(weight, 100.0)
            i > current -> Segment(weight, 0.0)
            else -> Segment(weight, if (weight > 0) (percent - start) / weight * 100 else 100.0)
        }
    }
}

/** Each chapter's share of the map, with entries opening in one spine document sharing its span evenly. */
private fun columnWeights(chapters: List<MapChapter>): List<Double> {
    val own = chapterSegments(chapters, 100.0).map { it.weight }
    val runs = mutableListOf<MutableList<Double>>()
    chapters.forEachIndexed { i, chapter ->
        val run = runs.lastOrNull()
        if (run != null && chapters[i - 1].spineIndex == chapter.spineIndex) run += own[i] else runs += mutableListOf(own[i])
    }
    return runs.flatMap { run -> List(run.size) { run.sum() / run.size } }
}

private sealed interface Place {
    data class Column(val index: Int) : Place
    data object PdfPages : Place
    data object Unplaced : Place
}

private fun placeIn(anchor: String?, structure: BookStructure): Place {
    if (anchor == null) return Place.Unplaced
    val page = pdfAnchorPage(anchor)
    if (structure.format == MapFormat.Pdf) {
        if (page == null) return Place.Unplaced
        return Place.Column(maxOf(structure.chapters.indexOfLast { it.spineIndex <= page }, 0))
    }
    if (page != null) return Place.PdfPages
    if (cfiSpineOrdinal(anchor) == null) return Place.Unplaced
    return Place.Column(chapterIndexForCfi(structure.chapters, anchor) ?: 0)
}

/** Puts each highlight in its column, or in unplaced or PDF pages, and picks the marks. */
internal fun buildBookMap(highlights: List<Highlight>, structure: BookStructure): BookMap {
    val weights = columnWeights(structure.chapters)
    val inColumn = List(structure.chapters.size) { mutableListOf<Highlight>() }
    val unplaced = mutableListOf<Highlight>()
    val pdfPages = mutableListOf<Highlight>()
    for (highlight in sortHighlights(highlights, HighlightSort.Book)) {
        when (val place = placeIn(highlight.location, structure)) {
            Place.PdfPages -> pdfPages += highlight
            is Place.Column -> (inColumn.getOrNull(place.index) ?: unplaced).add(highlight)
            Place.Unplaced -> unplaced += highlight
        }
    }
    val columns = structure.chapters.mapIndexed { index, chapter ->
        MapColumn(index, chapter.title.trim().ifEmpty { "Section ${chapter.spineIndex + 1}" }, weights[index], inColumn[index])
    }
    val crowded = columns.any { it.highlights.size > DOT_LIMIT }
    return BookMap(columns, if (crowded) MapMarks.Bars else MapMarks.Dots, unplaced, pdfPages)
}

private fun BookMap.withHighlights() = columns.filter { it.highlights.isNotEmpty() }

/** The chapters that start open; [position] is the reader's 0-based column, or null when unknown. */
internal fun initialOpenChapters(map: BookMap, position: Int?): Set<Int> {
    val filled = map.withHighlights()
    val total = filled.sumOf { it.highlights.size } + map.unplaced.size + map.pdfPages.size
    if (total < OPEN_ALL_BELOW) return filled.map { it.index }.toSet()
    val before = if (position == null) -1 else filled.indexOfLast { it.index <= position }
    val start = filled.getOrNull(before) ?: filled.firstOrNull()
    return setOfNotNull(start?.index)
}

/** The rows to list: the one open chapter alone with the rest folded, else every chapter with highlights. */
internal fun chapterRows(map: BookMap, open: Set<Int>): ChapterRowsSplit {
    val filled = map.withHighlights()
    val only = (if (open.size == 1) filled.firstOrNull { it.index in open } else null)
        ?: return ChapterRowsSplit(filled, emptyList())
    return ChapterRowsSplit(listOf(only), filled.filter { it !== only })
}

/**
 * Where the reader's marker sits on the map, from the newest of [records] that has a percent; null when none has. A
 * reading record's CFI places the marker in its chapter, any other position by its percent.
 */
internal fun readerMark(structure: BookStructure, records: List<ProgressRecord>): ReaderMark? {
    val newest = newestRecord(records.filter { it.progressPercent?.isNaN() == false }) ?: return null
    val percent = (newest.progressPercent ?: return null).coerceIn(0.0, 100.0)
    val chapters = structure.chapters
    val byCfi = newest.epubCfi?.takeIf { newest.format == ProgressFormat.Reading }
        ?.let { chapterIndexForCfi(chapters, it) }
    val column = byCfi ?: maxOf(chapters.indexOfLast { it.percent <= percent }, 0)
    return ReaderMark(column, chapterSegments(chapters, percent)[column].fill, percent.roundToInt())
}

/** How many highlights each colour has, in the palette's order, without the colours with none. */
internal fun colorMix(highlights: List<Highlight>): List<ColorCount> =
    HighlightColor.entries.map { color -> ColorCount(color, highlights.count { it.color == color }) }.filter { it.count > 0 }

/** The columns that carry their 1-based number under them, given each column's [weights]; the first and last always do. */
internal fun numberedColumns(weights: List<Double>): Set<Int> {
    val everyColumn = weights.size <= NUMBER_EVERY_COLUMN_UP_TO
    return weights.indices.filter { i ->
        val fits = weights[i] >= (i + 1).toString().length * WEIGHT_PER_DIGIT
        i == 0 || i == weights.lastIndex || (everyColumn && fits)
    }.toSet()
}
