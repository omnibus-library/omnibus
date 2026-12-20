package com.omnibus.omnibus.feature.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.home.ui.HomeSheetTags
import com.omnibus.omnibus.feature.home.ui.badgeTag
import com.omnibus.omnibus.feature.home.widgets.widgetTag
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private val Clubs = HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne)
private val Requests = HomeItem(WidgetKind.Requests, WidgetSize.OneByOne)
private val Shelves = HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne)

/** Longer than the system's long-press timeout, so the press lifts the widget. */
private const val LONG_PRESS_MILLIS = 700L

/** Home's edit mode: its controls, the size and Add sheets, and the long-press drag. */
class HomeEditModeTest {

    @get:Rule
    val rule = createComposeRule()

    private fun string(id: Int, vararg args: Any): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private val state = mutableStateOf(HomeUiState())

    private fun setHome(
        editing: Boolean,
        items: List<HomeItem> = listOf(Clubs, Requests, Shelves),
        addable: List<AddableWidget> = emptyList(),
        intents: HomeIntents = HomeIntents(),
    ) {
        state.value = HomeUiState(items = items, editing = editing, addable = addable)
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

    // Scenario: home-layout-editing › Enter edit mode on iOS (Android: outlines and badges, no jiggle)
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
        setHome(editing = true, items = listOf(HomeItem(WidgetKind.Scanner, WidgetSize.OneByOne)))

        rule.onNodeWithTag(widgetTag(WidgetKind.Scanner)).performClick()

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
            items = listOf(HomeItem(WidgetKind.Library, WidgetSize.TwoByOne)),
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
    fun theEmptyOutlineAfterTheLastWidgetOpensTheSameSheet() {
        setHome(editing = true, addable = listOf(AddableWidget(WidgetKind.Series, WidgetSize.OneByOne)))

        rule.onNodeWithTag(HomeTestTags.ADD_SLOT).performClick()

        rule.onNodeWithTag(HomeSheetTags.ADD_SHEET).assertIsDisplayed()
    }

    // Scenario: home-layout-editing › Move the hero down
    @Test
    fun aLongPressDragOntoAnotherWidgetMovesItThere() {
        val moved = mutableListOf<Pair<WidgetKind, Int>>()
        setHome(editing = true, intents = HomeIntents(onMove = { kind, position -> moved += kind to position }))
        val from = rule.onNodeWithTag(widgetTag(WidgetKind.Clubs)).fetchSemanticsNode().boundsInRoot.center
        val to = rule.onNodeWithTag(widgetTag(WidgetKind.Shelves)).fetchSemanticsNode().boundsInRoot.center

        rule.onRoot().performTouchInput {
            down(Offset(from.x, from.y))
            advanceEventTime(LONG_PRESS_MILLIS)
            moveTo(Offset(to.x, to.y))
            up()
        }
        rule.waitUntil { moved.isNotEmpty() }

        assertEquals(listOf(WidgetKind.Clubs to 2), moved)
    }
}
