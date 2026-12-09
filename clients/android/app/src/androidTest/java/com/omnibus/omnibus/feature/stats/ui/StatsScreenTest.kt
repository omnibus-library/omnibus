package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.width
import com.omnibus.omnibus.feature.stats.Standout
import com.omnibus.omnibus.feature.stats.RecapState
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.BookResult
import com.omnibus.omnibus.data.library.BooksPageQuery
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.data.library.LibraryPageResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.data.library.SeriesBooksResult
import com.omnibus.omnibus.data.library.ShelfPreviewsResult
import com.omnibus.omnibus.data.stats.FinishedBook
import com.omnibus.omnibus.data.stats.GenreShare
import com.omnibus.omnibus.data.stats.MonthBooks
import com.omnibus.omnibus.data.stats.PagesDetail
import com.omnibus.omnibus.data.stats.PeriodTotals
import com.omnibus.omnibus.data.stats.RankedTime
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsRecords
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.RangeTotal
import com.omnibus.omnibus.feature.stats.StatsLoadFailure
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.feature.stats.StatsViewModel
import com.omnibus.omnibus.feature.stats.rangeTotals
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val EMPTY_LINE = "No reading or listening in the last 26 weeks."
private const val FOOTER = "Stats are accurate to the last ~60 seconds."
private const val LAST_DAY = 20_527L // 15 March 2026

private fun summary(
    secondsByDay: Map<Long, Long> = mapOf(LAST_DAY to 600L),
    readingSeconds: Long = 600L,
    listeningSeconds: Long = 0L,
    currentRunDays: Int = 1,
    longestRunDays: Int = 4,
    booksThisYear: Int? = 18,
    secondsByHour: List<Long> = List(24) { if (it == 7) 600L else 0L },
    secondsByWeekday: List<Long> = listOf(600L, 0L, 0L, 0L, 0L, 0L, 0L),
    unzonedSeconds: Long = 0L,
    genreShares: List<GenreShare> = listOf(GenreShare("Fantasy", 1)),
    genreTaggedBooks: Int = 1,
    booksActive: Int = 1,
    records: StatsRecords = StatsRecords(null, null, null, null, null),
    busiestWeekStartDay: Long? = null,
    busiestWeekSeconds: Long = 0L,
    topAuthors: List<RankedTime> = emptyList(),
    topSubjects: List<RankedTime> = emptyList(),
    booksPerMonth: List<MonthBooks> = emptyList(),
    finishedBooks: List<FinishedBook> = emptyList(),
) = StatsSummary(
    asOfDay = LAST_DAY,
    activity = ReadingActivity(lastDay = LAST_DAY, busiestDaySeconds = 600L, secondsByDay = secondsByDay),
    readingSeconds = readingSeconds,
    listeningSeconds = listeningSeconds,
    booksFinished = 4,
    pagesRead = 880L,
    pagesDetail = PagesDetail(2, 0, 0),
    averageStars = null,
    previous = PeriodTotals(booksFinished = 4, averageStars = null, listeningSeconds = 0L, pagesRead = 1_000L),
    currentRunDays = currentRunDays,
    longestRunDays = longestRunDays,
    booksThisYear = booksThisYear,
    secondsByHour = secondsByHour,
    secondsByWeekday = secondsByWeekday,
    unzonedSeconds = unzonedSeconds,
    genreShares = genreShares,
    genreTaggedBooks = genreTaggedBooks,
    booksActive = booksActive,
    records = records,
    busiestWeekStartDay = busiestWeekStartDay,
    busiestWeekSeconds = busiestWeekSeconds,
    topAuthors = topAuthors,
    topSubjects = topSubjects,
    booksPerMonth = booksPerMonth,
    finishedBooks = finishedBooks,
)

/** [count] active days, ending today and one apart, so all of them fall in a spark of at least four weeks. */
private fun everyOtherDay(count: Int): Map<Long, Long> = (0 until count).associate { LAST_DAY - it * 2 to 600L }

private fun loaded(overall: StatsSummary = summary(), month: StatsSummary = summary()) = StatsUIState(
    deviceToday = LAST_DAY,
    overall = overall,
    rangeSummaries = mapOf(StatsRange.Month to month),
)

/** A book [title] by [author], whose uuid is its title. */
private fun openBook(title: String, author: String = "Suzanne Collins", percent: Double? = 31.0) = ResumePoint(
    record = ProgressRecord(title, ProgressFormat.Reading, null, null, percent, 0L, null, null, null, null),
    book = Book(
        id = 1L,
        uniqueIdentifier = title,
        filename = "$title.epub",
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
    ),
    audioPart = null,
    audioPartCount = null,
    playbackRate = null,
)

/** [count] open books, the first of them Catching Fire. */
private fun openBooks(count: Int) = List(count) { if (it == 0) openBook("Catching Fire") else openBook("Book $it") }

/** 10 January 2026, under 15% of the year in. */
private const val EARLY_JANUARY = LAST_DAY - 64

/** Three books in 2026 by 15 March, 74 days in: a pace of 15. */
private val THREE_THIS_YEAR = listOf(MonthBooks(2025, 12, 4), MonthBooks(2026, 1, 2), MonthBooks(2026, 2, 1))

private const val PACE_LABEL = "At this pace you finish the year on"

/** A finished book [title] by [author], whose uuid is its title. */
private fun finishedBook(title: String, author: String? = "Suzanne Collins", rating: Double? = 4.0) =
    FinishedBook(bookUuid = title, title = title, author = author, hasCover = false, rating = rating)

/** [count] finished books, most recently finished first, the first of them The Hunger Games. */
private fun finishedBooks(count: Int) =
    List(count) { if (it == 0) finishedBook("The Hunger Games") else finishedBook("Finished $it") }

private const val HUNGER_GAMES_ROW = "The Hunger Games, Suzanne Collins, rated 4 out of 5"

private const val BOOKS_BY_MONTH_LABEL = "BOOKS FINISHED · TRAILING 12 MONTHS"

/** [books] finished in November 2025, inside the 12 months to [LAST_DAY], and none in any other month. */
private fun novemberOnly(books: Int) = listOf(MonthBooks(2025, 11, books))

private val newReader = summary(secondsByDay = emptyMap(), readingSeconds = 0L).copy(booksFinished = 0)

/** Answers every call for a range with its result at once, and counts the calls. */
private class AnsweringStatsRepository(private val result: (StatsRange) -> StatsResult) : StatsRepository {
    val calls = AtomicInteger()

    override suspend fun load(range: StatsRange): StatsResult {
        calls.incrementAndGet()
        return result(range)
    }

    override fun today(): Long = LAST_DAY
}

/** Every node under this one, at any depth. */
private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

/** A library whose only live read is the recent progress, which answers [result] at once and counts the calls. */
private class AnsweringLibraryRepository(
    private val result: RecentProgressResult = RecentProgressResult.Success(emptyList()),
) : LibraryRepository {
    val recentCalls = AtomicInteger()

    override fun getRecentProgressFlow(limit: Int): Flow<RecentProgressResult> = flow {
        recentCalls.incrementAndGet()
        emit(result)
    }

    override fun getBooksPageFlow(query: BooksPageQuery, cursor: String?): Flow<LibraryPageResult> =
        flowOf(LibraryPageResult.NoServer)

    override fun getShelfPreviewsFlow(): Flow<ShelfPreviewsResult> = flowOf(ShelfPreviewsResult.NoServer)

    override fun getBookFlow(uuid: String): Flow<BookResult> = flowOf(BookResult.NoServer)

    override fun getSeriesBooksFlow(seriesId: Long): Flow<SeriesBooksResult> = flowOf(SeriesBooksResult.NoServer)
}

private class TestLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this)
}

/** The copy, callbacks and loading of the Stats page. How it looks is covered by StatsScreenshotTest. */
class StatsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setContent(
        uiState: StatsUIState,
        onRefresh: () -> Unit = {},
        onRetry: () -> Unit = {},
        onSelectRange: (StatsRange) -> Unit = {},
        onRetryRange: () -> Unit = {},
        onOpenBook: (String) -> Unit = {},
    ) {
        rule.setContent {
            OmnibusTheme {
                StatsContent(
                    uiState = uiState,
                    onRefresh = onRefresh,
                    onRetry = onRetry,
                    onSelectRange = onSelectRange,
                    onRetryRange = onRetryRange,
                    onOpenBook = onOpenBook,
                )
            }
        }
    }

    /** The title is merged into one heading with the masthead's wordmark. */
    private fun assertTitled() = rule.onNode(isHeading() and hasText("Stats")).assertIsDisplayed()

    private fun assertError(heading: String, message: String) {
        assertTitled()
        rule.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(message).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Try again").performScrollTo().assertIsDisplayed()
    }

    private fun tab(label: String) = rule.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun drawsTheRecapsTabsAndLabelsWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        assertTitled()
        tab("MONTH").assertIsDisplayed()
        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Finished").performScrollTo().assertIsDisplayed()
        rule.onNode(isHeading() and hasText("READING ACTIVITY")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsNoSpinnerWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onAllNodesWithText("Loading").assertCountEquals(0)
    }

    @Test
    fun showsNothingUnderConstruction() {
        val repository = AnsweringStatsRepository { StatsResult.Success(summary()) }
        val viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), SavedStateHandle())
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        rule.waitUntil { repository.calls.get() == 2 }
        rule.onNodeWithTag(StatsScreenTestTags.GENERAL_STATS).assertExists()

        rule.onAllNodesWithText("UNDER CONSTRUCTION", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun saysTheServerCannotBeReached() {
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable))

        assertError("Can't reach your server", "Check your connection, then try again.")
    }

    @Test
    fun saysTheStatsAreNotLoading() {
        setContent(StatsUIState(overallFailure = StatsLoadFailure.WentWrong))

        assertError("Stats aren't loading", "Your server couldn't load your stats. Try again in a moment.")
    }

    @Test
    fun saysTheSessionExpired() {
        setContent(StatsUIState(overallFailure = StatsLoadFailure.SessionExpired))

        assertError("Stats aren't loading", "Your session expired. Sign in again.")
    }

    @Test
    fun showsNoRecapWithThePageError() {
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable))

        rule.onAllNodesWithText("MONTH").assertCountEquals(0)
    }

    @Test
    fun tryAgainRetries() {
        var retries = 0
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable), onRetry = { retries++ })

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun welcomesANewReader() {
        setContent(loaded(overall = newReader))

        rule.onNodeWithText("No reading activity yet").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Open a book or start an audiobook and your stats will begin to fill in.").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun showsNoSectionsToANewReader() {
        setContent(loaded(overall = newReader))

        rule.onAllNodesWithText("MONTH").assertCountEquals(0)
        rule.onAllNodesWithText("READING ACTIVITY").assertCountEquals(0)
    }

    @Test
    fun endsWithTheFooter() {
        setContent(loaded())

        rule.onNodeWithText(FOOTER).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun putsTheSectionsInOrder() {
        setContent(loaded())

        val recap = rule.boundsOf(RangeRecapTestTags.RECAP)
        val general = rule.boundsOf(StatsScreenTestTags.GENERAL_STATS)
        val footer = rule.boundsOf(StatsScreenTestTags.FOOTER)
        assertTrue("the recap should end above general stats", recap.bottom <= general.top)
        assertTrue("the footer should start below general stats", general.bottom <= footer.top)
    }

    @Test
    fun spansTheRecapAcrossTheWindowWithItsCardsOnTheGutter() {
        setContent(loaded())

        val window = rule.onRoot().fetchSemanticsNode().let { root ->
            with(root.layoutInfo.density) { root.size.width.toDp() }
        }
        val recap = rule.boundsOf(RangeRecapTestTags.RECAP)
        val general = rule.boundsOf(StatsScreenTestTags.GENERAL_STATS)
        val tiles = RangeTotal.entries.map { rule.boundsOf(RangeTotalsTestTags.TILE + it.name) }
        assertEquals("the recap should start at the window's edge", 0f, recap.left.value, 0.5f)
        assertEquals("the recap should end at the window's edge", window.value, recap.right.value, 0.5f)
        // The grid rounds its cells down to whole pixels, so a full row can end up to a pixel per column short.
        assertEquals("the recap's tiles should start in line with general stats", general.left.value, tiles.minOf { it.left.value }, 1f)
        assertEquals("the recap's tiles should end in line with general stats", general.right.value, tiles.maxOf { it.right.value }, 1f)
    }

    @Test
    fun packsTheRecapsTilesAndCardsIntoBalancedRowsAt600dp() {
        rule.setContent {
            OmnibusTheme {
                // As wide as a small tablet, whatever the device; the recap's gutters leave a 560dp grid.
                Box(Modifier.requiredWidth(600.dp)) {
                    RangeRecap(StatsRange.Month, "Label", RecapState.Loading, onSelectRange = {}, onRetryRange = {})
                }
            }
        }
        fun top(tag: String) = rule.boundsOf(tag).top.value
        fun total(it: RangeTotal) = top(RangeTotalsTestTags.TILE + it.name)
        fun standout(it: Standout) = top(StandoutsTestTags.TILE + it.name)
        val rows = listOf(
            listOf(total(RangeTotal.Finished), total(RangeTotal.PagesRead), total(RangeTotal.Listening)),
            listOf(total(RangeTotal.HowYouRated), top(ReadingClockTestTags.CARD)),
            listOf(top(TimeSplitTestTags.CARD), standout(Standout.LongestBook)),
            listOf(standout(Standout.ShortestBook), standout(Standout.FastestRead), standout(Standout.LongestSitting)),
            listOf(standout(Standout.BiggestDay), standout(Standout.BusiestWeek)),
            listOf(standout(Standout.TopAuthor), standout(Standout.TopSubject)),
        )
        rows.forEach { row -> row.forEach { assertEquals("$rows: each row should share a top", row[0], it, 1f) } }
        rows.zipWithNext().forEach { (a, b) -> assertTrue("$rows: each row should be below the last", b[0] > a[0]) }
    }

    @Test
    fun showsNothingBelowTheFooter() {
        setContent(loaded())

        val footer = rule.boundsOf(StatsScreenTestTags.FOOTER)
        val page = rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER, useUnmergedTree = true).fetchSemanticsNode()
        val lowest = with(page.layoutInfo.density) { page.descendants().maxOf { (it.positionInRoot.y + it.size.height).toDp() } }
        assertEquals("nothing on the page should end below the footer", footer.bottom.value, lowest.value, 1f)
    }

    @Test
    fun showsNoFooterWithThePageError() {
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable))

        rule.onAllNodesWithText(FOOTER).assertCountEquals(0)
    }

    @Test
    fun showsNoFooterToANewReader() {
        setContent(loaded(overall = newReader))

        rule.onAllNodesWithText(FOOTER).assertCountEquals(0)
    }

    private fun spark() = rule.onNodeWithTag(StatsHeaderTestTags.SPARK, useUnmergedTree = true)

    @Test
    fun saysTheReaderIsOnARun() {
        setContent(loaded(overall = summary(currentRunDays = 3)))

        rule.onNodeWithText("YOU ARE ON A RUN").assertIsDisplayed()
    }

    @Test
    fun showsTheRunInDays() {
        setContent(loaded(overall = summary(currentRunDays = 3)))

        rule.onNodeWithText("3 days.").assertIsDisplayed()
    }

    @Test
    fun showsARunOfOneDay() {
        setContent(loaded(overall = summary(currentRunDays = 1)))

        rule.onNodeWithText("1 day.").assertIsDisplayed()
    }

    @Test
    fun saysThereIsNoRun() {
        setContent(loaded(overall = summary(currentRunDays = 0)))

        rule.onNodeWithText("NO RUN RIGHT NOW").assertIsDisplayed()
    }

    @Test
    fun showsNoRunAsZeroDays() {
        setContent(loaded(overall = summary(currentRunDays = 0)))

        rule.onNodeWithText("0 days.").assertIsDisplayed()
    }

    @Test
    fun namesALongerRunOnRecord() {
        setContent(loaded(overall = summary(currentRunDays = 1, longestRunDays = 5)))

        rule.onNodeWithText("Your longest ever is 5 days.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysTheCurrentRunIsTheLongest() {
        setContent(loaded(overall = summary(currentRunDays = 6, longestRunDays = 6)))

        rule.onNodeWithText("That is the longest run you have recorded.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsNoLongestRunLineWithNoRunOnRecord() {
        setContent(loaded(overall = summary(currentRunDays = 0, longestRunDays = 0)))

        rule.onAllNodesWithText("longest", substring = true).assertCountEquals(0)
    }

    @Test
    fun namesTheYearOfTheYearCount() {
        setContent(loaded(overall = summary(booksThisYear = 18)))

        rule.onNodeWithText("2026 SO FAR").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun countsTheBooksFinishedThisYear() {
        setContent(loaded(overall = summary(booksThisYear = 18)))

        rule.onNodeWithText("18 books").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hidesTheYearCountWhenTheServerDoesNotSendIt() {
        setContent(loaded(overall = summary(booksThisYear = null)))

        rule.onAllNodesWithTag(StatsHeaderTestTags.YEAR_COUNT).assertCountEquals(0)
    }

    @Test
    fun readsTheSparkOfSeveralWeeksAsOneItem() {
        setContent(loaded(overall = summary(secondsByDay = everyOtherDay(12))))

        // Any window has room for several weeks; how many depends on its width.
        val description = spark().performScrollTo().fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
        assertTrue(description, Regex("""Daily reading, last \d+ weeks\. 12 active days\.""").matches(description))
    }

    @Test
    fun readsASparkOfOneWeekAndOneActiveDay() {
        // 100dp has room for one week of bars and no more, and is narrower than any window.
        rule.setContent {
            OmnibusTheme {
                StatsHeader(summary(secondsByDay = mapOf(LAST_DAY to 600L)), LAST_DAY, Modifier.width(100.dp))
            }
        }

        spark().assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Daily reading, last 1 week. 1 active day."),
            ),
        )
    }

    @Test
    fun keepsTheHeaderWhenTheRangeChanges() {
        var uiState by mutableStateOf(
            loaded(overall = summary(currentRunDays = 3)).copy(
                rangeSummaries = mapOf(
                    StatsRange.Month to summary(currentRunDays = 9),
                    StatsRange.Year to summary(currentRunDays = 9),
                ),
            ),
        )
        rule.setContent {
            OmnibusTheme {
                StatsContent(
                    uiState = uiState,
                    onRefresh = {},
                    onRetry = {},
                    onSelectRange = {},
                    onRetryRange = {},
                    onOpenBook = {},
                )
            }
        }
        rule.onNodeWithText("3 days.").assertIsDisplayed()

        rule.runOnIdle { uiState = uiState.copy(range = StatsRange.Year) }
        tab("YEAR").assertIsSelected()

        rule.onNodeWithText("3 days.").assertIsDisplayed()
    }

    @Test
    fun marksTheChosenTab() {
        setContent(loaded())

        tab("MONTH").assertIsSelected()
    }

    @Test
    fun namesTheRangeInItsLabel() {
        setContent(loaded())

        rule.onNodeWithText("March 2026 · month to date").assertIsDisplayed()
    }

    @Test
    fun tappingATabPicksItsRange() {
        val picked = mutableListOf<StatsRange>()
        setContent(loaded(), onSelectRange = { picked += it })

        tab("YEAR").performClick()

        rule.runOnIdle { assertEquals(listOf(StatsRange.Year), picked) }
    }

    @Test
    fun swipingTheRecapPicksNoRange() {
        val picked = mutableListOf<StatsRange>()
        setContent(loaded(), onSelectRange = { picked += it })

        rule.onNodeWithTag(RangeRecapTestTags.RECAP).performTouchInput { swipeLeft() }
        rule.onNodeWithTag(RangeRecapTestTags.RECAP).performTouchInput { swipeRight() }

        rule.runOnIdle { assertEquals(emptyList<StatsRange>(), picked) }
    }

    @Test
    fun showsAFailedRangesErrorInTheRecap() {
        setContent(loaded().copy(range = StatsRange.Year, rangeFailures = mapOf(StatsRange.Year to StatsLoadFailure.Unreachable)))

        assertError("Can't reach your server", "Check your connection, then try again.")
        tab("YEAR").assertIsSelected()
        rule.onNode(isHeading() and hasText("READING ACTIVITY")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun tryAgainInTheRecapReloadsTheRange() {
        var retries = 0
        var pageRetries = 0
        setContent(
            loaded().copy(range = StatsRange.Year, rangeFailures = mapOf(StatsRange.Year to StatsLoadFailure.Unreachable)),
            onRetry = { pageRetries++ },
            onRetryRange = { retries++ },
        )

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(1 to 0, retries to pageRetries) }
    }

    @Test
    fun keepsTheTabsUsableWithARangeError() {
        val picked = mutableListOf<StatsRange>()
        setContent(
            loaded().copy(range = StatsRange.Year, rangeFailures = mapOf(StatsRange.Year to StatsLoadFailure.Unreachable)),
            onSelectRange = { picked += it },
        )

        tab("MONTH").performClick()

        rule.runOnIdle { assertEquals(listOf(StatsRange.Month), picked) }
    }

    @Test
    fun readsEachTotalsTileAsOneItem() {
        setContent(loaded())

        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Finished").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Finished, 4 books, flat")))
        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "PagesRead").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Pages read, 880 pages, −12%")))
    }

    @Test
    fun putsTheTotalsTilesInOrder() {
        setContent(loaded())

        val tops = listOf("Finished", "PagesRead", "Listening", "HowYouRated").map { name ->
            rule.boundsOf(RangeTotalsTestTags.TILE + name).let { it.top.value * 10_000 + it.left.value }
        }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun hasNoTileLabelAsAnItemOfItsOwn() {
        setContent(loaded())
        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Listening").assertExists()

        rule.onAllNodesWithText("LISTENING").assertCountEquals(0)
    }

    @Test
    fun readsTheListeningTileWithItsBadge() {
        val month = summary().let { it.copy(listeningSeconds = 36_000L, previous = it.previous?.copy(listeningSeconds = 0L)) }
        setContent(loaded(month = month))

        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Listening").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Listening, 10 hours, new")))
    }

    @Test
    fun keepsTheTotalsTilesHeightWhenSwitchingToLifetime() {
        val compared = summary().copy(averageStars = 4.0)
        var range by mutableStateOf(StatsRange.Month)
        rule.setContent {
            OmnibusTheme {
                ProvideStatsSurface(recapCardSurface()) { StatsGrid { RangeTotalsTiles(tiles = rangeTotals(compared, range)) } }
            }
        }
        val month = rule.boundsOf(RangeTotalsTestTags.TILE + "Finished").let { it.bottom - it.top }

        range = StatsRange.Lifetime
        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Finished")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Finished, 4 books")))

        val lifetime = rule.boundsOf(RangeTotalsTestTags.TILE + "Finished").let { it.bottom - it.top }
        assertEquals(month.value, lifetime.value, 0.5f)
    }

    @Test
    fun theTotalsTilesDoNothingWhenTapped() {
        setContent(loaded())

        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Finished")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    @Test
    fun labelsTheActivityCardInCapitals() {
        setContent(loaded())

        rule.onNode(isHeading() and hasText("READING ACTIVITY")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysNothingAboutAnEmptyChartWhenADayIsActive() {
        setContent(loaded())

        rule.onAllNodesWithText(EMPTY_LINE).assertCountEquals(0)
    }

    @Test
    fun saysSoWhenNoDayIsActive() {
        setContent(loaded(overall = summary(secondsByDay = emptyMap())))

        rule.onNodeWithText(EMPTY_LINE).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pullingTheStatsDownRefreshes() {
        var refreshes = 0
        setContent(loaded(), onRefresh = { refreshes++ })

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun pullingAnErrorDownRefreshes() {
        var refreshes = 0
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable), onRefresh = { refreshes++ })

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun loadsEachTimeItResumes() {
        val repository = AnsweringStatsRepository { StatsResult.Success(summary()) }
        val viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), SavedStateHandle())
        val owner = TestLifecycleOwner()
        fun moveTo(state: Lifecycle.State) {
            rule.runOnUiThread { owner.lifecycle.currentState = state }
            rule.waitForIdle()
        }
        moveTo(Lifecycle.State.RESUMED)
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) }
            }
        }
        rule.waitForIdle()
        // The overall stats and the month.
        assertEquals(2, repository.calls.get())

        moveTo(Lifecycle.State.STARTED)
        moveTo(Lifecycle.State.RESUMED)

        assertEquals(4, repository.calls.get())
    }

    @Test
    fun theScreensTryAgainLoadsAgain() {
        val repository = AnsweringStatsRepository { StatsResult.Failure(StatsError.Unreachable) }
        val viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), SavedStateHandle())
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        rule.waitUntil { repository.calls.get() == 2 }

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.waitUntil { repository.calls.get() == 4 }
    }

    @Test
    fun theRecapsTryAgainLoadsTheRangeAgain() {
        val repository = AnsweringStatsRepository { range ->
            if (range == StatsRange.Lifetime) StatsResult.Success(summary()) else StatsResult.Failure(StatsError.Unreachable)
        }
        val viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), SavedStateHandle())
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        rule.waitUntil { repository.calls.get() == 2 }

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.waitUntil { repository.calls.get() == 3 }
    }

    @Test
    fun pullingTheScreenDownLoadsAgain() {
        val repository = AnsweringStatsRepository { StatsResult.Success(summary()) }
        val viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), SavedStateHandle())
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        rule.waitUntil { repository.calls.get() == 2 }

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.waitUntil { repository.calls.get() == 4 }
    }

    @Test
    fun keepsTheChosenRangeWhenThePageIsRecreated() {
        val handle = SavedStateHandle()
        val repository = AnsweringStatsRepository { StatsResult.Success(summary()) }
        var viewModel by mutableStateOf(StatsViewModel(repository, AnsweringLibraryRepository(), handle))
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        tab("YEAR").performClick()

        rule.runOnIdle { viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), handle) }

        tab("YEAR").assertIsSelected()
    }

    private fun clockNode(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)

    @Test
    fun putsTheReadingClockAfterTheTotalsTiles() {
        setContent(loaded())

        val tiles = rule.boundsOf(RangeTotalsTestTags.TILE + "HowYouRated")
        val clock = rule.boundsOf(ReadingClockTestTags.CARD)
        assertTrue("The clock starts at ${clock.top}, above the tiles' end at ${tiles.bottom}", clock.top >= tiles.bottom)
    }

    @Test
    fun labelsTheReadingClock() {
        setContent(loaded())

        rule.onNode(isHeading() and hasText("YOUR READING CLOCK")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun labelsTheReadingClockWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onNode(isHeading() and hasText("YOUR READING CLOCK")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysWhenTheRangeHasNoLocalTime() {
        setContent(loaded(month = summary(secondsByHour = List(24) { 0L }, secondsByWeekday = List(7) { 0L })))

        rule.onNodeWithText("No activity with a recorded local time in this period yet.").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun showsNoDialWithoutLocalTime() {
        setContent(loaded(month = summary(secondsByHour = List(24) { 0L }, secondsByWeekday = List(7) { 0L })))

        rule.onAllNodesWithTag(ReadingClockTestTags.DIAL, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun notesTimeRecordedWithoutATimeZone() {
        setContent(loaded(month = summary(unzonedSeconds = 3_900L)))

        rule.onNodeWithText("1 h 5 m of activity was recorded without a timezone and isn't shown here.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun leavesOutTheNoteForLessThanAMinute() {
        setContent(loaded(month = summary(unzonedSeconds = 40L)))

        rule.onAllNodesWithText("recorded without a timezone", substring = true).assertCountEquals(0)
    }

    @Test
    fun readsTheDialAsOneItem() {
        setContent(loaded(month = summary(secondsByHour = List(24) { if (it == 7) 3_600L else 60L })))

        clockNode(ReadingClockTestTags.DIAL).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Reading clock. Peak hour 7am.")))
    }

    @Test
    fun readsNoPartOfTheDialOnItsOwn() {
        setContent(loaded())

        rule.onAllNodesWithText("PEAK HOUR").assertCountEquals(0)
    }

    @Test
    fun readsTheSentenceAsText() {
        setContent(loaded(month = summary(secondsByHour = List(24) { if (it == 7) 600L else 0L })))

        rule.onNodeWithText("You read early — 100% of your recorded time lands before noon.").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun readsEachWeekdayRowAsItsDayAndTime() {
        setContent(loaded(month = summary(secondsByWeekday = listOf(600L, 13_680L, 0L, 0L, 0L, 0L, 0L))))

        val rows = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").map { day ->
            clockNode(ReadingClockTestTags.WEEKDAY + day).performScrollTo().fetchSemanticsNode()
                .config[SemanticsProperties.ContentDescription].single()
        }
        assertEquals(listOf("Mon, 10 m", "Tue, 3 h 48 m", "Wed, —", "Thu, —", "Fri, —", "Sat, —", "Sun, —"), rows)
    }

    @Test
    fun putsTheTimeSplitAfterTheReadingClock() {
        setContent(loaded())

        val clock = rule.boundsOf(ReadingClockTestTags.CARD)
        val split = rule.boundsOf(TimeSplitTestTags.CARD)
        // Beside the clock in a wide window, below it in a narrow one.
        assertTrue(
            "The time split at $split is not after the clock at $clock",
            split.top >= clock.bottom || (split.top == clock.top && split.left >= clock.right),
        )
    }

    @Test
    fun putsTheStandoutsAfterTheTimeSplit() {
        setContent(loaded(month = summary(topAuthors = listOf(RankedTime("Le Guin", 7_200L)))))

        val split = rule.boundsOf(TimeSplitTestTags.CARD)
        val standout = rule.boundsOf(StandoutsTestTags.TILE + "TopAuthor")
        assertTrue("The standout at $standout is not below the time split at $split", standout.top >= split.bottom)
    }

    @Test
    fun showsNoStandoutsForARangeWithoutAny() {
        setContent(loaded(month = summary()))

        rule.onAllNodes(
            SemanticsMatcher("is a standout tile") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(StandoutsTestTags.TILE) == true
            },
        ).assertCountEquals(0)
    }

    @Test
    fun labelsTheTimeSplit() {
        setContent(loaded())

        rule.onNode(isHeading() and hasText("WHERE THE TIME WENT")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun labelsTheTimeSplitWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onNode(isHeading() and hasText("WHERE THE TIME WENT")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysWhenNoBookHasAGenre() {
        setContent(loaded(month = summary(genreShares = emptyList(), genreTaggedBooks = 0, booksActive = 3)))

        rule.onNodeWithText("No tagged reading in this period yet.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsNoDonutWhenNoBookHasAGenre() {
        setContent(loaded(month = summary(genreShares = emptyList(), genreTaggedBooks = 0, booksActive = 3)))

        rule.onAllNodesWithTag(TimeSplitTestTags.DONUT, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun showsTheSplitWhenNoBookHasAGenre() {
        setContent(
            loaded(
                month = summary(
                    genreShares = emptyList(),
                    genreTaggedBooks = 0,
                    booksActive = 3,
                    readingSeconds = 600L,
                    listeningSeconds = 1_200L,
                ),
            ),
        )

        rule.onNodeWithTag(TimeSplitTestTags.READ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun countsTheBooksWithoutAGenre() {
        setContent(loaded(month = summary(genreTaggedBooks = 6, booksActive = 8)))

        rule.onNodeWithText("+2 books without a genre").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun countsOneBookWithoutAGenre() {
        setContent(loaded(month = summary(genreTaggedBooks = 6, booksActive = 7)))

        rule.onNodeWithText("+1 book without a genre").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysNothingAboutUntaggedBooksWhenEveryBookHasAGenre() {
        setContent(loaded(month = summary(genreTaggedBooks = 6, booksActive = 6)))

        rule.onAllNodesWithText("without a genre", substring = true).assertCountEquals(0)
    }

    @Test
    fun readsTheShareOfReadingAndListening() {
        setContent(loaded(month = summary(readingSeconds = 2_160L, listeningSeconds = 33_840L)))

        rule.onNodeWithTag(TimeSplitTestTags.READ).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString("Read"), AnnotatedString("6%"))))
        rule.onNodeWithTag(TimeSplitTestTags.LISTENED).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString("Listened"), AnnotatedString("94%"))))
    }

    @Test
    fun hidesTheSplitWithNoTime() {
        setContent(loaded(month = summary(readingSeconds = 0L, listeningSeconds = 0L)))

        rule.onAllNodesWithTag(TimeSplitTestTags.READ).assertCountEquals(0)
        rule.onAllNodesWithTag(TimeSplitTestTags.LISTENED).assertCountEquals(0)
    }

    @Test
    fun readsTheDonutAndLegendAsOneItem() {
        setContent(
            loaded(
                month = summary(
                    genreShares = listOf(GenreShare("Horror", 3), GenreShare("Fantasy", 3)),
                    genreTaggedBooks = 6,
                    booksActive = 6,
                ),
            ),
        )

        rule.onNodeWithTag(TimeSplitTestTags.DONUT, useUnmergedTree = true).performScrollTo()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ContentDescription,
                    listOf("Genres of 6 tagged books. Fantasy 50%, Horror 50%."),
                ),
            )
    }

    @Test
    fun readsNoPartOfTheDonutOnItsOwn() {
        setContent(loaded(month = summary(genreShares = listOf(GenreShare("Horror", 3)), genreTaggedBooks = 3)))

        rule.onAllNodesWithText("Horror").assertCountEquals(0)
        rule.onAllNodesWithText("tagged").assertCountEquals(0)
    }

    private fun row(description: String) = rule.onNode(hasContentDescription(description))

    @Test
    fun labelsTheInProgressCard() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        rule.onNode(isHeading() and hasText("IN PROGRESS")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun labelsTheInProgressCardWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onNode(isHeading() and hasText("IN PROGRESS")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun putsInProgressAfterReadingActivity() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        val activity = rule.boundsOf(ActivityChartTestTags.CARD)
        val inProgress = rule.boundsOf(InProgressTestTags.CARD)
        // Beside reading activity in a wide window, below it in a narrow one.
        assertTrue(
            "In progress at $inProgress is not after reading activity at $activity",
            inProgress.top >= activity.bottom || (inProgress.top == activity.top && inProgress.left >= activity.right),
        )
    }

    @Test
    fun listsTheMostRecentlyOpenedFirst() {
        setContent(loaded().copy(openBooks = openBooks(3)))

        val tops = listOf("Catching Fire", "Book 1", "Book 2").map { rule.boundsOf(InProgressTestTags.ROW + it).top }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun keepsTheOpenBooksWhenTheRangeChanges() {
        var uiState by mutableStateOf(
            loaded().copy(
                openBooks = openBooks(2),
                rangeSummaries = mapOf(StatsRange.Month to summary(), StatsRange.Year to summary()),
            ),
        )
        rule.setContent {
            OmnibusTheme {
                StatsContent(
                    uiState = uiState,
                    onRefresh = {},
                    onRetry = {},
                    onSelectRange = {},
                    onRetryRange = {},
                    onOpenBook = {},
                )
            }
        }
        rule.runOnIdle { uiState = uiState.copy(range = StatsRange.Year) }
        tab("YEAR").assertIsSelected()

        assertEquals(
            listOf("Catching Fire, Suzanne Collins, 31%", "Book 1, Suzanne Collins, 31%"),
            openBookRows(),
        )
    }

    /** What a screen reader reads for each open book row, top to bottom. */
    private fun openBookRows(): List<String> = rule.onAllNodes(
        SemanticsMatcher("is an open book row") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(InProgressTestTags.ROW) == true
        },
    ).fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .map { it.config[SemanticsProperties.ContentDescription].joinToString() }

    @Test
    fun saysWhenNothingIsOpen() {
        setContent(loaded().copy(openBooks = emptyList()))

        rule.onNodeWithText("Nothing open right now.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysItShowsThreeOfMoreOpenBooks() {
        setContent(loaded().copy(openBooks = openBooks(4)))

        rule.onNodeWithText("Showing the 3 most recently opened.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun listsThreeOfMoreOpenBooks() {
        setContent(loaded().copy(openBooks = openBooks(4)))

        rule.onAllNodes(
            SemanticsMatcher("is an open book row") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(InProgressTestTags.ROW) == true
            },
        ).assertCountEquals(3)
    }

    @Test
    fun saysNothingMoreWithThreeOpenBooks() {
        setContent(loaded().copy(openBooks = openBooks(3)))

        rule.onAllNodesWithText("most recently opened", substring = true).assertCountEquals(0)
    }

    @Test
    fun showsThePace() {
        setContent(loaded(overall = summary(booksPerMonth = THREE_THIS_YEAR)).copy(openBooks = openBooks(1)))

        rule.onNodeWithText(PACE_LABEL).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("15 books").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun showsNoPaceEarlyInTheYear() {
        val overall = summary(booksPerMonth = THREE_THIS_YEAR).copy(asOfDay = EARLY_JANUARY)
        setContent(loaded(overall = overall).copy(openBooks = openBooks(1)))

        rule.onAllNodesWithText(PACE_LABEL).assertCountEquals(0)
    }

    @Test
    fun showsNoPaceWithNoBooksThisYear() {
        setContent(loaded(overall = summary(booksPerMonth = emptyList())).copy(openBooks = openBooks(1)))

        rule.onAllNodesWithText(PACE_LABEL).assertCountEquals(0)
    }

    @Test
    fun readsEachOpenBookAsOneItem() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Catching Fire").assertCountEquals(0)
    }

    @Test
    fun anOpenBookHasAnActionToOpenIt() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().assert(
            SemanticsMatcher("can be opened") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open book" },
        )
    }

    @Test
    fun tappingAnOpenBookOpensIt() {
        val opened = mutableListOf<String>()
        setContent(loaded().copy(openBooks = openBooks(2)), onOpenBook = { opened += it })

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(listOf("Catching Fire"), opened) }
    }

    @Test
    fun theOpenActionOpensTheBook() {
        val opened = mutableListOf<String>()
        setContent(loaded().copy(openBooks = openBooks(2)), onOpenBook = { opened += it })

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

        rule.runOnIdle { assertEquals(listOf("Catching Fire"), opened) }
    }

    @Test
    fun hidesInProgressWhenTheOpenBooksFail() {
        setContent(loaded().copy(openBooksFailed = true))

        rule.onAllNodesWithTag(InProgressTestTags.CARD).assertCountEquals(0)
    }

    @Test
    fun keepsTheOtherCardsWhenTheOpenBooksFail() {
        setContent(loaded().copy(openBooksFailed = true))

        rule.onNode(isHeading() and hasText("READING ACTIVITY")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theScreenLoadsTheOpenBooksAgainWhenPulledDown() {
        val library = AnsweringLibraryRepository(RecentProgressResult.Success(openBooks(1)))
        val viewModel = StatsViewModel(
            AnsweringStatsRepository { StatsResult.Success(summary()) },
            library,
            SavedStateHandle(),
        )
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        rule.waitUntil { library.recentCalls.get() == 1 }

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.waitUntil { library.recentCalls.get() == 2 }
    }

    private fun finishedRows() = rule.onAllNodes(
        SemanticsMatcher("is a finished book row") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(RecentlyFinishedTestTags.ROW) == true
        },
    )

    @Test
    fun labelsTheRecentlyFinishedCard() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        rule.onNode(isHeading() and hasText("RECENTLY FINISHED")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun labelsTheRecentlyFinishedCardWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onNode(isHeading() and hasText("RECENTLY FINISHED")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun drawsFourPlaceholderRowsWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onAllNodesWithTag(RecentlyFinishedTestTags.PLACEHOLDER_ROW).assertCountEquals(4)
    }

    @Test
    fun putsRecentlyFinishedAfterInProgress() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))).copy(openBooks = openBooks(1)))

        val inProgress = rule.boundsOf(InProgressTestTags.CARD)
        val finished = rule.boundsOf(RecentlyFinishedTestTags.CARD)
        // Beside In progress in a wide window, below it in a narrow one.
        assertTrue(
            "Recently finished at $finished is not after In progress at $inProgress",
            finished.top >= inProgress.bottom || (finished.top == inProgress.top && finished.left >= inProgress.right),
        )
    }

    @Test
    fun movesRecentlyFinishedUpWhenInProgressIsHidden() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))).copy(openBooksFailed = true))

        val activity = rule.boundsOf(ActivityChartTestTags.CARD)
        val finished = rule.boundsOf(RecentlyFinishedTestTags.CARD)
        val windowWidth = with(rule.density) { rule.onRoot().fetchSemanticsNode().size.width.toDp() }
        fun near(a: Dp, b: Dp) = abs(a.value - b.value) <= 1f
        // The grid's next slot: beside reading activity when a column of its width fits there, else below it.
        val nextSlotIsBeside = activity.right + GRID_GAP + (activity.right - activity.left) <= windowWidth
        val inNextSlot = if (nextSlotIsBeside) {
            near(finished.top, activity.top) && near(finished.left, activity.right + GRID_GAP)
        } else {
            near(finished.top, activity.bottom + GRID_GAP) && near(finished.left, activity.left)
        }
        assertTrue("Recently finished at $finished is not in the slot after reading activity at $activity", inNextSlot)
    }

    @Test
    fun listsFourOfALongerList() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(10))))

        finishedRows().assertCountEquals(4)
    }

    @Test
    fun listsTheMostRecentlyFinishedFirst() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(10))))

        val tops = listOf("The Hunger Games", "Finished 1", "Finished 2", "Finished 3")
            .map { rule.boundsOf(RecentlyFinishedTestTags.ROW + it).top }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun saysWhenNothingIsFinished() {
        setContent(loaded(overall = summary(finishedBooks = emptyList())))

        rule.onNodeWithText("Nothing finished yet.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun keepsTheLatestBooksWhenTheRangeHasNoneFinished() {
        val week = summary(finishedBooks = emptyList())
        setContent(
            loaded(overall = summary(finishedBooks = finishedBooks(1)))
                .copy(range = StatsRange.Week, rangeSummaries = mapOf(StatsRange.Week to week)),
        )

        row(HUNGER_GAMES_ROW).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun readsEachFinishedBookAsOneItem() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        row(HUNGER_GAMES_ROW).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("The Hunger Games").assertCountEquals(0)
    }

    @Test
    fun readsAHalfStarRating() {
        setContent(loaded(overall = summary(finishedBooks = listOf(finishedBook("Morning Star", "Pierce Brown", 4.5)))))

        row("Morning Star, Pierce Brown, rated 4.5 out of 5").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun readsABookNotRatedAsNotRated() {
        setContent(loaded(overall = summary(finishedBooks = listOf(finishedBook("Reaper", "Leigh Bardugo", null)))))

        row("Reaper, Leigh Bardugo, not rated").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun readsNoStarOnItsOwn() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        rule.onAllNodes(hasContentDescription("out of 5 stars", substring = true)).assertCountEquals(0)
    }

    @Test
    fun aFinishedBookHasAnActionToOpenIt() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        row(HUNGER_GAMES_ROW).performScrollTo().assert(
            SemanticsMatcher("can be opened") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open book" },
        )
    }

    @Test
    fun theOpenActionOpensTheFinishedBook() {
        val opened = mutableListOf<String>()
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(2))), onOpenBook = { opened += it })

        row(HUNGER_GAMES_ROW).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

        rule.runOnIdle { assertEquals(listOf("The Hunger Games"), opened) }
    }

    @Test
    fun tappingAFinishedBookOpensIt() {
        val opened = mutableListOf<String>()
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(2))), onOpenBook = { opened += it })

        row(HUNGER_GAMES_ROW).performScrollTo().performClick()

        rule.runOnIdle { assertEquals(listOf("The Hunger Games"), opened) }
    }

    private fun booksByMonthChart() = rule.onNodeWithTag(BooksByMonthTestTags.CHART, useUnmergedTree = true)

    @Test
    fun labelsTheBooksByMonthCard() {
        setContent(loaded())

        rule.onNode(isHeading() and hasText(BOOKS_BY_MONTH_LABEL)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun labelsTheBooksByMonthCardWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onNode(isHeading() and hasText(BOOKS_BY_MONTH_LABEL)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun drawsAPlaceholderForTheAverageWhileLoading() {
        setContent(StatsUIState(deviceToday = LAST_DAY))

        rule.onAllNodesWithTag(BooksByMonthTestTags.AVERAGE_PLACEHOLDER).assertCountEquals(1)
    }

    @Test
    fun putsBooksByMonthAfterRecentlyFinished() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        val finished = rule.boundsOf(RecentlyFinishedTestTags.CARD)
        val byMonth = rule.boundsOf(BooksByMonthTestTags.CARD)
        // Beside Recently finished in a wide window, below it in a narrow one.
        assertTrue(
            "Books by month at $byMonth is not after Recently finished at $finished",
            byMonth.top >= finished.bottom || (byMonth.top == finished.top && byMonth.left >= finished.right),
        )
    }

    @Test
    fun showsTheMonthlyAverage() {
        setContent(loaded(overall = summary(booksPerMonth = novemberOnly(18))))

        rule.onNodeWithText("avg 1.5 / month").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun keepsTheMonthlyAverageWhenTheRangeChanges() {
        val week = summary(booksPerMonth = novemberOnly(6))
        setContent(
            loaded(overall = summary(booksPerMonth = novemberOnly(18)))
                .copy(range = StatsRange.Week, rangeSummaries = mapOf(StatsRange.Week to week)),
        )

        rule.onNodeWithText("avg 1.5 / month").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun readsTheBooksByMonthChartAsOneItem() {
        setContent(loaded(overall = summary(booksPerMonth = novemberOnly(18))))

        booksByMonthChart().performScrollTo().assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Books finished, last 12 months. 18 in total, most in November."),
            ),
        )
    }

    @Test
    fun saysNoBooksWereFinishedInAnEmptyChart() {
        setContent(loaded(overall = summary(booksPerMonth = emptyList())))

        booksByMonthChart().performScrollTo().assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Books finished, last 12 months. None finished."),
            ),
        )
    }

    @Test
    fun readsNoMonthOnItsOwn() {
        setContent(loaded(overall = summary(booksPerMonth = novemberOnly(37))))

        rule.onAllNodesWithText("37").assertCountEquals(0)
        rule.onAllNodesWithText("N").assertCountEquals(0)
    }
}
