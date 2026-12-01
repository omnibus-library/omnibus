package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
class ActivityChartTest {

    @get:Rule
    val rule = createComposeRule()

    private fun bounds(tag: String): DpRect = with(rule.onNodeWithTag(tag).fetchSemanticsNode()) {
        // The grid's own place, not clipped to what the scroller shows of it.
        with(rule.density) {
            DpRect(
                left = positionInRoot.x.toDp(),
                top = positionInRoot.y.toDp(),
                right = (positionInRoot.x + size.width).toDp(),
                bottom = (positionInRoot.y + size.height).toDp(),
            )
        }
    }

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
            OmnibusTheme { ActivityChart(grid = gridWith(activeDays = 3), modifier = Modifier.fillMaxWidth(NARROW)) }
        }
    }

    @Test
    fun readsTheWholeChartAsOneSummary() {
        rule.setContent { OmnibusTheme { ActivityChart(grid = gridWith(activeDays = 12)) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID)
            .assertContentDescriptionEquals("Reading activity, last 26 weeks. 12 active days.")
    }

    @Test
    fun saysDayInTheSingularForOne() {
        rule.setContent { OmnibusTheme { ActivityChart(grid = gridWith(activeDays = 1)) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID)
            .assertContentDescriptionEquals("Reading activity, last 26 weeks. 1 active day.")
    }

    @Test
    fun hasNothingToStopOnInsideTheChart() {
        rule.setContent { OmnibusTheme { ActivityChart(grid = gridWith(activeDays = 12)) } }

        rule.onNodeWithTag(ActivityChartTestTags.GRID, useUnmergedTree = true).onChildren().assertCountEquals(0)
    }

    @Test
    fun theLegendHasNoTextForAScreenReader() {
        rule.setContent { OmnibusTheme { Column { ActivityLegend() } } }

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
                OmnibusTheme {
                    ActivityChart(
                        grid = gridWith(activeDays = 3),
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
            OmnibusTheme { ActivityChart(grid = gridWith(activeDays = 3), modifier = Modifier.fillMaxWidth(NARROW)) }
        }
        val newest = gridBounds().left
        rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).performTouchInput { swipeRight() }
        rule.waitForIdle()
        val scrolled = gridBounds().left
        assertTrue("the swipe should have moved the grid towards older days", scrolled > newest)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(scrolled.value, gridBounds().left.value, 1f)
    }
}
