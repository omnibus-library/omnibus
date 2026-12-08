package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.feature.stats.activityGrid
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val LAST_DAY = 20_000L

/** Narrow enough that the grid, about 361dp wide, overflows it on any window. */
private const val NARROW = 0.25f

/** More swipes than it takes to cross the grid in the narrowest scroller. */
private const val MAX_SWIPES = 30

/** A chart whose last [activeDays] days are active. */
private fun gridWith(activeDays: Int) = activityGrid(
    ReadingActivity(
        lastDay = LAST_DAY,
        busiestDaySeconds = 3_600L,
        secondsByDay = (0 until activeDays).associate { LAST_DAY - it to 600L },
    ),
)

/**
 * The chart's semantics and scrolling. How it looks is covered by ActivityChartScreenshotTest. The window is never
 * sized: the chart takes a fraction of it.
 */
/** The theme over a column of unbounded height, where the chart takes its natural size, as in a card alone in its row. */
@Composable
private fun Host(content: @Composable () -> Unit) {
    OmnibusTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
}

class ActivityChartTest {

    @get:Rule
    val rule = createComposeRule()

    private fun bounds(tag: String): DpRect = rule.boundsOf(tag)

    private fun scroller() = bounds(ActivityChartTestTags.SCROLLER)

    private fun gridBounds() = bounds(ActivityChartTestTags.GRID)

    private fun assertOverflowsTheScroller() = assertTrue(
        "the grid should be wider than the space it has",
        gridBounds().right - gridBounds().left > scroller().right - scroller().left,
    )

    private fun assertNewestDayShows() =
        assertEquals(scroller().right.value, gridBounds().right.value, 1f)

    private fun setNarrowChart() {
        rule.setContent {
            Host { ActivityChart(grid = gridWith(activeDays = 3), surface = Color.Black, modifier = Modifier.fillMaxWidth(NARROW)) }
        }
    }

    @Test
    fun readsTheWholeChartAsOneSummary() {
        rule.setContent { Host { ActivityChart(grid = gridWith(activeDays = 12), surface = Color.Black) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID)
            .assertContentDescriptionEquals("Reading activity, last 26 weeks. 12 active days.")
    }

    @Test
    fun saysDayInTheSingularForOne() {
        rule.setContent { Host { ActivityChart(grid = gridWith(activeDays = 1), surface = Color.Black) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID)
            .assertContentDescriptionEquals("Reading activity, last 26 weeks. 1 active day.")
    }

    @Test
    fun hasNothingToStopOnInsideTheChart() {
        rule.setContent { Host { ActivityChart(grid = gridWith(activeDays = 12), surface = Color.Black) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID, useUnmergedTree = true).onChildren().assertCountEquals(0)
    }

    @Test
    fun theLegendHasNoTextForAScreenReader() {
        rule.setContent { Host { Column { ActivityLegend() } } }

        rule.onNodeWithTag(ActivityChartTestTags.LEGEND).assertExists()
        // The merged tree is the one a screen reader walks. The unmerged one keeps what has been cleared.
        rule.onAllNodesWithText("Less").assertCountEquals(0)
        rule.onAllNodesWithText("More").assertCountEquals(0)
    }

    @Test
    fun firstShowsTheNewestDay() {
        setNarrowChart()

        assertOverflowsTheScroller()
        assertNewestDayShows()
    }

    @Test
    fun showsTheNewestDayAfterNarrowingFromAWidthItFitted() {
        var fits by mutableStateOf(true)
        rule.setContent {
            val device = LocalDensity.current
            // A quarter of the density makes the grid about 90dp wide, so it fits any window without sizing one.
            val density = if (fits) Density(device.density / 4, device.fontScale) else device
            CompositionLocalProvider(LocalDensity provides density) {
                Host {
                    ActivityChart(
                        grid = gridWith(activeDays = 3),
                        surface = Color.Black,
                        modifier = Modifier.fillMaxWidth(if (fits) 1f else NARROW),
                    )
                }
            }
        }
        assertTrue("the grid should fit at first", gridBounds().right <= scroller().right)

        fits = false
        rule.waitForIdle()

        assertOverflowsTheScroller()
        assertNewestDayShows()
    }

    @Test
    fun keepsTheReadersPlaceWhenRecreated() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            Host { ActivityChart(grid = gridWith(activeDays = 3), surface = Color.Black, modifier = Modifier.fillMaxWidth(NARROW)) }
        }
        val newest = gridBounds().left
        rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).performTouchInput { swipeRight() }
        rule.waitForIdle()
        val scrolled = gridBounds().left
        assertTrue("the swipe should have moved the grid towards older days", scrolled > newest)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(scrolled.value, gridBounds().left.value, 1f)
    }

    private fun fadedEdges(): Set<ChartEdge> =
        rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).fetchSemanticsNode().config[FadedEdges]

    @Test
    fun fadesOnlyTheLeadingSideWhenFirstShownInANarrowCard() {
        setNarrowChart()

        assertEquals(setOf(ChartEdge.Leading), fadedEdges())
    }

    @Test
    fun fadesBothSidesWhenScrolledPartway() {
        setNarrowChart()

        rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).performTouchInput {
            swipeRight(startX = centerX, endX = centerX + width / 8f)
        }
        rule.waitForIdle()

        assertEquals(setOf(ChartEdge.Leading, ChartEdge.Trailing), fadedEdges())
    }

    /** Swipes towards the oldest days until the chart stops moving. */
    private fun scrollToTheOldestDay() {
        var left = gridBounds().left
        repeat(MAX_SWIPES) {
            rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).performTouchInput { swipeRight() }
            rule.waitForIdle()
            val moved = gridBounds().left
            if (moved == left) return
            left = moved
        }
        error("the chart should stop at the oldest day")
    }

    @Test
    fun scrollsBackToTheOldestDay() {
        setNarrowChart()
        assertOverflowsTheScroller()

        scrollToTheOldestDay()

        assertEquals(scroller().left.value, gridBounds().left.value, 1f)
    }

    @Test
    fun fadesOnlyTheTrailingSideAtTheOldestDay() {
        setNarrowChart()

        scrollToTheOldestDay()

        assertEquals(setOf(ChartEdge.Trailing), fadedEdges())
    }

    @Test
    fun fadesNeitherSideWhenTheChartFits() {
        rule.setContent {
            val device = LocalDensity.current
            // A quarter of the density makes the grid about 90dp wide, so it fits any window without sizing one.
            CompositionLocalProvider(LocalDensity provides Density(device.density / 4, device.fontScale)) {
                Host { ActivityChart(grid = gridWith(activeDays = 3), surface = Color.Black) }
            }
        }

        assertEquals(emptySet<ChartEdge>(), fadedEdges())
    }
}
