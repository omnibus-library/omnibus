package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.stats.ACTIVITY_CORNER_SHARE
import com.omnibus.omnibus.feature.stats.ACTIVITY_GAP_SHARE
import com.omnibus.omnibus.feature.stats.ActivityGrid
import com.omnibus.omnibus.feature.stats.activityOpacity
import com.omnibus.omnibus.feature.stats.activitySquareSide
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.ceil
import kotlin.math.max

/** Test tags for the chart and its card, so UI tests can find their parts. */
internal object ActivityChartTestTags {
    const val CARD = "activity-chart-card"
    const val LABEL = "activity-chart-label"
    const val SCROLLER = "activity-chart-scroller"
    const val GRID = "activity-chart-grid"
    const val LEGEND = "activity-chart-legend"
}

/** A side of the chart, as the reader sees it. The chart always runs left to right. */
internal enum class ChartEdge { Leading, Trailing }

/** The sides of the chart that fade because squares are scrolled out of view past them. */
internal val FadedEdges = SemanticsPropertyKey<Set<ChartEdge>>("FadedEdges")
private var SemanticsPropertyReceiver.fadedEdges by FadedEdges

/** Squares in a column. */
private const val ROWS = 7

/** The smallest a square can be, and its size when nothing makes the card taller. */
private val MIN_CELL = 11.dp
private val LABEL_GAP = 5.dp
private val LEGEND_CELL = 9.dp

/** How far a scrolled edge fades into the card. */
private val FADE = 28.dp

/** Space between the card's label, chart, legend and empty line. */
private val CARD_GAP = 10.dp

/** The legend's five steps, as shares of the busiest day. */
private val LEGEND_SHARES = listOf(0, 1, 2, 3, 4)

/**
 * A square's color: the accent at [opacity], or a faint neutral for zero, which reads as an empty slot in a calendar
 * rather than as a chip or as nothing.
 */
private fun cellColor(palette: OmnibusPalette, opacity: Float): Color =
    if (opacity > 0f) palette.accent.copy(alpha = opacity) else palette.bg2.copy(alpha = 0.75f)

@Composable
private fun monthLabelStyle(): TextStyle =
    monoTextStyle(8.5.sp, OmnibusTheme.palette.ink3).copy(fontWeight = FontWeight.Medium)

/** The height of the month labels above the squares and the gap under them, in pixels. */
@Composable
private fun monthLabelsHeight(): Int {
    val measurer = rememberTextMeasurer()
    val style = monthLabelStyle()
    val density = LocalDensity.current
    return remember(style, density) {
        measurer.measure("Mar", style).size.height + with(density) { LABEL_GAP.roundToPx() }
    }
}

/**
 * The reading activity grid under its month labels. Its squares are 11dp a side, or larger when its height is bounded
 * and leaves room for them to grow, so give it unbounded height for its natural size. It is as wide as its squares, or as wide as the space it has if that is less. When it
 * is wider than that space, it scrolls sideways, opens on the newest week, and fades into [surface] at each side with
 * squares scrolled out of view. A screen reader reads it as one item.
 *
 * It runs left to right in every locale, so time always runs the same way.
 */
@Composable
internal fun ActivityChart(
    grid: ActivityGrid,
    surface: Color,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = monthLabelStyle()
    val labels = remember(grid, labelStyle, density) {
        grid.columns.mapIndexedNotNull { index, column ->
            column.monthLabel?.let { index to measurer.measure(it, labelStyle, maxLines = 1, softWrap = false) }
        }
    }
    val labelsHeight = monthLabelsHeight()
    val minCell = with(density) { MIN_CELL.toPx() }
    val summary = pluralStringResource(R.plurals.stats_activity_a11y_summary, grid.activeDays, grid.activeDays)
    val columnCount = grid.columns.size
    // Reversed, so zero is the newest week: the chart opens there, and a position saved while the whole grid fitted
    // still means the newest week in a narrower window.
    val scroll = rememberScrollState()
    // Reversed: scrolling forward reveals older weeks, on the leading side. The furthest it can scroll is unknown, and
    // reads as endless, until the chart is first measured.
    val fadeLeading by remember(scroll) {
        derivedStateOf { scroll.maxValue != Int.MAX_VALUE && scroll.canScrollForward }
    }
    val fadeTrailing by remember(scroll) { derivedStateOf { scroll.canScrollBackward } }

    Box(modifier) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier
                    .testTag(ActivityChartTestTags.SCROLLER)
                    .semantics {
                        fadedEdges = buildSet {
                            if (fadeLeading) add(ChartEdge.Leading)
                            if (fadeTrailing) add(ChartEdge.Trailing)
                        }
                    }
                    .drawWithContent {
                        drawContent()
                        val fade = FADE.toPx().coerceAtMost(size.width / 2)
                        // Read here rather than from composition, so the fades follow the scroll in the same frame.
                        if (scroll.canScrollForward) {
                            drawRect(
                                Brush.horizontalGradient(listOf(surface, Color.Transparent), startX = 0f, endX = fade),
                                size = Size(fade, size.height),
                            )
                        }
                        if (scroll.canScrollBackward) {
                            drawRect(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, surface),
                                    startX = size.width - fade,
                                    endX = size.width,
                                ),
                                topLeft = Offset(size.width - fade, 0f),
                                size = Size(fade, size.height),
                            )
                        }
                    }
                    .horizontalScroll(scroll, reverseScrolling = true),
            ) {
                Spacer(
                    Modifier
                        .layout { measurable, constraints ->
                            // A bounded height is the room a stretched card leaves the chart; an unbounded one asks
                            // for its natural size. Either way the squares are what grow.
                            val room = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f
                            val cell = activitySquareSide(room, labelsHeight.toFloat(), minCell)
                            val step = cell * (1 + ACTIVITY_GAP_SHARE)
                            val gridWidth = step * columnCount - cell * ACTIVITY_GAP_SHARE
                            // The last column's label can reach past its square, and the scroll would clip it.
                            val labelsEnd = labels.maxOfOrNull { (index, label) -> step * index + label.size.width } ?: 0f
                            val width = ceil(max(gridWidth, labelsEnd)).toInt()
                            val height = constraints.constrainHeight(
                                ceil(labelsHeight + step * ROWS - cell * ACTIVITY_GAP_SHARE).toInt(),
                            )
                            val placeable = measurable.measure(Constraints.fixed(width, height))
                            layout(width, height) { placeable.place(0, 0) }
                        }
                        .testTag(ActivityChartTestTags.GRID)
                        .semantics { contentDescription = summary }
                        .drawBehind {
                            val cell = (size.height - labelsHeight) / (ROWS + (ROWS - 1) * ACTIVITY_GAP_SHARE)
                            val step = cell * (1 + ACTIVITY_GAP_SHARE)
                            val square = Size(cell, cell)
                            val corner = CornerRadius(cell * ACTIVITY_CORNER_SHARE)
                            val top = labelsHeight.toFloat()
                            labels.forEach { (index, label) -> drawText(label, topLeft = Offset(step * index, 0f)) }
                            grid.columns.forEachIndexed { column, week ->
                                week.cells.forEachIndexed { row, day ->
                                    drawRoundRect(
                                        color = cellColor(palette, day.opacity),
                                        topLeft = Offset(step * column, top + step * row),
                                        size = square,
                                        cornerRadius = corner,
                                    )
                                }
                            }
                        },
                )
            }
        }
    }
}

/**
 * The key under the chart, from an empty day to the busiest. It means nothing read aloud, so it has no semantics. It is
 * only as wide as its content, so the caller places its trailing edge under the chart's.
 */
@Composable
internal fun ActivityLegend(modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val textStyle = uiTextStyle(10.sp, FontWeight.Normal, palette.ink3)
    Row(
        modifier = modifier.clearAndSetSemantics { testTag = ActivityChartTestTags.LEGEND },
        horizontalArrangement = Arrangement.spacedBy(LABEL_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.stats_activity_legend_less), style = textStyle)
        LEGEND_SHARES.forEach { share ->
            Box(
                Modifier
                    .size(LEGEND_CELL)
                    .background(
                        cellColor(palette, activityOpacity(share.toLong(), LEGEND_SHARES.last().toLong())),
                        RoundedCornerShape(2.dp),
                    ),
            )
        }
        Text(stringResource(R.string.stats_activity_legend_more), style = textStyle)
    }
}

/**
 * The reading activity card, a card-sized cell of the general stats grid: its "Reading Activity" label in the top left
 * corner, the [ActivityChart] under it, the legend under that with its trailing edge under the chart's, and a line
 * saying so when the chart is empty. [grid] is null while the stats load, which draws a placeholder for the chart.
 *
 * The card takes the width and height it is given. When that is taller than the card needs, because a taller card
 * shares its row, the squares grow to fill it. The chart is what scrolls sideways, inside the card, so the card, the
 * label and the legend stay put.
 *
 * It is a plain [Layout], not a subcomposition, because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun ActivityCard(grid: ActivityGrid?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val surface = LocalStatsSurface.current.card
    val labelsHeight = monthLabelsHeight()
    val naturalChartHeight = with(LocalDensity.current) {
        labelsHeight.toDp() + MIN_CELL * (ROWS + (ROWS - 1) * ACTIVITY_GAP_SHARE)
    }

    Layout(
        content = {
            Text(
                text = stringResource(R.string.stats_activity_label).uppercase(),
                style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                modifier = Modifier
                    .testTag(ActivityChartTestTags.LABEL)
                    .semantics { heading() },
            )
            if (grid == null) {
                StatsPlaceholder(Modifier.fillMaxWidth().height(naturalChartHeight))
            } else {
                ActivityChart(grid, surface = surface)
            }
            ActivityLegend()
            if (grid != null && grid.activeDays == 0) {
                Text(
                    text = stringResource(R.string.stats_activity_empty),
                    style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                )
            }
        },
        modifier = modifier
            .testTag(ActivityChartTestTags.CARD)
            .statsCard()
            .padding(Spacing.md),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val gap = CARD_GAP.roundToPx()
        val label = measurables[0].measure(loose)
        val legend = measurables[2].measure(loose)
        val note = measurables.getOrNull(3)?.measure(loose)
        val fixed = label.height + legend.height + (note?.let { it.height + gap } ?: 0) + gap * 2
        // A card stretched to its row's height gives the chart whatever the rest leaves.
        val stretched = constraints.hasBoundedHeight && constraints.minHeight > 0
        val chart = measurables[1].measure(
            if (stretched) {
                loose.copy(maxHeight = (constraints.minHeight - fixed).coerceAtLeast(0))
            } else {
                loose
            },
        )

        val chartTop = label.height + gap
        val legendTop = chartTop + chart.height + gap
        val noteTop = legendTop + legend.height + gap
        val contentHeight = legendTop + legend.height + (note?.let { it.height + gap } ?: 0)
        layout(width, max(constraints.minHeight, contentHeight)) {
            label.placeRelative(0, 0)
            chart.placeRelative(0, chartTop)
            // The legend ends under the visible part of the chart, which is the whole card when it scrolls.
            legend.placeRelative((chart.width - legend.width).coerceAtLeast(0), legendTop)
            note?.placeRelative(0, noteTop)
        }
    }
}
