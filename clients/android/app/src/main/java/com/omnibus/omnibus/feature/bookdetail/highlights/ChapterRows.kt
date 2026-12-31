package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.tint
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** The widest window whose chapter rows drop their colour bar: the web's phone layout hides it at 720 px and under. */
private val NoColorBarMaxWidth = 720.dp

/** Whether a chapter header shows its colour bar: only in a window wider than 720dp. */
internal fun headerShowsColorBar(windowWidth: Dp): Boolean = windowWidth > NoColorBarMaxWidth

/**
 * The By chapter list: the chapters with highlights, each a row that opens to its cards. When the open rule leaves one
 * chapter open it leads and the rest fold into one row, then come the chapters with nothing yet, and the PDF pages and
 * Unplaced groups. A jump asks one row to scroll its header into view. A header shows its colour bar only in a
 * [windowWidth] over [NoColorBarMaxWidth]; tests and previews pass one.
 */
@Composable
internal fun ChapterRows(
    map: BookMapUi,
    nowMillis: Long,
    jump: JumpTarget?,
    handlers: HighlightsHandlers,
    rowActions: @Composable RowScope.(HighlightRowModel) -> Unit,
    modifier: Modifier = Modifier,
    windowWidth: Dp = LocalWindowInfo.current.containerDpSize.width,
) {
    val palette = OmnibusTheme.palette
    val showsColorBar = headerShowsColorBar(windowWidth)
    @Composable
    fun row(row: ChapterRowUi) = key(row.key) {
        ChapterRow(row, nowMillis, jump, handlers, showsColorBar, rowActions)
    }
    Column(modifier.fillMaxWidth().testTag(HighlightsTestTags.CHAPTER_ROWS)) {
        map.lead.forEach { row(it) }
        if (map.folded.isNotEmpty()) {
            FoldRow(map, handlers.onToggleFold)
            if (map.foldOpen) map.folded.forEach { row(it) }
        }
        if (map.emptyChapters > 0) {
            Text(
                pluralStringResource(R.plurals.book_detail_highlights_no_highlights_yet, map.emptyChapters, map.emptyChapters),
                style = uiTextStyle(14, FontWeight.Normal, palette.ink2),
                modifier = Modifier.padding(vertical = Spacing.lg).testTag(HighlightsTestTags.TRAILING),
            )
        }
        map.groups.forEach { row(it) }
    }
}

@Composable
private fun FoldRow(map: BookMapUi, onToggleFold: () -> Unit) {
    val palette = OmnibusTheme.palette
    val foldedHighlights = map.folded.sumOf { it.count }
    val summary = pluralStringResource(
        R.plurals.book_detail_highlights_other_chapters,
        map.folded.size,
        map.folded.size,
    ) + " · " + pluralStringResource(R.plurals.book_detail_highlights_count, foldedHighlights, foldedHighlights)
    val state = stateLabel(map.foldOpen)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onToggleFold)
            .semantics(mergeDescendants = true) { stateDescription = state }
            .testTag(HighlightsTestTags.FOLD),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(summary, style = uiTextStyle(14, FontWeight.Normal, palette.ink2), modifier = Modifier.weight(1f))
        Text(
            stringResource(if (map.foldOpen) R.string.book_detail_highlights_hide else R.string.book_detail_highlights_show),
            style = uiTextStyle(14, FontWeight.Medium, palette.accentText),
        )
    }
}

@Composable
private fun stateLabel(open: Boolean) =
    stringResource(if (open) R.string.book_detail_highlights_expanded else R.string.book_detail_highlights_collapsed)

@Composable
private fun ChapterRow(
    row: ChapterRowUi,
    nowMillis: Long,
    jump: JumpTarget?,
    handlers: HighlightsHandlers,
    showsColorBar: Boolean,
    rowActions: @Composable RowScope.(HighlightRowModel) -> Unit,
) {
    val requester = remember { BringIntoViewRequester() }
    val header = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val jumping = jump == JumpTarget.Row(row.key)
    LaunchedEffect(jump) {
        if (jumping) {
            // A row composed by this jump has no place yet; one frame lays it out.
            withFrameNanos {}
            bringIntoView(header.value, handlers.scrollTo, requester)
            handlers.onJumpHandled()
        }
    }
    // Only the row being jumped to reports where it is, so scrolling doesn't run a callback per row.
    val where = if (jumping) Modifier.bringIntoViewRequester(requester).onGloballyPositioned { header.value = it } else Modifier
    Column(Modifier.fillMaxWidth()) {
        ChapterHeader(row, { handlers.onToggleChapter(row.key) }, showsColorBar, where)
        if (row.open) HighlightsList(row.rows, nowMillis, rowActions)
    }
}

/** A row's header: its title, a bar of its colours when [showsColorBar], how many highlights there are and a chevron. */
@Composable
private fun ChapterHeader(row: ChapterRowUi, onToggle: () -> Unit, showsColorBar: Boolean, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val title = when (row.key) {
        RowKey.PdfPages -> stringResource(R.string.book_detail_highlights_pdf_pages)
        RowKey.Unplaced -> stringResource(R.string.book_detail_highlights_unplaced)
        is RowKey.Chapter -> row.title
    }
    val named = chapterLabel(title, row.count)
    val label = if (row.reading) stringResource(R.string.book_detail_highlights_reading_label, named) else named
    val state = stateLabel(row.open)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = state
            }
            .testTag(HighlightsTestTags.rowHeader(row.key)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = Spacing.sm)) {
            if (row.reading) {
                Text(
                    stringResource(R.string.book_detail_highlights_reading_now),
                    style = uiTextStyle(13, FontWeight.Normal, palette.accentText),
                )
            }
            Text(
                title,
                style = displayTextStyle(size = 22, color = palette.ink0, weight = FontWeight.SemiBold),
                modifier = Modifier.semantics { heading() },
            )
        }
        if (showsColorBar) ColorMixBar(row.mix, Modifier.padding(start = Spacing.md))
        Text(
            row.count.toString(),
            style = uiTextStyle(15, FontWeight.Medium, palette.ink2),
            modifier = Modifier.padding(start = Spacing.md),
        )
        Icon(
            painter = painterResource(R.drawable.ic_audiobook_player_chevron_down),
            contentDescription = null,
            tint = palette.ink2,
            modifier = Modifier.padding(start = Spacing.xs).size(24.dp).rotate(if (row.open) 180f else 0f),
        )
    }
}

/** A row's highlights as one bar, one segment per colour as wide as that colour's share. Decoration: the count says it. */
@Composable
internal fun ColorMixBar(mix: List<ColorCount>, modifier: Modifier = Modifier) {
    Row(modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(50)).testTag(HighlightsTestTags.MIX)) {
        mix.forEach { (color, count) ->
            Box(Modifier.weight(count.toFloat()).fillMaxHeight().background(color.tint()))
        }
    }
}
