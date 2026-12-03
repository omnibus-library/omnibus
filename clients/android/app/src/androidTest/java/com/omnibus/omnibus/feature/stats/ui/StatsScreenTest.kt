package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.data.stats.ReadingActivityResult
import com.omnibus.omnibus.data.stats.StatsError
import com.omnibus.omnibus.data.stats.StatsRepository
import com.omnibus.omnibus.feature.stats.StatsLoadFailure
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.feature.stats.StatsViewModel
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private const val EMPTY_LINE = "No reading or listening in the last 26 weeks."

private fun activity(secondsByDay: Map<Long, Long> = mapOf(20_000L to 600L)) =
    ReadingActivity(lastDay = 20_000L, busiestDaySeconds = 600L, secondsByDay = secondsByDay)

/** Answers every call with [result] at once and counts the calls. */
private class AnsweringStatsRepository(private val result: ReadingActivityResult) : StatsRepository {
    @Volatile
    var calls = 0

    override suspend fun savedActivity(): ReadingActivity? = null

    override suspend fun refresh(): ReadingActivityResult {
        calls++
        return result
    }
}

private class TestLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this)
}

/** The copy, callbacks and loading of the Stats page. How it looks is covered by StatsScreenshotTest. */
class StatsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setContent(uiState: StatsUIState, onRefresh: () -> Unit = {}, onRetry: () -> Unit = {}) {
        rule.setContent { OmnibusTheme { StatsContent(uiState = uiState, onRefresh = onRefresh, onRetry = onRetry) } }
    }

    /** The title is merged into one heading with the masthead's wordmark. */
    private fun assertTitled() = rule.onNode(isHeading() and hasText("Stats")).assertIsDisplayed()

    private fun assertError(heading: String, message: String) {
        assertTitled()
        rule.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(message).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Try again").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysLoadingUnderTheTitle() {
        setContent(StatsUIState())

        assertTitled()
        rule.onNodeWithText("Loading").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun saysTheServerCannotBeReached() {
        setContent(StatsUIState(loadFailure = StatsLoadFailure.Unreachable))

        assertError("Can't reach your server", "Check your connection, then try again.")
    }

    @Test
    fun saysTheStatsAreNotLoading() {
        setContent(StatsUIState(loadFailure = StatsLoadFailure.WentWrong))

        assertError("Stats aren't loading", "Your server couldn't load your stats. Try again in a moment.")
    }

    @Test
    fun saysTheSessionExpired() {
        setContent(StatsUIState(loadFailure = StatsLoadFailure.SessionExpired))

        assertError("Stats aren't loading", "Your session expired. Sign in again.")
    }

    @Test
    fun tryAgainRetries() {
        var retries = 0
        setContent(StatsUIState(loadFailure = StatsLoadFailure.Unreachable), onRetry = { retries++ })

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun labelsTheCardInCapitals() {
        setContent(StatsUIState(activity = activity()))

        assertTitled()
        rule.onNode(isHeading() and hasText("READING ACTIVITY")).assertIsDisplayed()
    }

    @Test
    fun saysNothingAboutAnEmptyChartWhenADayIsActive() {
        setContent(StatsUIState(activity = activity()))

        rule.onAllNodesWithText(EMPTY_LINE).assertCountEquals(0)
    }

    @Test
    fun saysSoWhenNoDayIsActive() {
        setContent(StatsUIState(activity = activity(secondsByDay = emptyMap())))

        rule.onNodeWithText(EMPTY_LINE).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun pullingAChartDownRefreshes() {
        var refreshes = 0
        setContent(StatsUIState(activity = activity()), onRefresh = { refreshes++ })

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun pullingAnErrorDownRefreshes() {
        var refreshes = 0
        setContent(StatsUIState(loadFailure = StatsLoadFailure.Unreachable), onRefresh = { refreshes++ })

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun loadsEachTimeItResumes() {
        val repository = AnsweringStatsRepository(ReadingActivityResult.Success(activity()))
        val viewModel = StatsViewModel(repository)
        val owner = TestLifecycleOwner()
        fun moveTo(state: Lifecycle.State) {
            rule.runOnUiThread { owner.lifecycle.currentState = state }
            rule.waitForIdle()
        }
        moveTo(Lifecycle.State.RESUMED)
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                OmnibusTheme { StatsScreen(viewModel = viewModel) }
            }
        }
        rule.waitForIdle()
        assertEquals(1, repository.calls)

        moveTo(Lifecycle.State.STARTED)
        moveTo(Lifecycle.State.RESUMED)

        assertEquals(2, repository.calls)
    }

    @Test
    fun theScreensTryAgainLoadsAgain() {
        val repository = AnsweringStatsRepository(ReadingActivityResult.Failure(StatsError.Unreachable))
        val viewModel = StatsViewModel(repository)
        rule.setContent { OmnibusTheme { StatsScreen(viewModel = viewModel) } }
        rule.waitUntil { repository.calls == 1 }

        rule.onNodeWithText("Try again").performScrollTo().performClick()

        rule.waitUntil { repository.calls == 2 }
    }

    @Test
    fun pullingTheScreenDownLoadsAgain() {
        val repository = AnsweringStatsRepository(ReadingActivityResult.Success(activity()))
        val viewModel = StatsViewModel(repository)
        rule.setContent { OmnibusTheme { StatsScreen(viewModel = viewModel) } }
        rule.waitUntil { repository.calls == 1 }

        rule.onNodeWithTag(StatsScreenTestTags.PAGE_SCROLLER).performTouchInput { swipeDown() }

        rule.waitUntil { repository.calls == 2 }
    }
}
