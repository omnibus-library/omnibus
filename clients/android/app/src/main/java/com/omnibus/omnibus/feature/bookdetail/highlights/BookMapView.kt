package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.tint
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.max
import kotlin.math.roundToInt

private val PLATE_HEIGHT = 64.dp
private val PILL_ROOM = 26.dp
private val PILL_SIDE_PADDING = 8.dp
private val NUMBER_ROOM = 16.dp
private val COLUMN_GAP = 1.dp
private val MIN_COLUMN_WIDTH = 2.dp
private val DOT = 5.dp
private val MIN_DOT = 1.5.dp
private val DOT_INSET = 3.dp

/**
 * The whole book as columns, each as wide as its share and marked with its highlights in their colours, with the reader's
 * place and a "Jump to chapter" control. The map itself is decoration for assistive technology: one description names
 * it, and the control does the jumping.
 */
@Composable
internal fun BookMapCard(map: BookMapUi, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.lg))
            .background(palette.bg1)
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
    ) {
        BookMapPlate(map)
        val summary = map.summary
        if (summary == null) {
            Row(Modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.End) {
                JumpToChapter(map, onJump)
            }
        } else {
            Text(
                searchSummary(summary),
                style = uiTextStyle(13, FontWeight.Normal, OmnibusTheme.palette.ink2),
                modifier = Modifier.padding(top = Spacing.sm, bottom = Spacing.xs).testTag(HighlightsTestTags.SUMMARY),
            )
        }
    }
}

@Composable
private fun BookMapPlate(map: BookMapUi, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val percent = map.mark?.percent
    val description = if (percent == null) {
        stringResource(R.string.book_detail_highlights_map)
    } else {
        stringResource(R.string.book_detail_highlights_map_you, percent)
    }
    val markerText = percent?.let { stringResource(R.string.book_detail_highlights_map_marker, it) }
    val markerStyle = uiTextStyle(11, FontWeight.SemiBold, palette.bg0)
    val countStyle = monoTextStyle(10, palette.ink0)
    BoxWithConstraints(
        modifier.fillMaxWidth().testTag(HighlightsTestTags.MAP).clearAndSetSemantics { contentDescription = description },
    ) {
        val totalPx = constraints.maxWidth
        val gap = with(density) { COLUMN_GAP.toPx() }
        val widths = remember(map.columns, totalPx) {
            columnWidths(map.columns.map { it.weight }, totalPx.toFloat(), gap, with(density) { MIN_COLUMN_WIDTH.toPx() })
        }
        val starts = remember(widths) { columnStarts(widths, totalPx.toFloat()) }
        val markX = map.mark?.let { starts[it.column] + widths[it.column] * (it.fill / 100).toFloat() }
        // Where the pill sits, so a match count under it can be left out.
        val pill = if (markX != null && markerText != null) {
            val width = measurer.measure(markerText, markerStyle).size.width + with(density) { PILL_SIDE_PADDING.roundToPx() * 2 }
            val left = (markX - width / 2f).coerceIn(0f, max(0, totalPx - width).toFloat())
            left..(left + width)
        } else {
            null
        }
        Column {
            Box(Modifier.fillMaxWidth().heightIn(min = PILL_ROOM)) {
                map.columns.forEachIndexed { i, column ->
                    val matches = column.matches ?: 0
                    val width = measurer.measure(matches.toString(), countStyle).size.width
                    val centre = starts[i] + widths[i] / 2f
                    val clear = pill == null || !((centre - width / 2f)..(centre + width / 2f)).overlaps(pill)
                    if (matches > 0 && widths[i] >= width && clear) {
                        Text(
                            matches.toString(),
                            style = countStyle,
                            modifier = Modifier
                                .alignedAt(centre, totalPx, centered = true)
                                .testTag(HighlightsTestTags.mapCount(i)),
                        )
                    }
                }
                if (markX != null && markerText != null) {
                    Text(
                        markerText,
                        style = markerStyle,
                        modifier = Modifier
                            .alignedAt(markX, totalPx, centered = true)
                            .testTag(HighlightsTestTags.MARKER)
                            .clip(RoundedCornerShape(50))
                            .background(palette.ink0)
                            .padding(horizontal = PILL_SIDE_PADDING, vertical = 3.dp),
                    )
                }
            }
            Canvas(Modifier.fillMaxWidth().height(PLATE_HEIGHT).testTag(HighlightsTestTags.PLATE)) {
                drawColumns(map, widths, starts, palette.line2, palette.ink0)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = NUMBER_ROOM)) {
                map.numbered.forEach { index ->
                    Text(
                        (index + 1).toString(),
                        style = monoTextStyle(11, palette.ink3),
                        modifier = Modifier.alignedAt(starts[index], totalPx, centered = false),
                    )
                }
            }
        }
    }
}

private fun ClosedFloatingPointRange<Float>.overlaps(other: ClosedFloatingPointRange<Float>) =
    start < other.endInclusive && endInclusive > other.start

/** Lays out [this] at [x], centred on it or starting there, kept inside a container [containerWidth] wide. */
private fun Modifier.alignedAt(x: Float, containerWidth: Int, centered: Boolean): Modifier =
    fillMaxWidth().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0))
        layout(constraints.maxWidth, placeable.height) {
            val left = if (centered) x - placeable.width / 2f else x
            placeable.place(left.roundToInt().coerceIn(0, max(0, containerWidth - placeable.width)), 0)
        }
    }

private fun DrawScope.drawColumns(
    map: BookMapUi,
    widths: List<Float>,
    starts: List<Float>,
    plate: Color,
    line: Color,
) {
    val busiest = max(1, map.columns.maxOf { it.colors.size })
    val corner = CornerRadius(2.dp.toPx())
    map.columns.forEachIndexed { i, column ->
        val dim = when {
            map.summary != null -> if ((column.matches ?: 0) == 0) UNMATCHED_ALPHA else 1f
            map.mark != null && i > map.mark.column -> AHEAD_ALPHA
            else -> 1f
        }
        val x = starts[i]
        val w = widths[i]
        drawRoundRect(plate, Offset(x, 0f), Size(w, size.height), corner, alpha = dim)
        if (map.marks == MapMarks.Dots) drawDots(column.colors, x, w, dim) else drawBar(column.colors, x, w, busiest, dim)
    }
    val mark = map.mark ?: return
    val x = starts[mark.column] + widths[mark.column] * (mark.fill / 100).toFloat()
    drawRect(line, Offset(x - 0.75.dp.toPx(), 0f), Size(1.5.dp.toPx(), size.height))
}

private const val AHEAD_ALPHA = 0.45f
private const val UNMATCHED_ALPHA = 0.25f

private fun DrawScope.drawDots(
    colors: List<HighlightColor>,
    x: Float,
    width: Float,
    alpha: Float,
) {
    val inset = DOT_INSET.toPx()
    val layout = dotLayout(colors.size, width, size.height - inset, DOT.toPx(), MIN_DOT.toPx())
    val step = layout.dot + layout.gap
    val across = minOf(layout.perRow, colors.size)
    val left = x + (width - (across * step - layout.gap)) / 2f
    colors.forEachIndexed { k, color ->
        val cx = left + (k % layout.perRow) * step + layout.dot / 2f
        val cy = size.height - inset - layout.dot / 2f - (k / layout.perRow) * step
        if (cy - layout.dot / 2f >= 0f) drawCircle(color.tint(), layout.dot / 2f, Offset(cx, cy), alpha = alpha)
    }
}

private fun DrawScope.drawBar(
    colors: List<HighlightColor>,
    x: Float,
    width: Float,
    busiest: Int,
    alpha: Float,
) {
    if (colors.isEmpty()) return
    val bar = max(3.dp.toPx(), size.height * colors.size / busiest)
    var top = size.height
    for (color in HighlightColor.entries) {
        val count = colors.count { it == color }
        if (count == 0) continue
        val segment = bar * count / colors.size
        top -= segment
        drawRect(color.tint(), Offset(x, top), Size(width, segment), alpha = alpha)
    }
}

/** The labelled control that lists the chapters with highlights and jumps to the one chosen. */
@Composable
private fun JumpToChapter(map: BookMapUi, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val chapters = map.columns.filter { it.colors.isNotEmpty() }
    MenuTrigger(
        label = stringResource(R.string.book_detail_highlights_jump),
        color = palette.accentText,
        tag = HighlightsTestTags.JUMP,
        modifier = modifier,
    ) { close ->
        chapters.forEach { column ->
            val label = chapterLabel(column.title, column.colors.size)
            DropdownMenuItem(
                text = {
                    Row(Modifier.widthIn(min = 200.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            column.title,
                            style = uiTextStyle(15, FontWeight.Normal, palette.ink0),
                            modifier = Modifier.weight(1f).testTag(HighlightsTestTags.jumpItemTitle(column.index)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // A fixed slot, right-aligned, so the counts of every item line up in one column.
                        Text(
                            column.colors.size.toString(),
                            style = uiTextStyle(13, FontWeight.Medium, palette.ink2),
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .padding(start = Spacing.md)
                                .widthIn(min = 28.dp)
                                .testTag(HighlightsTestTags.jumpItemCount(column.index)),
                        )
                    }
                },
                onClick = {
                    close()
                    onJump(column.index)
                },
                modifier = Modifier
                    .testTag(HighlightsTestTags.jumpItem(column.index))
                    .semantics { contentDescription = label; role = Role.Button },
            )
        }
    }
}

/** What a column or a row is called to a screen reader: its title and how many highlights it holds. */
@Composable
internal fun chapterLabel(title: String, highlights: Int): String =
    pluralStringResource(R.plurals.book_detail_highlights_chapter_label, highlights, title, highlights)

/** The search summary line, worded from the app's plurals. */
@Composable
private fun searchSummary(summary: SearchSummary): String {
    val resources = LocalResources.current
    val wording = remember(resources) {
        SummaryWording(
            matches = { resources.getQuantityString(R.plurals.book_detail_highlights_matches, it, it) },
            chapters = { resources.getQuantityString(R.plurals.book_detail_highlights_chapters, it, it) },
            joined = { matches, chapters -> resources.getString(R.string.book_detail_highlights_summary, matches, chapters) },
        )
    }
    return matchSummary(summary.matches, summary.chapters, wording)
}
