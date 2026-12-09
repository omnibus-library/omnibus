package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.omnibus.omnibus.data.highlights.HighlightColor

/** Matches every highlight row node by its test tag prefix. */
internal val highlightRowMatcher = SemanticsMatcher("highlight row") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(HighlightsTestTags.ROW_PREFIX) == true
}

/** A row model for tests. The date defaults to a fixed epoch millisecond value. */
internal fun testRow(
    id: Long,
    text: String? = "Passage $id",
    note: String? = null,
    color: HighlightColor = HighlightColor.Amber,
    chapterNumber: Int? = null,
    createdAtMillis: Long? = 1_761_775_445_000L,
    location: String? = null,
) = HighlightRowModel(
    id = id,
    text = text,
    note = note,
    color = color,
    chapterNumber = chapterNumber,
    createdAtMillis = createdAtMillis,
    location = location,
)

/** A map column holding [count] highlights, as drawn for a map of `weight` percent. */
internal fun testColumn(index: Int, count: Int = 0, title: String = "Chapter ${index + 1}", weight: Double = 10.0) =
    MapColumnUi(index, title, weight, List(count) { HighlightColor.entries[it % HighlightColor.entries.size] })

/** A chapter row with [count] cards, whose ids run from `index * 100 + 1`. */
internal fun testChapterRow(
    index: Int,
    count: Int = 3,
    open: Boolean = true,
    reading: Boolean = false,
    title: String = "Chapter ${index + 1}",
) = ChapterRowUi(
    key = RowKey.Chapter(index),
    title = title,
    count = count,
    mix = listOf(ColorCount(HighlightColor.Amber, count)),
    open = open,
    reading = reading,
    rows = List(count) { testRow(index * 100L + it + 1) },
)

/** A map whose columns follow [lead] and [folded], with the by-chapter rows under it. */
internal fun testMap(
    lead: List<ChapterRowUi>,
    folded: List<ChapterRowUi> = emptyList(),
    foldOpen: Boolean = false,
    emptyChapters: Int = 0,
    mark: ReaderMark? = null,
    groups: List<ChapterRowUi> = emptyList(),
) = BookMapUi(
    columns = (lead + folded).map { row -> testColumn((row.key as RowKey.Chapter).index, row.count, row.title) },
    marks = MapMarks.Dots,
    mark = mark,
    numbered = setOf(0),
    lead = lead,
    folded = folded,
    foldOpen = foldOpen,
    foldedHighlights = folded.sumOf { it.count },
    emptyChapters = emptyChapters,
    groups = groups,
)

/** The loaded state of a book with [map], listing every row of it. */
internal fun mapState(map: BookMapUi, jump: JumpTarget? = null) = HighlightsUIState(
    HighlightsUIContent.Loaded(
        rows = (map.lead + map.folded + map.groups).flatMap { it.rows },
        map = map,
        jump = jump,
    ),
    nowMillis = 1_793_620_800_000L,
)
