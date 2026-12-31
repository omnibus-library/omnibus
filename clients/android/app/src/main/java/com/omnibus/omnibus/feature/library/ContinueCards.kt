package com.omnibus.omnibus.feature.library

/** Keeps [current] while it is still in [ids], else the first id; null for an empty list. */
fun selectionAfterRefresh(current: String?, ids: List<String>): String? =
    if (current != null && current in ids) current else ids.firstOrNull()

/**
 * The first id on [settledPage] when the cards are grouped [cardsPerPage] to a page, or null for a page that holds
 * no card, which the caller ignores.
 */
fun settledCardId(settledPage: Int, ids: List<String>, cardsPerPage: Int): String? =
    if (settledPage < 0) null else ids.getOrNull(settledPage * cardsPerPage.coerceAtLeast(1))
