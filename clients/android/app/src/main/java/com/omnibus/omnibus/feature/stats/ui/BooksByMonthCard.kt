package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.stats.BOOKS_BY_MONTH_MONTHS
import com.omnibus.omnibus.feature.stats.BooksByMonth
import com.omnibus.omnibus.feature.stats.MonthColumn
import com.omnibus.omnibus.feature.stats.MonthTone
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.monoTextStyle

/** Test tags for the books by month card. */
internal object BooksByMonthTestTags {
    const val CARD = "books-by-month-card"
    const val AVERAGE = "books-by-month-average"
    const val AVERAGE_PLACEHOLDER = "books-by-month-average-placeholder"
    const val CHART = "books-by-month-chart"
}

private val CARD_PADDING = 16.dp
private val HEAD_GAP = 12.dp
private val CHART_GAP = 20.dp
private val COLUMN_GAP = 6.dp
private val BARS_HEIGHT = 80.dp
private val STUB_HEIGHT = 3.dp
private val BAR_CORNER = 3.dp
private val COUNT_GAP = 6.dp
private val INITIAL_GAP = 8.dp

/**
 * The books by month card, after Recently finished in general stats: its label, the monthly average at its top right,
 * and a column for each of the last 12 months, with the month's books above its bar and its initial below. [month] is
 * null while the stats load, which draws a placeholder for the average and a stub for each month.
 *
 * It takes the width it is given, and any taller height, with its content at the top. Nothing in it subcomposes,
 * because the grid matches row heights with intrinsic measurements.
 */
@Composable
internal fun BooksByMonthCard(month: BooksByMonth?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .testTag(BooksByMonthTestTags.CARD)
            .statsCard()
            .padding(CARD_PADDING),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HEAD_GAP)) {
            Text(
                text = stringResource(R.string.stats_books_by_month_label).uppercase(),
                style = monoTextStyle(10.5.sp, palette.ink2).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                modifier = Modifier.weight(1f).alignByBaseline().semantics { heading() },
            )
            if (month == null) {
                // Standing on the label's baseline, where the average's text sits once loaded.
                StatsPlaceholder(
                    Modifier
                        .alignBy { it.measuredHeight }
                        .size(96.dp, 9.dp)
                        .testTag(BooksByMonthTestTags.AVERAGE_PLACEHOLDER),
                )
            } else {
                Text(
                    text = month.average,
                    style = monoTextStyle(12.sp, palette.ink3),
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline().testTag(BooksByMonthTestTags.AVERAGE),
                )
            }
        }
        MonthColumns(
            columns = month?.columns,
            modifier = Modifier
                .padding(top = CHART_GAP)
                .clearAndSetSemantics {
                    testTag = BooksByMonthTestTags.CHART
                    if (month != null) contentDescription = month.summary
                },
        )
    }
}

/**
 * The 12 columns: a line of counts, the bars in one canvas, and a line of initials. Each line's cells and the canvas's
 * bars share the same widths and gaps, so they stay in line. [columns] is null while loading, which draws a stub for
 * each month and leaves the lines empty, at their loaded height.
 */
@Composable
private fun MonthColumns(columns: List<MonthColumn>?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val countStyle = monoTextStyle(8.5.sp, palette.ink3)
    // Left to right in any language, as the months run oldest on the left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.fillMaxWidth()) {
            TextLine { index ->
                Text(
                    text = columns?.get(index)?.books?.toString().orEmpty(),
                    style = countStyle,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Bars(columns, Modifier.padding(top = COUNT_GAP))
            TextLine(Modifier.padding(top = INITIAL_GAP)) { index ->
                val column = columns?.get(index)
                val color = if (column?.tone == MonthTone.Current) palette.accentText else palette.ink3
                Text(
                    text = column?.initial.orEmpty(),
                    style = monoTextStyle(10.sp, color),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A line of 12 equal cells, [COLUMN_GAP] apart, with [cell] in each. */
@Composable
private fun TextLine(modifier: Modifier = Modifier, cell: @Composable (index: Int) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
        repeat(BOOKS_BY_MONTH_MONTHS) { index ->
            Column(Modifier.weight(1f)) { cell(index) }
        }
    }
}

/**
 * The bars, rising from a shared baseline, each its month's share of the full height and never under a stub. While
 * loading ([columns] null) every bar is a stub.
 */
@Composable
private fun Bars(columns: List<MonthColumn>?, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val path = remember { Path() }
    Canvas(modifier.fillMaxWidth().height(BARS_HEIGHT)) {
        val gap = COLUMN_GAP.toPx()
        val width = (size.width - gap * (BOOKS_BY_MONTH_MONTHS - 1)) / BOOKS_BY_MONTH_MONTHS
        val stub = STUB_HEIGHT.toPx()
        val corner = CornerRadius(BAR_CORNER.toPx())
        repeat(BOOKS_BY_MONTH_MONTHS) { index ->
            val column = columns?.get(index)
            val height = maxOf(stub, size.height * (column?.share ?: 0f))
            val left = index * (width + gap)
            path.reset()
            path.addRoundRect(
                RoundRect(
                    left = left,
                    top = size.height - height,
                    right = left + width,
                    bottom = size.height,
                    topLeftCornerRadius = corner,
                    topRightCornerRadius = corner,
                ),
            )
            drawPath(path, palette.barColor(column?.tone ?: MonthTone.Plain))
        }
    }
}

/** How far the busiest month's bar moves from the accent toward black. */
private const val PEAK_DARKENING = 0.3f

/** The accent for the current month, a darker accent for the busiest other month, and a neutral for the rest. */
internal fun OmnibusPalette.barColor(tone: MonthTone): Color = when (tone) {
    MonthTone.Current -> accent
    MonthTone.Peak -> darkerAccent(PEAK_DARKENING)
    MonthTone.Plain -> line
}
