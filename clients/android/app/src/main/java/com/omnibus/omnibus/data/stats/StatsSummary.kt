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
 * @property records The range's records, such as its longest book.
 * @property busiestWeekStartDay The Monday that starts the range's busiest week, as days since 1970-01-01, or null when
 *   the range has no activity. It can fall before the range starts.
 * @property busiestWeekSeconds Time in the busiest week, counting only its days inside the range.
 * @property topAuthors The authors with the most time in their books in the range, most first.
 * @property topSubjects The subjects with the most time in their books in the range, most first.
 * @property booksPerMonth Books finished in each of the last 12 months, oldest first, ending with the current month.
 *   The range never cuts it.
 * @property finishedBooks Books finished in the range, most recently finished first. The server sends up to 100.
 * @property sessions Sittings in the range. Zero when the server didn't send it.
 * @property minutesToday Minutes read and listened today, whatever the range, or null when the server couldn't measure it.
 * @property minutesGoal The reader's daily minutes goal, or null when none is set.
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
    val records: StatsRecords,
    val busiestWeekStartDay: Long?,
    val busiestWeekSeconds: Long,
    val topAuthors: List<RankedTime>,
    val topSubjects: List<RankedTime>,
    val booksPerMonth: List<MonthBooks>,
    val finishedBooks: List<FinishedBook>,
    val sessions: Long = 0,
    val minutesToday: Long? = null,
    val minutesGoal: Long? = null,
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

/**
 * A range's records. Each is null when the range has none.
 *
 * @property longestBook The book finished in the range with the most pages, its [BookRecord.value] in pages.
 * @property shortestBook The book finished in the range with the fewest pages, its [BookRecord.value] in pages.
 * @property fastestRead The book finished in the range in the fewest days from its first recorded session, its
 *   [BookRecord.value] in days.
 * @property longestSitting The book of the range's longest sitting, its [BookRecord.value] in seconds.
 * @property biggestDay The day with the most time in the range.
 */
data class StatsRecords(
    val longestBook: BookRecord?,
    val shortestBook: BookRecord?,
    val fastestRead: BookRecord?,
    val longestSitting: BookRecord?,
    val biggestDay: DayRecord?,
)

/** A book that holds a record, with the record's figure, whose unit depends on the record. */
data class BookRecord(val bookId: String, val title: String, val value: Long)

/** A day, as days since 1970-01-01, and its time. */
data class DayRecord(val day: Long, val seconds: Long)

/** An author or subject, with the time spent in its books. */
data class RankedTime(val name: String, val seconds: Long)

/**
 * A book the reader finished.
 *
 * @property author The book's first author, or null when it has none.
 * @property hasCover Whether the book has cover art.
 * @property rating The reader's rating, from 0.5 to 5 stars, or null when they haven't rated it.
 */
data class FinishedBook(
    val bookUuid: String,
    val title: String,
    val author: String?,
    val hasCover: Boolean,
    val rating: Double?,
)

/** The books finished in one calendar [month] (1 for January) of [year]. */
data class MonthBooks(val year: Int, val month: Int, val books: Int)
