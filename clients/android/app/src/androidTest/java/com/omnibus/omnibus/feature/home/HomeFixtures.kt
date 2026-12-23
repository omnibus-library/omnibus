package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.stats.PagesDetail
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsRecords
import com.omnibus.omnibus.data.stats.StatsSummary

/** A book with a fixed [uuid] and [title], so a test can name it. */
internal fun book(uuid: String, title: String) = Book(
    id = 1,
    uniqueIdentifier = uuid,
    filename = "$title.epub",
    title = title,
    creators = listOf(Creator(name = "Author", role = null, fileAs = null, id = null)),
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

/** The saved position that puts [book] in Current Read. */
internal fun resumePoint(book: Book) = ResumePoint(
    record = ProgressRecord(book.uuid, ProgressFormat.Reading, null, null, 10.0, 0, null, null, null, null),
    book = book,
    audioPart = null,
    audioPartCount = null,
    playbackRate = null,
)

/** A loaded Stats widget's data: 34 of 45 minutes today, a 12-day streak, and a week of reading. */
internal fun sampleStats(): WidgetData.Stats {
    val today = 20_527L
    val week = (0L..6L).associate { today - 6 + it to (20L + it * 5) * 60 }
    val activity = ReadingActivity(lastDay = today, busiestDaySeconds = 50 * 60L, secondsByDay = week)
    val summary = StatsSummary(
        asOfDay = today,
        activity = activity,
        readingSeconds = 151_200L,
        listeningSeconds = 0L,
        booksFinished = 4,
        pagesRead = 880L,
        pagesDetail = PagesDetail(2, 0, 0),
        averageStars = null,
        previous = null,
        currentRunDays = 12,
        longestRunDays = 12,
        booksThisYear = 31,
        secondsByHour = List(24) { 0L },
        secondsByWeekday = List(7) { 0L },
        unzonedSeconds = 0L,
        genreShares = emptyList(),
        genreTaggedBooks = 0,
        booksActive = 1,
        records = StatsRecords(null, null, null, null, null),
        busiestWeekStartDay = null,
        busiestWeekSeconds = 0L,
        topAuthors = emptyList(),
        topSubjects = emptyList(),
        booksPerMonth = emptyList(),
        finishedBooks = emptyList(),
        minutesToday = 34,
        minutesGoal = 45,
    )
    return WidgetData.Stats(summary, activity, month = summary)
}
