package com.omnibus.omnibus.data.stats

/** A stretch of time the server sums the reader's stats over, each counted to today. */
enum class StatsRange {
    Week,
    Month,
    Year,

    /** Everything the reader has tracked. Its summary is the reader's overall stats. */
    Lifetime,
}

/**
 * The reader's stats for one [StatsRange]. Figures that ignore the range on the server, such as [activity], are the
 * same in every range's summary.
 *
 * @property asOfDay The server's today for the reader's time zone, as days since 1970-01-01.
 * @property activity What the reading activity chart draws. Only the [StatsRange.Lifetime] summary holds the busiest day
 *   of all.
 * @property readingSeconds Time read in the range.
 * @property listeningSeconds Time listened in the range.
 * @property booksFinished Books finished in the range.
 * @property pagesRead Estimated pages read in the range, or null when the server has no estimate.
 * @property pagesDetail How the range's books split by whether their pages can be measured.
 * @property averageStars The average rating given to books finished in the range, or null when none was rated.
 * @property previous The same elapsed stretch of the range before, or null when the server didn't send it.
 * @property currentRunDays Days in a row, ending today or yesterday, with any reading or listening. The range never
 *   cuts it.
 * @property longestRunDays The longest run of reading days in the range, so all time gives the longest on record.
 * @property booksThisYear Books finished this calendar year, whatever the range, or null when the server didn't send
 *   it.
 * @property secondsByHour Time in the range by hour of the day, midnight first: always 24 entries. Each session counts
 *   at its hour on the clock where it was recorded, not the device's.
 * @property secondsByWeekday Time in the range by weekday on the same clock, Monday first: always 7 entries.
 * @property unzonedSeconds Time in the range recorded without a time zone, which neither [secondsByHour] nor
 *   [secondsByWeekday] counts.
 * @property genreShares Every genre of the books read or listened to in the range, in the server's order. A book with
 *   several genres counts once in each.
 * @property genreTaggedBooks Books read or listened to in the range with at least one genre.
 * @property booksActive Books read or listened to in the range.
 */
data class StatsSummary(
    val asOfDay: Long,
    val activity: ReadingActivity,
    val readingSeconds: Long,
    val listeningSeconds: Long,
    val booksFinished: Int,
    val pagesRead: Long?,
    val pagesDetail: PagesDetail,
    val averageStars: Double?,
    val previous: PeriodTotals?,
    val currentRunDays: Int,
    val longestRunDays: Int,
    val booksThisYear: Int?,
    val secondsByHour: List<Long>,
    val secondsByWeekday: List<Long>,
    val unzonedSeconds: Long,
    val genreShares: List<GenreShare>,
    val genreTaggedBooks: Int,
    val booksActive: Int,
)

/** Hours in a day, the entries in [StatsSummary.secondsByHour]. */
const val HOURS_PER_DAY = 24

/** Days in a week, the entries in [StatsSummary.secondsByWeekday]. */
const val WEEKDAYS = 7

/** A genre and how many of the range's books have it. */
data class GenreShare(val name: String, val books: Int)

/** How many of a range's books have pages that can be measured, have none, or are audiobooks. */
data class PagesDetail(
    val measuredBooks: Int,
    val unmeasuredBooks: Int,
    val audioBooks: Int,
)

/** The totals of the stretch a range is compared with. [averageStars] is null when no book in it was rated. */
data class PeriodTotals(
    val booksFinished: Int,
    val averageStars: Double?,
    val listeningSeconds: Long,
    val pagesRead: Long,
)
