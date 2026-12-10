package com.omnibus.omnibus.feature.bookdetail.highlights

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.screenshot.Shot

// Instants are at noon UTC, so they fall on the same date in every zone the shots could be taken in.
/** 2026-11-02 12:00 UTC. */
private const val NOW_MILLIS = 1_793_620_800_000L

/** 2025-10-29 12:00 UTC. */
private const val OCT_29_2025 = 1_761_739_200_000L

@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsLoading() {
    HighlightsShot(HighlightsUIContent.Loading)
}

@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsEmpty() {
    HighlightsShot(HighlightsUIContent.Loaded(emptyList()))
}

@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsFailed() {
    HighlightsShot(HighlightsUIContent.Failed)
}

/** A passage alone, a note with no passage, no chapter, no date, and a footer with nothing in it. */
@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsRowVariants() {
    HighlightsShot(
        HighlightsUIContent.Loaded(
            listOf(
                row(1, text = "Only passage", chapterNumber = 2),
                row(2, text = null, note = "Kobo note", color = HighlightColor.Green),
                row(3, text = "No chapter", color = HighlightColor.Blue),
                row(4, text = "Chapter alone", chapterNumber = 3, createdAtMillis = null, color = HighlightColor.Rose),
                row(5, text = "No footer text", createdAtMillis = null, color = HighlightColor.Violet),
            ),
        ),
    )
}

private fun row(
    id: Long,
    text: String?,
    note: String? = null,
    color: HighlightColor = HighlightColor.Amber,
    chapterNumber: Int? = null,
    createdAtMillis: Long? = OCT_29_2025,
) = HighlightRowModel(id, text, note, color, chapterNumber, createdAtMillis)

@Composable
private fun HighlightsShot(content: HighlightsUIContent) {
    Shot {
        HighlightsContent(HighlightsUIState(content, NOW_MILLIS), HighlightsHandlers())
    }
}

private fun column(index: Int, colors: List<HighlightColor>, weight: Double, title: String = "Chapter ${index + 1}") =
    MapColumnUi(index, title, weight, colors)

private val FIVE = HighlightColor.entries

private fun chapterRow(index: Int, title: String, count: Int, open: Boolean = true, reading: Boolean = false) = ChapterRowUi(
    key = RowKey.Chapter(index),
    title = title,
    count = count,
    mix = FIVE.map { ColorCount(it, 1 + it.ordinal % 2) },
    open = open,
    reading = reading,
    rows = List(if (open) count else 0) { row(index * 100L + it, text = "A passage in $title, number ${it + 1}", note = "A note".takeIf { _ -> it == 0 }, color = FIVE[it % FIVE.size], chapterNumber = index + 1) },
)

/** Three chapters with 15 highlights: few enough that every one is a dot, with the reader in the third. */
private fun dotsMap() = BookMapUi(
    columns = listOf(
        column(0, FIVE + FIVE, 40.0),
        column(1, listOf(HighlightColor.Blue, HighlightColor.Rose, HighlightColor.Amber), 22.0),
        column(2, FIVE.take(4), 22.0),
        column(3, emptyList(), 8.0),
        column(4, emptyList(), 8.0),
    ),
    marks = MapMarks.Dots,
    mark = ReaderMark(column = 2, fill = 45.0, percent = 58),
    numbered = setOf(0, 1, 2, 3, 4),
    lead = listOf(chapterRow(0, "Part One", 10, reading = false), chapterRow(1, "Part Two", 3), chapterRow(2, "Part Three", 4, reading = true)),
    folded = emptyList(),
    foldOpen = false,
    emptyChapters = 2,
    groups = emptyList(),
)

@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsMapWithDots() {
    val map = dotsMap()
    HighlightsShot(HighlightsUIContent.Loaded(rows = map.lead.flatMap { it.rows }, map = map))
}

/** The largest font scale on a narrow window: the marker's pill and the column numbers grow with the text, clear of the columns. */
@PreviewTest
@Preview(name = "Light", widthDp = 320, fontScale = 2f)
@Preview(name = "Dark", widthDp = 320, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HighlightsMapLargeFont() {
    val map = dotsMap()
    HighlightsShot(HighlightsUIContent.Loaded(rows = map.lead.flatMap { it.rows }, map = map))
}

/** A book with 40 chapters and a crowded one, so every column is a bar; one chapter open and the rest folded. */
@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsMapWithBarsAndFold() {
    val columns = List(40) { i ->
        column(i, List(if (i == 27) 30 else (i * 7) % 9) { FIVE[(it + i) % FIVE.size] }, 2.5)
    }
    val map = BookMapUi(
        columns = columns,
        marks = MapMarks.Bars,
        mark = ReaderMark(column = 27, fill = 60.0, percent = 62),
        numbered = setOf(0, 39),
        lead = listOf(chapterRow(27, "The Burning", 9, reading = true)),
        // 27 closed chapters behind the fold, holding 503 highlights between them.
        folded = List(27) { chapterRow(it, "Chapter ${it + 1}", if (it < 26) 19 else 9, open = false) },
        foldOpen = false,
        emptyChapters = 12,
        groups = emptyList(),
    )
    HighlightsShot(HighlightsUIContent.Loaded(rows = map.lead.flatMap { it.rows }, map = map))
}

/** The fold expanded, with a closed chapter, and the PDF pages group. */
@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsChapterRows() {
    val folded = listOf(chapterRow(0, "Chapter 1", 4, open = false), chapterRow(1, "Chapter 2", 4, open = true))
    val map = BookMapUi(
        columns = List(3) { column(it, FIVE.take(it + 2), 33.0) },
        marks = MapMarks.Dots,
        mark = null,
        numbered = setOf(0, 2),
        lead = listOf(chapterRow(2, "The Burning", 3)),
        folded = folded,
        foldOpen = true,
        emptyChapters = 1,
        groups = listOf(chapterRow(9, "", 2, open = false).copy(key = RowKey.PdfPages)),
    )
    HighlightsShot(HighlightsUIContent.Loaded(rows = (map.lead + map.folded + map.groups).flatMap { it.rows }, map = map))
}

/** A window wider than 720 dp, where the chapter rows keep their colour bar. */
@PreviewTest
@Preview(name = "Light", widthDp = 840)
@Preview(name = "Dark", widthDp = 840, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HighlightsChapterRowsWide() {
    val map = BookMapUi(
        columns = emptyList(),
        marks = MapMarks.Dots,
        mark = null,
        numbered = emptySet(),
        lead = listOf(chapterRow(2, "The Burning", 3, reading = true), chapterRow(0, "Chapter 1", 4, open = false)),
        folded = emptyList(),
        foldOpen = false,
        emptyChapters = 1,
        groups = emptyList(),
    )
    Shot {
        ChapterRows(map, NOW_MILLIS, jump = null, handlers = HighlightsHandlers(), rowActions = {}, windowWidth = 840.dp)
    }
}

/** The chapters couldn't load: the message, then the rows in book order with no map. */
@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsStructureFailed() {
    HighlightsShot(
        HighlightsUIContent.Loaded(
            rows = listOf(row(1, text = "Only passage", chapterNumber = 2), row(2, text = "Another", color = HighlightColor.Rose)),
            structureFailed = true,
        ),
    )
}

/** A search for "fire": the field and its scope chips, the map dimmed to the chapters with a match, and the matches marked. */
@PreviewTest
@PreviewLightDark
@Composable
fun HighlightsSearching() {
    val matchA = row(1, text = "The lamps in the mine burn low so the fire never forgets who it works for.", chapterNumber = 5)
        .copy(textMarks = listOf(38..41))
    val matchB = row(2, text = "Every fire in the mines starts the same way.", note = "The fire again", chapterNumber = 12)
        .copy(textMarks = listOf(6..9), noteMarks = listOf(4..7))
    // The reader's own chapter holds a match too, so its count has to stay clear of the marker's pill.
    val matchC = row(3, text = "The fire taught us why.", chapterNumber = 28).copy(textMarks = listOf(4..7))
    fun rowOf(index: Int, title: String, match: HighlightRowModel) = ChapterRowUi(
        key = RowKey.Chapter(index),
        title = title,
        count = 1,
        mix = listOf(ColorCount(HighlightColor.Amber, 1)),
        open = true,
        reading = false,
        rows = listOf(match),
    )
    val map = BookMapUi(
        columns = List(40) { i ->
            column(i, List((i * 7) % 6) { FIVE[(it + i) % FIVE.size] }, 2.5).copy(matches = if (i == 4 || i == 11 || i == 27) 1 else 0)
        },
        marks = MapMarks.Dots,
        mark = ReaderMark(column = 27, fill = 60.0, percent = 62),
        numbered = setOf(0, 39),
        lead = listOf(rowOf(4, "Laurel", matchA), rowOf(11, "Ash", matchB), rowOf(27, "The Burning", matchC)),
        folded = emptyList(),
        foldOpen = false,
        emptyChapters = 0,
        groups = emptyList(),
        summary = SearchSummary(matches = 3, chapters = 3),
    )
    HighlightsShot(
        HighlightsUIContent.Loaded(
            rows = listOf(matchA, matchB, matchC),
            map = map,
            search = SearchUi("fire", SearchScope.Both),
            total = 512,
        ),
    )
}
