package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.components.Placeholder
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import kotlin.math.floor
import kotlin.math.max

/** The narrowest a tile, such as a range total, can be. */
internal val TILE_MIN_WIDTH = 160.dp

/** The narrowest a card, such as reading activity, can be. */
internal val CARD_MIN_WIDTH = 320.dp

/** The gap between cards, across and down. */
internal val GRID_GAP = Spacing.md

/** How many columns of at least [minWidth] fit in [width], [gap] apart. Never fewer than one. */
internal fun statsGridColumns(width: Dp, minWidth: Dp, gap: Dp): Int =
    max(1, floor((width + gap) / (minWidth + gap)).toInt())

/**
 * The surfaces of the cards in one part of the page. Cards on the page background sit on `bg1`; cards in the time
 * range recap sit on `bg2`, raised from the recap's `bg1`.
 *
 * @property card The card's background.
 * @property placeholder The color of a [Placeholder] on [card].
 */
@Immutable
internal data class StatsSurface(val card: Color, val placeholder: Color)

/** The surfaces of the cards below. The page provides one for each section. */
internal val LocalStatsSurface = staticCompositionLocalOf<StatsSurface> { error("No StatsSurface provided") }

/** Cards on the page background. */
@Composable
internal fun pageCardSurface(): StatsSurface = OmnibusTheme.palette.let { StatsSurface(card = it.bg1, placeholder = it.bg2) }

/** Cards on the recap, a step above it. */
@Composable
internal fun recapCardSurface(): StatsSurface =
    OmnibusTheme.palette.let { StatsSurface(card = it.bg2, placeholder = it.line) }

/** Provides [surface] to the cards in [content]. */
@Composable
internal fun ProvideStatsSurface(surface: StatsSurface, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStatsSurface provides surface, content = content)
}

/**
 * Lays its items out in as many equal columns as fit at [minWidth], [GRID_GAP] apart across and down. A row that isn't
 * full leaves the space after its items empty, and the items in a row are as tall as the tallest of them.
 *
 * Every item must apply the modifier [content] is given, which sets its width and row height.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatsGrid(
    minWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (itemModifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = statsGridColumns(maxWidth, minWidth, GRID_GAP)
        // Whole pixels, rounded down, so a full row never adds up to more than the width and wraps early.
        val cellWidth = with(LocalDensity.current) {
            val gap = GRID_GAP.roundToPx()
            ((constraints.maxWidth - gap * (columns - 1)) / columns).toDp()
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
            verticalArrangement = Arrangement.spacedBy(GRID_GAP),
            maxItemsInEachRow = columns,
        ) {
            content(Modifier.width(cellWidth).fillMaxRowHeight())
        }
    }
}

/** A card's background, border and corners, on the surface its section provides. */
@Composable
internal fun Modifier.statsCard(): Modifier {
    val shape = RoundedCornerShape(Radius.lg)
    return clip(shape)
        .background(LocalStatsSurface.current.card)
        .border(1.dp, OmnibusTheme.palette.line, shape)
}

/** A [Placeholder] in the color that shows on this section's cards. */
@Composable
internal fun StatsPlaceholder(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(Radius.sm)) {
    Placeholder(modifier, color = LocalStatsSurface.current.placeholder, shape = shape)
}
