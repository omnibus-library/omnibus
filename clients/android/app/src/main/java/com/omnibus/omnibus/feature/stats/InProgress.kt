package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.calendarAt
import java.util.Calendar
import kotlin.math.roundToInt

/** How many open books the In progress card lists. */
const val IN_PROGRESS_SHOWN = 3

/** How many open books the page asks for: one more than it shows, which is how it knows it is showing only some. */
const val IN_PROGRESS_REQUESTED = IN_PROGRESS_SHOWN + 1

/** How far into the year the pace is withheld, since a projection from a few weeks swings wildly. */
private const val PACE_MIN_YEAR_SHARE = 0.15

/** Creator roles that name an author: the MARC relator code, the plain word, or none at all. */
private val AUTHOR_ROLES = setOf("aut", "author")

/**
 * One row of the In progress card.
 *
 * @property author The book's first author, or null when it has none.
 * @property percent How far through the book the reader is, from 0 to 100, or null when that isn't known.
 * @property readout The row's readout, such as "31%", "Ch 4 of 30" or "Pt 2 of 5", or null when there is nothing to say.
 */
data class OpenBook(
    val book: Book,
    val author: String?,
    val percent: Int?,
    val readout: String?,
)

/**
 * What the In progress card lists.
 *
 * @property books Up to [IN_PROGRESS_SHOWN] open books, most recently opened first.
 * @property more Whether the reader has more open books than [books].
 */
data class InProgress(val books: List<OpenBook>, val more: Boolean)

/** The card's rows for [points], the reader's open books most recently opened first, as the server sends them. */
fun inProgress(points: List<ResumePoint>): InProgress = InProgress(
    books = points.take(IN_PROGRESS_SHOWN).map(::openBook),
    more = points.size > IN_PROGRESS_SHOWN,
)

/** The row for [point]. */
fun openBook(point: ResumePoint): OpenBook {
    val percent = point.record.progressPercent?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)?.roundToInt()
    return OpenBook(
        book = point.book,
        author = point.book.creators
            .firstOrNull { creator -> creator.name.isNotBlank() && (creator.role?.lowercase() ?: "aut") in AUTHOR_ROLES }
            ?.name?.trim(),
        percent = percent,
        readout = readout(point, percent),
    )
}

/**
 * The percent when it is known, else the chapter when the server is sure of it and knows both numbers, else the audio
 * part of a book in more than one, else nothing.
 */
private fun readout(point: ResumePoint, percent: Int?): String? {
    if (percent != null) return "$percent%"
    val resolved = point.record.resolved
    val chapter = resolved?.chapterOrdinal
    val chapters = resolved?.chaptersTotal
    if (resolved?.confidence == PositionConfidence.High && chapter != null && chapters != null) {
        return "Ch $chapter of $chapters"
    }
    val part = point.audioPart
    val parts = point.audioPartCount
    return if (part != null && parts != null && parts > 1) "Pt $part of $parts" else null
}

/**
 * The books the reader finishes the year on at this pace, such as "20 books" or "1 book": the books finished this year,
 * from [booksPerMonth], over the share of the year gone by [asOfDay], rounded to the nearest whole book. Null before
 * 15% of the year has gone, or with no books finished this year.
 *
 * @param asOfDay Today, as days since 1970-01-01. It counts as gone, so 1 January is one day in.
 */
fun yearPace(asOfDay: Long, booksPerMonth: List<MonthBooks>): String? {
    val today = calendarAt(asOfDay)
    val year = today[Calendar.YEAR]
    val share = today[Calendar.DAY_OF_YEAR].toDouble() / today.getActualMaximum(Calendar.DAY_OF_YEAR)
    if (share < PACE_MIN_YEAR_SHARE) return null
    val finished = booksPerMonth.filter { it.year == year }.sumOf { it.books }
    if (finished <= 0) return null
    val books = (finished / share).roundToInt()
    return if (books == 1) "1 book" else "$books books"
}
