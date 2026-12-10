package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.highlights.HighlightColor

/** What a row of the By chapter list opens by: a chapter's 0-based column, or one of the groups after the chapters. */
sealed interface RowKey {
    /** The chapter in map column [index]. */
    data class Chapter(val index: Int) : RowKey

    /** PDF-anchored highlights in a book whose map is the EPUB's. */
    data object PdfPages : RowKey

    /** Highlights with no readable place. */
    data object Unplaced : RowKey
}

/** What the list is asked to bring into view. */
sealed interface JumpTarget {
    /** The header of the row with this key. */
    data class Row(val key: RowKey) : JumpTarget

    /** The card of the highlight with this id, in the All list. */
    data class Card(val id: Long) : JumpTarget
}

/**
 * One column of the map.
 *
 * @property colors The colour of each highlight in the column, in book order.
 * @property firstId The id of the first of them, or null when the column has none.
 * @property matches How many of them a search matched, or null when none is running.
 */
data class MapColumnUi(
    val index: Int,
    val title: String,
    val weight: Double,
    val colors: List<HighlightColor>,
    val firstId: Long? = null,
    val matches: Int? = null,
)

/** What a search found: [matches] highlights in [chapters] chapters. */
data class SearchSummary(val matches: Int, val chapters: Int)

/** How the search summary is worded: the pieces come from the reader's language, [matchSummary] only joins them. */
internal class SummaryWording(
    val matches: (Int) -> String,
    val chapters: (Int) -> String,
    val joined: (matches: String, chapters: String) -> String,
)

/** "14 matches in 7 chapters", or just the matches when no chapter count is known or no chapter holds a match. */
internal fun matchSummary(matches: Int, chapters: Int?, wording: SummaryWording): String =
    if (chapters == null || chapters <= 0) {
        wording.matches(matches)
    } else {
        wording.joined(wording.matches(matches), wording.chapters(chapters))
    }

/**
 * One row of the By chapter list: a chapter or a group, with its cards when [open].
 *
 * @property title The chapter's title; empty for a group, which the screen names by its [key].
 * @property count The row's highlights.
 * @property mix How many highlights each colour has, as the row's colour bar.
 * @property reading Whether the reader is in this chapter.
 */
data class ChapterRowUi(
    val key: RowKey,
    val title: String,
    val count: Int,
    val mix: List<ColorCount>,
    val open: Boolean,
    val reading: Boolean,
    val rows: List<HighlightRowModel>,
)

/**
 * The map and the By chapter list under it.
 *
 * @property mark Where the reader is, or null when the position is unknown.
 * @property numbered The columns that carry their number.
 * @property lead The rows listed first; [folded] hide behind one row until [foldOpen].
 * @property emptyChapters The chapters with no highlights, which the list ends by counting.
 * @property groups The PDF pages and Unplaced rows, listed after the chapters.
 * @property summary What the running search found, or null when none is running.
 */
data class BookMapUi(
    val columns: List<MapColumnUi>,
    val marks: MapMarks,
    val mark: ReaderMark?,
    val numbered: Set<Int>,
    val lead: List<ChapterRowUi>,
    val folded: List<ChapterRowUi>,
    val foldOpen: Boolean,
    val emptyChapters: Int,
    val groups: List<ChapterRowUi>,
    val summary: SearchSummary? = null,
)
