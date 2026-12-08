package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.calendarAt
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

/** How many months the books by month card shows, the current one last. */
const val BOOKS_BY_MONTH_MONTHS = 12

private const val MONTHS_PER_YEAR = 12

/** The months' initials and names, January first. */
private val MONTH_INITIALS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")
private val MONTH_NAMES = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** How a month's bar is colored: the current month, the busiest of the others, or neither. */
enum class MonthTone { Current, Peak, Plain }

/**
 * One month's column.
 *
 * @property initial The month's initial, as "N" for November.
 * @property books Books finished in the month.
 * @property share The month's books as a share of the busiest month's, from 0 to 1. 0 for every month when none has
 *   any.
 */
data class MonthColumn(val initial: String, val books: Int, val share: Float, val tone: MonthTone)

/**
 * The books by month card's content.
 *
 * @property columns The 12 months' columns, oldest first, ending with the current month.
 * @property average The mean books a month over the 12, as "avg 1.5 / month".
 * @property summary What a screen reader says for the chart.
 */
data class BooksByMonth(val columns: List<MonthColumn>, val average: String, val summary: String)

/**
 * The card's content for [months], the books finished per month as the server sends them, over the 12 months ending
 * with the month of [asOfDay]. A month the server leaves out counts as 0.
 *
 * @param asOfDay Today, as days since 1970-01-01.
 */
fun booksByMonth(asOfDay: Long, months: List<MonthBooks>): BooksByMonth {
    val today = calendarAt(asOfDay)
    val current = today[Calendar.YEAR] * MONTHS_PER_YEAR + today[Calendar.MONTH]
    val sent = months.associate { (it.year * MONTHS_PER_YEAR + it.month - 1) to it.books.coerceAtLeast(0) }
    val window = (current - BOOKS_BY_MONTH_MONTHS + 1..current).map { it to (sent[it] ?: 0) }
    val most = window.maxOf { (_, books) -> books }
    // Ties go to the latest month, which may be the current one, and then no other month is called out.
    val busiest = window.indexOfLast { (_, books) -> books == most }.takeIf { most > 0 }
    val columns = window.mapIndexed { index, (month, books) ->
        MonthColumn(
            initial = MONTH_INITIALS[month % MONTHS_PER_YEAR],
            books = books,
            share = if (most > 0) books.toFloat() / most else 0f,
            tone = when (index) {
                window.lastIndex -> MonthTone.Current
                busiest -> MonthTone.Peak
                else -> MonthTone.Plain
            },
        )
    }
    val total = window.sumOf { (_, books) -> books.toLong() }
    val average = BigDecimal.valueOf(total).divide(BigDecimal.valueOf(BOOKS_BY_MONTH_MONTHS.toLong()), 1, RoundingMode.HALF_UP)
    val summary = if (busiest == null) {
        "Books finished, last 12 months. None finished."
    } else {
        val name = MONTH_NAMES[window[busiest].first % MONTHS_PER_YEAR]
        "Books finished, last 12 months. ${formatWholeNumber(total)} in total, most in $name."
    }
    return BooksByMonth(columns = columns, average = "avg ${average.toPlainString()} / month", summary = summary)
}
