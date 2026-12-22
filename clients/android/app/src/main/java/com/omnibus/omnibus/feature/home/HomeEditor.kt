package com.omnibus.omnibus.feature.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.DpRect
import com.omnibus.omnibus.data.home.AvailabilityContext
import com.omnibus.omnibus.data.home.HOME_COLUMNS
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.firstGap
import com.omnibus.omnibus.data.home.fits
import com.omnibus.omnibus.data.home.inReadingOrder
import com.omnibus.omnibus.data.home.option
import com.omnibus.omnibus.data.home.usedRows
import com.omnibus.omnibus.data.home.visiblePlacements
import kotlin.math.hypot

// The edits Home's edit mode makes. Each is pure and returns a new layout, and one that can't apply returns the layout as it was.

/** Takes [kind] off Home and remembers the size it had, so Add a Widget starts on it. Its cells stay empty and nothing else moves. */
fun HomeLayout.remove(kind: WidgetKind, context: AvailabilityContext): HomeLayout {
    val gone = placements.firstOrNull { it.item.kind == kind } ?: return this
    val shown = visiblePlacements(this, context).filter { it.item.kind != kind }
    return copy(placements = placements - gone, lastSizes = lastSizes + (kind to gone.item.size)).storing(shown)
}

/** Gives [kind] the size [size], where it sits, when its kind allows [size] and every cell it would cover is empty or its own. */
fun HomeLayout.resize(kind: WidgetKind, size: WidgetSize, context: AvailabilityContext): HomeLayout {
    val shown = visiblePlacements(this, context)
    val current = shown.firstOrNull { it.item.kind == kind } ?: return this
    val resized = current.copy(item = current.item.copy(size = size))
    if (size !in kind.sizes || !fits(shown, resized)) return this
    return storing(shown.map { if (it == current) resized else it })
}

/** Stores [value] under [key] for [kind], when that is a setting its kind offers and a value it takes. */
fun HomeLayout.setOption(kind: WidgetKind, key: String, value: String): HomeLayout {
    val option = kind.option?.takeIf { it.key == key && value in it.values } ?: return this
    val withOption = { item: HomeItem -> item.copy(options = item.options + (option.key to value)) }
    return copy(placements = placements.map { if (it.item.kind == kind) it.copy(item = withOption(it.item)) else it })
}

/**
 * Adds [kind] at [size] in the first gap it fits among the widgets shown, or below the last row, marking it seen. Does nothing
 * when it is already on Home or its kind doesn't allow [size].
 */
fun HomeLayout.add(kind: WidgetKind, size: WidgetSize, context: AvailabilityContext): HomeLayout {
    if (placements.any { it.item.kind == kind } || size !in kind.sizes) return this
    val shown = visiblePlacements(this, context)
    return copy(seen = seen + kind, lastSizes = lastSizes - kind).storing(shown + firstGap(shown, HomeItem(kind, size)))
}

/** Puts [kind], and no other widget, on the cells at [column] and [row], when every one is on the grid and empty or its own. */
fun HomeLayout.move(kind: WidgetKind, column: Int, row: Int, context: AvailabilityContext): HomeLayout {
    val shown = visiblePlacements(this, context)
    val current = shown.firstOrNull { it.item.kind == kind } ?: return this
    val moved = current.copy(column = column, row = row)
    if (!fits(shown, moved)) return this
    return storing(shown.map { if (it == current) moved else it })
}

/**
 * This layout with [shown] first, in reading order at the cells they show at, then every other widget as it was saved. The
 * saved layout is then what the screen shows, and a widget that comes back from hidden never displaces one the reader placed.
 */
private fun HomeLayout.storing(shown: List<Placement>): HomeLayout {
    val kinds = shown.map { it.item.kind }.toSet()
    return copy(placements = shown.inReadingOrder() + placements.filter { it.item.kind !in kinds })
}

/** The size Add a Widget starts [kind] on: the one it was removed at, else its smallest. */
fun HomeLayout.addSizeStart(kind: WidgetKind): WidgetSize = lastSizes[kind] ?: kind.sizes.first()

/** Records that this layout has met [kinds], so they are no longer new. */
fun HomeLayout.markSeen(kinds: Set<WidgetKind>): HomeLayout = copy(seen = seen + kinds)

/**
 * The nearest cell before (or, with [later], after) [kind]'s own, in reading order, where it fits among [placements], its
 * own cells counting as empty, or null when there is none. Rows run from 0 to the last row plus the empty rows edit mode adds.
 */
fun nearestFit(placements: List<Placement>, kind: WidgetKind, later: Boolean): Placement? {
    val own = placements.firstOrNull { it.item.kind == kind } ?: return null
    val rows = usedRows(placements) + HOME_EDIT_ROWS
    val cells = (0..rows - own.item.size.rows).flatMap { row ->
        (0..HOME_COLUMNS - own.item.size.columns).map { column -> Placement(own.item, column, row) }
    }
    return if (later) {
        cells.filter { it.row > own.row || (it.row == own.row && it.column > own.column) }.firstOrNull { fits(placements, it) }
    } else {
        cells.filter { it.row < own.row || (it.row == own.row && it.column < own.column) }.lastOrNull { fits(placements, it) }
    }
}

/**
 * Where [lifted] lands if it is let go with its top left at [topLeft], in pixels from the grid's corner, or null when it
 * would land nowhere. The target is the cell whose top left is nearest, among the cells where the widget's columns fit, and it
 * is taken only when every cell the widget would cover is on that cell's page and is empty or the widget's own.
 *
 * @param density Turns dp into pixels, and is 1 for dp.
 * @param ignoring An item that takes no cells, such as the + outline.
 */
internal fun HomeArrangement.dropTarget(lifted: HomeItem, topLeft: Offset, density: Float = 1f, ignoring: HomeItem? = null): Placement? {
    val slots = slots()
    val nearest = slots
        .filter { it.column <= HOME_COLUMNS - lifted.size.columns }
        .minByOrNull { distance(it.box, topLeft, density) } ?: return null
    val taken = covered(ignoring = listOf(lifted, ignoring))
    val exists = slots.map { Triple(it.page, it.row, it.column) }.toSet()
    val cells = (0 until lifted.size.rows).flatMap { dr ->
        (0 until lifted.size.columns).map { dc -> Triple(nearest.page, nearest.row + dr, nearest.column + dc) }
    }
    return Placement(lifted, nearest.column, nearest.row).takeIf { cells.all { it in exists && it !in taken } }
}

private fun distance(box: DpRect, point: Offset, density: Float): Float =
    hypot(box.left.value * density - point.x, box.top.value * density - point.y)
