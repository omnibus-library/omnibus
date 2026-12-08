package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.RecapState
import com.omnibus.omnibus.feature.stats.rangeTotals
import com.omnibus.omnibus.feature.stats.standouts
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the time range recap. */
internal object RangeRecapTestTags {
    const val RECAP = "stats-recap"
    const val LABEL = "stats-recap-label"
}

/**
 * The time range recap: one band with the Week, Month, Year and Lifetime tabs along its top, the label naming [range]
 * under them, and the range's cards on a surface raised from the band's. While the range loads, its cards show
 * placeholders. When it failed with nothing to show, an error with "Try again" takes the cards' place, and the tabs stay
 * usable. The range changes only when a tab is tapped.
 *
 * The band spans the window with square corners and a hairline along its top and bottom only, since a card's rounded
 * corners and side borders would look cut off at the screen edge. Its inner padding is the page gutter, so its cards
 * line up with the page title and the general stats cards.
 */
@Composable
internal fun RangeRecap(
    range: StatsRange,
    label: String,
    recap: RecapState,
    onSelectRange: (StatsRange) -> Unit,
    onRetryRange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .fillMaxWidth()
            .testTag(RangeRecapTestTags.RECAP)
            .background(palette.bg1)
            .hairlines(palette.line)
            .padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.screen),
    ) {
        RangeTabs(range, onSelectRange)
        Text(
            text = label,
            style = uiTextStyle(12.5.sp, FontWeight.Normal, palette.ink3),
            modifier = Modifier
                .testTag(RangeRecapTestTags.LABEL)
                .padding(top = Spacing.md, bottom = Spacing.md),
        )
        when (recap) {
            RecapState.Loading -> RecapCards(summary = null, range = range)
            is RecapState.Loaded -> RecapCards(summary = recap.summary, range = range)
            is RecapState.Failed -> StatsError(recap.failure, onRetryRange, background = palette.bg1)
        }
    }
}

/** Draws a [HAIRLINE]-thick rule in [color] along the top and bottom edges, inside the bounds. */
private fun Modifier.hairlines(color: Color): Modifier = drawBehind {
    val stroke = HAIRLINE.toPx()
    drawRect(color, size = Size(size.width, stroke))
    drawRect(color, topLeft = Offset(0f, size.height - stroke), size = Size(size.width, stroke))
}

private val HAIRLINE = 1.dp

/** The recap's cards for [range], in their order. [summary] is null while the range loads. */
@Composable
private fun RecapCards(summary: StatsSummary?, range: StatsRange) {
    ProvideStatsSurface(recapCardSurface()) {
        Column(verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
            val tiles = remember(summary, range) { summary?.let { rangeTotals(it, range) } }
            val standouts = remember(summary) { summary?.let(::standouts) }
            val card = Modifier.statsGridItem(CARD_MIN_WIDTH)
            // One grid, so a tile can share a row with a card.
            StatsGrid {
                RangeTotalsTiles(tiles)
                ReadingClockCard(summary, card)
                TimeSplitCard(summary, card)
                StandoutTiles(standouts)
            }
            FastestReadNote(standouts)
        }
    }
}

/** The four range tabs in mono capitals. The chosen one is in full ink with an accent rule under it. */
@Composable
private fun RangeTabs(range: StatsRange, onSelectRange: (StatsRange) -> Unit) {
    val palette = OmnibusTheme.palette
    Column {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            StatsRange.entries.forEach { tab ->
                val selected = tab == range
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelectRange(tab) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(tab.labelRes).uppercase(),
                        style = monoTextStyle(11.sp, if (selected) palette.ink0 else palette.ink3)
                            .copy(letterSpacing = 1.2.sp),
                    )
                    if (selected) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(0.7f)
                                .height(2.dp)
                                .background(palette.accent),
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
    }
}

private val StatsRange.labelRes: Int
    get() = when (this) {
        StatsRange.Week -> R.string.stats_range_week
        StatsRange.Month -> R.string.stats_range_month
        StatsRange.Year -> R.string.stats_range_year
        StatsRange.Lifetime -> R.string.stats_range_lifetime
    }
