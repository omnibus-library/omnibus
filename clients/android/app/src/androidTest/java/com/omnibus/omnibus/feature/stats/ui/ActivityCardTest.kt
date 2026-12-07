package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.feature.stats.activityGrid
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val LAST_DAY = 20_000L

/** Narrow enough that the grid, about 361dp wide, overflows it on any window. */
private const val NARROW = 0.25f

private const val HOST = "card-host"

/** More than the month labels above the squares and the gap under them take at any font scale a test runs at. */
private const val MONTH_LABELS_AT_MOST = 40f

private val grid = activityGrid(
    ReadingActivity(lastDay = LAST_DAY, busiestDaySeconds = 600L, secondsByDay = mapOf(LAST_DAY to 600L)),
)

/**
 * The reading activity card: what is in it, where, how wide it is, and what stays still when the chart scrolls. How it
 * looks is covered by the screenshot tests. The window is never sized: the card's host takes a fraction of it.
 */
class ActivityCardTest {

    @get:Rule
    val rule = createComposeRule()

    private fun bounds(tag: String) = rule.boundsOf(tag)

    private val width: (DpRect) -> Float = { it.right.value - it.left.value }

    private val height: (DpRect) -> Float = { it.bottom.value - it.top.value }

    /**
     * The card filling a host that takes [fraction] of the window, with a [scale] of the device's density, and sized
     * down by [height] as a grid row would.
     */
    private fun setCard(fraction: Float = 1f, scale: Float = 1f, height: Modifier = Modifier) {
        rule.setContent {
            val device = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(device.density * scale, device.fontScale)) {
                OmnibusTheme {
                    ProvideStatsSurface(pageCardSurface()) {
                        Box(Modifier.fillMaxWidth(fraction).testTag(HOST)) {
                            ActivityCard(grid, Modifier.fillMaxWidth().then(height))
                        }
                    }
                }
            }
        }
    }

    /** Shrinks everything to a quarter, so the whole chart fits any window without sizing one. */
    private fun setWideCard() = setCard(scale = 0.25f)

    private fun assertInside(inner: DpRect, outer: DpRect) {
        assertTrue("$inner should be inside $outer", inner.left >= outer.left && inner.right <= outer.right)
        assertTrue("$inner should be inside $outer", inner.top >= outer.top && inner.bottom <= outer.bottom)
    }

    @Test
    fun holdsTheLabelTheChartAndTheLegend() {
        setCard()

        val card = bounds(ActivityChartTestTags.CARD)
        assertInside(bounds(ActivityChartTestTags.LABEL), card)
        assertInside(bounds(ActivityChartTestTags.SCROLLER), card)
        assertInside(bounds(ActivityChartTestTags.LEGEND), card)
    }

    @Test
    fun putsTheLabelAtTheTopLeftAboveTheChart() {
        setCard()

        val card = bounds(ActivityChartTestTags.CARD)
        val label = bounds(ActivityChartTestTags.LABEL)
        val chart = bounds(ActivityChartTestTags.SCROLLER)
        assertEquals("the label should start where the chart starts", chart.left.value, label.left.value, 1f)
        assertTrue("the label should be above the chart", label.bottom <= chart.top)
        assertEquals("the label should be in the top left corner", Spacing.md.value, label.left.value - card.left.value, 1f)
        assertEquals("the label should be in the top left corner", Spacing.md.value, label.top.value - card.top.value, 1f)
    }

    @Test
    fun endsTheLegendUnderTheEndOfAChartThatFits() {
        setWideCard()

        assertEquals(
            bounds(ActivityChartTestTags.SCROLLER).right.value,
            bounds(ActivityChartTestTags.LEGEND).right.value,
            1f,
        )
    }

    @Test
    fun endsTheLegendUnderTheEndOfAChartThatScrolls() {
        setCard(fraction = NARROW)

        assertTrue(
            "the chart should be wider than the space it has",
            width(bounds(ActivityChartTestTags.GRID)) > width(bounds(ActivityChartTestTags.SCROLLER)),
        )
        assertEquals(
            bounds(ActivityChartTestTags.SCROLLER).right.value,
            bounds(ActivityChartTestTags.LEGEND).right.value,
            1f,
        )
    }

    @Test
    fun fillsItsCellWhenTheChartFits() {
        setWideCard()

        assertEquals(width(bounds(HOST)), width(bounds(ActivityChartTestTags.CARD)), 1f)
    }

    @Test
    fun putsAChartThatFitsAtTheLeadingEdge() {
        setWideCard()

        assertEquals(
            bounds(ActivityChartTestTags.LABEL).left.value,
            bounds(ActivityChartTestTags.GRID).left.value,
            1f,
        )
    }

    @Test
    fun fillsTheWidthWhenTheChartOverflows() {
        setCard(fraction = NARROW)

        assertEquals(width(bounds(HOST)), width(bounds(ActivityChartTestTags.CARD)), 1f)
    }

    @Test
    fun growsTheSquaresToFillATallerRow() {
        // As tall as the window, which is far taller than the card needs on any device.
        setCard(height = Modifier.fillMaxHeight())

        val squares = height(bounds(ActivityChartTestTags.GRID)) - MONTH_LABELS_AT_MOST
        assertTrue("seven 11dp squares and their gaps are 95dp; these are $squares", squares > 95f * 1.5f)
    }

    @Test
    fun keepsTheLegendUnderTheChartInATallerRow() {
        setCard(height = Modifier.fillMaxHeight())

        val chart = bounds(ActivityChartTestTags.GRID)
        val legend = bounds(ActivityChartTestTags.LEGEND)
        assertTrue("the legend should be below the chart", legend.top >= chart.bottom)
        assertInside(legend, bounds(ActivityChartTestTags.CARD))
    }

    @Test
    fun keepsTheCardTheLabelAndTheLegendStillWhenTheChartScrolls() {
        setCard(fraction = NARROW)
        val tags = listOf(ActivityChartTestTags.CARD, ActivityChartTestTags.LABEL, ActivityChartTestTags.LEGEND)
        val before = tags.map(::bounds)
        val gridBefore = bounds(ActivityChartTestTags.GRID).left

        rule.onNodeWithTag(ActivityChartTestTags.SCROLLER).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertTrue("the chart should have moved", bounds(ActivityChartTestTags.GRID).left > gridBefore)
        assertEquals(before, tags.map(::bounds))
    }
}
