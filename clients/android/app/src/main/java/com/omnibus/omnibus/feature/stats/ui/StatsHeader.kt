package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.RunHeader
import com.omnibus.omnibus.feature.stats.SPARK_GAP
import com.omnibus.omnibus.feature.stats.Spark
import com.omnibus.omnibus.feature.stats.YearCount
import com.omnibus.omnibus.feature.stats.runHeader
import com.omnibus.omnibus.feature.stats.spark
import com.omnibus.omnibus.feature.stats.sparkStartLabel
import com.omnibus.omnibus.feature.stats.sparkSummary
import com.omnibus.omnibus.feature.stats.sparkWeeks
import com.omnibus.omnibus.feature.stats.yearSoFar
import com.omnibus.omnibus.ui.components.Placeholder
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.max

/** Test tags for the Stats page header. */
internal object StatsHeaderTestTags {
    const val HEADER = "stats-header"
    const val SPARK = "stats-header-spark"
    const val YEAR_COUNT = "stats-header-year-count"
}

/** From this width the year count sits beside the run rather than under the spark. */
private val SIDE_BY_SIDE_WIDTH = 480.dp

private val YEAR_GAP = 32.dp
private val SPARK_HEIGHT = 44.dp

/** An idle day's bar, and the shortest an active day's bar can be, so a quiet day still shows above an idle one. */
private val STUB = 2.dp
private val MIN_ACTIVE_BAR = 4.dp
private val BAR_CORNER = 2.dp
private val AXIS_GAP = 8.dp

@Composable
private fun axisStyle(): TextStyle = monoTextStyle(10.sp, OmnibusTheme.palette.ink3)

@Composable
private fun labelStyle(color: Color): TextStyle =
    monoTextStyle(10.5.sp, color).copy(fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)

/** A bar that isn't in the run, idle or not. */
private val OmnibusPalette.neutralBar: Color
    get() = lerp(bg2, ink3, 0.45f)

/**
 * The page's header, on the page background: the reader's current run, the longest-run line and the spark of recent
 * days in one column, with the books finished this year at the trailing edge, level with the spark's bottom. Under
 * [SIDE_BY_SIDE_WIDTH] the year count sits below the spark instead, so the spark keeps the full width.
 *
 * [overall] is the reader's overall summary, or null while it loads, which draws placeholders in place of the figures.
 * [deviceToday] names the year until then.
 */
@Composable
internal fun StatsHeader(overall: StatsSummary?, deviceToday: Long, modifier: Modifier = Modifier) {
    val header = remember(overall) { overall?.let { runHeader(it) } }
    val yearCount: @Composable (Modifier) -> Unit = { yearModifier ->
        when {
            header == null -> YearCountView(label = yearSoFar(deviceToday), count = null, modifier = yearModifier)
            header.yearCount != null -> YearCountView(header.yearCount.label, header.yearCount, yearModifier)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().testTag(StatsHeaderTestTags.HEADER)) {
        if (maxWidth >= SIDE_BY_SIDE_WIDTH) {
            Row(verticalAlignment = Alignment.Bottom) {
                RunColumn(header, overall, Modifier.weight(1f))
                yearCount(Modifier.padding(start = YEAR_GAP, bottom = AXIS_GAP + axisHeight()))
            }
        } else {
            Column {
                RunColumn(header, overall)
                yearCount(Modifier.padding(top = 24.dp))
            }
        }
    }
}

/** The height of a line of the axis under the spark. */
@Composable
private fun axisHeight(): Dp {
    val measurer = rememberTextMeasurer()
    val style = axisStyle()
    val density = LocalDensity.current
    return remember(style, density) { with(density) { measurer.measure("today", style).size.height.toDp() } }
}

/** The kicker, the run, the longest-run line and the spark. */
@Composable
private fun RunColumn(header: RunHeader?, overall: StatsSummary?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier) {
        if (header == null) {
            Placeholder(Modifier.padding(vertical = 2.dp).size(128.dp, 10.dp))
            Placeholder(Modifier.padding(top = 14.dp, bottom = 6.dp).size(150.dp, 48.dp))
            Placeholder(Modifier.padding(top = 14.dp).size(240.dp, 16.dp))
        } else {
            Text(text = header.kicker.uppercase(), style = labelStyle(palette.accentText))
            Text(
                text = buildAnnotatedString {
                    append(header.run)
                    withStyle(SpanStyle(color = palette.ink3)) { append(".") }
                },
                style = displayTextStyle(64.sp, palette.ink0, FontWeight.SemiBold).copy(lineHeight = 64.sp),
                modifier = Modifier.padding(top = 8.dp),
            )
            header.longestLine?.let {
                Text(
                    text = it,
                    style = uiTextStyle(15.sp, FontWeight.Normal, palette.ink1),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        SparkView(overall, Modifier.padding(top = 22.dp))
    }
}

/**
 * The spark: one bar per day, as many whole weeks as fit, ending today on the right, over its axis labels. A screen
 * reader reads it as one item. [overall] null draws flat placeholder stubs.
 */
@Composable
private fun SparkView(overall: StatsSummary?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val weeks = sparkWeeks(maxWidth)
        val spark = remember(overall, weeks) { overall?.let { spark(it.activity, it.currentRunDays, weeks) } }
        val summary = spark?.let { sparkSummary(it) }
        // Time runs left to right in every locale, as in the reading activity chart.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                Modifier.clearAndSetSemantics {
                    testTag = StatsHeaderTestTags.SPARK
                    summary?.let { contentDescription = it }
                },
            ) {
                if (spark == null) {
                    Placeholder(Modifier.fillMaxWidth().height(SPARK_HEIGHT), shape = StubsShape(weeks * 7))
                } else {
                    SparkBars(spark, Modifier.fillMaxWidth().height(SPARK_HEIGHT))
                }
                Row(Modifier.fillMaxWidth().padding(top = AXIS_GAP)) {
                    Text(sparkStartLabel(weeks), style = axisStyle())
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.stats_spark_today), style = axisStyle())
                }
            }
        }
    }
}

@Composable
private fun SparkBars(spark: Spark, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Canvas(modifier) {
        val count = spark.bars.size
        val gap = SPARK_GAP.toPx()
        val width = (size.width - gap * (count - 1)) / count
        val corner = CornerRadius(BAR_CORNER.toPx())
        spark.bars.forEachIndexed { index, bar ->
            val height = if (bar.active) max(MIN_ACTIVE_BAR.toPx(), bar.share * size.height) else STUB.toPx()
            drawRoundRect(
                color = if (bar.inRun) palette.accent else palette.neutralBar,
                topLeft = Offset(index * (width + gap), size.height - height),
                size = Size(width, height),
                cornerRadius = corner,
            )
        }
    }
}

/** [days] flat stubs along the bottom, spaced as the spark's bars, for a placeholder in the spark's place. */
private data class StubsShape(private val days: Int) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val gap = with(density) { SPARK_GAP.toPx() }
        val stub = with(density) { STUB.toPx() }
        val width = (size.width - gap * (days - 1)) / days
        val path = Path()
        repeat(days) { index ->
            val left = index * (width + gap)
            path.addRoundRect(
                RoundRect(left, size.height - stub, left + width, size.height, CornerRadius(stub / 2)),
            )
        }
        return Outline.Generic(path)
    }
}

/** "{yyyy} SO FAR" over the year's books, or a placeholder for them while [count] is null. */
@Composable
private fun YearCountView(label: String, count: YearCount?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier.testTag(StatsHeaderTestTags.YEAR_COUNT)) {
        Text(text = label.uppercase(), style = labelStyle(palette.ink2))
        if (count == null) {
            Placeholder(Modifier.padding(top = 10.dp).width(88.dp).height(28.dp))
        } else {
            Text(
                text = buildAnnotatedString {
                    append(count.count)
                    withStyle(SpanStyle(fontSize = 17.sp, color = palette.ink3, fontWeight = FontWeight.Normal)) {
                        append(" ${count.unit}")
                    }
                },
                style = displayTextStyle(34.sp, palette.ink1, FontWeight.SemiBold),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
