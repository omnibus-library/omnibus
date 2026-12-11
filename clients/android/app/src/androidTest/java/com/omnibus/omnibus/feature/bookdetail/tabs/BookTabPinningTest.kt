package com.omnibus.omnibus.feature.bookdetail.tabs

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.library.Creator
import com.omnibus.omnibus.feature.bookdetail.BookDetailSection
import com.omnibus.omnibus.feature.bookdetail.BookDetailTab
import com.omnibus.omnibus.feature.bookdetail.BookDetailUIState
import com.omnibus.omnibus.feature.bookdetail.bounds
import com.omnibus.omnibus.feature.bookdetail.forcedColumn
import com.omnibus.omnibus.feature.bookdetail.scrollTo
import com.omnibus.omnibus.feature.bookdetail.setDetailScreen
import com.omnibus.omnibus.feature.bookdetail.slots.BookDetailSlots
import com.omnibus.omnibus.feature.bookdetail.testDetailBook
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailTestTags
import com.omnibus.omnibus.feature.bookdetail.ui.PaneSplit
import com.omnibus.omnibus.feature.bookdetail.ui.bookDetailPaneSplit
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val PROBE = "pinning-probe"

/**
 * How far a chrome pixel may shift when the panel under it changes colour. An unclipped panel shows through the
 * bars' 92 % fill by about 20 levels from red to blue; the GPU's clip edge can bleed a level or two into the strip's
 * last row.
 */
private const val CLIP_EDGE_LEVELS = 4

/** The strip pinned under the top bar on the full page, with a real scroll. */
class BookTabPinningTest {

    @get:Rule
    val rule = createComposeRule()

    private val linkedBook: Book = testDetailBook(creators = listOf(Creator("Ann Lee", "author", null, null)))

    private fun ComposeContentTestRule.stripTop(): Float = onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds().top

    private fun ComposeContentTestRule.screen(
        scroll: ScrollState,
        slots: BookDetailSlots,
        book: Book = linkedBook,
        paneSplit: (Dp, Dp) -> PaneSplit? = ::bookDetailPaneSplit,
    ) {
        setDetailScreen(BookDetailUIState(book = book, isLoading = false), slots = slots, scrollState = scroll, paneSplit = paneSplit)
        waitForIdle()
    }

    /** A Highlights section four windows wide tall, painted [color], that the tests recolour live. */
    private fun probeSlots(color: MutableState<Color>) = BookDetailSlots(
        highlightsSections = listOf(
            BookDetailSection { _, modifier ->
                Box(modifier.fillMaxWidth().aspectRatio(0.25f).background(color.value).testTag(PROBE))
            },
        ),
    )

    /** The pixels of the top bar and the strip, the two things drawn over the panel. */
    private fun ComposeContentTestRule.chromePixels(): IntArray =
        listOf(BookDetailTestTags.TOP_BAR, BookDetailTabsTestTags.STRIP)
            .flatMap { onNodeWithTag(it).captureToImage().toPixelMap().buffer.toList() }
            .toIntArray()

    private fun allFakes(): BookDetailSlots = BookDetailSlots(
        overviewSections = listOf(tallFakeSection("fake-overview")),
        reviewsSections = listOf(fakeSection("fake-reviews")),
        highlightsSections = listOf(fakeSection("fake-highlights")),
        filesSections = listOf(tallFakeSection("fake-files")),
    )

    // TC-43
    @Test
    fun issue94_tc43_pinnedStripIsStillTappable() {
        val scroll = ScrollState(0)
        rule.screen(scroll, allFakes())
        rule.scrollTo(scroll)
        val pinnedTop = rule.stripTop()

        rule.tabNode(BookDetailTab.Reviews).performClick()
        rule.waitForIdle()
        rule.tabNode(BookDetailTab.Reviews).assertIsSelected()
        rule.onNodeWithTag("fake-reviews").assertExists()
        assertEquals(pinnedTop, rule.stripTop(), 1f)

        rule.tabNode(BookDetailTab.Files).performClick()
        rule.waitForIdle()
        rule.tabNode(BookDetailTab.Files).assertIsSelected()
        rule.onNodeWithTag("fake-files").assertExists()
        assertEquals(pinnedTop, rule.stripTop(), 1f)
    }

    @Test
    fun theFilledTopBarAndThePinnedStrip_showNothingOfThePanelScrolledUnderThem() {
        val color = mutableStateOf(Color.Red)
        val scroll = ScrollState(0)
        rule.screen(scroll, probeSlots(color), paneSplit = forcedColumn)
        rule.tapTab(BookDetailTab.Highlights)
        rule.scrollTo(scroll)
        assertEquals(rule.onNodeWithTag(BookDetailTestTags.TOP_BAR).bounds().bottom, rule.stripTop(), 1f)
        val overRed = rule.chromePixels()

        rule.runOnIdle { color.value = Color.Blue }
        rule.waitForIdle()

        val difference = maxChannelDifference(overRed, rule.chromePixels())
        assertTrue(
            "the chrome changed by $difference levels when the panel under it did",
            difference <= CLIP_EDGE_LEVELS,
        )
    }

    /** The most any colour channel differs by between [a] and [b], pixel for pixel. */
    private fun maxChannelDifference(a: IntArray, b: IntArray): Int {
        assertEquals(a.size, b.size)
        return a.indices.maxOf { i ->
            (0 until 32 step 8).maxOf { shift -> abs((a[i] shr shift and 0xFF) - (b[i] shr shift and 0xFF)) }
        }
    }

    /** The colour on screen [x] px in from the left of the window, at [y] px from its top. */
    private fun ComposeContentTestRule.pixelAt(x: Int, y: Float): Int =
        onRoot().captureToImage().toPixelMap()[x, y.toInt()].toArgb()

    @Test
    fun onceTheStripIsPinned_thePanelIsDrawnFromTheStripsBottomEdge() {
        val scroll = ScrollState(0)
        rule.screen(scroll, probeSlots(mutableStateOf(Color.Red)), paneSplit = forcedColumn)
        rule.tapTab(BookDetailTab.Highlights)
        rule.scrollTo(scroll)

        val stripBottom = rule.onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds().bottom
        val belowTheStrip = rule.pixelAt(x = rule.clearOfTheRibbonX(), y = stripBottom + 1)
        assertEquals(Color.Red.toArgb(), belowTheStrip)
    }

    @Test
    fun beforeTheStripPins_thePanelIsNotClipped() {
        val scroll = ScrollState(0)
        rule.screen(scroll, probeSlots(mutableStateOf(Color.Red)), paneSplit = forcedColumn)
        rule.tapTab(BookDetailTab.Highlights)
        // Scrolls the strip to a strip's height under the bar, short of pinning, so the panel's top is near the top of
        // the window, clear of the action bar at the bottom however short the window is.
        val strip = rule.onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds()
        val restingTop = rule.onNodeWithTag(BookDetailTestTags.TOP_BAR).bounds().bottom + strip.height
        rule.scrollTo(scroll, (strip.top - restingTop).roundToInt())
        assertEquals("the strip moved up to rest a strip's height under the bar", restingTop, rule.stripTop(), 1f)

        val topRow = rule.pixelAt(x = rule.clearOfTheRibbonX(), y = rule.onNodeWithTag(PROBE).bounds().top + 1)
        assertEquals(Color.Red.toArgb(), topRow)
    }

    /** A column under the Overview tab: clear of the Highlights tab's ribbon, which hangs below the strip. */
    private fun ComposeContentTestRule.clearOfTheRibbonX(): Int =
        tabNode(BookDetailTab.Overview).bounds().center.x.roundToInt()

    @Test
    fun clippingAboveTheStrip_leavesWhatOverhangsTheOtherSidesDrawn() {
        val pinned = with(rule.density) { 30.dp.roundToPx() }
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.Center).size(100.dp).testTag(PROBE).clipAboveStrip { pinned }) {
                    Box(
                        Modifier.fillMaxSize().drawBehind {
                            val overhang = 50.dp.toPx()
                            drawRect(Color.Red, Offset(-overhang, -overhang), Size(size.width + 2 * overhang, size.height + 2 * overhang))
                        },
                    )
                }
            }
        }

        val probe = rule.onNodeWithTag(PROBE).bounds()
        val mid = probe.center.x.toInt()
        val inset = with(rule.density) { 10.dp.roundToPx() }
        assertEquals("overhang past the start", Color.Red.toArgb(), rule.pixelAt(probe.left.toInt() - inset, probe.center.y))
        assertEquals("overhang past the bottom", Color.Red.toArgb(), rule.pixelAt(mid, probe.bottom + inset))
        assertNotEquals("above the strip", Color.Red.toArgb(), rule.pixelAt(mid, probe.top + pinned / 2f))
    }
}
