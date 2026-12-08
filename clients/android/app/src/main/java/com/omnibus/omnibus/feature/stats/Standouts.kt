package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.BookRecord
import com.omnibus.omnibus.data.stats.RankedTime
import com.omnibus.omnibus.data.stats.StatsSummary

/** The least time a biggest day or a longest sitting needs, so neither reads "0 m". */
private const val MIN_RECORD_SECONDS = 60L

/** Which standout a [StandoutTile] is. Tiles come in this order. */
enum class Standout {
    LongestBook,
    ShortestBook,
    FastestRead,
    LongestSitting,
    BiggestDay,
    BusiestWeek,
    TopAuthor,
    TopSubject,
}

/**
 * One standout tile.
 *
 * @property headline The book, day, week, author or subject, such as "Dune" or "Week of 16 Nov 2026".
 * @property detail The figure under it, such as "897 pages", "in a day" or "2 h 9 m".
 * @property lead Whether it is the first tile shown, which is tinted toward the accent.
 */
data class StandoutTile(
    val standout: Standout,
    val headline: String,
    val detail: String,
    val lead: Boolean,
)

/**
 * A range's standouts.
 *
 * @property tiles A tile for each standout the range has, in [Standout] order. Empty when it has none.
 * @property fastestReadNote Whether the note on how Fastest read counts days goes under the tiles.
 */
data class Standouts(val tiles: List<StandoutTile>, val fastestReadNote: Boolean)

/**
 * The standouts of [summary]'s range. The server already leaves out a record the range doesn't support; this checks
 * again the rules the summary shows, so an older server can't put up a tile that reads "0 m".
 */
fun standouts(summary: StatsSummary): Standouts {
    val records = summary.records
    val longest = records.longestBook
    val shortest = records.shortestBook?.takeUnless { longest != null && it.isSameBookAs(longest) }
    val fastest = records.fastestRead
    val sitting = records.longestSitting?.takeIf { it.value >= MIN_RECORD_SECONDS }
    val day = records.biggestDay?.takeIf { it.seconds >= MIN_RECORD_SECONDS }
    val week = summary.busiestWeekStartDay?.takeIf { summary.busiestWeekSeconds > 0 }
    val shown = listOfNotNull(
        longest?.let { Triple(Standout.LongestBook, it.title, pages(it.value)) },
        shortest?.let { Triple(Standout.ShortestBook, it.title, pages(it.value)) },
        fastest?.let { Triple(Standout.FastestRead, it.title, days(it.value)) },
        sitting?.let { Triple(Standout.LongestSitting, it.title, formatDuration(it.value)) },
        day?.let { Triple(Standout.BiggestDay, formatDay(it.day), formatDuration(it.seconds)) },
        week?.let { Triple(Standout.BusiestWeek, "Week of ${formatDay(it)}", formatDuration(summary.busiestWeekSeconds)) },
        summary.topAuthors.leader()?.let { Triple(Standout.TopAuthor, it.name, formatDuration(it.seconds)) },
        summary.topSubjects.leader()?.let { Triple(Standout.TopSubject, it.name, formatDuration(it.seconds)) },
    )
    return Standouts(
        tiles = shown.mapIndexed { index, (standout, headline, detail) ->
            StandoutTile(standout = standout, headline = headline, detail = detail, lead = index == 0)
        },
        fastestReadNote = fastest != null,
    )
}

/** The same book, or one of the same length, which says nothing a Longest book tile doesn't. */
private fun BookRecord.isSameBookAs(other: BookRecord): Boolean =
    (bookId.isNotEmpty() && bookId == other.bookId) || value == other.value

/** The first of a ranking, which leads only with some time. */
private fun List<RankedTime>.leader(): RankedTime? = firstOrNull()?.takeIf { it.seconds > 0 }

private fun pages(count: Long): String = if (count == 1L) "1 page" else "${formatWholeNumber(count)} pages"

/** The server counts a book read within one day as one day. */
private fun days(count: Long): String = if (count <= 1L) "in a day" else "in ${formatWholeNumber(count)} days"
