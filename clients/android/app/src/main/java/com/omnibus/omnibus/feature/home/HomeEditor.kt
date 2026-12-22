package com.omnibus.omnibus.feature.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.HomeLayout
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.option
import com.omnibus.omnibus.data.home.pack
import kotlin.math.hypot
import kotlin.math.max

// The edits Home's edit mode makes. Each is pure and returns a new layout, and one that can't apply returns the layout as it was.
// Until Home places widgets by cell, an edit that changes the order or a size packs the new order again.

/** Takes [kind] off Home and remembers the size it had, so Add a Widget starts on it. */
fun HomeLayout.remove(kind: WidgetKind): HomeLayout {
    val item = items.firstOrNull { it.kind == kind } ?: return this
    return copy(placements = pack(items - item), lastSizes = lastSizes + (kind to item.size))
}

/** Gives [kind] the size [size], which its kind must allow. */
fun HomeLayout.resize(kind: WidgetKind, size: WidgetSize): HomeLayout =
    if (size !in kind.sizes || items.none { it.kind == kind }) this else copy(placements = pack(items.map { if (it.kind == kind) it.copy(size = size) else it }))

/** Stores [value] under [key] for [kind], when that is a setting its kind offers and a value it takes. */
fun HomeLayout.setOption(kind: WidgetKind, key: String, value: String): HomeLayout {
    val option = kind.option?.takeIf { it.key == key && value in it.values } ?: return this
    val withOption = { item: HomeItem -> item.copy(options = item.options + (option.key to value)) }
    return copy(placements = placements.map { if (it.item.kind == kind) it.copy(item = withOption(it.item)) else it })
}

/** Adds [kind] last at [size], marking it seen. Does nothing when it is already on Home or its kind doesn't allow [size]. */
fun HomeLayout.add(kind: WidgetKind, size: WidgetSize): HomeLayout =
    if (items.any { it.kind == kind } || size !in kind.sizes) {
        this
    } else {
        copy(placements = pack(items + HomeItem(kind, size)), seen = seen + kind, lastSizes = lastSizes - kind)
    }

/** Puts [kind] at [toIndex] of the stored order, which counts hidden widgets too, so one keeps its slot through a reorder. */
fun HomeLayout.move(kind: WidgetKind, toIndex: Int): HomeLayout {
    val item = items.firstOrNull { it.kind == kind } ?: return this
    return copy(placements = pack(items.movedTo(item, toIndex)))
}

/** This list with [item] at [position] among the others, which keep their order. A position past either end is clamped. */
internal fun List<HomeItem>.movedTo(item: HomeItem, position: Int): List<HomeItem> {
    val rest = this - item
    return rest.toMutableList().apply { add(position.coerceIn(0, rest.size), item) }
}

/** The size Add a Widget starts [kind] on: the one it was removed at, else its smallest. */
fun HomeLayout.addSizeStart(kind: WidgetKind): WidgetSize = lastSizes[kind] ?: kind.sizes.first()

/** Records that this layout has met [kinds], so they are no longer new. */
fun HomeLayout.markSeen(kinds: Set<WidgetKind>): HomeLayout = copy(seen = seen + kinds)

/**
 * Where a widget dropped at [point] lands: the index of the widget under it, or of the nearest one when it is in a gap.
 * [rects] are the shown widgets' boxes in layout order, so the answer is a place in the order.
 */
fun dropIndex(rects: List<Rect>, point: Offset): Int =
    rects.indices.minByOrNull { distance(rects[it], point) } ?: 0

/**
 * The place in [shown] to move [lifted] to with the finger at [point], or null to leave it: the widget under the finger's if
 * re-packing with that move puts [lifted] nearer the finger, else the place whose re-pack puts it nearest, since first-fit can
 * leave it where it was. A move that doesn't bring it nearer is refused, or a wider neighbour slides back under the finger and
 * the two swap on every touch update. [here] is the boxes of [shown] as laid out, and [rectsFor] those of another order.
 */
internal fun dropTarget(
    lifted: HomeItem,
    shown: List<HomeItem>,
    point: Offset,
    here: List<Rect>,
    rectsFor: (List<HomeItem>) -> List<Rect>,
): Int? {
    val current = shown.indexOf(lifted).takeIf { it >= 0 } ?: return null
    val under = dropIndex(here, point)
    if (under == current) return null
    val reach = distance(here[current], point)
    fun distanceAfter(target: Int) = distance(rectsFor(shown.movedTo(lifted, target))[target], point)
    if (distanceAfter(under) < reach) return under
    return shown.indices
        .filter { it != current && it != under }
        .map { it to distanceAfter(it) }
        .filter { (_, after) -> after < reach }
        .minByOrNull { (_, after) -> after }
        ?.first
}

private fun distance(rect: Rect, point: Offset): Float =
    hypot(max(max(rect.left - point.x, point.x - rect.right), 0f), max(max(rect.top - point.y, point.y - rect.bottom), 0f))
