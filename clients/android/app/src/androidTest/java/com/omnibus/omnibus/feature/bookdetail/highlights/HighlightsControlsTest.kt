package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.feature.bookdetail.textLayout
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The colour filters, the By chapter / All switch and the sort menu, over a real ViewModel. */
class HighlightsControlsTest {

    @get:Rule
    val rule = createComposeRule()

    /** The ids of the rows composed now, in the order they sit on the page. */
    private fun rowIds(): List<Long> = rule.onAllNodes(highlightRowMatcher).fetchSemanticsNodes().map {
        it.config.getOrNull(SemanticsProperties.TestTag)!!.removePrefix(HighlightsTestTags.ROW_PREFIX).toLong()
    }

    private val mixed = listOf(
        tabHighlight(1, spine = 0, color = HighlightColor.Rose),
        tabHighlight(2, spine = 0, color = HighlightColor.Amber),
        tabHighlight(3, spine = 1, color = HighlightColor.Rose),
        tabHighlight(4, spine = 1, color = HighlightColor.Blue),
        tabHighlight(5, spine = 2, color = HighlightColor.Amber),
    )

    @Test
    fun theColourFilters_areAllAndTheFiveColours_withAllChosen() {
        rule.setHighlightsTab(FakeHighlights(mixed))

        rule.onNodeWithTag(HighlightsTestTags.COLOR_ALL).assertIsSelected()
        HighlightColor.entries.forEach { color ->
            rule.onNodeWithTag(HighlightsTestTags.colorChip(color)).assertIsDisplayed().assertIsNotSelected()
        }
    }

    @Test
    fun eachColourChip_isNamedForItsColour() {
        rule.setHighlightsTab(FakeHighlights(mixed))

        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Violet))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Violet highlight")))
    }

    @Test
    fun choosingAColour_replacesTheOneChosenBefore() {
        rule.setHighlightsTab(FakeHighlights(mixed))

        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Rose)).performClick()
        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Blue)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Rose)).assertIsNotSelected()
        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Blue)).assertIsSelected()
        assertEquals(listOf(4L), rowIds())
    }

    @Test
    fun theSwitch_startsOnByChapter_andAllListsTheRowsWithoutChapterHeaders() {
        rule.setHighlightsTab(FakeHighlights(mixed))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_CHAPTERS).assertIsSelected()
        rule.onNodeWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(0))).assertIsDisplayed()

        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).assertIsSelected()
        rule.onAllNodesWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(0))).assertCountEquals(0)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), rowIds())
    }

    @Test
    fun theSortMenu_isOnlyBesideTheAllList() {
        rule.setHighlightsTab(FakeHighlights(mixed))
        rule.onAllNodesWithTag(HighlightsTestTags.SORT).assertCountEquals(0)

        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.SORT).assertIsDisplayed()
    }

    @Test
    fun theSortControl_isLabelledWithTheCurrentSort_andTheMenuChecksIt() {
        rule.setHighlightsTab(FakeHighlights(mixed))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()

        rule.onNodeWithTag(HighlightsTestTags.SORT).assert(hasText("Book order")).performClick()

        HighlightSort.entries.forEach { sort ->
            val item = rule.onNodeWithTag(HighlightsTestTags.sortItem(sort)).assertIsDisplayed()
            if (sort == HighlightSort.Book) item.assertIsSelected() else item.assertIsNotSelected()
        }
    }

    @Test
    fun allWithNewestFirst_ordersByDate() {
        rule.setHighlightsTab(
            FakeHighlights(
                listOf(
                    tabHighlight(1, spine = 0, createdAt = 100),
                    tabHighlight(2, spine = 1, createdAt = 300),
                    tabHighlight(3, spine = 2, createdAt = 200),
                ),
            ),
        )

        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()
        rule.onNodeWithTag(HighlightsTestTags.SORT).performClick()
        rule.onNodeWithTag(HighlightsTestTags.sortItem(HighlightSort.Newest)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.SORT).assert(hasText("Newest first"))
        assertEquals(listOf(2L, 3L, 1L), rowIds())
    }

    // ---- search

    private val fiery = listOf(
        tabHighlight(1, spine = 0, text = "The fire spreads"),
        tabHighlight(2, spine = 1, text = "Rain falls", note = "fire imagery again"),
        tabHighlight(3, spine = 1, text = "Rain again"),
        tabHighlight(4, spine = 2, text = "A fire in the mines"),
    )

    private fun search(query: String) {
        rule.onNodeWithTag(HighlightsTestTags.SEARCH_OPEN).performClick()
        rule.onNodeWithTag(HighlightsTestTags.SEARCH_FIELD).performTextInput(query)
        rule.waitForIdle()
    }

    private fun marksOf(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)
        .fetchSemanticsNode().config[SemanticsProperties.Text].first().spanStyles.map { it.start..<it.end }

    @Test
    fun theSearchIcon_turnsTheHeadingIntoAFieldWithItsScopeChips() {
        rule.setHighlightsTab(FakeHighlights(fiery))

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_OPEN).performClick()

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_FIELD).assertIsDisplayed()
        rule.onAllNodesWithTag(HighlightsTestTags.HEADING).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.SCOPE_BOTH).assertIsSelected().assert(hasText("Passages & notes"))
        rule.onNodeWithTag(HighlightsTestTags.SCOPE_PASSAGES).assertIsNotSelected().assert(hasText("Passages"))
        rule.onNodeWithTag(HighlightsTestTags.SCOPE_NOTES).assertIsNotSelected().assert(hasText("Notes"))
    }

    @Test
    fun searchingFire_showsOnlyTheMatchingCards_countsThem_andMarksTheMatches() {
        rule.setHighlightsTab(FakeHighlights(fiery))

        search("fire")

        assertEquals("the rows that match", listOf(1L, 2L, 4L), rowIds())
        rule.onNodeWithTag(HighlightsTestTags.SUMMARY).assertTextEquals("3 matches in 3 chapters")
        assertEquals("the mark in the passage", listOf(4..<8), marksOf(HighlightsTestTags.text(1)))
        assertEquals("the mark in the note", listOf(0..<4), marksOf(HighlightsTestTags.note(2)))
    }

    @Test
    fun clearSearch_emptiesTheQueryAndListsTheHighlightsAgain() {
        rule.setHighlightsTab(FakeHighlights(listOf(tabHighlight(1, spine = 0, text = "Rain", note = "a ||secret|| b"))))
        search("secret")

        rule.onNodeWithTag(HighlightsTestTags.CLEAR_SEARCH).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_FIELD).assertTextEquals("Search highlights", includeEditableText = false)
        assertEquals(listOf(1L), rowIds())
    }

    @Test
    fun theClearButton_emptiesTheFieldButLeavesSearchOpen() {
        rule.setHighlightsTab(FakeHighlights(fiery))
        search("fire")

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_CLEAR).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_FIELD).assertIsDisplayed()
        rule.onAllNodesWithTag(HighlightsTestTags.SEARCH_CLEAR).assertCountEquals(0)
        assertEquals(listOf(1L, 2L, 3L, 4L), rowIds())
    }

    @Test
    fun back_closesSearch_clearsTheQuery_andBringsTheHeadingBack() {
        rule.setHighlightsTab(FakeHighlights(fiery))
        search("fire")

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_BACK).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.SEARCH_FIELD).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.HEADING).assertIsDisplayed()
        assertEquals(listOf(1L, 2L, 3L, 4L), rowIds())
    }

    @Test
    fun openingSearchInTheAllView_keepsTheAllListUntilThereIsAQuery() {
        rule.setHighlightsTab(FakeHighlights(fiery))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()

        rule.onNodeWithTag(HighlightsTestTags.SEARCH_OPEN).performClick()
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(0))).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.SORT).assertIsDisplayed()
    }

    @Test
    fun theSortControl_isAtLeast48dpTall_andIsNamedAsTheSortWithItsCurrentOrder() {
        rule.setHighlightsTab(FakeHighlights(mixed))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()

        rule.onNodeWithTag(HighlightsTestTags.SORT).assertHeightIsAtLeast(48.dp).assertContentDescriptionEquals("Sort, Book order")
    }

    private val boxTag = "view-controls-box"

    /** [ViewControls] alone across the window, at [fontScale]. */
    private fun setViewControls(view: HighlightsView, fontScale: Float) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                OmnibusTheme(darkTheme = true) {
                    Box(Modifier.fillMaxWidth().testTag(boxTag)) {
                        ViewControls(view = view, sort = HighlightSort.Book, onView = {}, onSort = {})
                    }
                }
            }
        }
    }

    /** The label [text] is on one line and ends at least the segment's 12 dp end padding inside the segment tagged [segmentTag]. */
    private fun assertLabelFits(text: String, segmentTag: String) {
        val label = rule.onNodeWithText(text, useUnmergedTree = true)
        val layout = label.textLayout()
        assertEquals("\"$text\" is on one line", 1, layout.lineCount)
        assertTrue("\"$text\" overflows its width", !layout.didOverflowWidth)
        val room = rule.onNodeWithTag(segmentTag).getUnclippedBoundsInRoot().right - label.getUnclippedBoundsInRoot().right
        assertTrue("\"$text\" ends $room from its segment's end, under 12 dp", room >= 11.dp)
    }

    /** The switch's bounds, then the sort control's. */
    private fun switchAndSort() = rule.onNodeWithTag(HighlightsTestTags.VIEW_SWITCH).getUnclippedBoundsInRoot() to
        rule.onNodeWithTag(HighlightsTestTags.SORT).getUnclippedBoundsInRoot()

    private fun sortIsBesideTheSwitch() = switchAndSort().let { (switch, sort) -> sort.top < switch.bottom }

    /** The gap from the switch to the sort control, along the row when it sits beside the switch and down the page when it wraps. */
    private fun sortGapFromTheSwitch() = switchAndSort().let { (switch, sort) ->
        if (sortIsBesideTheSwitch()) sort.left - switch.right else sort.top - switch.bottom
    }

    @Test
    fun bothLabels_fitTheirSegments_atFontScale1_3() {
        setViewControls(HighlightsView.All, fontScale = 1.3f)

        assertLabelFits("By chapter", HighlightsTestTags.VIEW_CHAPTERS)
        assertLabelFits("All", HighlightsTestTags.VIEW_ALL)
    }

    @Test
    fun theSwitchAndTheSortControl_fitOneRowOfAPhone_atTheDefaultFontScale() {
        setViewControls(HighlightsView.All, fontScale = 1f)

        // Their own widths, which the window doesn't change: the row wraps only in a window too narrow for them.
        val (switch, sort) = switchAndSort()
        val row = switch.width + Spacing.md + sort.width
        assertTrue(
            "the switch and the sort control need $row, over a phone's $PHONE_CONTENT_WIDTH_DP dp",
            row <= PHONE_CONTENT_WIDTH_DP.dp,
        )
    }

    @Test
    fun theSortControl_isTwelveDpFromTheSwitch_atFontScale1_3() {
        setViewControls(HighlightsView.All, fontScale = 1.3f)

        assertEquals(Spacing.md.value, sortGapFromTheSwitch().value, 1f)
    }
}

/** The room, in dp, the controls get on a phone: its width less the panel's sides. */
private const val PHONE_CONTENT_WIDTH_DP = 380
