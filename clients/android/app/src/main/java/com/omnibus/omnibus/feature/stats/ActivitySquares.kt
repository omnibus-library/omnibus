package com.omnibus.omnibus.feature.stats

import kotlin.math.max

/** Squares in a column of the reading activity chart. */
private const val ROWS = 7

/** The gap between squares, as a share of a square's side. */
const val ACTIVITY_GAP_SHARE = 3f / 11f

/** A square's corner radius, as a share of its side. */
const val ACTIVITY_CORNER_SHARE = 2.5f / 11f

/**
 * The side of a reading activity square, in pixels, when the card's content is [contentHeight] tall.
 *
 * [fixedHeight] is the part of that height that doesn't scale: the card's label, the month labels, the legend, any
 * line below it, and the gaps between them. The squares fill the rest, with a gap of [ACTIVITY_GAP_SHARE] of a square
 * between rows, and are never smaller than [minSide]. A [contentHeight] of zero asks for the natural size, [minSide].
 */
fun activitySquareSide(contentHeight: Float, fixedHeight: Float, minSide: Float): Float {
    val rows = ROWS + (ROWS - 1) * ACTIVITY_GAP_SHARE
    return max(minSide, (contentHeight - fixedHeight) / rows)
}
