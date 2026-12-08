package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.components.Placeholder
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import kotlin.math.max

/** The narrowest a tile, such as a range total, can be. */
internal val TILE_MIN_WIDTH = 160.dp

/** The narrowest a card, such as reading activity, can be. */
internal val CARD_MIN_WIDTH = 320.dp

/** The gap between cards, across and down. */
internal val GRID_GAP = Spacing.md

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
 * How many items go in each row when items of [minWidths] fill rows of [width] in order, [gap] apart, all in pixels.
 *
 * The grid uses the fewest rows that hold the items at their minimum widths. Of the splits into that many rows, it
 * takes the one with the smallest sum of squared leftover space per row, so the leftover is as even as it can be, and
 * on a tie the one with fuller rows first. An item wider than [width] takes a row alone.
 */
internal fun statsGridRows(minWidths: List<Int>, width: Int, gap: Int): List<Int> {
    val count = minWidths.size
    if (count == 0) return emptyList()
    // Prefix sums, so a row's minimum width is a subtraction.
    val prefix = LongArray(count + 1)
    for (i in 0 until count) prefix[i + 1] = prefix[i] + minWidths[i]
    fun rowWidth(from: Int, until: Int): Long = prefix[until] - prefix[from] + gap.toLong() * (until - from - 1)

    // The fewest rows: fill each row in order while the next item fits.
    var rows = 1
    var rowStart = 0
    for (i in 1 until count) {
        if (rowWidth(rowStart, i + 1) > width) {
            rows++
            rowStart = i
        }
    }

    // cost[k][j]: the least sum of squared leftover space placing the first j items in k rows. from[k][j]: where the
    // k-th row starts in that split. Items are at most a few dozen, so this is a handful of arithmetic steps.
    val unreachable = Long.MAX_VALUE
    val cost = Array(rows + 1) { LongArray(count + 1) { unreachable } }
    val from = Array(rows + 1) { IntArray(count + 1) }
    cost[0][0] = 0
    for (k in 1..rows) {
        for (j in k..count) {
            for (i in k - 1 until j) {
                val before = cost[k - 1][i]
                if (before == unreachable) continue
                val used = rowWidth(i, j)
                if (used > width && j - i > 1) continue
                val left = (width - used).coerceAtLeast(0)
                val total = before + left * left
                // On a tie, the later start wins: a shorter last row leaves the earlier rows fuller.
                if (total <= cost[k][j]) {
                    cost[k][j] = total
                    from[k][j] = i
                }
            }
        }
    }

    val counts = IntArray(rows)
    var end = count
    for (k in rows downTo 1) {
        val start = from[k][end]
        counts[k - 1] = end - start
        end = start
    }
    return counts.asList()
}

/** The minimum width a [statsGridItem] asked for. */
private class StatsGridItemData(val minWidth: Dp)

private class StatsGridItemElement(val minWidth: Dp) : ModifierNodeElement<StatsGridItemNode>() {
    override fun create() = StatsGridItemNode(minWidth)

    override fun update(node: StatsGridItemNode) {
        node.minWidth = minWidth
    }

    override fun equals(other: Any?): Boolean = other is StatsGridItemElement && other.minWidth == minWidth

    override fun hashCode(): Int = minWidth.hashCode()
}

private class StatsGridItemNode(var minWidth: Dp) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = StatsGridItemData(minWidth)
}

/** Marks an item in a [StatsGrid] as [minWidth] at its narrowest: [TILE_MIN_WIDTH] for a tile, [CARD_MIN_WIDTH] for a card. */
internal fun Modifier.statsGridItem(minWidth: Dp): Modifier = this then StatsGridItemElement(minWidth)

/** The last row plan a [StatsGrid] worked out, so it is only worked out again when the width or the items change. */
private class RowPlanCache {
    private var minWidths: List<Int>? = null
    private var width = -1
    private var gap = -1
    private var rows: List<Int> = emptyList()

    fun rows(minWidths: List<Int>, width: Int, gap: Int): List<Int> {
        if (minWidths != this.minWidths || width != this.width || gap != this.gap) {
            rows = statsGridRows(minWidths, width, gap)
            this.minWidths = minWidths
            this.width = width
            this.gap = gap
        }
        return rows
    }
}

/**
 * Lays its items out in rows, in order, [GRID_GAP] apart across and down, with the rows split by [statsGridRows]. Each
 * item's minimum width comes from its [statsGridItem], or is [TILE_MIN_WIDTH] without one. Every row fills the grid's
 * width: the space its items leave at their minimum widths is shared among them in proportion to those widths. The
 * items in a row are as tall as the tallest of them.
 *
 * Items get exact constraints, so they needn't size themselves. Row heights come from intrinsic measurements, so an
 * item must not be a subcomposition.
 */
@Composable
internal fun StatsGrid(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cache = remember { RowPlanCache() }
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = GRID_GAP.roundToPx()
        val minWidths = measurables.map { ((it.parentData as? StatsGridItemData)?.minWidth ?: TILE_MIN_WIDTH).roundToPx() }
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            (minWidths.sum() + gap * (minWidths.size - 1)).coerceAtLeast(constraints.minWidth)
        }
        val rows = cache.rows(minWidths, width, gap)

        val placeables = ArrayList<Placeable>(measurables.size)
        val rowTops = IntArray(rows.size)
        var top = 0
        var start = 0
        rows.forEachIndexed { row, size ->
            val end = start + size
            val widths = rowWidths(minWidths.subList(start, end), width, gap)
            var height = 0
            for (i in start until end) height = max(height, measurables[i].maxIntrinsicHeight(widths[i - start]))
            for (i in start until end) placeables += measurables[i].measure(Constraints.fixed(widths[i - start], height))
            rowTops[row] = top
            top += height + gap
            start = end
        }
        val totalHeight = (top - gap).coerceAtLeast(0)

        layout(width, max(totalHeight, constraints.minHeight)) {
            var index = 0
            rows.forEachIndexed { row, size ->
                var x = 0
                repeat(size) {
                    val placeable = placeables[index++]
                    placeable.placeRelative(x, rowTops[row])
                    x += placeable.width + gap
                }
            }
        }
    }
}

/**
 * The widths of a row's items, in pixels, filling [width]: each item's minimum plus a share of the leftover space in
 * proportion to it. The pixels lost to rounding go one each to the first items, so the row ends flush. A lone item
 * wider than [width] is narrowed to it.
 */
private fun rowWidths(minWidths: List<Int>, width: Int, gap: Int): IntArray {
    val space = width - gap * (minWidths.size - 1)
    val total = minWidths.sum().toLong()
    val widths = IntArray(minWidths.size) { i ->
        if (total == 0L) space / minWidths.size else (space.toLong() * minWidths[i] / total).toInt()
    }
    var spare = space - widths.sum()
    var i = 0
    while (spare > 0) {
        widths[i++ % widths.size]++
        spare--
    }
    return widths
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
