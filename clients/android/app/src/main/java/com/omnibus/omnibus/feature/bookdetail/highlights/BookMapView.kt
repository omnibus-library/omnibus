package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private val COLUMN_GAP = 1.dp
private val MIN_COLUMN_WIDTH = 2.dp
private val DOT = 5.dp
private val DOT_GAP = 3.dp
private val MATCH_COUNT_DIGIT = 6.dp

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
    val percent = map.mark?.percent
    val description = if (percent == null) {
        stringResource(R.string.book_detail_highlights_map)
    } else {
        stringResource(R.string.book_detail_highlights_map_you, percent)
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().testTag(HighlightsTestTags.MAP).clearAndSetSemantics { contentDescription = description },
    ) {
        val totalPx = constraints.maxWidth
        val gap = with(density) { COLUMN_GAP.toPx() }
        val widths = remember(map.columns, totalPx) {
            columnWidths(map.columns.map { it.weight }, totalPx.toFloat(), gap, with(density) { MIN_COLUMN_WIDTH.toPx() })
        }
        val starts = remember(widths) { columnStarts(widths, gap) }
        val markX = map.mark?.let { starts[it.column] + widths[it.column] * (it.fill / 100).toFloat() }
        Column {
            Box(Modifier.fillMaxWidth().height(PLATE_HEIGHT + PILL_ROOM)) {
                Canvas(Modifier.fillMaxWidth().height(PLATE_HEIGHT).align(Alignment.BottomStart)) {
                    drawColumns(map, widths, starts, palette.line2, palette.ink0)
                }
                map.columns.forEachIndexed { i, column ->
                    val matches = column.matches ?: 0
                    if (matches > 0 && widths[i] >= matches.toString().length * with(density) { MATCH_COUNT_DIGIT.toPx() }) {
                        Text(
                            matches.toString(),
                            style = monoTextStyle(10, palette.ink0),
                            modifier = Modifier.alignedAt(starts[i] + widths[i] / 2f, totalPx, centered = true),
                        )
                    }
                }
                if (markX != null && percent != null) {
                    Text(
                        stringResource(R.string.book_detail_highlights_map_marker, percent),
                        style = uiTextStyle(11, FontWeight.SemiBold, palette.bg0),
                        modifier = Modifier
                            .alignedAt(markX, totalPx, centered = true)
                            .testTag(HighlightsTestTags.MARKER)
                            .clip(RoundedCornerShape(50))
                            .background(palette.ink0)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(16.dp)) {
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
    val dot = DOT.toPx()
    val step = dot + DOT_GAP.toPx()
    val perRow = max(1, ((width + DOT_GAP.toPx()) / step).toInt())
    val used = minOf(perRow, colors.size) * step - DOT_GAP.toPx()
    val left = x + (width - used) / 2f
    colors.forEachIndexed { k, color ->
        val cx = left + (k % perRow) * step + dot / 2f
        val cy = size.height - DOT_GAP.toPx() - dot / 2f - (k / perRow) * step
        if (cy >= 0f) drawCircle(color.tint(), dot / 2f, Offset(cx, cy), alpha = alpha)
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
    var expanded by remember { mutableStateOf(false) }
    val chapters = map.columns.filter { it.colors.isNotEmpty() }
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button) { expanded = true }
                .padding(horizontal = Spacing.sm)
                .testTag(HighlightsTestTags.JUMP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.book_detail_highlights_jump),
                style = uiTextStyle(14, FontWeight.Medium, palette.accentText),
            )
            Spacer(Modifier.width(Spacing.xs))
            Text("▾", style = uiTextStyle(12, FontWeight.Medium, palette.accentText))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = palette.bg2,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
        ) {
            chapters.forEach { column ->
                val label = chapterLabel(column.title, column.colors.size)
                DropdownMenuItem(
                    text = {
                        Row(Modifier.widthIn(min = 200.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                column.title,
                                style = uiTextStyle(15, FontWeight.Normal, palette.ink0),
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                column.colors.size.toString(),
                                style = uiTextStyle(13, FontWeight.Medium, palette.ink2),
                                modifier = Modifier.padding(start = Spacing.md),
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onJump(column.index)
                    },
                    modifier = Modifier
                        .testTag(HighlightsTestTags.jumpItem(column.index))
                        .semantics { contentDescription = label; role = Role.Button },
                )
            }
        }
    }
}

/** What a column or a row is called to a screen reader: its title and how many highlights it holds. */
@Composable
internal fun chapterLabel(title: String, highlights: Int): String =
    pluralStringResource(R.plurals.book_detail_highlights_chapter_label, highlights, title, highlights)

/** "14 matches in 7 chapters", or just the matches when none sit in a chapter. */
@Composable
private fun searchSummary(summary: SearchSummary): String {
    val matches = pluralStringResource(R.plurals.book_detail_highlights_matches, summary.matches, summary.matches)
    if (summary.chapters == 0) return matches
    val chapters = pluralStringResource(R.plurals.book_detail_highlights_chapters, summary.chapters, summary.chapters)
    return stringResource(R.string.book_detail_highlights_summary, matches, chapters)
}
