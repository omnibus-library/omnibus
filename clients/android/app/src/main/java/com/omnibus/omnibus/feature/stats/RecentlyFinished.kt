package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.FinishedBook
import com.omnibus.omnibus.ui.components.halfStarRound
import com.omnibus.omnibus.ui.components.starNumber
import java.util.Locale

/** How many finished books the Recently finished card lists. */
const val RECENTLY_FINISHED_SHOWN = 4

/** What a row of the Recently finished card shows at its end, in place of nothing. */
sealed interface FinishedRating {
    /** The reader's rating to the nearest half star, from 0.5 to 5. */
    data class Stars(val stars: Float) : FinishedRating

    /** Text in place of stars, such as "–" for a book the reader hasn't rated. */
    data class Text(val text: String) : FinishedRating
}

/** What a row shows for a book the reader hasn't rated. */
private const val NOT_RATED = "–"

/**
 * One row of the Recently finished card.
 *
 * @property rating What the row shows at its end: the reader's stars, or "–" when they haven't rated the book.
 * @property description What a screen reader says for the row, such as "Reaper, Leigh Bardugo, not rated".
 */
data class FinishedRow(
    val book: FinishedBook,
    val rating: FinishedRating,
    val description: String,
)

/** The card's rows for [books], the reader's finished books most recently finished first, as the server sends them. */
fun recentlyFinished(books: List<FinishedBook>): List<FinishedRow> =
    books.take(RECENTLY_FINISHED_SHOWN).map(::finishedRow)

/** The row for [book]. A rating that isn't a number, or rounds to no stars, counts as not rated. */
fun finishedRow(book: FinishedBook): FinishedRow {
    val stars = book.rating?.takeIf { it.isFinite() }?.let { halfStarRound(it.toFloat()) }?.takeIf { it > 0f }
    val rating = if (stars == null) "not rated" else "rated ${starNumber(stars, Locale.US)} out of 5"
    return FinishedRow(
        book = book,
        rating = if (stars == null) FinishedRating.Text(NOT_RATED) else FinishedRating.Stars(stars),
        description = listOfNotNull(book.title, book.author, rating).joinToString(", "),
    )
}
