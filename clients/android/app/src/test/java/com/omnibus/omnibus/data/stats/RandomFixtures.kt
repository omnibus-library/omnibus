package com.omnibus.omnibus.data.stats

import com.omnibus.omnibus.testing.TEST_RANDOM
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomDouble
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString

/** An activity ending on a random day between 2000 and 2060, with up to 20 active days inside the chart. */
fun randomReadingActivity(): ReadingActivity {
    val lastDay = randomLong(10_957L..32_872L)
    val secondsByDay = List(randomInt(0..20)) { lastDay - randomInt(0 until ACTIVITY_DAYS) to randomLong(1L..86_400L) }
        .toMap()
    val busiestInChart = secondsByDay.values.maxOrNull() ?: 0L
    return ReadingActivity(
        lastDay = lastDay,
        busiestDaySeconds = busiestInChart + randomLong(0L..3_600L),
        secondsByDay = secondsByDay,
    )
}

fun randomStatsRange(): StatsRange = StatsRange.entries.random(TEST_RANDOM)

fun randomPagesDetail(): PagesDetail = PagesDetail(
    measuredBooks = randomInt(0..50),
    unmeasuredBooks = randomInt(0..50),
    audioBooks = randomInt(0..50),
)

fun randomPeriodTotals(): PeriodTotals = PeriodTotals(
    booksFinished = randomInt(0..100),
    averageStars = if (randomBoolean()) randomDouble(0.5, 5.0) else null,
    listeningSeconds = randomLong(0L..1_000_000L),
    pagesRead = randomLong(0L..100_000L),
)

fun randomGenreShare(): GenreShare = GenreShare(name = randomString(), books = randomInt(1..50))

/** A summary whose stats are random, and whose reader may or may not have read, listened or finished anything. */
fun randomStatsSummary(): StatsSummary {
    val activity = randomReadingActivity()
    return StatsSummary(
        asOfDay = activity.lastDay,
        activity = activity,
        readingSeconds = randomLong(0L..1_000_000L),
        listeningSeconds = randomLong(0L..1_000_000L),
        booksFinished = randomInt(0..100),
        pagesRead = if (randomBoolean()) randomLong(0L..100_000L) else null,
        pagesDetail = randomPagesDetail(),
        averageStars = if (randomBoolean()) randomDouble(0.5, 5.0) else null,
        previous = if (randomBoolean()) randomPeriodTotals() else null,
        currentRunDays = randomInt(0..400),
        longestRunDays = randomInt(0..400),
        booksThisYear = if (randomBoolean()) randomInt(0..100) else null,
        secondsByHour = randomSlots(HOURS_PER_DAY),
        secondsByWeekday = randomSlots(WEEKDAYS),
        unzonedSeconds = if (randomBoolean()) 0L else randomLong(1L..100_000L),
        genreShares = List(randomInt(0..8)) { randomGenreShare() },
        genreTaggedBooks = randomInt(0..50),
        booksActive = randomInt(0..60),
        records = randomStatsRecords(),
        busiestWeekStartDay = if (randomBoolean()) activity.lastDay - randomInt(0..400) else null,
        busiestWeekSeconds = randomLong(0L..200_000L),
        topAuthors = List(randomInt(0..8)) { randomRankedTime() },
        topSubjects = List(randomInt(0..8)) { randomRankedTime() },
        booksPerMonth = randomBooksPerMonth(),
        finishedBooks = List(randomInt(0..10)) { randomFinishedBook() },
        sessions = randomLong(0L..500L),
        minutesToday = if (randomBoolean()) randomLong(0L..600L) else null,
        minutesGoal = if (randomBoolean()) randomLong(1L..600L) else null,
    )
}

/** A finished book that may or may not have an author, a cover or a rating, which is in half stars from 0.5 to 5. */
fun randomFinishedBook(): FinishedBook = FinishedBook(
    bookUuid = randomString(),
    title = randomString(),
    author = if (randomBoolean()) randomString() else null,
    hasCover = randomBoolean(),
    rating = if (randomBoolean()) randomInt(1..10) / 2.0 else null,
)

fun randomMonthBooks(): MonthBooks =
    MonthBooks(year = randomInt(2000..2060), month = randomInt(1..12), books = randomInt(0..20))

/** The 12 months ending with a random one between 2000 and 2060, each with up to 20 books. */
fun randomBooksPerMonth(): List<MonthBooks> {
    val last = randomInt(2000 * 12..2060 * 12 + 11)
    return (last - 11..last).map { index -> MonthBooks(year = index / 12, month = index % 12 + 1, books = randomInt(0..20)) }
}

/** A book record whose figure may be anything from 0 to a long book's pages or a long sitting's seconds. */
fun randomBookRecord(): BookRecord =
    BookRecord(bookId = randomString(), title = randomString(), value = randomLong(0L..20_000L))

/** A day between 2000 and 2060 with up to a day's time, which may be under the minute a record needs. */
fun randomDayRecord(): DayRecord = DayRecord(day = randomLong(10_957L..32_872L), seconds = randomLong(0L..86_400L))

fun randomRankedTime(): RankedTime = RankedTime(name = randomString(), seconds = randomLong(0L..200_000L))

/** Records where any, all or none may be missing. */
fun randomStatsRecords(): StatsRecords = StatsRecords(
    longestBook = if (randomBoolean()) randomBookRecord() else null,
    shortestBook = if (randomBoolean()) randomBookRecord() else null,
    fastestRead = if (randomBoolean()) randomBookRecord() else null,
    longestSitting = if (randomBoolean()) randomBookRecord() else null,
    biggestDay = if (randomBoolean()) randomDayRecord() else null,
)

/** [count] totals of up to a day's seconds each, where any, all or none may be zero. */
private fun randomSlots(count: Int): List<Long> {
    val emptyShare = randomDouble()
    return List(count) { if (randomDouble() < emptyShare) 0L else randomLong(1L..86_400L) }
}
