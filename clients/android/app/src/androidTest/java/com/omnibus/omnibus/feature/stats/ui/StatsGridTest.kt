package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val GRID = "grid"

private fun item(index: Int) = "grid-item-$index"

/** Narrower than any window a test runs in, so the grid's width is always this. */
private val GRID_WIDTH = 300.dp

/** An item in a test grid: as narrow as [minWidth] and [height] tall on its own. */
private data class Item(val minWidth: Dp, val height: Int = 40)

/**
 * The stats grid's rows, widths and heights. Items' minimum widths are scaled to the [GRID_WIDTH] grid, so each test
 * sets how many fit in a row however wide the device's window is.
 */
class StatsGridTest {

    @get:Rule
    val rule = createComposeRule()

    private val width: (DpRect) -> Float = { it.right.value - it.left.value }
    private val height: (DpRect) -> Float = { it.bottom.value - it.top.value }

    private var count = 0

    private fun setGrid(vararg items: Item) {
        count = items.size
        rule.setContent {
            OmnibusTheme {
                Box(Modifier.width(GRID_WIDTH)) {
                    StatsGrid(Modifier.testTag(GRID)) {
                        items.forEachIndexed { index, it ->
                            Box(Modifier.statsGridItem(it.minWidth).testTag(item(index))) {
                                Box(Modifier.height(it.height.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun bounds(index: Int) = rule.boundsOf(item(index))

    /** Checks that items [from] until [until] make up one row that runs edge to edge across the grid. */
    private fun assertRow(from: Int, until: Int) {
        val grid = rule.boundsOf(GRID)
        val row = (from until until).map(::bounds)
        row.forEach { assertEquals("each item should be on the same row", row[0].top.value, it.top.value, 1f) }
        row.zipWithNext().forEach { (a, b) -> assertTrue("items should run left to right", b.left > a.right) }
        assertEquals("the row should start at the grid's start", grid.left.value, row.first().left.value, 1f)
        assertEquals("the row should end at the grid's end", grid.right.value, row.last().right.value, 1f)
        if (until < count) {
            assertTrue("the next item should start a new row", bounds(until).top > row[0].bottom)
        }
    }

    @Test
    fun fillsEachRowEdgeToEdge() {
        // Three fit in a row; four split two and two.
        setGrid(*Array(4) { Item(90.dp) })

        assertRow(0, 2)
        assertRow(2, 4)
    }

    @Test
    fun balancesTheRows() {
        // Three fit in a row; seven split three, two and two.
        setGrid(*Array(7) { Item(90.dp) })

        assertRow(0, 3)
        assertRow(3, 5)
        assertRow(5, 7)
    }

    @Test
    fun makesACardBesideATileTwiceItsWidthAndAsTall() {
        setGrid(Item(80.dp, height = 40), Item(160.dp, height = 120))

        assertRow(0, 2)
        assertEquals("the card should be twice the tile's width", 2 * width(bounds(0)), width(bounds(1)), 2f)
        assertEquals("the tile should be as tall as the card", height(bounds(1)), height(bounds(0)), 1f)
    }

    @Test
    fun spansTheGridWithACardAloneOnTheLastRow() {
        // Two fit in a row.
        setGrid(Item(140.dp), Item(140.dp), Item(140.dp))

        assertRow(0, 2)
        assertRow(2, 3)
    }

    @Test
    fun givesEachCardARowWhenTheGridIsNarrowerThanACard() {
        setGrid(Item(320.dp), Item(320.dp))

        assertRow(0, 1)
        assertRow(1, 2)
        assertEquals(GRID_WIDTH.value, width(bounds(0)), 1f)
    }

    @Test
    fun makesTheItemsInARowAsTallAsTheTallest() {
        setGrid(Item(140.dp, height = 40), Item(140.dp, height = 120))

        assertEquals(height(bounds(1)), height(bounds(0)), 1f)
        assertTrue("the row should be as tall as the taller item", height(bounds(0)) >= 120f - 1f)
    }
}
