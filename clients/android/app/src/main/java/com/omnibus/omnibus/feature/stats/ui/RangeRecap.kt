package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the time range recap. */
internal object RangeRecapTestTags {
    const val RECAP = "stats-recap"
    const val LABEL = "stats-recap-label"
}

/**
 * The time range recap: one container with the Week, Month, Year and Lifetime tabs along its top, the label naming
 * [range] under them, and the range's cards on a surface raised from the container's. While the range loads, its cards
 * show placeholders. When it failed with nothing to show, an error with "Try again" takes the cards' place, and the
 * tabs stay usable. The range changes only when a tab is tapped.
 *
 * Its inner padding is the page gutter, so it spans the page and its cards line up with the page title.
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
    val shape = RoundedCornerShape(Radius.xl)
    Column(
        modifier
            .fillMaxWidth()
            .testTag(RangeRecapTestTags.RECAP)
            .clip(shape)
            .background(palette.bg1)
            .border(1.dp, palette.line, shape)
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

/** The recap's cards for [range], in their order. [summary] is null while the range loads. */
@Composable
private fun RecapCards(summary: StatsSummary?, range: StatsRange) {
    ProvideStatsSurface(recapCardSurface()) {
        Column(verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
            val tiles = remember(summary, range) { summary?.let { rangeTotals(it, range) } }
            RangeTotalsTiles(tiles)
            StatsGrid(minWidth = CARD_MIN_WIDTH) { item ->
                ReadingClockCard(summary, item)
                TimeSplitCard(summary, item)
            }
            StandoutTiles(remember(summary) { summary?.let(::standouts) })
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
