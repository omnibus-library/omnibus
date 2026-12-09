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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutIdParentData
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.ClockTone
import com.omnibus.omnibus.feature.stats.ReadingClock
import com.omnibus.omnibus.feature.stats.WeekdayRow
import com.omnibus.omnibus.feature.stats.readingClock
import com.omnibus.omnibus.feature.stats.unzonedNote
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.max
import kotlin.math.min

/** Test tags for the reading clock card. */
internal object ReadingClockTestTags {
    const val CARD = "reading-clock-card"
    const val DIAL = "reading-clock-dial"
    const val SIDE = "reading-clock-side"

    /** Each weekday row's tag is this followed by its label, as "Mon". */
    const val WEEKDAY = "reading-clock-weekday-"
}

/** The narrowest card that puts the dial beside the sentence and the bars rather than above them. */
internal val CLOCK_SIDE_BY_SIDE_WIDTH = 520.dp

private val CARD_PADDING = 16.dp
private val DIAL_SIZE = 160.dp

/** The hub's ring, inside the ticks. */
private val HUB_RADIUS = 35.dp

/** Where every tick starts, just outside the hub's ring, so the ticks read as a rim. */
private val TICK_INSET = 38.dp
private val TICK_WIDTH = 6.dp

private val LABEL_GAP = 16.dp
private val BESIDE_GAP = 26.dp
private val ABOVE_GAP = 18.dp
private val NOTE_GAP = 12.dp
private val ROW_GAP = 10.dp
private val BAR_HEIGHT = 6.dp
private val DAY_LABEL_WIDTH = 28.dp

/** The weekday labels a loading card shows, so it keeps the loaded card's layout. */
private val LOADING_DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private enum class Part { Label, Dial, Side, Empty, Note }

/**
 * The reading clock card, the first card of the time range recap: its label, the dial of the range's hours beside the
 * sentence and the weekday bars, or above them when the card is under [CLOCK_SIDE_BY_SIDE_WIDTH] wide, and a footnote
 * for time recorded without a time zone. A range with no local time shows a line saying so in place of the dial, the
 * sentence and the bars. [summary] is null while the range loads, which draws placeholders in the loaded layout.
 *
 * It takes the width it is given, and any taller height, with its content at the top. It is a plain [Layout], not a
 * subcomposition, because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun ReadingClockCard(summary: StatsSummary?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val clock = remember(summary) { summary?.let(::readingClock) }
    val note = remember(summary) { summary?.let { unzonedNote(it.unzonedSeconds) } }

    Layout(
        content = {
            Text(
                text = stringResource(R.string.stats_clock_label).uppercase(),
                style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                modifier = Modifier
                    .layoutId(Part.Label)
                    .semantics { heading() },
            )
            when {
                summary == null -> {
                    StatsPlaceholder(Modifier.layoutId(Part.Dial), shape = CircleShape)
                    LoadingSide(Modifier.layoutId(Part.Side))
                }
                clock == null -> Text(
                    text = stringResource(R.string.stats_clock_empty),
                    style = uiTextStyle(13.5.sp, FontWeight.Normal, palette.ink2),
                    modifier = Modifier.layoutId(Part.Empty),
                )
                else -> {
                    Dial(clock, Modifier.layoutId(Part.Dial))
                    ClockSide(clock, Modifier.layoutId(Part.Side))
                }
            }
            if (note != null) {
                Text(
                    text = note,
                    style = uiTextStyle(11.sp, FontWeight.Normal, palette.ink3),
                    modifier = Modifier.layoutId(Part.Note),
                )
            }
        },
        modifier = modifier
            .testTag(ReadingClockTestTags.CARD)
            .statsCard(),
        measurePolicy = ClockCardPolicy,
    )
}

/**
 * Lays the card out at its own width, so the dial's place follows the card's width, padding included. Its intrinsic
 * heights follow the same rules as its measure, so a grid row can match it.
 */
private object ClockCardPolicy : MeasurePolicy {

    /** Where the card's parts go across a card [width] wide. */
    private class Plan(density: Density, width: Int) {
        val pad = with(density) { CARD_PADDING.roundToPx() }
        val inner = (width - pad * 2).coerceAtLeast(0)
        val beside = with(density) { width >= CLOCK_SIDE_BY_SIDE_WIDTH.roundToPx() }
        val dial = min(with(density) { DIAL_SIZE.roundToPx() }, inner)
        val gap = with(density) { (if (beside) BESIDE_GAP else ABOVE_GAP).roundToPx() }
        val sideWidth = if (beside) (inner - dial - gap).coerceAtLeast(0) else inner
        val labelGap = with(density) { LABEL_GAP.roundToPx() }
        val noteGap = with(density) { NOTE_GAP.roundToPx() }

        /** The body's height, from the side's height when there is a dial, or the empty line's when there isn't. */
        fun bodyHeight(hasDial: Boolean, side: Int, empty: Int): Int = when {
            !hasDial -> empty
            beside -> max(dial, side)
            else -> dial + gap + side
        }

        fun height(label: Int, body: Int, note: Int?): Int =
            pad + label + labelGap + body + (note?.let { noteGap + it } ?: 0) + pad
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = constraints.maxWidth
        val plan = Plan(this, width)
        val loose = Constraints(maxWidth = plan.inner)
        val label = measurables.label().measure(loose)
        val dial = measurables.part(Part.Dial)?.measure(Constraints.fixed(plan.dial, plan.dial))
        val side = measurables.part(Part.Side)?.measure(Constraints(maxWidth = plan.sideWidth))
        val empty = measurables.part(Part.Empty)?.measure(loose)
        val note = measurables.part(Part.Note)?.measure(loose)

        val body = plan.bodyHeight(dial != null, side?.height ?: 0, empty?.height ?: 0)
        val height = max(constraints.minHeight, plan.height(label.height, body, note?.height))
        val bodyTop = plan.pad + label.height + plan.labelGap
        return layout(width, height) {
            label.placeRelative(plan.pad, plan.pad)
            empty?.placeRelative(plan.pad, bodyTop)
            if (dial != null) placeDial(plan, dial, side, bodyTop, body)
            note?.placeRelative(plan.pad, bodyTop + body + plan.noteGap)
        }
    }

    private fun Placeable.PlacementScope.placeDial(plan: Plan, dial: Placeable, side: Placeable?, top: Int, body: Int) {
        if (plan.beside) {
            dial.placeRelative(plan.pad, top + (body - dial.height) / 2)
            side?.placeRelative(plan.pad + dial.width + plan.gap, top + (body - side.height) / 2)
        } else {
            dial.placeRelative(plan.pad + (plan.inner - dial.width) / 2, top)
            side?.placeRelative(plan.pad, top + dial.height + plan.gap)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width) { measurable, w -> measurable.minIntrinsicHeight(w) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width) { measurable, w -> measurable.maxIntrinsicHeight(w) }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        CARD_PADDING.roundToPx() * 2 + DIAL_SIZE.roundToPx()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val texts = listOf(Part.Label, Part.Empty, Part.Note)
            .maxOf { measurables.part(it)?.maxIntrinsicWidth(height) ?: 0 }
        val body = measurables.part(Part.Side)
            ?.let { DIAL_SIZE.roundToPx() + BESIDE_GAP.roundToPx() + it.maxIntrinsicWidth(height) } ?: 0
        return CARD_PADDING.roundToPx() * 2 + max(texts, body)
    }

    private fun IntrinsicMeasureScope.intrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
        heightOf: (IntrinsicMeasurable, Int) -> Int,
    ): Int {
        val plan = Plan(this, width)
        val label = heightOf(measurables.label(), plan.inner)
        val side = measurables.part(Part.Side)?.let { heightOf(it, plan.sideWidth) } ?: 0
        val empty = measurables.part(Part.Empty)?.let { heightOf(it, plan.inner) } ?: 0
        val note = measurables.part(Part.Note)?.let { heightOf(it, plan.inner) }
        val body = plan.bodyHeight(measurables.part(Part.Dial) != null, side, empty)
        return plan.height(label, body, note)
    }

    private fun <T : IntrinsicMeasurable> List<T>.part(part: Part): T? = firstOrNull { it.part == part }

    private fun <T : IntrinsicMeasurable> List<T>.label(): T = first { it.part == Part.Label }

    // Intrinsic measurables don't offer layoutId, so read it from where the modifier keeps it.
    private val IntrinsicMeasurable.part: Any? get() = (parentData as? LayoutIdParentData)?.layoutId
}

/**
 * The dial: 24 ticks on a ring, midnight at the top and running clockwise, each reaching out by its hour's time, around
 * the peak hour. A screen reader reads it as one item. It draws at the size it is given.
 */
@Composable
private fun Dial(clock: ReadingClock, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Box(
        modifier
            .size(DIAL_SIZE)
            .clearAndSetSemantics {
                contentDescription = clock.dialSummary
                testTag = ReadingClockTestTags.DIAL
            }
            .drawBehind {
                // Everything is sized for a full-size dial, and scales with it.
                val scale = size.minDimension / DIAL_SIZE.toPx()
                drawCircle(
                    color = palette.line2,
                    radius = HUB_RADIUS.toPx() * scale,
                    style = Stroke(width = 1.dp.toPx()),
                )
                val tickWidth = TICK_WIDTH.toPx() * scale
                val inset = TICK_INSET.toPx() * scale
                clock.ticks.forEach { tick ->
                    val reach = tick.reach.toPx() * scale
                    rotate(degrees = tick.hour * DEGREES_PER_HOUR) {
                        drawRoundRect(
                            color = palette.tickColor(tick.tone),
                            topLeft = Offset(center.x - tickWidth / 2, center.y - inset - reach),
                            size = Size(tickWidth, reach),
                            cornerRadius = CornerRadius(tickWidth / 2),
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = clock.peakHour,
                style = displayTextStyle(26.sp, palette.accentText).copy(lineHeight = 26.sp),
            )
            Text(
                text = stringResource(R.string.stats_clock_peak_hour).uppercase(),
                style = monoTextStyle(8.5.sp, palette.ink3).copy(letterSpacing = 0.6.sp),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

private const val DEGREES_PER_HOUR = 15f

/** The color of a tick in [tone]: the accent, a darker accent, a darker one still, or a neutral line. */
internal fun OmnibusPalette.tickColor(tone: ClockTone): Color = when (tone) {
    ClockTone.Hot -> accent
    ClockTone.Warm -> darkerAccent(0.2f)
    ClockTone.Cool -> darkerAccent(0.4f)
    ClockTone.Idle -> line
}

/** The sentence and the weekday rows. */
@Composable
private fun ClockSide(clock: ReadingClock, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val readoutStyle = monoTextStyle(10.5.sp, palette.ink2)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Every readout takes the widest one's width, so the bars all start and end in line.
    val readoutWidth = remember(clock, readoutStyle, density) {
        with(density) { clock.weekdays.maxOf { measurer.measure(it.time, readoutStyle).size.width }.toDp() }
    }
    Column(modifier.testTag(ReadingClockTestTags.SIDE)) {
        Text(
            text = clock.sentence,
            style = displayTextStyle(20.sp, palette.ink0).copy(lineHeight = 26.sp),
        )
        Column(
            modifier = Modifier.padding(top = ABOVE_GAP),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            clock.weekdays.forEach { day -> WeekdayBar(day, readoutWidth) }
        }
    }
}

@Composable
private fun WeekdayBar(day: WeekdayRow, readoutWidth: Dp) {
    val palette = OmnibusTheme.palette
    DayRow(
        label = day.label,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = day.spoken
            testTag = ReadingClockTestTags.WEEKDAY + day.label
        },
        bar = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(BAR_HEIGHT)
                    .clip(CircleShape)
                    .background(palette.line),
            ) {
                if (day.share > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(day.share)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (day.busiest) palette.accent else palette.secondarySeries),
                    )
                }
            }
        },
        readout = {
            Text(
                text = day.time,
                style = monoTextStyle(10.5.sp, palette.ink2),
                textAlign = TextAlign.End,
                modifier = Modifier.width(readoutWidth),
            )
        },
    )
}

/** A weekday's row: its label, then [bar] across the rest, then [readout]. */
@Composable
private fun DayRow(
    label: String,
    bar: @Composable () -> Unit,
    readout: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = monoTextStyle(10.5.sp, OmnibusTheme.palette.ink3),
            modifier = Modifier.width(DAY_LABEL_WIDTH),
        )
        Box(Modifier.weight(1f)) { bar() }
        readout()
    }
}

/** The side while the range loads: a placeholder for the sentence, and each weekday with a placeholder bar. */
@Composable
private fun LoadingSide(modifier: Modifier = Modifier) {
    Column(modifier) {
        StatsPlaceholder(Modifier.padding(vertical = 4.dp).fillMaxWidth(0.9f).height(18.dp))
        StatsPlaceholder(Modifier.padding(vertical = 4.dp).fillMaxWidth(0.6f).height(18.dp))
        Column(
            modifier = Modifier.padding(top = ABOVE_GAP),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            LOADING_DAYS.forEach { label ->
                DayRow(
                    label = label,
                    bar = { StatsPlaceholder(Modifier.fillMaxWidth().height(BAR_HEIGHT), shape = CircleShape) },
                    readout = { StatsPlaceholder(Modifier.size(40.dp, 10.dp)) },
                )
            }
        }
    }
}
