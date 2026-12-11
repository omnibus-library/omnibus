package com.omnibus.omnibus.feature.bookdetail.highlights

/** Most quads one PDF highlight anchor carries; past it the anchor names no page. */
internal const val MAX_QUADS = 60

private val CFI = Regex("epubcfi\\((.*)\\)")
private val PDF_POSITION = Regex("pdf-page:(\\d+)")
private val PDF_HIGHLIGHT = Regex("pdf:(\\d+)(?::(.*))?")

private fun cfiBody(cfi: String): String? = CFI.matchEntire(cfi.trim())?.groupValues?.get(1)

/**
 * The 1-based spine document a CFI is in, or null when its package step can't name one. Spine children are the even
 * steps (odd steps address text nodes), so the step halved is the ordinal: 14 in `/6/14[chap3]!…` is 7.
 */
internal fun cfiSpineOrdinal(cfi: String): Int? {
    val step = cfiBody(cfi)?.substringBefore('!')?.split('/')?.lastOrNull { it.isNotEmpty() } ?: return null
    val digits = step.substringBefore('[').takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } } ?: return null
    val n = digits.toIntOrNull() ?: return null
    return if (n == 0 || n % 2 != 0) null else n / 2
}

/** `/4/2:5` as [4, 2]: each step's leading number, its offset dropped; null when a step has none. */
private fun steps(path: String): List<Int>? =
    path.split('/').filter { it.isNotEmpty() }.map { step -> step.takeWhile { it in '0'..'9' }.toIntOrNull() ?: return null }

/** [cfi] without its `[…]` assertions, whose text may hold a `,` or `/`. */
private fun stripAssertions(cfi: String): String {
    var depth = 0
    return buildString {
        for (ch in cfi) when {
            ch == '[' -> depth++
            ch == ']' -> depth = maxOf(0, depth - 1)
            depth == 0 -> append(ch)
        }
    }
}

/** The steps after the `!`, to the start of a range: `epubcfi(/6/8!/4/2[c1]/10,/1:5,/1:9)` is [4, 2, 10, 1]. */
internal fun cfiDocSteps(cfi: String): List<Int>? {
    val doc = stripAssertions(cfiBody(cfi) ?: return null).split('!').getOrNull(1) ?: return null
    val parts = doc.split(',')
    return steps(parts[0] + parts.getOrElse(1) { "" })
}

/** Whether step path [a] is at or before [b] in document order: the first differing step decides, else the shorter comes first. */
internal fun notAfter(a: List<Int>, b: List<Int>): Boolean {
    val differs = a.indices.firstOrNull { it < b.size && a[it] != b[it] }
    return if (differs != null) a[differs] < b[differs] else a.size <= b.size
}

/**
 * The index of the chapter a CFI sits in: by spine document first, then, among chapters that share one, by the last
 * whose anchor is at or before the CFI. Null when the CFI has no readable spine step or sits before the first chapter.
 */
internal fun chapterIndexForCfi(chapters: List<MapChapter>, cfi: String): Int? {
    val spine = (cfiSpineOrdinal(cfi) ?: return null) - 1
    val first = chapters.indexOfFirst { it.spineIndex == spine }
    if (first < 0) return chapters.indexOfLast { it.spineIndex <= spine }.takeIf { it >= 0 }
    val last = chapters.indexOfLast { it.spineIndex == spine }
    val position = cfiDocSteps(cfi)
    if (first == last || position == null) return last
    for (i in last downTo first + 1) {
        // A chapter with no anchor recorded counts as opening the document.
        val anchor = chapters[i].anchorPath?.takeIf { it.isNotEmpty() }?.let(::steps)
        if (chapters[i].spineIndex == spine && (anchor == null || notAfter(anchor, position))) return i
    }
    return first
}

/**
 * The 0-based page a PDF anchor names: a position anchor (`pdf-page:N`) or a highlight anchor (`pdf:N`, or `pdf:N:quads`
 * with at most [MAX_QUADS] quads of eight numbers). Null for anything else, such as a CFI.
 */
internal fun pdfAnchorPage(anchor: String): Int? {
    PDF_POSITION.matchEntire(anchor)?.let { return it.groupValues[1].toIntOrNull() }
    val match = PDF_HIGHLIGHT.matchEntire(anchor) ?: return null
    val quads = match.groupValues[2].takeIf { it.isNotEmpty() }?.split(';').orEmpty()
    return if (quads.size <= MAX_QUADS && quads.all(::isQuad)) match.groupValues[1].toIntOrNull() else null
}

private fun isQuad(quad: String): Boolean {
    val numbers = quad.split(',')
    return numbers.size == 8 && numbers.all { it.trim().toDoubleOrNull()?.isFinite() == true }
}
