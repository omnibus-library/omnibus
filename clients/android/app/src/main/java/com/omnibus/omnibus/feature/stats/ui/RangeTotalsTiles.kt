package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.stats.BadgeTone
import com.omnibus.omnibus.feature.stats.RangeTotal
import com.omnibus.omnibus.feature.stats.RangeTotalTile
import com.omnibus.omnibus.ui.theme.OmnibusPalette
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle

/** Test tags for the range totals tiles. */
internal object RangeTotalsTestTags {
    /** Each tile's tag is this followed by its [RangeTotal]'s name. */
    const val TILE = "range-total-"
}

/** The tiles' height, so dropping the badges and bars in Lifetime doesn't move the cards below. */
private val TILE_MIN_HEIGHT = 104.dp

private val BAR_HEIGHT = 4.dp

/** The order the tiles come in, which a loading tile follows too. */
private val TOTALS = RangeTotal.entries

/**
 * The four range totals tiles in a tile grid. [tiles] is null while the range loads, which draws each tile's label with
 * a placeholder in place of its value, and an empty badge and bar.
 */
@Composable
internal fun RangeTotalsTiles(tiles: List<RangeTotalTile>?, modifier: Modifier = Modifier) {
    StatsGrid(minWidth = TILE_MIN_WIDTH, modifier = modifier) { item ->
        if (tiles == null) {
            TOTALS.forEach { LoadingTile(it, item) }
        } else {
            tiles.forEach { RangeTotalTileView(it, item) }
        }
    }
}

@Composable
private fun RangeTotalTileView(tile: RangeTotalTile, modifier: Modifier) {
    val palette = OmnibusTheme.palette
    val label = stringResource(tile.total.labelRes)
    val figure = if (tile.unit.isEmpty()) tile.value else "${tile.value} ${tile.unit}"
    val spoken = listOfNotNull(label, figure, tile.comparison?.badge).joinToString(", ")
    val valueColor = if (tile.total == RangeTotal.Finished) palette.accentText else palette.ink0
    TileFrame(
        total = tile.total,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = spoken
            testTag = RangeTotalsTestTags.TILE + tile.total.name
        },
        figure = {
            Text(
                text = buildAnnotatedString {
                    append(tile.value)
                    if (tile.unit.isNotEmpty()) {
                        withStyle(SpanStyle(fontSize = 15.sp, color = palette.ink3, fontWeight = FontWeight.Normal)) {
                            append(" ${tile.unit}")
                        }
                    }
                },
                style = displayTextStyle(30, valueColor, FontWeight.SemiBold),
            )
        },
        badge = {
            tile.comparison?.badge?.let { Text(it, style = monoTextStyle(11, palette.badgeColor(tile.comparison.tone))) }
        },
        fill = tile.comparison?.fill,
    )
}

@Composable
private fun LoadingTile(total: RangeTotal, modifier: Modifier) {
    TileFrame(
        total = total,
        modifier = modifier.testTag(RangeTotalsTestTags.TILE + total.name),
        figure = { StatsPlaceholder(Modifier.padding(vertical = 4.dp).size(72.dp, 28.dp)) },
        badge = {},
        fill = 0f,
    )
}

/**
 * A tile's layout: [figure] large in the top left with [badge] at the top right, the label below, and a bar along the
 * bottom filled to [fill], or no bar when [fill] is null. The bar's space is kept either way.
 */
@Composable
private fun TileFrame(
    total: RangeTotal,
    figure: @Composable () -> Unit,
    badge: @Composable () -> Unit,
    fill: Float?,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .heightIn(min = TILE_MIN_HEIGHT)
            .statsCard()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { figure() }
            Box(Modifier.padding(top = 6.dp)) { badge() }
        }
        Text(
            text = stringResource(total.labelRes).uppercase(),
            style = monoTextStyle(10.5.sp, palette.ink2).copy(letterSpacing = 1.2.sp),
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .clip(CircleShape)
                .background(if (fill == null) Color.Transparent else palette.line),
        ) {
            if (fill != null && fill > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fill)
                        .fillMaxHeight()
                        .background(if (total == RangeTotal.Finished) palette.accent else palette.secondarySeries),
                )
            }
        }
    }
}

private val RangeTotal.labelRes: Int
    get() = when (this) {
        RangeTotal.Finished -> R.string.stats_total_finished
        RangeTotal.PagesRead -> R.string.stats_total_pages_read
        RangeTotal.Listening -> R.string.stats_total_listening
        RangeTotal.HowYouRated -> R.string.stats_total_how_you_rated
    }

/** A rise in the accent, a fall in the secondary text color, and no change in the tertiary. */
private fun OmnibusPalette.badgeColor(tone: BadgeTone): Color =
    when (tone) {
        BadgeTone.Up -> accentText
        BadgeTone.Down -> ink2
        BadgeTone.Flat -> ink3
    }
