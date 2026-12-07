package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.stats.Standout
import com.omnibus.omnibus.feature.stats.StandoutTile
import com.omnibus.omnibus.feature.stats.Standouts
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Test tags for the standout tiles. */
internal object StandoutsTestTags {
    /** Each tile's tag is this followed by its [Standout]'s name. */
    const val TILE = "standout-"
    const val NOTE = "standouts-note"
}

/** The lead tile's tint: the accent's share at the gradient's start, and the gradient's CSS angle, as on the web. */
private const val LEAD_TINT = 0.18f
private const val LEAD_ANGLE_DEGREES = 150.0
private const val LEAD_BORDER_ALPHA = 0.4f

private val HEADLINE_SIZE = 22.sp
private const val HEADLINE_LINES = 2

/**
 * The standout tiles at the end of the time range recap, in a tile grid, with the note on how Fastest read counts days
 * under them when Fastest read is shown. [standouts] is null while the range loads, which draws all eight tiles' labels
 * with placeholders in place of their headlines and details. A range with no standouts shows nothing.
 *
 * The tiles don't respond to taps.
 */
@Composable
internal fun StandoutTiles(standouts: Standouts?, modifier: Modifier = Modifier) {
    if (standouts != null && standouts.tiles.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
        StatsGrid(minWidth = TILE_MIN_WIDTH) { item ->
            if (standouts == null) {
                Standout.entries.forEachIndexed { index, standout -> LoadingTile(standout, lead = index == 0, item) }
            } else {
                standouts.tiles.forEach { StandoutTileView(it, item) }
            }
        }
        if (standouts?.fastestReadNote == true) {
            val palette = OmnibusTheme.palette
            Text(
                text = stringResource(R.string.stats_standouts_fastest_note),
                style = uiTextStyle(11.5.sp, FontWeight.Normal, palette.ink3).copy(lineHeight = 17.sp),
                modifier = Modifier.testTag(StandoutsTestTags.NOTE),
            )
        }
    }
}

/** One standout tile, read by a screen reader as one item: its label, headline and detail. */
@Composable
internal fun StandoutTileView(tile: StandoutTile, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    val label = stringResource(tile.standout.labelRes)
    TileFrame(
        label = label,
        lead = tile.lead,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "$label, ${tile.headline}, ${tile.detail}"
            testTag = StandoutsTestTags.TILE + tile.standout.name
        },
        headline = {
            Text(
                text = tile.headline,
                style = displayTextStyle(HEADLINE_SIZE, palette.ink0).copy(lineHeight = 26.sp),
                maxLines = HEADLINE_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        },
        detail = { Text(tile.detail, style = monoTextStyle(12.sp, palette.ink2)) },
    )
}

@Composable
private fun LoadingTile(standout: Standout, lead: Boolean, modifier: Modifier) {
    TileFrame(
        label = stringResource(standout.labelRes),
        lead = lead,
        modifier = modifier.testTag(StandoutsTestTags.TILE + standout.name),
        headline = { StatsPlaceholder(Modifier.padding(vertical = 3.dp).fillMaxWidth(0.8f).height(20.dp)) },
        detail = { StatsPlaceholder(Modifier.padding(vertical = 2.dp).size(64.dp, 12.dp)) },
    )
}

/**
 * A tile's layout: the label in capitals at the top, [headline] under it and [detail] under that. A [lead] tile is
 * tinted toward the accent, with an accent border and label.
 */
@Composable
private fun TileFrame(
    label: String,
    lead: Boolean,
    headline: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    Column(
        modifier
            .then(if (lead) Modifier.leadCard() else Modifier.statsCard())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = monoTextStyle(10.5.sp, if (lead) palette.accentText else palette.ink2).copy(letterSpacing = 1.2.sp),
        )
        Column(Modifier.padding(top = 8.dp)) { headline() }
        Column(Modifier.padding(top = 6.dp)) { detail() }
    }
}

/** [statsCard] for the lead tile: a gradient from the accent's tint to the surface, under an accent border. */
@Composable
private fun Modifier.leadCard(): Modifier {
    val shape = RoundedCornerShape(Radius.lg)
    val surface = LocalStatsSurface.current.card
    val accent = OmnibusTheme.palette.accent
    val brush = remember(surface, accent) {
        AngledGradient(LEAD_ANGLE_DEGREES, from = lerp(surface, accent, LEAD_TINT), to = surface)
    }
    return clip(shape)
        .background(brush)
        .border(1.dp, accent.copy(alpha = LEAD_BORDER_ALPHA), shape)
}

/**
 * A two-color linear gradient at a CSS angle: [degrees] clockwise from pointing up, spanning the box so its corners
 * meet the end colors, as CSS `linear-gradient` draws it.
 */
@Immutable
private class AngledGradient(private val degrees: Double, private val from: Color, private val to: Color) : ShaderBrush() {

    override fun createShader(size: Size): Shader {
        val radians = Math.toRadians(degrees)
        val dx = sin(radians).toFloat()
        val dy = -cos(radians).toFloat()
        val half = (abs(size.width * dx) + abs(size.height * dy)) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val reach = Offset(dx * half, dy * half)
        return LinearGradientShader(from = center - reach, to = center + reach, colors = listOf(from, to))
    }

    override fun equals(other: Any?): Boolean =
        other is AngledGradient && other.degrees == degrees && other.from == from && other.to == to

    override fun hashCode(): Int = (degrees.hashCode() * 31 + from.hashCode()) * 31 + to.hashCode()
}

private val Standout.labelRes: Int
    get() = when (this) {
        Standout.LongestBook -> R.string.stats_standout_longest_book
        Standout.ShortestBook -> R.string.stats_standout_shortest_book
        Standout.FastestRead -> R.string.stats_standout_fastest_read
        Standout.LongestSitting -> R.string.stats_standout_longest_sitting
        Standout.BiggestDay -> R.string.stats_standout_biggest_day
        Standout.BusiestWeek -> R.string.stats_standout_busiest_week
        Standout.TopAuthor -> R.string.stats_standout_top_author
        Standout.TopSubject -> R.string.stats_standout_top_subject
    }
