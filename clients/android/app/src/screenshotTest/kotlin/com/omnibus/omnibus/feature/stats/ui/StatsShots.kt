package com.omnibus.omnibus.feature.stats.ui

import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.PagesDetail
import com.omnibus.omnibus.data.stats.PeriodTotals
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsRange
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
)

/**
 * A month to date with every badge tone: up, down, flat and new. Its reader reads early, peaking at 7am, and not on
 * Thursdays. Its books span six genres, so the donut folds two into Other, and two of them have no genre.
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
)

/** The page with everything loaded, the recap on [range]. */
internal fun shotLoaded(range: StatsRange = StatsRange.Month) = StatsUIState(
    range = range,
    deviceToday = SHOT_LAST_DAY,
    overall = shotOverall(),
    rangeSummaries = mapOf(StatsRange.Month to shotMonth()),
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
