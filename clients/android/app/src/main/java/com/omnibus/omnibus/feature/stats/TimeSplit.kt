package com.omnibus.omnibus.feature.stats

import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.StatsSummary

/** The genres the donut draws before the rest fold into "Other". */
const val DONUT_GENRES = 4

private const val OTHER = "Other"
private const val WHOLE = 100

/**
 * One slice of the genre donut.
 *
 * @property rank The slice's place among the named genres, 0 for the largest, or null for "Other".
 * @property percent The slice's share of the books across all genres, as a whole percent.
 */
data class GenreSlice(val name: String, val books: Int, val rank: Int?, val percent: Int) {

    /** What a screen reader says for the slice, as "Dystopian 18%". */
    val spoken: String get() = "$name $percent%"
}

/**
 * The range's time split between reading and listening, as whole percents that add up to 100.
 *
 * @property read The share of the time spent reading.
 * @property listened The share of the time spent listening.
 */
data class ReadListenSplit(val read: Int, val listened: Int)

/**
 * The time split card's content for a range.
 *
 * @property taggedBooks The range's books with at least one genre.
 * @property slices The donut's slices, largest first, ending with "Other" when there are more than [DONUT_GENRES]
 *   genres. Empty when none of the range's books has a genre.
 * @property untaggedNote The line counting the range's books without a genre, or null when every book has one.
 * @property split How the range's time split between reading and listening, or null when it has neither.
 */
data class TimeSplit(
    val taggedBooks: Int,
    val slices: List<GenreSlice>,
    val untaggedNote: String?,
    val split: ReadListenSplit?,
) {

    /** [taggedBooks] as the donut's centre shows it, as "1,167". */
    val tagged: String get() = formatWholeNumber(taggedBooks.toLong())

    /** What a screen reader says for the donut and its legend. */
    val donutSummary: String
        get() = "Genres of $tagged tagged ${if (taggedBooks == 1) "book" else "books"}. " +
            slices.joinToString(", ", postfix = ".") { it.spoken }
}

/** The time split card's content for [summary]'s range. */
fun timeSplit(summary: StatsSummary): TimeSplit {
    val untagged = (summary.booksActive - summary.genreTaggedBooks).coerceAtLeast(0)
    val reading = summary.readingSeconds.coerceAtLeast(0L)
    val listening = summary.listeningSeconds.coerceAtLeast(0L)
    return TimeSplit(
        taggedBooks = summary.genreTaggedBooks,
        slices = genreSlices(summary.genreShares),
        untaggedNote = untaggedNote(untagged),
        split = if (reading + listening > 0L) {
            val (read, listened) = wholePercents(listOf(reading, listening))
            ReadListenSplit(read = read, listened = listened)
        } else {
            null
        },
    )
}

/**
 * The donut's slices for [shares]: the [DONUT_GENRES] genres with the most books, ties by name, then "Other" holding
 * the rest. A genre with no books is left out.
 */
fun genreSlices(shares: List<GenreShare>): List<GenreSlice> {
    val sorted = shares
        .filter { it.books > 0 }
        .sortedWith(
            compareByDescending<GenreShare> { it.books }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                .thenBy { it.name },
        )
    val named = sorted.take(DONUT_GENRES)
    val rest = sorted.drop(DONUT_GENRES).sumOf { it.books }
    val books = named.map { it.books } + listOfNotNull(rest.takeIf { it > 0 })
    val percents = wholePercents(books.map { it.toLong() })
    return books.mapIndexed { index, count ->
        val genre = named.getOrNull(index)
        GenreSlice(name = genre?.name ?: OTHER, books = count, rank = genre?.let { index }, percent = percents[index])
    }
}

/**
 * [counts] as whole percents of their total that add up to exactly 100: each is rounded down, and the points left over
 * go one each to the largest remainders, the earlier of equal remainders first. All zero when the total is zero.
 */
fun wholePercents(counts: List<Long>): List<Int> {
    val total = counts.sum()
    if (total <= 0L) return counts.map { 0 }
    val percents = counts.map { (it * WHOLE / total).toInt() }.toMutableList()
    val leftover = WHOLE - percents.sum()
    // sortedByDescending is stable, so equal remainders keep their order.
    counts.indices.sortedByDescending { counts[it] * WHOLE % total }.take(leftover).forEach { percents[it]++ }
    return percents
}

/** The line for [untagged] books without a genre, or null for none. */
fun untaggedNote(untagged: Int): String? = when {
    untagged <= 0 -> null
    untagged == 1 -> "+1 book without a genre"
    else -> "+${formatWholeNumber(untagged.toLong())} books without a genre"
}
