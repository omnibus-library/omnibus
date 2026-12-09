package com.omnibus.omnibus.feature.bookdetail.highlights

/**
 * Each column's width in pixels: its share of [total] less a [gap] after every column but the last, and never under [min].
 * A column held up to [min] takes that width from the others, so the map keeps its width.
 */
internal fun columnWidths(weights: List<Double>, total: Float, gap: Float, min: Float): List<Float> {
    if (weights.isEmpty()) return emptyList()
    val room = total - gap * (weights.size - 1)
    val sum = weights.sum()
    val raw = if (sum > 0) weights.map { (it / sum * room).toFloat() } else List(weights.size) { room / weights.size }
    val narrow = raw.count { it < min }
    if (narrow == 0) return raw
    val scale = (room - min * narrow) / raw.filter { it >= min }.sum()
    return raw.map { if (it < min) min else it * scale }
}

/** The x of each column's left edge, given the [widths] and the [gap] after each. */
internal fun columnStarts(widths: List<Float>, gap: Float): List<Float> {
    var x = 0f
    return widths.map { width -> x.also { x += width + gap } }
}
