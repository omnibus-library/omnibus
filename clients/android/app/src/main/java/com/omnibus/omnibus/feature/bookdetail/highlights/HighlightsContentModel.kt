package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightsState
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.feature.bookdetail.progress.BookChapter
import kotlin.math.roundToLong

/** Where the book's structure stands. */
internal sealed interface StructureLoad {
    /** Still being read. */
    data object Pending : StructureLoad

    /** The read failed, so there are no columns to draw. */
    data object Failed : StructureLoad

    /** Read. [chapters] are the alignment's, for the footers; [structure] is null for a single-document book. */
    data class Ready(val chapters: List<BookChapter>, val structure: BookStructure?) : StructureLoad
}

/** Whether the server has said where the reader is. */
internal sealed interface ProgressAnswer {
    /** Not yet; the device's own position alone is no answer. */
    data object Unanswered : ProgressAnswer

    /** Answered. [records] is null when the read failed, so the position is unknown. */
    data class Answered(val records: List<ProgressRecord>?) : ProgressAnswer
}

/** What the tab reads from the data layer. */
internal data class HighlightsInputs(
    val highlights: HighlightsState,
    val structure: StructureLoad,
    val progress: ProgressAnswer,
)

/**
 * What the reader chose on the tab.
 *
 * @property ruleOpen The chapters the open rule chose, taken once so opening a chapter never reorders the rows; null
 *   until the rule has run.
 * @property open The rows that are open.
 * @property jump What the list was last asked to bring into view, until it has.
 * @property color Keeps only the highlights of this colour; null keeps every colour.
 */
internal data class HighlightsChoices(
    val ruleOpen: Set<Int>? = null,
    val open: Set<RowKey> = emptySet(),
    val foldOpen: Boolean = false,
    val jump: JumpTarget? = null,
    val view: HighlightsView = HighlightsView.Chapters,
    val sort: HighlightSort = HighlightSort.Book,
    val color: HighlightColor? = null,
)

/** The open rule's answer: the [chapters] it chose, and the [open] rows they make. */
internal data class OpenRule(val chapters: Set<Int>, val open: Set<RowKey>)

/**
 * The open rule for the book as it stands, or null while the map can't be drawn yet. The groups open with every chapter,
 * which is when the book has fewer than [OPEN_ALL_BELOW] highlights.
 */
internal fun openRule(inputs: HighlightsInputs): OpenRule? {
    val highlights = (inputs.highlights as? HighlightsState.Loaded)?.highlights ?: return null
    val structure = (inputs.structure as? StructureLoad.Ready)?.structure ?: return null
    val answer = inputs.progress as? ProgressAnswer.Answered ?: return null
    val position = answer.records?.let { readerMark(structure, it) }?.column
    val chapters = initialOpenChapters(buildBookMap(highlights, structure), position)
    val groups = if (highlights.size < OPEN_ALL_BELOW) listOf(RowKey.PdfPages, RowKey.Unplaced) else emptyList()
    return OpenRule(chapters, chapters.map { RowKey.Chapter(it) }.toSet() + groups)
}

/** The tab's content for [inputs] and what the reader [choices] made of it. */
internal fun highlightsContent(inputs: HighlightsInputs, choices: HighlightsChoices): HighlightsUIContent {
    val highlights = when (val state = inputs.highlights) {
        HighlightsState.Loading -> return HighlightsUIContent.Loading
        HighlightsState.Failed -> return HighlightsUIContent.Failed
        is HighlightsState.Loaded -> state.highlights
    }
    val ready = when (val structure = inputs.structure) {
        StructureLoad.Pending -> return HighlightsUIContent.Loading
        StructureLoad.Failed -> return plainList(highlights, emptyList(), structureFailed = true, choices)
        is StructureLoad.Ready -> structure
    }
    val structure = ready.structure ?: return plainList(highlights, ready.chapters, structureFailed = false, choices)
    val answer = inputs.progress as? ProgressAnswer.Answered ?: return HighlightsUIContent.Loading
    val ruleOpen = choices.ruleOpen ?: return HighlightsUIContent.Loading
    return mapList(highlights, ready.chapters, structure, answer.records, ruleOpen, choices)
}

private fun plainList(
    highlights: List<Highlight>,
    chapters: List<BookChapter>,
    structureFailed: Boolean,
    choices: HighlightsChoices,
) = HighlightsUIContent.Loaded(
    rows = sortHighlights(shown(highlights, choices), HighlightSort.Book).map { it.toRowModel(chapters) },
    structureFailed = structureFailed,
    color = choices.color,
    total = highlights.size,
)

/** The highlights that pass what the reader chose to filter by. */
private fun shown(highlights: List<Highlight>, choices: HighlightsChoices): List<Highlight> =
    filterHighlights(highlights, HighlightFilter(choices.color, SearchScope.Both, ""))

private fun mapList(
    highlights: List<Highlight>,
    chapters: List<BookChapter>,
    structure: BookStructure,
    records: List<ProgressRecord>?,
    ruleOpen: Set<Int>,
    choices: HighlightsChoices,
): HighlightsUIContent.Loaded {
    val visible = shown(highlights, choices)
    val map = buildBookMap(visible, structure)
    val mark = records?.let { readerMark(structure, it) }
    val models = visible.associate { it.id to it.toRowModel(chapters) }

    fun row(key: RowKey, title: String, list: List<Highlight>) = ChapterRowUi(
        key = key,
        title = title,
        count = list.size,
        mix = colorMix(list),
        open = key in choices.open,
        reading = key is RowKey.Chapter && key.index == mark?.column,
        rows = list.map { models.getValue(it.id) },
    )
    fun chapterRow(column: MapColumn) = row(RowKey.Chapter(column.index), column.title, column.highlights)

    val split = chapterRows(map, ruleOpen)
    val bookMap = BookMapUi(
        columns = map.columns.map {
            MapColumnUi(it.index, it.title, it.weight, it.highlights.map(Highlight::color), it.highlights.firstOrNull()?.id)
        },
        marks = map.marks,
        mark = mark,
        numbered = numberedColumns(map.columns.map { it.weight }),
        lead = split.lead.map(::chapterRow),
        folded = split.folded.map(::chapterRow),
        foldOpen = choices.foldOpen,
        foldedHighlights = split.folded.sumOf { it.highlights.size },
        emptyChapters = map.columns.count { it.highlights.isEmpty() },
        groups = listOfNotNull(
            row(RowKey.PdfPages, "", map.pdfPages).takeIf { map.pdfPages.isNotEmpty() },
            row(RowKey.Unplaced, "", map.unplaced).takeIf { map.unplaced.isNotEmpty() },
        ),
    )
    return HighlightsUIContent.Loaded(
        rows = sortHighlights(visible, choices.sort).map { models.getValue(it.id) },
        map = bookMap,
        jump = choices.jump,
        view = choices.view,
        sort = choices.sort,
        color = choices.color,
        total = highlights.size,
    )
}

/** This highlight as a row. Blank text and note read as absent, and the chapter is found from [chapters]. */
private fun Highlight.toRowModel(chapters: List<BookChapter>) = HighlightRowModel(
    id = id,
    text = text?.takeIf { it.isNotBlank() },
    note = note?.takeIf { it.isNotBlank() },
    color = color,
    chapterNumber = highlightChapterNumber(this, chapters),
    createdAtMillis = createdAtMillis,
    location = location,
)

/**
 * The alignment's chapters as map entries, or null when a chapter doesn't say which spine document it starts in. The
 * fraction goes back to a percent rounded to a thousandth, so a start the server wrote as 40 reads as 40.
 */
internal fun List<BookChapter>.toMapChapters(): List<MapChapter>? = map {
    MapChapter(
        title = it.title.orEmpty(),
        percent = (it.startFraction * 100_000.0).roundToLong() / 1000.0,
        spineIndex = it.spineIndex ?: return null,
        anchorPath = it.anchorPath,
    )
}
