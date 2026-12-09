package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.token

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
    const val COLOR_ALL = "book-detail-highlights-color-all"
    const val VIEW_SWITCH = "book-detail-highlights-view-switch"
    const val VIEW_CHAPTERS = "book-detail-highlights-view-chapters"
    const val VIEW_ALL = "book-detail-highlights-view-all"
    const val SORT = "book-detail-highlights-sort"
    const val SEARCH_OPEN = "book-detail-highlights-search-open"
    const val SEARCH_FIELD = "book-detail-highlights-search-field"
    const val SEARCH_BACK = "book-detail-highlights-search-back"
    const val SEARCH_CLEAR = "book-detail-highlights-search-clear"
    const val SCOPE_BOTH = "book-detail-highlights-scope-both"
    const val SCOPE_PASSAGES = "book-detail-highlights-scope-passages"
    const val SCOPE_NOTES = "book-detail-highlights-scope-notes"
    const val SUMMARY = "book-detail-highlights-summary"
    const val NO_MATCHES = "book-detail-highlights-no-matches"
    const val CLEAR_SEARCH = "book-detail-highlights-clear-search"
    const val ACTIONS = "book-detail-highlights-actions"
    const val MENU_OPEN = "book-detail-highlights-menu-open"
    const val MENU_QUOTE = "book-detail-highlights-menu-quote"
    const val MENU_COPY = "book-detail-highlights-menu-copy"
    const val MENU_SHARE = "book-detail-highlights-menu-share"
    const val MENU_DELETE = "book-detail-highlights-menu-delete"
    const val DELETE_CONFIRM = "book-detail-highlights-delete-confirm"
    const val DELETE_CANCEL = "book-detail-highlights-delete-cancel"

    fun row(id: Long) = "$ROW_PREFIX$id"
    fun colorChip(color: HighlightColor) = "book-detail-highlights-color-${color.token}"
    fun swatch(color: HighlightColor) = "book-detail-highlights-swatch-${color.token}"
    fun sortItem(sort: HighlightSort) = "book-detail-highlights-sort-${sort.name.lowercase()}"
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
