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

    /** The read failed, so there are no columns to draw. [chapters] are the alignment's, if it was read, for the footers. */
    data class Failed(val chapters: List<BookChapter>) : StructureLoad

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
 * @property searching Whether the search field is open; [query] only narrows the list once it is not blank.
 * @property searchToggled The rows whose state the reader flipped by hand during the search.
 * @property deleting The open question about deleting a highlight.
 */
internal data class HighlightsChoices(
    val ruleOpen: Set<Int>? = null,
    val open: Set<RowKey> = emptySet(),
    val foldOpen: Boolean = false,
    val jump: JumpTarget? = null,
    val view: HighlightsView = HighlightsView.Chapters,
    val sort: HighlightSort = HighlightSort.Book,
    val color: HighlightColor? = null,
    val searching: Boolean = false,
    val query: String = "",
    val scope: SearchScope = SearchScope.Both,
    val searchToggled: Set<RowKey> = emptySet(),
    val deleting: DeleteUi? = null,
)

/**
 * These choices with [query] typed. A [rule] means the search was cleared: the chapters it chose open again, the fold is
 * closed, and the toggles made during the search are forgotten.
 */
internal fun HighlightsChoices.withQuery(query: String, rule: OpenRule?): HighlightsChoices {
    val typed = copy(query = query)
    return if (rule == null) typed else typed.copy(
        ruleOpen = rule.chapters,
        open = rule.open,
        foldOpen = false,
        searchToggled = emptySet(),
        jump = null,
    )
}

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
        is StructureLoad.Failed -> return plainList(highlights, structure.chapters, structureFailed = true, choices)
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
    rows = sortHighlights(matching(byColor(highlights, choices), choices), HighlightSort.Book)
        .map { it.toRowModel(chapters, choices) },
    structureFailed = structureFailed,
    color = choices.color,
    search = searchUi(choices),
    deleting = choices.deleting,
    total = highlights.size,
)

private fun searchUi(choices: HighlightsChoices) =
    if (choices.searching) SearchUi(choices.query, choices.scope) else null

/** The highlights that pass the colour the reader chose. */
private fun byColor(highlights: List<Highlight>, choices: HighlightsChoices): List<Highlight> =
    filterHighlights(highlights, HighlightFilter(choices.color, SearchScope.Both, ""))

/** The highlights that match the search, all of them while the query is blank. */
private fun matching(highlights: List<Highlight>, choices: HighlightsChoices): List<Highlight> =
    filterHighlights(highlights, HighlightFilter(null, choices.scope, choices.query))

private fun mapList(
    highlights: List<Highlight>,
    chapters: List<BookChapter>,
    structure: BookStructure,
    records: List<ProgressRecord>?,
    ruleOpen: Set<Int>,
    choices: HighlightsChoices,
): HighlightsUIContent.Loaded {
    val visible = byColor(highlights, choices)
    val map = buildBookMap(visible, structure)
    val mark = records?.let { readerMark(structure, it) }
    val searching = choices.query.isNotBlank()
    val matchedIds = if (searching) matching(visible, choices).map { it.id }.toSet() else null
    // Only what the search matched becomes a row, so only that is marked.
    val listed = if (matchedIds == null) visible else visible.filter { it.id in matchedIds }
    val models = listed.associate { it.id to it.toRowModel(chapters, choices) }

    fun matched(list: List<Highlight>) = if (matchedIds == null) list else list.filter { it.id in matchedIds }
    fun row(key: RowKey, title: String, list: List<Highlight>): ChapterRowUi {
        val own = matched(list)
        return ChapterRowUi(
            key = key,
            title = title,
            count = own.size,
            mix = colorMix(own),
            // A search lists its chapters open, less the ones the reader closed by hand.
            open = if (searching) key !in choices.searchToggled else key in choices.open,
            reading = key is RowKey.Chapter && key.index == mark?.column,
            rows = own.map { models.getValue(it.id) },
        )
    }
    fun chapterRow(column: MapColumn) = row(RowKey.Chapter(column.index), column.title, column.highlights)

    val split = if (searching) {
        ChapterRowsSplit(map.columns.filter { matched(it.highlights).isNotEmpty() }, emptyList())
    } else {
        chapterRows(map, ruleOpen)
    }
    val columns = map.columns.map { column ->
        MapColumnUi(
            index = column.index,
            title = column.title,
            weight = column.weight,
            colors = column.highlights.map(Highlight::color),
            firstId = column.highlights.firstOrNull()?.id,
            matches = matchedIds?.let { ids -> column.highlights.count { it.id in ids } },
        )
    }
    val bookMap = BookMapUi(
        columns = columns,
        marks = map.marks,
        mark = mark,
        numbered = numberedColumns(map.columns.map { it.weight }),
        lead = split.lead.map(::chapterRow),
        folded = split.folded.map(::chapterRow),
        foldOpen = choices.foldOpen,
        emptyChapters = if (searching) 0 else map.columns.count { it.highlights.isEmpty() },
        groups = listOf(RowKey.PdfPages to map.pdfPages, RowKey.Unplaced to map.unplaced)
            .filter { (_, list) -> matched(list).isNotEmpty() }
            .map { (key, list) -> row(key, "", list) },
        summary = matchedIds?.let { ids -> SearchSummary(ids.size, columns.count { (it.matches ?: 0) > 0 }) },
    )
    return HighlightsUIContent.Loaded(
        rows = sortHighlights(listed, choices.sort).map { models.getValue(it.id) },
        map = bookMap,
        jump = choices.jump,
        view = choices.view,
        sort = choices.sort,
        color = choices.color,
        search = searchUi(choices),
        deleting = choices.deleting,
        total = highlights.size,
    )
}

/**
 * This highlight as a row. Blank text and note read as absent, the chapter is found from [chapters], and a running search
 * marks where it matched.
 */
private fun Highlight.toRowModel(chapters: List<BookChapter>, choices: HighlightsChoices): HighlightRowModel {
    val text = text?.takeIf { it.isNotBlank() }
    val note = note?.takeIf { it.isNotBlank() }
    val marking = choices.query.isNotBlank()
    return HighlightRowModel(
        id = id,
        text = text,
        note = note,
        color = color,
        chapterNumber = highlightChapterNumber(this, chapters),
        createdAtMillis = createdAtMillis,
        location = location,
        textMarks = if (marking && choices.scope != SearchScope.Notes && text != null) matchRanges(text, choices.query) else emptyList(),
        noteMarks = if (marking && choices.scope != SearchScope.Passages && note != null) noteMatchRanges(note, choices.query) else emptyList(),
    )
}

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
