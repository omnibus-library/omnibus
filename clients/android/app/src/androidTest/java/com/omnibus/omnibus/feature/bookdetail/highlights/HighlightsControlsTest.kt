package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.bookprogress.BookChaptersResult
import com.omnibus.omnibus.data.bookprogress.BookProgressError
import com.omnibus.omnibus.data.highlights.HighlightColor
import org.junit.Assert.assertEquals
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
    fun choosingRose_leavesOnlyRoseRows() {
        rule.setHighlightsTab(FakeHighlights(mixed))

        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Rose)).performClick()
        rule.waitForIdle()

        assertEquals(listOf(1L, 3L), rowIds())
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
    fun choosingAll_restoresEveryRow() {
        rule.setHighlightsTab(FakeHighlights(mixed))

        rule.onNodeWithTag(HighlightsTestTags.colorChip(HighlightColor.Rose)).performClick()
        rule.onNodeWithTag(HighlightsTestTags.COLOR_ALL).performClick()
        rule.waitForIdle()

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), rowIds())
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

    @Test
    fun jumpInAll_switchesTheSortBackToBookOrder() {
        rule.setHighlightsTab(FakeHighlights(mixed))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()
        rule.onNodeWithTag(HighlightsTestTags.SORT).performClick()
        rule.onNodeWithTag(HighlightsTestTags.sortItem(HighlightSort.Newest)).performClick()
        rule.onNodeWithTag(HighlightsTestTags.SORT).assert(hasText("Newest first"))

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()
        rule.onNodeWithTag(HighlightsTestTags.jumpItem(1)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.SORT).assert(hasText("Book order"))
    }

    @Test
    fun jumpInAll_bringsTheColumnsFirstCardIntoView() {
        val many = List(60) { tabHighlight(it + 1L, spine = if (it < 50) 0 else 2) }
        rule.setHighlightsTab(FakeHighlights(many))
        rule.onNodeWithTag(HighlightsTestTags.VIEW_ALL).performClick()

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()
        rule.onNodeWithTag(HighlightsTestTags.jumpItem(2)).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(HighlightsTestTags.row(51)).assertIsDisplayed()
    }

    @Test
    fun forASingleDocumentBook_thereIsNoSwitchAndNoMap_butTheColoursStay() {
        rule.setHighlightsTab(
            FakeHighlights(mixed),
            FakeProgress(chaptersOf(1), BookChapterListResult.Success(hasText = true, spineCount = 1, chapters = emptyList())),
        )
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.VIEW_SWITCH).assertCountEquals(0)
        rule.onAllNodesWithTag(HighlightsTestTags.MAP).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.COLOR_ALL).assertIsDisplayed()
    }

    @Test
    fun whenTheStructureFailed_thereIsNoSwitch() {
        rule.setHighlightsTab(
            FakeHighlights(mixed),
            FakeProgress(BookChaptersResult.Failed(BookProgressError.Unreachable)),
        )
        rule.waitForIdle()

        rule.onAllNodesWithTag(HighlightsTestTags.VIEW_SWITCH).assertCountEquals(0)
        rule.onNodeWithTag(HighlightsTestTags.STRUCTURE_FAILED).assertIsDisplayed()
    }
}
