package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.DONUT_GENRES
import com.omnibus.omnibus.feature.stats.GenreSlice
import com.omnibus.omnibus.feature.stats.ReadListenSplit
import com.omnibus.omnibus.feature.stats.TimeSplit
import com.omnibus.omnibus.feature.stats.timeSplit
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.max
import kotlin.math.min

/** Test tags for the time split card. */
internal object TimeSplitTestTags {
    const val CARD = "time-split-card"
    const val DONUT = "time-split-donut"
    const val READ = "time-split-read"
    const val LISTENED = "time-split-listened"
}

/** The narrowest card that puts the legend beside the donut rather than below it. */
internal val SPLIT_LEGEND_BESIDE_WIDTH = 400.dp

private val CARD_PADDING = 16.dp
private val DONUT_SIZE = 140.dp
private val RING_WIDTH = 16.dp
private val LABEL_GAP = 16.dp
private val BESIDE_GAP = 22.dp
private val BELOW_GAP = 16.dp
private val LEGEND_ROW_GAP = 9.dp
private val SWATCH_SIZE = 10.dp
private val NOTE_GAP = 12.dp
private val SPLIT_GAP = 20.dp
private val SPLIT_HALVES_GAP = 24.dp
private val BAR_HEIGHT = 6.dp

private const val DEGREES_PER_PERCENT = 3.6f
private const val TOP_DEGREES = -90f

/**
 * The time split card, after the reading clock in the time range recap: its label, a donut of the range's books by
 * genre with its legend beside it, or below it when the card is under [SPLIT_LEGEND_BESIDE_WIDTH] wide, a note counting
 * the books without a genre, and two bars splitting the range's time between reading and listening. A range with no
 * genres shows a line saying so in place of the donut and legend; one with no time shows no bars. [summary] is null
 * while the range loads, which draws an empty ring and placeholders in the loaded layout.
 *
 * It takes the width it is given, and any taller height, with its content at the top. Nothing in it subcomposes,
 * because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun TimeSplitCard(summary: StatsSummary?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val split = remember(summary) { summary?.let(::timeSplit) }
    Column(
        modifier
            .testTag(TimeSplitTestTags.CARD)
            .statsCard()
            .padding(CARD_PADDING),
    ) {
        Text(
            text = stringResource(R.string.stats_split_label).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
            modifier = Modifier.semantics { heading() },
        )
        when {
            split == null -> {
                LoadingDonut(Modifier.padding(top = LABEL_GAP))
                SplitBars(split = null)
            }
            split.slices.isEmpty() -> {
                Text(
                    text = stringResource(R.string.stats_split_empty),
                    style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                    modifier = Modifier.padding(top = LABEL_GAP),
                )
                split.split?.let { SplitBars(it) }
            }
            else -> {
                GenreDonut(split, Modifier.padding(top = LABEL_GAP))
                split.untaggedNote?.let { note ->
                    Text(
                        text = note,
                        style = uiTextStyle(11.sp, FontWeight.Normal, palette.ink3),
                        modifier = Modifier.padding(top = NOTE_GAP),
                    )
                }
                split.split?.let { SplitBars(it) }
            }
        }
    }
}

/** The donut and its legend, which a screen reader reads as one item. */
@Composable
private fun GenreDonut(split: TimeSplit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    DonutBody(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = split.donutSummary
            testTag = TimeSplitTestTags.DONUT
        },
        donut = {
            Box(
                Modifier.drawBehind {
                    val ring = RING_WIDTH.toPx()
                    val diameter = size.minDimension - ring
                    val topLeft = Offset(center.x - diameter / 2, center.y - diameter / 2)
                    var start = TOP_DEGREES
                    split.slices.forEach { slice ->
                        val sweep = slice.percent * DEGREES_PER_PERCENT
                        if (sweep > 0f) {
                            drawArc(
                                color = palette.genreColor(slice.rank),
                                startAngle = start,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = Size(diameter, diameter),
                                style = Stroke(width = ring),
                            )
                        }
                        start += sweep
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = split.tagged,
                        style = displayTextStyle(26.sp, palette.ink0, FontWeight.SemiBold).copy(lineHeight = 26.sp),
                    )
                    Text(
                        text = stringResource(R.string.stats_split_tagged),
                        style = monoTextStyle(9.5.sp, palette.ink3),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        },
        legend = {
            Column(verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                split.slices.forEach { slice -> LegendRow(slice) }
            }
        },
    )
}

@Composable
private fun LegendRow(slice: GenreSlice) {
    val palette = OmnibusTheme.palette
    LegendRowFrame(
        swatch = { Swatch(palette.genreColor(slice.rank)) },
        name = {
            Text(text = slice.name, style = uiTextStyle(13.sp, FontWeight.Normal, palette.ink1))
        },
        percent = {
            Text(text = "${slice.percent}%", style = monoTextStyle(11.sp, palette.ink2))
        },
    )
}

@Composable
private fun Swatch(color: Color) {
    Box(
        Modifier
            .size(SWATCH_SIZE)
            .background(color, RoundedCornerShape(2.dp)),
    )
}

/** A legend row: [swatch], then [name] across the rest, then [percent]. */
@Composable
private fun LegendRowFrame(
    swatch: @Composable () -> Unit,
    name: @Composable () -> Unit,
    percent: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        swatch()
        Box(Modifier.weight(1f)) { name() }
        percent()
    }
}

/** The donut while the range loads: an empty ring, and a placeholder legend row for each named genre. */
@Composable
private fun LoadingDonut(modifier: Modifier = Modifier) {
    DonutBody(
        modifier = modifier,
        donut = { StatsPlaceholder(shape = RingShape(RING_WIDTH)) },
        legend = {
            Column(verticalArrangement = Arrangement.spacedBy(LEGEND_ROW_GAP)) {
                repeat(DONUT_GENRES) {
                    LegendRowFrame(
                        swatch = { StatsPlaceholder(Modifier.size(SWATCH_SIZE), shape = RoundedCornerShape(2.dp)) },
                        name = { StatsPlaceholder(Modifier.padding(vertical = 2.dp).fillMaxWidth(0.6f).height(13.dp)) },
                        percent = { StatsPlaceholder(Modifier.size(26.dp, 11.dp)) },
                    )
                }
            }
        },
    )
}

/**
 * Lays out [donut] with [legend] beside it, or centred above it when the card is under [SPLIT_LEGEND_BESIDE_WIDTH]
 * wide. The donut is drawn at the size it is given.
 */
@Composable
private fun DonutBody(
    donut: @Composable () -> Unit,
    legend: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        contents = listOf(donut, legend),
        modifier = modifier.fillMaxWidth(),
    ) { (donutMeasurables, legendMeasurables), constraints ->
        val plan = BodyPlan(this, constraints.maxWidth)
        val ring = donutMeasurables.single().measure(Constraints.fixed(plan.donut, plan.donut))
        val list = legendMeasurables.single().measure(Constraints(maxWidth = plan.legendWidth))
        val height = max(constraints.minHeight, plan.height(list.height))
        layout(constraints.maxWidth, height) {
            if (plan.beside) {
                ring.placeRelative(0, (height - ring.height) / 2)
                list.placeRelative(ring.width + plan.gap, (height - list.height) / 2)
            } else {
                ring.placeRelative((constraints.maxWidth - ring.width) / 2, 0)
                list.placeRelative(0, ring.height + plan.gap)
            }
        }
    }
}

/** Where the donut and the legend go in a body [width] wide, the card's padding left out. */
private class BodyPlan(density: Density, width: Int) {
    val beside = with(density) { width + (CARD_PADDING * 2).roundToPx() >= SPLIT_LEGEND_BESIDE_WIDTH.roundToPx() }
    val donut = min(with(density) { DONUT_SIZE.roundToPx() }, width)
    val gap = with(density) { (if (beside) BESIDE_GAP else BELOW_GAP).roundToPx() }
    val legendWidth = if (beside) (width - donut - gap).coerceAtLeast(0) else width

    fun height(legend: Int): Int = if (beside) max(donut, legend) else donut + gap + legend
}

/** An annulus [thickness] wide, for the loading donut's empty ring. */
private class RingShape(private val thickness: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val inset = with(density) { thickness.toPx() }
        val path = Path().apply {
            fillType = PathFillType.EvenOdd
            addOval(Rect(Offset.Zero, size))
            addOval(Rect(inset, inset, size.width - inset, size.height - inset))
        }
        return Outline.Generic(path)
    }
}

/**
 * The reading and listening bars side by side, above a rule. [split] is null while the range loads, which draws their
 * names with placeholders in place of the shares and bars.
 */
@Composable
private fun SplitBars(split: ReadListenSplit?) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = SPLIT_GAP)
            .drawBehind {
                drawLine(palette.line2, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            }
            .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(SPLIT_HALVES_GAP),
    ) {
        SplitHalf(
            name = stringResource(R.string.stats_split_read),
            percent = split?.read,
            color = palette.genreColor(0),
            modifier = Modifier.weight(1f).testTag(TimeSplitTestTags.READ),
        )
        SplitHalf(
            name = stringResource(R.string.stats_split_listened),
            percent = split?.listened,
            color = palette.genreColor(1),
            modifier = Modifier.weight(1f).testTag(TimeSplitTestTags.LISTENED),
        )
    }
}

/** One bar: its name and share over it, read together. A null [percent] draws placeholders for both. */
@Composable
private fun SplitHalf(name: String, percent: Int?, color: Color, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = name, style = uiTextStyle(13.sp, FontWeight.Normal, palette.ink1))
            if (percent == null) {
                StatsPlaceholder(Modifier.size(28.dp, 11.dp))
            } else {
                Text(text = "$percent%", style = monoTextStyle(11.sp, palette.ink2))
            }
        }
        if (percent == null) {
            StatsPlaceholder(Modifier.fillMaxWidth().height(BAR_HEIGHT), shape = CircleShape)
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(BAR_HEIGHT)
                    .clip(CircleShape)
                    .background(palette.line),
            ) {
                if (percent > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth(percent / 100f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(color),
                    )
                }
            }
        }
    }
}
