package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun item(index: Int) = "grid-item-$index"

/**
 * The stats grid's columns, rows and heights. The window is never sized: the minimum width is set from the window's, so
 * that exactly the number of columns a test asks for fits.
 */
class StatsGridTest {

    @get:Rule
    val rule = createComposeRule()

    private val width: (DpRect) -> Float = { it.right.value - it.left.value }
    private val height: (DpRect) -> Float = { it.bottom.value - it.top.value }

    /** [count] items in a grid where [columns] fit, with half a column to spare. [heights] is each item's own height. */
    private fun setGrid(columns: Int, count: Int, heights: (Int) -> Int = { 40 }) {
        rule.setContent {
            OmnibusTheme {
                BoxWithConstraints {
                    val minWidth = (maxWidth + GRID_GAP) / (columns + 0.5f) - GRID_GAP
                    StatsGrid(minWidth = minWidth) { itemModifier ->
                        repeat(count) { index ->
                            Box(itemModifier.testTag(item(index))) { Box(Modifier.height(heights(index).dp)) }
                        }
                    }
                }
            }
        }
    }

    private fun bounds(index: Int) = rule.boundsOf(item(index))

    /** Checks that items 0 until [columns] share the first row, left to right, and item [columns] starts the next. */
    private fun assertRowOf(columns: Int) {
        val first = (0 until columns).map(::bounds)
        first.forEach { assertEquals("each item should be on the first row", first[0].top.value, it.top.value, 1f) }
        first.zipWithNext().forEach { (a, b) -> assertTrue("items should run left to right", b.left > a.right) }
        val next = bounds(columns)
        assertTrue("the next item should start a new row", next.top > first[0].bottom)
        assertEquals("the new row should start at the left", first[0].left.value, next.left.value, 1f)
    }

    @Test
    fun putsOneItemInARowWhenOneFits() {
        setGrid(columns = 1, count = 2)

        assertRowOf(1)
    }

    @Test
    fun putsTwoItemsInARowWhenTwoFit() {
        setGrid(columns = 2, count = 3)

        assertRowOf(2)
    }

    @Test
    fun putsThreeItemsInARowWhenThreeFit() {
        setGrid(columns = 3, count = 4)

        assertRowOf(3)
    }

    @Test
    fun keepsAnItemAloneOnTheLastRowAsWideAsTheOthers() {
        setGrid(columns = 3, count = 4)

        assertEquals(width(bounds(0)), width(bounds(3)), 1f)
    }

    @Test
    fun makesTheItemsInARowAsTallAsTheTallest() {
        setGrid(columns = 2, count = 2, heights = { if (it == 0) 40 else 120 })

        assertEquals(height(bounds(1)), height(bounds(0)), 1f)
        assertTrue("the row should be as tall as the taller item", height(bounds(0)) >= 120f - 1f)
    }
}
