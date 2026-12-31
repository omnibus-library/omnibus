package com.omnibus.omnibus.feature.bookdetail.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.bookdetail.BookDetailError
import com.omnibus.omnibus.feature.bookdetail.BookDetailTab
import com.omnibus.omnibus.feature.bookdetail.BookDetailUIState
import com.omnibus.omnibus.feature.bookdetail.bounds
import com.omnibus.omnibus.feature.bookdetail.detailText
import com.omnibus.omnibus.feature.bookdetail.scrollTo
import com.omnibus.omnibus.feature.bookdetail.slots.BookDetailSlots
import com.omnibus.omnibus.feature.bookdetail.stage.StageCoverWidth
import com.omnibus.omnibus.feature.bookdetail.stage.BookStage
import com.omnibus.omnibus.feature.bookdetail.tabs.BookDetailTabsTestTags
import com.omnibus.omnibus.feature.bookdetail.tabs.assertExists
import com.omnibus.omnibus.feature.bookdetail.tabs.fakeSection
import com.omnibus.omnibus.feature.bookdetail.tabs.ribbonNode
import com.omnibus.omnibus.feature.bookdetail.tabs.tabNode
import com.omnibus.omnibus.feature.bookdetail.tabs.tallFakeSection
import com.omnibus.omnibus.feature.bookdetail.tabs.tapTab
import com.omnibus.omnibus.feature.bookdetail.testDetailBook
import com.omnibus.omnibus.feature.bookdetail.testSectionContext
import com.omnibus.omnibus.feature.bookdetail.forcedColumn
import com.omnibus.omnibus.feature.bookdetail.forcedTwoPanes
import com.omnibus.omnibus.feature.bookdetail.ui.TopBarRowHeight
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.min

/**
 * The two-pane layout and the column it replaces. Two panes are forced through the resolver, never by the window's
 * size, and every assertion is relative: order, overlap, containment and scroll values. Sizes come from the window.
 */
class BookDetailTwoPaneTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Tall stage and panels, so every scroll has range. A column test passes `tallStage = false`: a stage taller than
     * the window pushes the strip off screen, where its bounds read as empty.
     */
    private fun allFakes(tallStage: Boolean = true): BookDetailSlots = BookDetailSlots(
        stageProgress = listOf(if (tallStage) tallFakeSection("fake-stage") else fakeSection("fake-stage")),
        overviewSections = listOf(tallFakeSection("fake-overview")),
        reviewsSections = listOf(fakeSection("fake-reviews")),
        highlightsSections = listOf(fakeSection("fake-highlights")),
        filesSections = listOf(tallFakeSection("fake-files")),
        actionBar = listOf(fakeSection("fake-action")),
    )

    private fun ComposeContentTestRule.page(
        slots: BookDetailSlots = allFakes(),
        scroll: ScrollState = ScrollState(0),
        stage: ScrollState = ScrollState(0),
        panel: ScrollState = ScrollState(0),
        split: (Dp, Dp) -> com.omnibus.omnibus.feature.bookdetail.ui.PaneSplit? = forcedTwoPanes,
        direction: LayoutDirection = LayoutDirection.Ltr,
        uiState: BookDetailUIState = BookDetailUIState(book = testDetailBook(), isLoading = false),
        screen: Modifier = Modifier.fillMaxSize(),
    ) {
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                OmnibusTheme(darkTheme = true) {
                    BookDetailScreenContent(
                        uiState = uiState,
                        onNavigate = {},
                        onClose = {},
                        onRetry = {},
                        onRefresh = {},
                        onReloadBook = {},
                        onBookChanged = {},
                        onTransientErrorShown = {},
                        modifier = screen,
                        slots = slots,
                        scrollState = scroll,
                        stageScrollState = stage,
                        panelScrollState = panel,
                        paneSplit = split,
                        reducedMotion = true,
                    )
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeContentTestRule.stage() = onNodeWithTag(BookDetailTestTags.STAGE).bounds()

    private fun ComposeContentTestRule.strip() = onNodeWithTag(BookDetailTabsTestTags.STRIP).bounds()

    private fun ComposeContentTestRule.tabArea() = onNodeWithTag(BookDetailTestTags.TAB_AREA).bounds()

    private fun ComposeContentTestRule.actionArea() = onNodeWithTag(BookDetailTestTags.ACTION_AREA).bounds()

    private fun ComposeContentTestRule.barBottom() = onNodeWithTag(BookDetailTestTags.TOP_BAR).bounds().bottom

    // TC-23, TC-24, TC-26, TC-38
    @Test
    fun issue211_tc23_twoPanesPutTheStageSlotsAndActionAreaBesideTheTabsUnderOneWash() {
        rule.page()

        val stage = rule.stage()
        val strip = rule.strip()
        assertTrue("stage ends at ${stage.right}, strip starts at ${strip.left}", stage.right <= strip.left + 1f)
        assertTrue("the stage and the strip share a band", stage.top < strip.bottom && strip.top < stage.bottom)
        // TC-24: the leading pane holds the stage's slots; the trailing one holds the tabs.
        val title = rule.onNodeWithTag(BookDetailTestTags.TITLE).bounds()
        val statusRow = rule.onNodeWithTag(BookDetailTestTags.STATUS_ROW).bounds()
        val panel = rule.onNodeWithTag(BookDetailTabsTestTags.PANEL).bounds()
        assertTrue("the title ends before the strip", title.right <= strip.left + 1f)
        assertTrue("the status row ends before the strip", statusRow.right <= strip.left + 1f)
        assertTrue("the panel starts after the stage", panel.left >= stage.right - 1f)
        // TC-26: one wash spans both panes.
        rule.onAllNodesWithTag(BookDetailTestTags.WASH).assertCountEquals(1)
        val wash = rule.onNodeWithTag(BookDetailTestTags.WASH).bounds()
        val tabArea = rule.tabArea()
        assertTrue("the wash spans the stage", wash.left <= stage.left + 1f && wash.right >= stage.right - 1f)
        assertTrue("the wash spans the tab area across", wash.left <= tabArea.left + 1f && wash.right >= tabArea.right - 1f)
        assertTrue("the wash spans the tab area down", wash.top <= tabArea.top + 1f && wash.bottom >= tabArea.bottom - 1f)
        // TC-38: the action area sits at the foot of the leading pane.
        val action = rule.actionArea()
        val root = rule.onRoot().bounds()
        assertTrue("the action area ends before the tab area", action.right <= tabArea.left + 1f)
        assertEquals("the action area's bottom", root.bottom, action.bottom, 1f)
        assertTrue("the action area is narrower than the window", action.width < root.width)
    }

    // TC-25
    @Test
    fun issue211_tc25_rightToLeftMirrorsThePanes() {
        rule.page(direction = LayoutDirection.Rtl)

        val strip = rule.strip()
        val stage = rule.stage()
        assertTrue(strip.left < stage.left)
        assertTrue(stage.left >= strip.right - 1f)
    }

    // TC-27
    @Test
    fun issue211_tc27_theStageHaloOverhangsIntoTheTabArea() {
        rule.page()

        val stagePane = rule.onNodeWithTag(BookDetailTestTags.STAGE_PANE).bounds()
        val tabArea = rule.tabArea()
        assertTrue("stage pane ends at ${stagePane.right}, tab area starts at ${tabArea.left}", stagePane.right > tabArea.left)

        rule.tapTab(BookDetailTab.Files)
        rule.tabNode(BookDetailTab.Overview).performTouchInput { click(Offset(2f, centerY)) }
        rule.waitForIdle()
        rule.tabNode(BookDetailTab.Overview).assertIsSelected()
    }

    // TC-28
    @Test
    fun issue211_tc28_columnStacksTheStageAboveTheStripAndScrollsThePage() {
        val scroll = ScrollState(0)
        rule.page(slots = allFakes(tallStage = false), scroll = scroll, split = forcedColumn)

        val stage = rule.stage()
        val strip = rule.strip()
        assertTrue(stage.bottom <= strip.top + 1f)
        assertTrue("page needs range", scroll.maxValue > 0)
        val restingTop = strip.top
        rule.scrollTo(scroll)
        assertTrue(rule.strip().top < restingTop)
    }

    // TC-30
    @Test
    fun issue211_tc30_columnBarTitleShowsAndRibbonRetractsWhenPinned() {
        val scroll = ScrollState(0)
        rule.page(slots = allFakes(tallStage = false), scroll = scroll, split = forcedColumn)

        val restingHeight = rule.ribbonNode().bounds().height
        rule.scrollTo(scroll)
        rule.onNodeWithTag(BookDetailTestTags.BAR_TITLE).assertExists()
        assertTrue(rule.ribbonNode().bounds().height < restingHeight)
    }

    // TC-31, TC-33, TC-34, TC-35
    @Test
    fun issue211_tc31_scrollingThePanelLeavesTheStageAndTheStripAloneAndClipsThePanel() {
        val stage = ScrollState(0)
        val panel = ScrollState(0)
        rule.page(stage = stage, panel = panel)

        val stageTop = rule.stage().top
        val strip = rule.strip()
        val restingRibbon = rule.ribbonNode().bounds()
        assertTrue("TC-35: the panel should start under the strip", rule.onNodeWithTag(BookDetailTabsTestTags.PANEL).bounds().top >= strip.bottom - 1f)
        assertTrue("panel needs range", panel.maxValue > 0)
        rule.scrollTo(panel)
        assertTrue("the panel should have scrolled", panel.value > 0)
        assertEquals("TC-31: the stage's top", stageTop, rule.stage().top, 1f)
        assertEquals("TC-31: the stage's scroll", 0, stage.value)
        assertEquals("TC-33: the strip's top", strip.top, rule.strip().top, 1f)
        assertTrue("TC-33: the strip should stay under the bar", rule.strip().top >= rule.barBottom() - 1f)
        val scrolledRibbon = rule.ribbonNode().bounds()
        assertEquals("TC-34: the ribbon's height", restingRibbon.height, scrolledRibbon.height, 1f)
        assertEquals("TC-34: the ribbon's top", restingRibbon.top, scrolledRibbon.top, 1f)
        assertTrue(
            "TC-35: the panel's viewport should clip under the strip",
            rule.onNodeWithTag(BookDetailTabsTestTags.PANEL_VIEWPORT).bounds().top >= strip.bottom - 1f,
        )
    }

    // TC-32, TC-39
    @Test
    fun issue211_tc32_scrollingTheStageLeavesThePanelTheStripAndTheActionRowAlone() {
        val stage = ScrollState(0)
        val panel = ScrollState(0)
        rule.page(stage = stage, panel = panel)

        val stripTop = rule.strip().top
        val restingAction = rule.actionArea()
        assertTrue("stage needs range", stage.maxValue > 0)
        rule.scrollTo(stage)
        assertEquals("TC-32: the panel's scroll", 0, panel.value)
        assertEquals("TC-32: the strip's top", stripTop, rule.strip().top, 1f)
        assertEquals("TC-39: the action row's top", restingAction.top, rule.actionArea().top, 1f)
        assertTrue("TC-39: the stage should end above the action row", rule.onNodeWithTag("fake-stage").bounds().bottom <= rule.actionArea().top)
    }

    // TC-36
    @Test
    fun issue211_tc36_tabSwitchKeepsTheStripStillAndClampsThePanelScroll() {
        val panel = ScrollState(0)
        rule.page(panel = panel)

        val restingTop = rule.strip().top
        rule.scrollTo(panel)
        val previous = panel.value
        rule.tapTab(BookDetailTab.Reviews)
        assertEquals(restingTop, rule.strip().top, 1f)
        assertEquals(min(previous, panel.maxValue), panel.value)
    }

    // TC-37
    @Test
    fun issue211_tc37_ribbonFollowsTheSelectedTab() {
        rule.page()

        rule.tapTab(BookDetailTab.Files)
        val ribbon = rule.ribbonNode().bounds()
        val files = rule.tabNode(BookDetailTab.Files).bounds()
        assertEquals((files.left + files.right) / 2f, (ribbon.left + ribbon.right) / 2f, 1f)
    }

    // TC-40
    @Test
    fun issue211_tc40_columnActionAreaSpansTheFullWidth() {
        rule.page(split = forcedColumn)

        assertEquals(rule.onNodeWithTag(BookDetailTestTags.SCROLL).bounds().width, rule.actionArea().width, 1f)
    }

    // TC-41
    @Test
    fun issue211_tc41_underBarCoverRestsInTheBarRow() {
        rule.stageUnderTopBar(underBar = true)

        val cover = rule.onNodeWithTag(BookDetailTestTags.COVER).bounds()
        assertTrue(cover.top < rule.barBottom())
    }

    // TC-41
    @Test
    fun issue211_tc41_notUnderBarStageStartsBelowTheBarRow() {
        rule.stageUnderTopBar(underBar = false)

        val cover = rule.onNodeWithTag(BookDetailTestTags.COVER).bounds()
        assertTrue(cover.top >= rule.barBottom() - 1f)
    }

    // TC-42
    @Test
    fun issue211_tc42_coverScalesWithThePaneHeight() {
        // Half the window's height, so the scale is set by the pane's height: a narrow window would cap the cover by
        // width, and a tall one would leave it whole.
        rule.page(screen = Modifier.fillMaxWidth().fillMaxHeight(0.5f))

        val density = rule.density.density
        val screen = rule.onNodeWithTag(BookDetailTestTags.SCROLL).bounds()
        val screenWidthDp = screen.width / density
        val screenHeightDp = screen.height / density
        val statusTopDp = rule.barBottom() / density - TopBarRowHeight.value
        val underBar = stageUnderBar(splitAtShare(screenWidthDp.dp).leading)
        val expected = stageCoverScale((screenHeightDp - statusTopDp).dp, underBar)

        val coverWidthPx = rule.onNodeWithTag(BookDetailTestTags.COVER).bounds().width
        val actual = coverWidthPx / with(rule.density) { StageCoverWidth.toPx() }
        assertEquals(expected, actual, 0.01f)
    }

    // TC-65
    @Test
    fun issue211_tc65_snackbarStaysCentredAboveTheActionArea() {
        rule.page(
            uiState = BookDetailUIState(
                book = testDetailBook(),
                isLoading = false,
                transientError = BookDetailError.NotFound,
            ),
        )

        val snackbar = rule.onNodeWithText(detailText(R.string.book_detail_error_not_found)).bounds()
        val scroll = rule.onNodeWithTag(BookDetailTestTags.SCROLL).bounds()
        // The text sits off the snackbar's centre by its own padding; the leading pane's centre is far further off.
        val padding = with(rule.density) { 8.dp.toPx() }
        assertEquals((scroll.left + scroll.right) / 2f, (snackbar.left + snackbar.right) / 2f, padding)
        assertTrue(snackbar.bottom <= rule.actionArea().top + 1f)
    }

    // #216
    @Test
    fun issue216_shortStageIsCentredBetweenTheBarRowAndTheActionRow() {
        rule.page(slots = allFakes(tallStage = false))

        val barBottom = rule.barBottom()
        val actionTop = rule.actionArea().top
        // The cover is the stage's first row and the progress section its last.
        val contentTop = rule.onNodeWithTag(BookDetailTestTags.COVER).bounds().top
        val contentBottom = rule.onNodeWithTag("fake-stage").bounds().bottom
        val fadeClearance = with(rule.density) { (EdgeFadeLength - EdgeFadeReach).toPx() }
        assertTrue(
            "stage must fit clear of the fades to be centred",
            contentBottom - contentTop + 2 * fadeClearance <= actionTop - barBottom,
        )
        assertEquals(contentTop - barBottom, actionTop - contentBottom, 2f)
    }

    /** Composes the stage and the top bar alone, over a plain box, as the screen does. */
    private fun ComposeContentTestRule.stageUnderTopBar(underBar: Boolean) {
        setContent {
            OmnibusTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize()) {
                    BookStage(
                        context = testSectionContext(),
                        slots = BookDetailSlots(),
                        reducedMotion = true,
                        backdrop = false,
                        underBar = underBar,
                    )
                    BookDetailTopBar(title = null, filled = false, onBack = {}, reducedMotion = true)
                }
            }
        }
        waitForIdle()
    }
}
