package com.omnibus.omnibus.feature.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.pack
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.feature.home.ui.HomeSheetTags
import com.omnibus.omnibus.feature.home.ui.badgeTag
import com.omnibus.omnibus.feature.home.widgets.title
import com.omnibus.omnibus.feature.home.widgets.widgetTag
import com.omnibus.omnibus.testing.pressBack
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val Clubs = HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne)
private val Requests = HomeItem(WidgetKind.Requests, WidgetSize.OneByOne)
private val Shelves = HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne)

/** Clubs at (0,0), Requests at (1,1) and Shelves at (0,2): each has an empty cell on one side, and not always the other. */
private val Steps = listOf(Placement(Clubs, column = 0, row = 0), Placement(Requests, column = 1, row = 1), Placement(Shelves, column = 0, row = 2))

/** Seven 3×2s, far taller than any phone's window, so Home has somewhere to scroll. */
private val Overflowing = listOf(
    WidgetKind.Clubs,
    WidgetKind.Requests,
    WidgetKind.Wishlist,
    WidgetKind.Stats,
    WidgetKind.Library,
    WidgetKind.Shelves,
    WidgetKind.Series,
).map { HomeItem(it, WidgetSize.ThreeByTwo) }

/** Longer than the system's long-press timeout, so the press lifts the widget. */
private const val LONG_PRESS_MILLIS = 700L

/** Well inside the system's long-press timeout, so the touch is a swipe and never lifts the widget. */
private const val SWIPE_MILLIS = 150L

/** Home's edit mode: its controls, the size and Add sheets, and the long-press drag. */
class HomeEditModeTest {

    @get:Rule
    val rule = createComposeRule()

    private fun string(id: Int, vararg args: Any): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private val state = mutableStateOf(HomeUiState())

    private fun setHome(
        editing: Boolean,
        placements: List<Placement> = pack(listOf(Clubs, Requests, Shelves)),
        addable: List<AddableWidget> = emptyList(),
        intents: HomeIntents = HomeIntents(),
        states: Map<WidgetKind, WidgetState<WidgetData>> = emptyMap(),
    ) {
        state.value = HomeUiState(placements = placements, editing = editing, addable = addable, states = states)
        rule.setContent {
            OmnibusTheme {
                HomeScreenContent(
                    uiState = state.value,
                    snackbarHostState = SnackbarHostState(),
                    intents = intents.copy(
                        onStartEditing = { state.value = state.value.copy(editing = true) },
                        onDone = { state.value = state.value.copy(editing = false) },
                    ),
                )
            }
        }
    }

    @Test
    fun thePencilBecomesAddAndDoneAndEveryWidgetGetsABadge() {
        setHome(editing = false)

        rule.onNodeWithTag(HomeTestTags.PENCIL).performClick()

        rule.onNodeWithTag(HomeTestTags.ADD).assertIsDisplayed()
        rule.onNodeWithTag(HomeTestTags.DONE).assertIsDisplayed()
        rule.onAllNodesWithContentDescription(string(R.string.home_edit)).assertCountEquals(0)
        listOf(Clubs, Requests, Shelves).forEach { rule.onNodeWithTag(badgeTag(it)).assertExists() }
    }

    @Test
    fun doneLeavesEditModeAndTheBadgesGoWithIt() {
        setHome(editing = true)

        rule.onNodeWithTag(HomeTestTags.DONE).performClick()

        rule.onNodeWithTag(HomeTestTags.PENCIL).assertIsDisplayed()
        rule.onAllNodesWithContentDescription(string(R.string.home_edit_remove, string(R.string.home_widget_clubs))).assertCountEquals(0)
    }

    // Scenario: home-layout-editing › Resize
    @Test
    fun tappingAWidgetOpensItsSizesAndPickingOneResizesIt() {
        val resized = mutableListOf<Pair<WidgetKind, WidgetSize>>()
        setHome(editing = true, intents = HomeIntents(onResize = { kind, size -> resized += kind to size }))

        rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).performClick()
        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
        WidgetSize.entries.forEach { rule.onNodeWithTag(HomeSheetTags.size(it)).assertExists() }
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.ThreeByOne)).performClick()
        rule.waitUntil { resized.isNotEmpty() }

        assertEquals(listOf(WidgetKind.Clubs to WidgetSize.ThreeByOne), resized)
    }

    // Scenario: home-widgets › Size picker for Scanner
    @Test
    fun theSizeSheetOffersOnlyTheSizesAKindAllows() {
        setHome(editing = true, placements = pack(listOf(HomeItem(WidgetKind.Scanner, WidgetSize.OneByOne))))

        rule.onNodeWithTag(widgetTag(WidgetKind.Scanner)).tapBeyondTheBadge()

        listOf(WidgetSize.OneByOne, WidgetSize.TwoByOne, WidgetSize.ThreeByOne).forEach { rule.onNodeWithTag(HomeSheetTags.size(it)).assertExists() }
        listOf(WidgetSize.TwoByTwo, WidgetSize.ThreeByTwo).forEach { rule.onAllNodesWithTag(HomeSheetTags.size(it)).assertCountEquals(0) }
    }

    @Test
    fun theSizeSheetOffersNoWayToRemoveTheWidget() {
        setHome(editing = true)

        rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).performClick()

        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
        rule.onAllNodesWithText("Remove", substring = true).assertCountEquals(0)
    }

    // Scenario: home-layout-editing › Options
    @Test
    fun anOptionPickedFromTheOptionsRowIsReported() {
        val set = mutableListOf<Triple<WidgetKind, String, String>>()
        setHome(
            editing = true,
            placements = pack(listOf(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne))),
            intents = HomeIntents(onSetOption = { kind, key, value -> set += Triple(kind, key, value) }),
        )

        rule.onNodeWithTag(widgetTag(WidgetKind.Library)).performClick()
        rule.onNodeWithTag(HomeSheetTags.OPTIONS_ROW).performClick()
        rule.onNodeWithText(string(R.string.library_sort_title)).performClick()
        rule.waitUntil { set.isNotEmpty() }

        assertEquals(listOf(Triple(WidgetKind.Library, "sort", "title")), set)
    }

    // Scenario: home-layout-editing › Add from +
    @Test
    fun plusOpensAddAWidgetAndAddingASizedWidgetIsReported() {
        val added = mutableListOf<Pair<WidgetKind, WidgetSize>>()
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)),
            intents = HomeIntents(onAdd = { kind, size -> added += kind to size }),
        )

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).performClick()
        rule.onNodeWithTag(HomeSheetTags.ADD_TO_HOME).performClick()
        rule.waitUntil { added.isNotEmpty() }

        assertEquals(listOf(WidgetKind.Series to WidgetSize.TwoByOne), added)
    }

    @Test
    fun theSizePageGoesBackToTheListInTheSameSheet() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithText(string(R.string.home_edit_add_back)).performClick()

        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).assertIsDisplayed()
        rule.onAllNodesWithTag(HomeSheetTags.ADD_SHEET).assertCountEquals(1)
    }

    @Test
    fun theSizePagesBackControlIsOneButtonFromItsChevronToItsLabel() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithText(string(R.string.home_edit_add_back)).assertTouchTargetIsAtLeast48dp()

        // The chevron is just left of the label, whichever way the two are put together.
        rule.onNodeWithText(string(R.string.home_edit_add_back), useUnmergedTree = true).performTouchInput { click(Offset(-13.dp.toPx(), center.y)) }

        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).assertIsDisplayed()
    }

    @Test
    fun theEmptyOutlineAfterTheLastWidgetOpensTheSameSheet() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))

        rule.onNodeWithTag(HomeTestTags.ADD_SLOT).performClick()

        rule.onNodeWithTag(HomeSheetTags.ADD_SHEET).assertIsDisplayed()
    }

    // Scenario: home-layout-editing › Move into a gap
    @Test
    fun aLongPressDragOntoEmptyCellsMovesItThere() {
        val moved = mutableListOf<Triple<WidgetKind, Int, Int>>()
        setHome(editing = true, intents = HomeIntents(onMove = { kind, column, row -> moved += Triple(kind, column, row) }))
        val from = pressPointOf(WidgetKind.Requests)
        // The + outline sits in the first empty row under the last widget, so its cell is where Requests is let go.
        val shift = rule.onNodeWithTag(HomeTestTags.ADD_SLOT).fetchSemanticsNode().boundsInRoot.topLeft - boundsOf(WidgetKind.Requests).topLeft

        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(LONG_PRESS_MILLIS)
            moveTo(from + shift)
            up()
        }
        rule.waitUntil { moved.isNotEmpty() }

        assertEquals(listOf(Triple(WidgetKind.Requests, 0, 2)), moved)
    }

    // Scenario: home-layout-editing › A drop over another widget
    @Test
    fun aDropOverAnotherWidgetReportsNoMove() {
        val moved = mutableListOf<Triple<WidgetKind, Int, Int>>()
        setHome(editing = true, intents = HomeIntents(onMove = { kind, column, row -> moved += Triple(kind, column, row) }))
        val from = pressPointOf(WidgetKind.Requests)
        val shift = boundsOf(WidgetKind.Clubs).topLeft - boundsOf(WidgetKind.Requests).topLeft

        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(LONG_PRESS_MILLIS)
            moveTo(from + shift)
        }
        rule.waitForIdle()
        // A lifted widget gives up its badge, so without one the press never became a drag and nothing was refused.
        rule.onAllNodesWithTag(badgeTag(Requests)).assertCountEquals(0)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()

        assertEquals(emptyList<Triple<WidgetKind, Int, Int>>(), moved)
    }

    @Test
    fun aLiftedWidgetLosesItsBadgeUntilItIsDropped() {
        setHome(editing = true)
        val from = rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).fetchSemanticsNode().boundsInRoot.center

        rule.onRoot().performTouchInput {
            down(Offset(from.x, from.y))
            advanceEventTime(LONG_PRESS_MILLIS)
            moveBy(Offset(1f, 1f))
        }
        rule.waitForIdle()

        rule.onAllNodesWithTag(badgeTag(Clubs)).assertCountEquals(0)
        rule.onNodeWithTag(badgeTag(Requests)).assertExists()
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()

        rule.onNodeWithTag(badgeTag(Clubs)).assertExists()
    }

    @Test
    fun aTapOnTheVisibleDiscOfTheBadgeRemovesTheWidget() {
        val removed = mutableListOf<WidgetKind>()
        setHome(editing = true, intents = HomeIntents(onRemove = { removed += it }))

        // The disc's centre is 4dp in from the widget's corner, inside the 48dp target.
        rule.onNodeWithTag(badgeTag(Clubs)).performTouchInput { click(Offset(4.dp.toPx(), 4.dp.toPx())) }
        rule.waitForIdle()

        assertEquals(listOf(WidgetKind.Clubs), removed)
    }

    @Test
    fun aTapJustUnderTheHeroCardInEditModeStillOpensItsSizes() {
        val points = listOf(resumePoint(book("dune", "Dune")))
        setHome(
            editing = true,
            placements = pack(listOf(HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo))),
            states = mapOf(WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(points))),
        )

        // The hero's cell is a little taller than its card; the dots in that gap are part of the widget.
        rule.onNodeWithTag(widgetTag(WidgetKind.CurrentRead)).performTouchInput { click(Offset(width / 2f, height - 3.dp.toPx())) }

        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
    }

    @Test
    fun aQuickSwipeThatStartsOnAWidgetInEditModeScrollsHome() {
        setHome(editing = true, placements = pack(Overflowing))
        val widget = rule.onNodeWithTag(widgetTag(WidgetKind.Clubs))
        val before = widget.fetchSemanticsNode().boundsInRoot
        val travel = rule.onRoot().fetchSemanticsNode().size.height / 4f

        rule.onRoot().performTouchInput {
            swipe(start = before.center, end = before.center - Offset(0f, travel), durationMillis = SWIPE_MILLIS)
        }
        rule.waitForIdle()

        assertTrue("Home did not scroll: the widget is still at ${before.top}px", widget.fetchSemanticsNode().boundsInRoot.top < before.top)
    }

    @Test
    fun aTapOnALoadedWidgetInEditModeOpensItsSizesNotItsOwnAction() {
        var openedRequests = 0
        val loaded = WidgetState.Loaded(WidgetData.Requests(RequestSummary(1, 0, 0, 0, 0, 0, 0), emptyList()))
        setHome(
            editing = true,
            placements = pack(listOf(Requests)),
            states = mapOf(WidgetKind.Requests to loaded),
            intents = HomeIntents(onOpenRequests = { openedRequests++ }),
        )

        rule.onNodeWithTag(widgetTag(WidgetKind.Requests)).tapBeyondTheBadge()

        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
        assertEquals(0, openedRequests)
    }

    @Test
    fun afterPickingASizeTheSizeSheetCanOpenAgain() {
        setHome(editing = true)
        rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).performClick()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.ThreeByOne)).performClick()
        rule.waitUntil { rule.onAllNodesWithTag(HomeSheetTags.SIZE_SHEET).fetchSemanticsNodes().isEmpty() }

        rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).performClick()

        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
    }

    @Test
    fun afterAddingAWidgetAddAWidgetCanOpenAgain() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithTag(HomeSheetTags.ADD_TO_HOME).performClick()
        rule.waitUntil { rule.onAllNodesWithTag(HomeSheetTags.ADD_SHEET).fetchSemanticsNodes().isEmpty() }

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()

        rule.onNodeWithTag(HomeSheetTags.ADD_SHEET).assertIsDisplayed()
    }

    @Test
    fun inEditModeAWidgetsAccessibilityActionOpensItsSizesNotItsOwnAction() {
        var openedRequests = 0
        val loaded = WidgetState.Loaded(WidgetData.Requests(RequestSummary(1, 0, 0, 0, 0, 0, 0), emptyList()))
        setHome(
            editing = true,
            placements = pack(listOf(Requests)),
            states = mapOf(WidgetKind.Requests to loaded),
            intents = HomeIntents(onOpenRequests = { openedRequests++ }),
        )

        rule.onNodeWithTag(widgetTag(WidgetKind.Requests)).performSemanticsAction(SemanticsActions.OnClick)

        rule.onNodeWithTag(HomeSheetTags.SIZE_SHEET).assertIsDisplayed()
        assertEquals(0, openedRequests)
    }

    // Scenario: home-layout-editing › Move without dragging
    @Test
    fun inEditModeAWidgetCanBeMovedLaterAndEarlierWithoutDragging() {
        val moved = mutableListOf<Triple<WidgetKind, Int, Int>>()
        setHome(editing = true, placements = Steps, intents = HomeIntents(onMove = { kind, column, row -> moved += Triple(kind, column, row) }))

        invokeCustomAction(WidgetKind.Requests, R.string.home_edit_move_later)
        invokeCustomAction(WidgetKind.Requests, R.string.home_edit_move_earlier)

        assertEquals(listOf(Triple(WidgetKind.Requests, 2, 1), Triple(WidgetKind.Requests, 0, 1)), moved)
    }

    // Scenario: home-layout-editing › Move without dragging
    @Test
    fun aWidgetOffersMoveEarlierOrLaterOnlyWhereItFits() {
        setHome(editing = true, placements = Steps)

        assertEquals(listOf(string(R.string.home_edit_move_later)), customActionLabels(WidgetKind.Clubs))
        assertEquals(
            listOf(string(R.string.home_edit_move_earlier), string(R.string.home_edit_move_later)),
            customActionLabels(WidgetKind.Requests),
        )
        assertEquals(listOf(string(R.string.home_edit_move_later)), customActionLabels(WidgetKind.Shelves))
    }

    @Test
    fun theControlsOnTheTopBarAndTheBadgeAreAtLeast48dpTall() {
        setHome(editing = false)
        rule.onNodeWithTag(HomeTestTags.PENCIL).assertTouchTargetIsAtLeast48dp()

        rule.onNodeWithTag(HomeTestTags.PENCIL).performClick()

        rule.onNodeWithTag(HomeTestTags.ADD).assertTouchTargetIsAtLeast48dp()
        rule.onNodeWithTag(badgeTag(Clubs)).assertTouchTargetIsAtLeast48dp()
    }

    @Test
    fun aTapOnTheBadgesTouchTargetBeyondItsCircleRemovesTheWidgetInsteadOfOpeningItsSizes() {
        val removed = mutableListOf<WidgetKind>()
        setHome(editing = true, intents = HomeIntents(onRemove = { removed += it }))

        // Past the 24dp circle, inside the 48dp target.
        rule.onNodeWithTag(badgeTag(Clubs)).performTouchInput { click(center + Offset(16.dp.toPx(), 0f)) }
        rule.waitForIdle()

        assertEquals(listOf(WidgetKind.Clubs), removed)
        rule.onAllNodesWithTag(HomeSheetTags.SIZE_SHEET).assertCountEquals(0)
    }

    @Test
    fun enteringEditModeKeepsTheCurrentReadPageTheReaderSwipedTo() {
        val pages = mutableListOf<Int>()
        setHome(
            editing = false,
            placements = pack(listOf(HomeItem(WidgetKind.CurrentRead, WidgetSize.TwoByOne))),
            states = mapOf(WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(listOf(resumePoint(book("dune", "Dune")), resumePoint(book("emma", "Emma")))))),
            intents = HomeIntents(onPageShown = { _, page -> pages += page }),
        )
        rule.onNodeWithTag(widgetTag(WidgetKind.CurrentRead)).performTouchInput { swipeLeft() }
        rule.waitUntil { pages.lastOrNull() == 1 }

        rule.onNodeWithTag(HomeTestTags.PENCIL).performClick()
        rule.waitForIdle()

        assertEquals(1, pages.last())
    }

    @Test
    fun theSizeChoicesAreOneSelectableGroupWithTheCurrentSizeSelected() {
        setHome(editing = true)

        rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).performClick()

        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).assertIsSelected()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.ThreeByOne)).assertIsNotSelected()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).onParent().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
    }

    @Test
    fun theSizePagesBackKeyReturnsToTheList() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()

        rule.pressBack()

        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).assertIsDisplayed()
    }

    // Scenario: home-layout-editing › Preview on the size page
    @Test
    fun theSizePageShowsThePickedWidgetWithItsData() {
        val dune = WidgetState.Loaded(WidgetData.CurrentRead(listOf(resumePoint(book("dune", "Dune")))))
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.CurrentRead, WidgetSize.TwoByOne)),
            states = mapOf(WidgetKind.CurrentRead to dune),
        )

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.CurrentRead)).performClick()

        rule.onAllNodes(hasText("Dune") and hasAnyAncestor(hasTestTag(HomeSheetTags.PREVIEW)), useUnmergedTree = true).onFirst().assertIsDisplayed()
    }

    // Scenario: home-layout-editing › Preview on the size page
    @Test
    fun theSizePageShowsTheSkeletonUntilTheDataHasLoaded() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).performClick()

        val loading = string(R.string.home_widget_loading, string(WidgetKind.Series.title()))
        rule.onNode(hasContentDescription(loading) and hasAnyAncestor(hasTestTag(HomeSheetTags.PREVIEW)), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun theSizePageAsksToPreviewEachSizeItShows() {
        val previewed = mutableListOf<Pair<WidgetKind, WidgetSize>>()
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)),
            intents = HomeIntents(onPreview = { kind, size -> previewed += kind to size }),
        )

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()
        rule.onNodeWithTag(HomeSheetTags.size(WidgetSize.TwoByOne)).performClick()
        rule.waitForIdle()

        assertEquals(listOf(WidgetKind.Series to WidgetSize.OneByOne, WidgetKind.Series to WidgetSize.TwoByOne), previewed)
    }

    @Test
    fun leavingTheSizePageEndsItsPreview() {
        val ended = mutableListOf<WidgetKind>()
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)),
            intents = HomeIntents(onEndPreview = { ended += it }),
        )
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()

        rule.onNodeWithText(string(R.string.home_edit_add_back)).performClick()
        rule.waitForIdle()

        assertEquals(listOf(WidgetKind.Series), ended)
    }

    @Test
    fun addToHomeAddsTheWidgetBeforeThePreviewEnds() {
        val calls = mutableListOf<String>()
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)),
            intents = HomeIntents(onAdd = { kind, _ -> calls += "add ${kind.key}" }, onEndPreview = { calls += "end ${it.key}" }),
        )
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()

        rule.onNodeWithTag(HomeSheetTags.ADD_TO_HOME).performClick()
        rule.waitUntil { calls.size == 2 }

        assertEquals(listOf("add series", "end series"), calls)
    }

    @Test
    fun theSizePagesPreviewStaysInsideTheWidthThePageHas() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.ThreeByOne)))

        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.Series)).performClick()

        val area = rule.onNodeWithTag(HomeSheetTags.PREVIEW).fetchSemanticsNode().boundsInRoot
        val widget = rule.onNodeWithTag(HomeSheetTags.PREVIEW, useUnmergedTree = true).onChildren().onFirst().fetchSemanticsNode()
        // boundsInRoot is clipped to the area, so the scaled widget's edges come from its position and its scale.
        val scale = widget.boundsInRoot.height / widget.size.height
        val right = widget.positionInRoot.x + widget.size.width * scale
        assertTrue("the preview runs from ${widget.positionInRoot.x} to $right, outside its area $area", widget.positionInRoot.x >= area.left - 1f && right <= area.right + 1f)
    }

    @Test
    fun theSizePagesPreviewDoesNotSwipeLikeTheWidgetOnHome() {
        val points = listOf(resumePoint(book("dune", "Dune")), resumePoint(book("emma", "Emma")))
        setHome(
            editing = true,
            addable = listOf(AddableWidget(WidgetKind.CurrentRead, WidgetSize.TwoByOne)),
            states = mapOf(WidgetKind.CurrentRead to WidgetState.Loaded(WidgetData.CurrentRead(points))),
        )
        rule.onNodeWithTag(HomeTestTags.ADD).performClick()
        rule.onNodeWithTag(HomeSheetTags.addable(WidgetKind.CurrentRead)).performClick()
        fun shown(title: String) =
            rule.onAllNodes(hasText(title) and hasAnyAncestor(hasTestTag(HomeSheetTags.PREVIEW)), useUnmergedTree = true).fetchSemanticsNodes().size
        val before = shown("Dune") to shown("Emma")

        rule.onNodeWithTag(HomeSheetTags.PREVIEW).performTouchInput { swipe(start = center + Offset(70.dp.toPx(), 0f), end = center - Offset(70.dp.toPx(), 0f), durationMillis = SWIPE_MILLIS) }
        rule.waitForIdle()

        assertTrue("the preview shows a card", before.first + before.second > 0)
        assertEquals(before, shown("Dune") to shown("Emma"))
    }

    private fun boundsOf(kind: WidgetKind) = rule.onNodeWithTag(widgetTag(kind)).fetchSemanticsNode().boundsInRoot

    /** A point in the widget's lower right, clear of its − badge, whose 48dp target covers the middle of a 1×1 on a 320dp window. */
    private fun pressPointOf(kind: WidgetKind): Offset = boundsOf(kind).let { Offset(it.left + it.width * 0.75f, it.top + it.height * 0.75f) }

    /** Taps the widget's lower right, which no screen puts under the − badge: its 48dp target covers the middle of a 1×1 on a 320dp window. */
    private fun SemanticsNodeInteraction.tapBeyondTheBadge() = performTouchInput { click(Offset(width * 0.75f, height * 0.75f)) }

    private fun customActionLabels(kind: WidgetKind): List<String> =
        rule.onNodeWithTag(widgetTag(kind)).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }

    private fun SemanticsNodeInteraction.assertTouchTargetIsAtLeast48dp() {
        val bounds = fetchSemanticsNode().touchBoundsInRoot
        val min = with(rule.density) { 48.dp.toPx() } - 1f
        assertTrue("touch target is ${bounds.width} x ${bounds.height}px, under 48dp ($min px)", bounds.width >= min && bounds.height >= min)
    }

    private fun invokeCustomAction(kind: WidgetKind, label: Int) {
        val actions = rule.onNodeWithTag(widgetTag(kind)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val action = actions.first { it.label == string(label) }
        rule.runOnUiThread { action.action() }
        rule.waitForIdle()
    }
}
