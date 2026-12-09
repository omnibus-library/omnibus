package com.omnibus.omnibus.feature.bookdetail.highlights

/** Test tags of the Highlights list. Rows merge their descendants, so child tags need unmerged lookups. */
internal object HighlightsTestTags {
    const val SECTION = "book-detail-highlights"
    const val HEADING = "book-detail-highlights-heading"
    const val COUNT = "book-detail-highlights-count"
    const val EMPTY = "book-detail-highlights-empty"
    const val FAILED = "book-detail-highlights-failed"
    const val RETRY = "book-detail-highlights-retry"
    const val MORE = "book-detail-highlights-more"
    const val ROW_PREFIX = "book-detail-highlights-row-"
    const val MAP = "book-detail-highlights-map"
    const val MARKER = "book-detail-highlights-map-marker"
    const val JUMP = "book-detail-highlights-jump"
    const val CHAPTER_ROWS = "book-detail-highlights-chapter-rows"
    const val FOLD = "book-detail-highlights-fold"
    const val TRAILING = "book-detail-highlights-no-highlights-yet"
    const val MIX = "book-detail-highlights-mix"
    const val STRUCTURE_FAILED = "book-detail-highlights-structure-failed"

    fun row(id: Long) = "$ROW_PREFIX$id"
    fun jumpItem(column: Int) = "book-detail-highlights-jump-item-$column"
    fun rowHeader(key: RowKey) = "book-detail-highlights-header-" + when (key) {
        is RowKey.Chapter -> key.index.toString()
        RowKey.PdfPages -> "pdf-pages"
        RowKey.Unplaced -> "unplaced"
    }
    fun text(id: Long) = "book-detail-highlights-text-$id"
    fun noText(id: Long) = "book-detail-highlights-no-text-$id"
    fun note(id: Long) = "book-detail-highlights-note-$id"
    fun footerRow(id: Long) = "book-detail-highlights-footer-row-$id"
    fun footer(id: Long) = "book-detail-highlights-footer-$id"
    fun ribbon(id: Long) = "book-detail-highlights-ribbon-$id"
}
