package com.omnibus.omnibus.feature.stats.ui

import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResolvedPosition
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.stats.BookRecord
import com.omnibus.omnibus.data.stats.DayRecord
import com.omnibus.omnibus.data.stats.FinishedBook
import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.PagesDetail
import com.omnibus.omnibus.data.stats.PeriodTotals
import com.omnibus.omnibus.data.stats.RankedTime
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsRecords
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.StatsLoadFailure
import com.omnibus.omnibus.feature.stats.StatsUIState

/** 15 March 2026, in days since 1970-01-01. */
internal const val SHOT_LAST_DAY = 20_527L

private const val BUSIEST = 14_400L

/** Fixed activity, so the references never change with the random fixtures. */
internal fun shotActivity(): ReadingActivity {
    // A spread of shades with gaps, from one minute, the faintest a day can look, up to the busiest day.
    val shades = listOf(60L, 0L, 3_600L, 0L, 0L, 7_200L, 900L, 0L, 10_800L, BUSIEST, 0L)
    val spread = (0 until 182).associate { SHOT_LAST_DAY - it to shades[(it * 3) % shades.size] }
    // The newest column ends one minute beside empty days, to compare the two.
    val newest = mapOf(SHOT_LAST_DAY to 60L, SHOT_LAST_DAY - 1 to 0L, SHOT_LAST_DAY - 2 to BUSIEST, SHOT_LAST_DAY - 3 to 0L)
    return ReadingActivity(SHOT_LAST_DAY, BUSIEST, (spread + newest).filterValues { it > 0 })
}

/**
 * Fixed activity for the header's spark: a run of the last six days, today included, after an idle day, over a
 * scattering of older days.
 */
internal fun shotRunActivity(): ReadingActivity {
    val older = listOf(1_800L, 0L, 5_400L, 0L, 0L, 2_700L, 600L, 0L, 9_000L, 0L, 3_600L, 0L, 0L)
    val spread = (7 until 182).associate { SHOT_LAST_DAY - it to older[it % older.size] }
    val run = listOf(2_400L, 7_200L, 600L, 4_800L, 10_800L, 1_500L)
        .mapIndexed { daysAgo, seconds -> SHOT_LAST_DAY - daysAgo to seconds }
        .toMap()
    return ReadingActivity(SHOT_LAST_DAY, BUSIEST, (spread + run).filterValues { it > 0 })
}

/** Monday 9 March 2026, the start of the week [SHOT_LAST_DAY] ends. */
private const val SHOT_MONDAY = SHOT_LAST_DAY - 6

/** An all-time summary of a reader with a year and a half of reading, on a one-day run. */
internal fun shotOverall(activity: ReadingActivity = shotActivity()) = StatsSummary(
    asOfDay = SHOT_LAST_DAY,
    activity = activity,
    readingSeconds = 1_200_000L,
    listeningSeconds = 400_000L,
    booksFinished = 64,
    pagesRead = 21_480L,
    pagesDetail = PagesDetail(measuredBooks = 50, unmeasuredBooks = 6, audioBooks = 12),
    averageStars = 3.9,
    previous = PeriodTotals(0, null, 0L, 0L),
    currentRunDays = 1,
    longestRunDays = 12,
    booksThisYear = 18,
    // An evening reader, peaking at 9pm, with some time from before sessions recorded a time zone.
    secondsByHour = listOf(
        1_800L, 600L, 0L, 0L, 0L, 0L, 1_200L, 3_000L, 2_400L, 600L, 300L, 300L,
        1_200L, 1_800L, 900L, 600L, 900L, 1_500L, 3_000L, 4_800L, 7_200L, 9_000L, 5_400L, 3_600L,
    ),
    secondsByWeekday = listOf(9_000L, 7_800L, 8_400L, 6_600L, 5_400L, 12_600L, 11_400L),
    unzonedSeconds = 3_900L,
    genreShares = listOf(
        GenreShare("Fantasy", 28),
        GenreShare("Science fiction", 22),
        GenreShare("Mystery", 15),
        GenreShare("Literary fiction", 12),
        GenreShare("Horror", 9),
        GenreShare("Historical fiction", 6),
        GenreShare("Romance", 4),
    ),
    genreTaggedBooks = 70,
    booksActive = 76,
    records = StatsRecords(
        longestBook = BookRecord("b-monte-cristo", "The Count of Monte Cristo", 1_276L),
        shortestBook = BookRecord("b-old-man", "The Old Man and the Sea", 127L),
        fastestRead = BookRecord("b-hunger-games", "The Hunger Games", 1L),
        longestSitting = BookRecord("b-piranesi", "Piranesi", 15_120L),
        biggestDay = DayRecord(SHOT_LAST_DAY - 2, BUSIEST),
    ),
    busiestWeekStartDay = SHOT_MONDAY - 7 * 20,
    busiestWeekSeconds = 52_200L,
    topAuthors = listOf(RankedTime("Ursula K. Le Guin", 309_600L), RankedTime("N. K. Jemisin", 180_000L)),
    topSubjects = listOf(RankedTime("Fantasy", 540_000L), RankedTime("Science fiction", 410_000L)),
    // April 2025 to March 2026, with this year's 18 books, which pace out at 89 by 15 March.
    booksPerMonth = listOf(4, 3, 5, 6, 4, 3, 2, 5, 4, 8, 6, 4).mapIndexed { index, books ->
        val month = 3 + index // Months since January 2025, from April.
        MonthBooks(year = 2025 + month / 12, month = month % 12 + 1, books = books)
    },
    finishedBooks = shotFinishedBooks(),
)

/**
 * Five finished books, most recently finished first, without cover art: full, half and no stars, a title too long for
 * a phone's row, and a fifth the card leaves out.
 */
internal fun shotFinishedBooks(): List<FinishedBook> = listOf(
    FinishedBook("b-hunger-games", "The Hunger Games", "Suzanne Collins", hasCover = false, rating = 4.0),
    FinishedBook("b-morning-star", "Morning Star", "Pierce Brown", hasCover = false, rating = 1.5),
    FinishedBook("b-reaper", "Reaper", "Leigh Bardugo", hasCover = false, rating = null),
    FinishedBook("b-monte-cristo", "The Count of Monte Cristo", "Alexandre Dumas", hasCover = false, rating = 5.0),
    FinishedBook("b-old-man", "The Old Man and the Sea", "Ernest Hemingway", hasCover = false, rating = 3.5),
)

/** A book of the library, without cover art, so its generated plate shows. */
private fun shotBook(uuid: String, title: String, author: String) = Book(
    id = uuid.hashCode().toLong(),
    uniqueIdentifier = uuid,
    filename = "$uuid.epub",
    title = title,
    creators = listOf(Creator(author, "aut", null, null)),
    coverUrl = null,
    accent = null,
    formats = listOf("epub"),
    series = null,
    seriesIndex = null,
    hasPhysical = false,
    addedAt = null,
    lastInteractedAt = null,
    bookFiles = emptyList(),
)

/** An open book at [percent], in [chapter] of [chapters], or in [part] of [parts], whichever is given. */
private fun shotOpenBook(
    book: Book,
    percent: Double? = null,
    chapter: Pair<Int, Int>? = null,
    part: Pair<Int, Int>? = null,
) = ResumePoint(
    record = ProgressRecord(
        bookUuid = book.uuid,
        format = if (part != null) ProgressFormat.Listening else ProgressFormat.Reading,
        epubCfi = null,
        audioPositionSeconds = null,
        progressPercent = percent,
        updatedAt = 0L,
        clientUpdatedAt = null,
        bookFileId = null,
        totalDurationSeconds = null,
        resolved = chapter?.let { (number, total) -> ResolvedPosition(number, total, null, null, PositionConfidence.High) },
    ),
    book = book,
    audioPart = part?.first,
    audioPartCount = part?.second,
    playbackRate = null,
)

/**
 * Four open books, most recently opened first: a percent, a chapter with a title too long for a phone's row, a part,
 * and a fourth that only makes the card say it shows three.
 */
internal fun shotOpenBooks(): List<ResumePoint> = listOf(
    shotOpenBook(shotBook("b-catching-fire", "Catching Fire", "Suzanne Collins"), percent = 31.0),
    shotOpenBook(shotBook("b-left-hand", "The Left Hand of Darkness", "Ursula K. Le Guin"), chapter = 4 to 20),
    shotOpenBook(shotBook("b-hail-mary", "Project Hail Mary", "Andy Weir"), part = 2 to 5),
    shotOpenBook(shotBook("b-piranesi", "Piranesi", "Susanna Clarke"), percent = 88.0),
)

/**
 * A month to date with every badge tone: up, down, flat and new. Its reader reads early, peaking at 7am, and not on
 * Thursdays. Its books span six genres, so the donut folds two into Other, and two of them have no genre. It has all
 * eight standouts.
 */
internal fun shotMonth() = shotOverall().copy(
    readingSeconds = 54_000L,
    listeningSeconds = 37_800L,
    booksFinished = 4,
    pagesRead = 880L,
    averageStars = 3.25,
    previous = PeriodTotals(booksFinished = 4, averageStars = null, listeningSeconds = 30_000L, pagesRead = 1_000L),
    secondsByHour = listOf(
        0L, 0L, 0L, 0L, 0L, 300L, 2_400L, 6_000L, 4_200L, 1_200L, 600L, 300L,
        900L, 1_500L, 600L, 300L, 600L, 900L, 1_800L, 2_700L, 3_600L, 2_400L, 1_200L, 300L,
    ),
    secondsByWeekday = listOf(3_000L, 9_000L, 4_800L, 0L, 6_000L, 6_600L, 2_400L),
    unzonedSeconds = 0L,
    genreShares = listOf(
        GenreShare("Fantasy", 5),
        GenreShare("Science fiction", 4),
        GenreShare("Mystery", 3),
        GenreShare("Horror", 2),
        GenreShare("Dystopian", 1),
        GenreShare("Romance", 1),
    ),
    genreTaggedBooks = 11,
    booksActive = 13,
    records = StatsRecords(
        longestBook = BookRecord("b-dune", "Dune", 897L),
        shortestBook = BookRecord("b-animal-farm", "Animal Farm", 112L),
        fastestRead = BookRecord("b-hunger-games", "The Hunger Games", 2L),
        longestSitting = BookRecord("b-piranesi", "Piranesi", 7_740L),
        biggestDay = DayRecord(SHOT_LAST_DAY - 4, 7_740L),
    ),
    busiestWeekStartDay = SHOT_MONDAY - 7,
    busiestWeekSeconds = 19_800L,
    topAuthors = listOf(RankedTime("N. K. Jemisin", 34_800L)),
    topSubjects = listOf(RankedTime("Fantasy", 43_500L)),
)

/** The page with everything loaded, the recap on [range]. */
internal fun shotLoaded(range: StatsRange = StatsRange.Month) = StatsUIState(
    range = range,
    deviceToday = SHOT_LAST_DAY,
    overall = shotOverall(),
    rangeSummaries = mapOf(StatsRange.Month to shotMonth()),
    openBooks = shotOpenBooks(),
)

/** The page on its first load. */
internal fun shotLoading() = StatsUIState(deviceToday = SHOT_LAST_DAY)

/** The page with the Year range still loading. */
internal fun shotRangeLoading() = shotLoaded().copy(range = StatsRange.Year)

/** The page with the Year range failed. */
internal fun shotRangeFailed() =
    shotLoaded().copy(range = StatsRange.Year, rangeFailures = mapOf(StatsRange.Year to StatsLoadFailure.Unreachable))

/** The page error. */
internal fun shotPageFailed() = StatsUIState(deviceToday = SHOT_LAST_DAY, overallFailure = StatsLoadFailure.Unreachable)

/** A reader who has never read, listened or finished a book. */
internal fun shotNewReader() = StatsUIState(
    deviceToday = SHOT_LAST_DAY,
    overall = shotOverall(ReadingActivity(SHOT_LAST_DAY, 0L, emptyMap()))
        .copy(readingSeconds = 0L, listeningSeconds = 0L, booksFinished = 0),
)
