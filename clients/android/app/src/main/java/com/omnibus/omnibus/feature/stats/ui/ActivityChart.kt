package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.stats.ActivityGrid
import com.omnibus.omnibus.feature.stats.activityOpacity
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.max

/** Test tags for the chart and its card, so UI tests can find their parts. */
internal object ActivityChartTestTags {
    const val CARD = "activity-chart-card"
    const val LABEL = "activity-chart-label"
    const val SCROLLER = "activity-chart-scroller"
    const val GRID = "activity-chart-grid"
    const val LEGEND = "activity-chart-legend"
}

private val CELL = 11.dp
private val GAP = 3.dp
private val CELL_CORNER = 2.5.dp
private val LABEL_GAP = 5.dp
private val LEGEND_CELL = 9.dp

/** Space between the card's label, chart and legend. */
private val CARD_GAP = 10.dp

/** The legend's five steps, as shares of the busiest day. */
private val LEGEND_SHARES = listOf(0, 1, 2, 3, 4)

/**
 * A square's color: the accent at [opacity], or a faint neutral for zero, which reads as an empty slot in a calendar
 * rather than as a chip or as nothing.
 */
private fun cellColor(palette: OmnibusPalette, opacity: Float): Color =
    if (opacity > 0f) palette.accent.copy(alpha = opacity) else palette.bg2.copy(alpha = 0.75f)

/**
 * The reading activity grid under its month labels. It is as wide as its squares, or as wide as the space it has if
 * that is less. When it is wider than that space, it scrolls sideways and opens on the newest week. A screen reader
 * reads it as one item.
 *
 * It runs left to right in every locale, so time always runs the same way.
 */
@Composable
internal fun ActivityChart(
    grid: ActivityGrid,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = monoTextStyle(8.5.sp, palette.ink3).copy(fontWeight = FontWeight.Medium)
    val labels = remember(grid, labelStyle, density) {
        grid.columns.mapIndexedNotNull { index, column ->
            column.monthLabel?.let { index to measurer.measure(it, labelStyle, maxLines = 1, softWrap = false) }
        }
    }
    val labelHeight = remember(labelStyle, density) { measurer.measure("Mar", labelStyle).size.height }
    val summary = pluralStringResource(R.plurals.stats_activity_a11y_summary, grid.activeDays, grid.activeDays)

    val columnCount = grid.columns.size
    val width: Float
    val height: Float
    with(density) {
        val gridWidth = (CELL * columnCount + GAP * (columnCount - 1)).toPx()
        // The last column's label can reach past its square, and the scroll would clip it.
        val labelsEnd = labels.maxOfOrNull { (index, label) -> (CELL + GAP).toPx() * index + label.size.width } ?: 0f
        width = max(gridWidth, labelsEnd)
        height = labelHeight + (LABEL_GAP + CELL * 7 + GAP * 6).toPx()
    }
    val size = with(density) { Modifier.size(width.toDp(), height.toDp()) }

    Box(modifier) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier
                    .testTag(ActivityChartTestTags.SCROLLER)
                    // Reversed, so zero is the newest week: the chart opens there, and a position saved while the whole
                    // grid fitted still means the newest week in a narrower window.
                    .horizontalScroll(rememberScrollState(), reverseScrolling = true),
            ) {
                Canvas(
                    size
                        .testTag(ActivityChartTestTags.GRID)
                        .semantics { contentDescription = summary },
                ) {
                    val step = (CELL + GAP).toPx()
                    val cell = Size(CELL.toPx(), CELL.toPx())
                    val corner = CornerRadius(CELL_CORNER.toPx())
                    val top = labelHeight + LABEL_GAP.toPx()
                    labels.forEach { (index, label) -> drawText(label, topLeft = Offset(step * index, 0f)) }
                    grid.columns.forEachIndexed { column, week ->
                        week.cells.forEachIndexed { row, day ->
                            drawRoundRect(
                                color = cellColor(palette, day.opacity),
                                topLeft = Offset(step * column, top + step * row),
                                size = cell,
                                cornerRadius = corner,
                            )
                        }
                    }
                }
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
 * The card around the reading activity: its "Reading Activity" label in the top left corner, the [ActivityChart] under
 * it, and the legend under that with its trailing edge under the chart's.
 *
 * The card is only as wide as its content, and no wider than the space it has. The chart is what scrolls sideways,
 * inside the card, so the card, the label and the legend stay put.
 */
@Composable
internal fun ActivityCard(grid: ActivityGrid, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        modifier
            .testTag(ActivityChartTestTags.CARD)
            .clip(shape)
            .background(palette.bg1)
            .border(1.dp, palette.line, shape)
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(CARD_GAP),
    ) {
        Text(
            text = stringResource(R.string.stats_activity_label).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
            modifier = Modifier
                .testTag(ActivityChartTestTags.LABEL)
                .semantics { heading() },
        )
        ActivityChart(grid)
        ActivityLegend(Modifier.align(Alignment.End))
    }
}
