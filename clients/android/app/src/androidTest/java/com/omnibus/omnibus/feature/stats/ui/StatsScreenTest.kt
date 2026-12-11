package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.data.stats.StatsRecords
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.data.stats.StatsResult
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.feature.stats.RangeTotal
import com.omnibus.omnibus.feature.stats.RecapState
import com.omnibus.omnibus.feature.stats.Standout
import com.omnibus.omnibus.feature.stats.StatsLoadFailure
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.feature.stats.StatsViewModel
import com.omnibus.omnibus.feature.stats.rangeTotals
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val LAST_DAY = 20_527L // 15 March 2026

private fun summary(
    secondsByDay: Map<Long, Long> = mapOf(LAST_DAY to 600L),
    readingSeconds: Long = 600L,
    listeningSeconds: Long = 0L,
    currentRunDays: Int = 1,
    secondsByHour: List<Long> = List(24) { if (it == 7) 600L else 0L },
    genreShares: List<GenreShare> = listOf(GenreShare("Fantasy", 1)),
    genreTaggedBooks: Int = 1,
    booksActive: Int = 1,
    topAuthors: List<RankedTime> = emptyList(),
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
    longestRunDays = 4,
    booksThisYear = 18,
    secondsByHour = secondsByHour,
    secondsByWeekday = listOf(600L, 0L, 0L, 0L, 0L, 0L, 0L),
    unzonedSeconds = 0L,
    genreShares = genreShares,
    genreTaggedBooks = genreTaggedBooks,
    booksActive = booksActive,
    records = StatsRecords(null, null, null, null, null),
    busiestWeekStartDay = null,
    busiestWeekSeconds = 0L,
    topAuthors = topAuthors,
    topSubjects = emptyList(),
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

/** A book [title] by Suzanne Collins, 31% read, whose uuid is its title. */
private fun openBook(title: String) = ResumePoint(
    record = ProgressRecord(title, ProgressFormat.Reading, null, null, 31.0, 0L, null, null, null, null),
    book = Book(
        id = 1L,
        uniqueIdentifier = title,
        filename = "$title.epub",
        title = title,
        creators = listOf(Creator("Suzanne Collins", "aut", null, null)),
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

/** A finished book [title] by Suzanne Collins, rated 4, whose uuid is its title. */
private fun finishedBook(title: String) =
    FinishedBook(bookUuid = title, title = title, author = "Suzanne Collins", hasCover = false, rating = 4.0)

/** [count] finished books, most recently finished first, the first of them The Hunger Games. */
private fun finishedBooks(count: Int) =
    List(count) { if (it == 0) finishedBook("The Hunger Games") else finishedBook("Finished $it") }

private const val HUNGER_GAMES_ROW = "The Hunger Games, Suzanne Collins, rated 4 out of 5"

/** [books] finished in November 2025, inside the 12 months to [LAST_DAY], and none in any other month. */
private fun novemberOnly(books: Int) = listOf(MonthBooks(2025, 11, books))

/** Answers every load with [summary] at once, and counts the calls. */
private class AnsweringStatsRepository(private val summary: StatsSummary = summary()) : StatsRepository {
    val calls = AtomicInteger()

    override suspend fun load(range: StatsRange): StatsResult {
        calls.incrementAndGet()
        return StatsResult.Success(summary)
    }

    override fun today(): Long = LAST_DAY
}

/** Every node under this one, at any depth. */
private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

/** A library whose only live read is the recent progress, which answers with no open books at once. */
private class AnsweringLibraryRepository : LibraryRepository {
    override fun getRecentProgressFlow(limit: Int): Flow<RecentProgressResult> =
        flowOf(RecentProgressResult.Success(emptyList()))

    override fun getBooksPageFlow(query: BooksPageQuery, cursor: String?): Flow<LibraryPageResult> =
        flowOf(LibraryPageResult.NoServer)

    override fun getShelfPreviewsFlow(): Flow<ShelfPreviewsResult> = flowOf(ShelfPreviewsResult.NoServer)

    override fun getBookFlow(uuid: String): Flow<BookResult> = flowOf(BookResult.NoServer)

    override fun getSeriesBooksFlow(seriesId: Long): Flow<SeriesBooksResult> = flowOf(SeriesBooksResult.NoServer)
}

private class TestLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this)
}

/**
 * The callbacks, semantics, loading and layout of the Stats page. Its copy and the rules behind it are unit tested
 * against the presentation models, and how it looks is covered by StatsScreenshotTest.
 */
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
    fun tryAgainRetries() {
        var retries = 0
        setContent(StatsUIState(overallFailure = StatsLoadFailure.Unreachable), onRetry = { retries++ })

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(1, retries) }
    }

    // Scenario: stats-page › Section order
    @Test
    fun putsTheSectionsInOrder() {
        setContent(loaded())

        val recap = rule.boundsOf(RangeRecapTestTags.RECAP)
        val general = rule.boundsOf(StatsScreenTestTags.GENERAL_STATS)
        val footer = rule.boundsOf(StatsScreenTestTags.FOOTER)
        assertTrue("the recap should end above general stats", recap.bottom <= general.top)
        assertTrue("the footer should start below general stats", general.bottom <= footer.top)
    }

    // Scenario: stats-page › Phone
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

    // Scenario: stats-page › Recap at 600dp
    @Test
    fun packsTheRecapsTilesAndCardsIntoBalancedRowsAt600dp() {
        rule.setContent {
            // The window at whatever density makes it 600dp wide, so the recap's gutters leave a 560dp grid on any
            // device without overflowing a narrow one.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val tabletWidth = Density(constraints.maxWidth / 600f, LocalDensity.current.fontScale)
                CompositionLocalProvider(LocalDensity provides tabletWidth) {
                    OmnibusTheme {
                        RangeRecap(StatsRange.Month, "Label", RecapState.Loading, onSelectRange = {}, onRetryRange = {})
                    }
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

    // Scenario: stats-page › Bottom of the page
    @Test
    fun showsNothingBelowTheFooter() {
        setContent(loaded())

        val footer = rule.boundsOf(StatsScreenTestTags.FOOTER)
        val page = rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER, useUnmergedTree = true).fetchSemanticsNode()
        val lowest = with(page.layoutInfo.density) { page.descendants().maxOf { (it.positionInRoot.y + it.size.height).toDp() } }
        assertEquals("nothing on the page should end below the footer", footer.bottom.value, lowest.value, 1f)
    }

    private fun spark() = rule.onNodeWithTag(StatsHeaderTestTags.SPARK, useUnmergedTree = true)

    // Scenario: stats-streak › TalkBack
    @Test
    fun readsTheSparkOfSeveralWeeksAsOneItem() {
        setContent(loaded(overall = summary(secondsByDay = everyOtherDay(12))))

        // Any window has room for several weeks; how many depends on its width.
        val description = spark().performScrollTo().fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
        assertTrue(description, Regex("""Daily reading, last \d+ weeks\. 12 active days\.""").matches(description))
    }

    // Scenario: stats-streak › Changing the recap's range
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
    fun tappingATabPicksItsRange() {
        val picked = mutableListOf<StatsRange>()
        setContent(loaded(), onSelectRange = { picked += it })

        tab("YEAR").performClick()

        rule.runOnIdle { assertEquals(listOf(StatsRange.Year), picked) }
    }

    // Scenario: stats-page › Swiping the recap
    @Test
    fun swipingTheRecapPicksNoRange() {
        val picked = mutableListOf<StatsRange>()
        setContent(loaded(), onSelectRange = { picked += it })

        rule.onNodeWithTag(RangeRecapTestTags.RECAP).performTouchInput { swipeLeft() }
        rule.onNodeWithTag(RangeRecapTestTags.RECAP).performTouchInput { swipeRight() }

        rule.runOnIdle { assertEquals(emptyList<StatsRange>(), picked) }
    }

    // Scenario: stats-page › A range fails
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

    // Scenario: stats-page › A range fails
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

    // Scenario: stats-range-totals › Month
    @Test
    fun putsTheTotalsTilesInOrder() {
        setContent(loaded())

        val tops = listOf("Finished", "PagesRead", "Listening", "HowYouRated").map { name ->
            rule.boundsOf(RangeTotalsTestTags.TILE + name).let { it.top.value * 10_000 + it.left.value }
        }
        assertEquals(tops.sorted(), tops)
    }

    // Scenario: stats-range-totals › TalkBack
    @Test
    fun hasNoTileLabelAsAnItemOfItsOwn() {
        setContent(loaded())
        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Listening").assertExists()

        rule.onAllNodesWithText("LISTENING").assertCountEquals(0)
    }

    // Scenario: stats-range-totals › TalkBack
    @Test
    fun readsTheListeningTileWithItsBadge() {
        val month = summary().let { it.copy(listeningSeconds = 36_000L, previous = it.previous?.copy(listeningSeconds = 0L)) }
        setContent(loaded(month = month))

        rule.onNodeWithTag(RangeTotalsTestTags.TILE + "Listening").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Listening, 10 hours, new")))
    }

    // Scenario: stats-range-totals › Switching to Lifetime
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
        val repository = AnsweringStatsRepository()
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
    fun keepsTheChosenRangeWhenThePageIsRecreated() {
        val handle = SavedStateHandle()
        val repository = AnsweringStatsRepository()
        var viewModel by mutableStateOf(StatsViewModel(repository, AnsweringLibraryRepository(), handle))
        rule.setContent { OmnibusTheme { StatsScreen(onOpenBook = {}, viewModel = viewModel) } }
        tab("YEAR").performClick()

        rule.runOnIdle { viewModel = StatsViewModel(repository, AnsweringLibraryRepository(), handle) }

        tab("YEAR").assertIsSelected()
    }

    private fun clockNode(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)

    // Scenario: stats-page › Recap order
    @Test
    fun putsTheReadingClockAfterTheTotalsTiles() {
        setContent(loaded())

        val tiles = rule.boundsOf(RangeTotalsTestTags.TILE + "HowYouRated")
        val clock = rule.boundsOf(ReadingClockTestTags.CARD)
        assertTrue("The clock starts at ${clock.top}, above the tiles' end at ${tiles.bottom}", clock.top >= tiles.bottom)
    }

    // Scenario: stats-reading-clock › TalkBack
    @Test
    fun readsTheDialAsOneItem() {
        setContent(loaded(month = summary(secondsByHour = List(24) { if (it == 7) 3_600L else 60L })))

        clockNode(ReadingClockTestTags.DIAL).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Reading clock. Peak hour 7am.")))
    }

    // Scenario: stats-reading-clock › TalkBack
    @Test
    fun readsNoPartOfTheDialOnItsOwn() {
        setContent(loaded())

        rule.onAllNodesWithText("PEAK HOUR").assertCountEquals(0)
    }

    // Scenario: stats-page › Recap order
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

    // Scenario: stats-page › Recap order
    @Test
    fun putsTheStandoutsAfterTheTimeSplit() {
        setContent(loaded(month = summary(topAuthors = listOf(RankedTime("Le Guin", 7_200L)))))

        val split = rule.boundsOf(TimeSplitTestTags.CARD)
        val standout = rule.boundsOf(StandoutsTestTags.TILE + "TopAuthor")
        assertTrue("The standout at $standout is not below the time split at $split", standout.top >= split.bottom)
    }

    // Scenario: stats-time-split › Nothing tagged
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

    // Scenario: stats-time-split › Mostly listening
    @Test
    fun readsTheShareOfReadingAndListening() {
        setContent(loaded(month = summary(readingSeconds = 2_160L, listeningSeconds = 33_840L)))

        rule.onNodeWithTag(TimeSplitTestTags.READ).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString("Read"), AnnotatedString("6%"))))
        rule.onNodeWithTag(TimeSplitTestTags.LISTENED).performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString("Listened"), AnnotatedString("94%"))))
    }

    // Scenario: stats-time-split › TalkBack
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

    // Scenario: stats-time-split › TalkBack
    @Test
    fun readsNoPartOfTheDonutOnItsOwn() {
        setContent(loaded(month = summary(genreShares = listOf(GenreShare("Horror", 3)), genreTaggedBooks = 3)))

        rule.onAllNodesWithText("Horror").assertCountEquals(0)
        rule.onAllNodesWithText("tagged").assertCountEquals(0)
    }

    private fun row(description: String) = rule.onNode(hasContentDescription(description))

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

    // Scenario: stats-in-progress › Two open books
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

    // Scenario: stats-in-progress › TalkBack
    @Test
    fun readsEachOpenBookAsOneItem() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Catching Fire").assertCountEquals(0)
    }

    // Scenario: stats-in-progress › TalkBack
    @Test
    fun anOpenBookHasAnActionToOpenIt() {
        setContent(loaded().copy(openBooks = openBooks(1)))

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().assert(
            SemanticsMatcher("can be opened") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open book" },
        )
    }

    // Scenario: stats-in-progress › Tap a row
    @Test
    fun tappingAnOpenBookOpensIt() {
        val opened = mutableListOf<String>()
        setContent(loaded().copy(openBooks = openBooks(2)), onOpenBook = { opened += it })

        row("Catching Fire, Suzanne Collins, 31%").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(listOf("Catching Fire"), opened) }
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

    // Scenario: stats-page › A card is hidden
    // Scenario: stats-in-progress › Open books fail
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

    // Scenario: stats-recently-finished › Last four books
    @Test
    fun listsTheMostRecentlyFinishedFirst() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(10))))

        val tops = listOf("The Hunger Games", "Finished 1", "Finished 2", "Finished 3")
            .map { rule.boundsOf(RecentlyFinishedTestTags.ROW + it).top }
        assertEquals(tops.sorted(), tops)
    }

    // Scenario: stats-recently-finished › Changing the recap's range
    @Test
    fun keepsTheLatestBooksWhenTheRangeHasNoneFinished() {
        val week = summary(finishedBooks = emptyList())
        setContent(
            loaded(overall = summary(finishedBooks = finishedBooks(1)))
                .copy(range = StatsRange.Week, rangeSummaries = mapOf(StatsRange.Week to week)),
        )

        row(HUNGER_GAMES_ROW).performScrollTo().assertIsDisplayed()
    }

    // Scenario: stats-recently-finished › TalkBack
    @Test
    fun readsEachFinishedBookAsOneItem() {
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(1))))

        row(HUNGER_GAMES_ROW).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("The Hunger Games").assertCountEquals(0)
    }

    // Scenario: stats-recently-finished › TalkBack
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

    // Scenario: stats-recently-finished › Tap a row
    @Test
    fun tappingAFinishedBookOpensIt() {
        val opened = mutableListOf<String>()
        setContent(loaded(overall = summary(finishedBooks = finishedBooks(2))), onOpenBook = { opened += it })

        row(HUNGER_GAMES_ROW).performScrollTo().performClick()

        rule.runOnIdle { assertEquals(listOf("The Hunger Games"), opened) }
    }

    private fun booksByMonthChart() = rule.onNodeWithTag(BooksByMonthTestTags.CHART, useUnmergedTree = true)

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
    fun keepsTheMonthlyAverageWhenTheRangeChanges() {
        val week = summary(booksPerMonth = novemberOnly(6))
        setContent(
            loaded(overall = summary(booksPerMonth = novemberOnly(18)))
                .copy(range = StatsRange.Week, rangeSummaries = mapOf(StatsRange.Week to week)),
        )

        rule.onNodeWithText("avg 1.5 / month").performScrollTo().assertIsDisplayed()
    }

    // Scenario: stats-books-by-month › TalkBack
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

    // Scenario: stats-books-by-month › TalkBack
    @Test
    fun readsNoMonthOnItsOwn() {
        setContent(loaded(overall = summary(booksPerMonth = novemberOnly(37))))

        rule.onAllNodesWithText("37").assertCountEquals(0)
        rule.onAllNodesWithText("N").assertCountEquals(0)
    }
}
