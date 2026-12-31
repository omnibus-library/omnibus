package com.omnibus.omnibus.feature.bookdetail.highlights

/**
 * Each column's width in pixels, as its share of the map after the gaps, and never under [min] while that fits. A column
 * held up to [min] takes that width from the wider ones. When the minimums can't all fit, the gap shrinks first and then
 * the minimum, so the widths and [columnStarts]' gaps always fill [total]. [weights] sum to 100.
 */
internal fun columnWidths(weights: List<Double>, total: Float, gap: Float, min: Float): List<Float> {
    val count = weights.size
    if (count == 0) return emptyList()
    val gapPx = if (count > 1) gap.coerceAtMost(((total - min * count) / (count - 1))).coerceAtLeast(0f) else 0f
    val room = total - gapPx * (count - 1)
    val minPx = min.coerceAtMost(room / count)
    val raw = weights.map { (it / weights.sum() * room).toFloat() }
    val narrow = raw.count { it < minPx }
    if (narrow == 0) return raw
    val scale = ((room - minPx * narrow) / raw.filter { it >= minPx }.sum()).coerceAtLeast(0f)
    return raw.map { if (it < minPx) minPx else it * scale }
}

/** The x of each column's left edge: the [widths] before it and the even gap that fills [total] after each. */
internal fun columnStarts(widths: List<Float>, total: Float): List<Float> {
    val gap = if (widths.size > 1) ((total - widths.sum()) / (widths.size - 1)).coerceAtLeast(0f) else 0f
    var x = 0f
    return widths.map { width -> x.also { x += width + gap } }
}

/** The gap between dots, as a share of a dot's size. */
private const val DOT_GAP_RATIO = 0.6f

/** How a column's dots sit: [perRow] to a row, each [dot] across with [gap] between. */
internal data class DotLayout(val perRow: Int, val dot: Float, val gap: Float)

/**
 * The layout of [count] dots in a column [width] wide and [height] tall: the largest dot, up to [maxDot], that fits them
 * all, with its gap in proportion. Among layouts that fit equally, the one with more dots to a row wins, so a few dots
 * in a wide column sit side by side. A column too small even for [minDot] dots keeps [minDot], capped at its width.
 */
internal fun dotLayout(count: Int, width: Float, height: Float, maxDot: Float, minDot: Float): DotLayout {
    var best = DotLayout(perRow = 1, dot = 0f, gap = 0f)
    for (perRow in 1..maxOf(count, 1)) {
        val across = minOf(perRow, maxOf(count, 1))
        val rows = (maxOf(count, 1) + perRow - 1) / perRow
        val fit = minOf(
            maxDot,
            width / (across + (across - 1) * DOT_GAP_RATIO),
            height / (rows + (rows - 1) * DOT_GAP_RATIO),
        )
        if (fit >= best.dot) best = DotLayout(perRow, fit, fit * DOT_GAP_RATIO)
    }
    val dot = maxOf(best.dot, minDot).coerceAtMost(width)
    return best.copy(dot = dot, gap = dot * DOT_GAP_RATIO)
}
