package com.omnibus.omnibus.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.width
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.feature.home.ui.HomeGrid
import com.omnibus.omnibus.feature.stats.ui.boundsOf
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val ROWS_PER_PAGE = 4

/** Within a pixel of rounding, in dp. */
private const val SLACK = 1f

/** Two full pages of four rows, then Series 3×2 and Scanner 1×1, so pages 3 and 4 follow pages 1 and 2. */
private val Items = listOf(
    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Library, WidgetSize.ThreeByOne),
    HomeItem(WidgetKind.Search, WidgetSize.ThreeByOne),
    HomeItem(WidgetKind.Series, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Scanner, WidgetSize.OneByOne),
)

private fun tag(kind: WidgetKind) = "grid-${kind.key}"

/** Home's two-page arrangement: which pages sit beside and below which, and that nothing spans the gap. */
class HomeGridTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setSpreads() {
        rule.setContent {
            OmnibusTheme {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val cell = cellSize(maxWidth / 2)
                    val arrangement = HomeArrangement.Spreads(paginate(pack(Items), ROWS_PER_PAGE), ROWS_PER_PAGE, cell)
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        HomeGrid(arrangement) { item -> Box(Modifier.fillMaxSize().testTag(tag(item.kind))) }
                    }
                }
            }
        }
    }

    // Scenario: home-screen › Opening the phone
    @Test
    fun pageTwoSitsBesidePageOne() {
        setSpreads()

        val pageOne = rule.boundsOf(tag(WidgetKind.CurrentRead))
        val pageTwo = rule.boundsOf(tag(WidgetKind.Shelves))

        assertTrue("page 2 starts at ${pageTwo.left}, left of page 1 ending at ${pageOne.right}", pageTwo.left.value >= pageOne.right.value)
        assertEquals(pageOne.top.value, pageTwo.top.value, SLACK)
    }

    // Scenario: home-screen › Scrolling a page down
    @Test
    fun pageThreeSitsBelowPageOne() {
        setSpreads()

        val pageOne = rule.boundsOf(tag(WidgetKind.CurrentRead))
        val lastOnPageOne = rule.boundsOf(tag(WidgetKind.Stats))
        val pageThree = rule.boundsOf(tag(WidgetKind.Series))

        assertTrue("page 3 starts at ${pageThree.top}, above page 1 ending at ${lastOnPageOne.bottom}", pageThree.top.value >= lastOnPageOne.bottom.value)
        assertEquals(pageOne.left.value, pageThree.left.value, SLACK)
    }

    @Test
    fun noWidgetCrossesTheGapBetweenThePages() {
        setSpreads()

        val gap = rule.onRoot().getBoundsInRoot().width.value / 2
        Items.forEach { item ->
            val bounds = rule.boundsOf(tag(item.kind))
            assertTrue(
                "${item.kind} spans $gap: ${bounds.left}..${bounds.right}",
                bounds.right.value <= gap + SLACK || bounds.left.value >= gap - SLACK,
            )
        }
    }
}
