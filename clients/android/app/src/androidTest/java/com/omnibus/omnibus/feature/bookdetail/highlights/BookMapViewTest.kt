package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.feature.bookdetail.textLayout
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The map card's semantics and its Jump to chapter control. How the columns look is HighlightsScreenshotTest's. */
class BookMapViewTest {

    @get:Rule
    val rule = createComposeRule()

    private val jumps = mutableListOf<Int>()

    private fun setContent(map: BookMapUi) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BookMapCard(map, onJump = { jumps += it })
                }
            }
        }
    }

    private val chapters = testMap(
        lead = listOf(testChapterRow(0, count = 3, title = "Ash"), testChapterRow(2, count = 1, title = "Smoke")),
        mark = ReaderMark(column = 1, fill = 50.0, percent = 62),
    ).let { it.copy(columns = it.columns + testColumn(1, count = 0, title = "Quiet")) }

    @Test
    fun theMap_hasOneDescriptionNamingWhereTheReaderIs() {
        setContent(chapters)

        rule.onNodeWithTag(HighlightsTestTags.MAP)
            .assertContentDescriptionEquals("Highlights by chapter. You are 62% through the book.")
    }

    @Test
    fun withNoMark_theMapHasNoMarkerAndNamesNoPlace() {
        setContent(chapters.copy(mark = null))

        rule.onNodeWithTag(HighlightsTestTags.MAP).assertContentDescriptionEquals("Highlights by chapter")
        rule.onAllNodesWithTag(HighlightsTestTags.MARKER, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun theMarker_readsYouAndThePercent() {
        setContent(chapters)

        rule.onNodeWithTag(HighlightsTestTags.MARKER, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(HighlightsTestTags.MARKER, useUnmergedTree = true).assertTextEquals("You · 62%")
    }

    @Test
    fun jumpToChapter_listsOnlyTheChaptersWithHighlights_eachNamedForItsCount() {
        setContent(chapters)

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()

        rule.onNodeWithContentDescription("Ash, 3 highlights").assertIsDisplayed()
        rule.onNodeWithContentDescription("Smoke, 1 highlight").assertIsDisplayed()
        rule.onAllNodesWithTag(HighlightsTestTags.jumpItem(1)).assertCountEquals(0)
    }

    @Test
    fun choosingAChapter_asksToJumpToItsColumn_andClosesTheMenu() {
        setContent(chapters)

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()
        rule.onNodeWithContentDescription("Smoke, 1 highlight").performClick()

        assertEquals(listOf(2), jumps)
        rule.onAllNodesWithTag(HighlightsTestTags.jumpItem(2)).assertCountEquals(0)
    }

    @Test
    fun jumpToChapter_isAtLeast48dpTall_andItsLabelIsJustTheWords() {
        setContent(chapters)

        rule.onNodeWithTag(HighlightsTestTags.JUMP).assertHeightIsAtLeast(48.dp).assertTextEquals("Jump to chapter")
    }

    @Test
    fun aMatchCount_neverSitsUnderTheMarkersPill() {
        val searching = chapters.copy(
            columns = chapters.columns.map { it.copy(matches = 1) },
            summary = SearchSummary(matches = 3, chapters = 3),
        )
        setContent(searching)

        val pill = rule.onNodeWithTag(HighlightsTestTags.MARKER, useUnmergedTree = true).getBoundsInRoot()
        searching.columns.forEach { column ->
            val counts = rule.onAllNodesWithTag(HighlightsTestTags.mapCount(column.index), useUnmergedTree = true)
            counts.fetchSemanticsNodes().forEachIndexed { i, _ ->
                val count = counts[i].getBoundsInRoot()
                val overlaps = count.left < pill.right && count.right > pill.left
                assertTrue("the count of column ${column.index} sits under the pill", !overlaps)
            }
        }
    }

    @Test
    fun atTheLargestFontScale_theMarkersPillStaysAboveTheColumns() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                OmnibusTheme(darkTheme = true) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { BookMapCard(chapters, onJump = {}) }
                }
            }
        }

        val pill = rule.onNodeWithTag(HighlightsTestTags.MARKER, useUnmergedTree = true).getBoundsInRoot()
        val plate = rule.onNodeWithTag(HighlightsTestTags.PLATE, useUnmergedTree = true).getBoundsInRoot()
        assertTrue("the pill ends at ${pill.bottom}, the columns start at ${plate.top}", pill.bottom <= plate.top)
    }

    @Test
    fun aLongChapterTitle_inTheJumpMenu_endsInAnEllipsis_onOneLine() {
        val longTitle = "Part I: \u201CThe Unbelievably Long Title of the First Part of This Rather Long Book\u201D"
        setContent(testMap(lead = listOf(testChapterRow(0, count = 1, title = "Ash"), testChapterRow(1, count = 12, title = longTitle))))

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()

        val layout = rule.onNodeWithTag(HighlightsTestTags.jumpItemTitle(1), useUnmergedTree = true).textLayout()
        assertEquals(1, layout.lineCount)
        assertTrue("the long title is cut without an ellipsis", layout.isLineEllipsized(0))
    }

    @Test
    fun theJumpMenusCounts_lineUpInOneColumn() {
        setContent(
            testMap(lead = listOf(testChapterRow(0, count = 1, title = "Ash"), testChapterRow(1, count = 12, title = "A much longer chapter title"))),
        )

        rule.onNodeWithTag(HighlightsTestTags.JUMP).performClick()

        val first = rule.onNodeWithTag(HighlightsTestTags.jumpItemCount(0), useUnmergedTree = true).getBoundsInRoot()
        val second = rule.onNodeWithTag(HighlightsTestTags.jumpItemCount(1), useUnmergedTree = true).getBoundsInRoot()
        assertEquals(first.right.value, second.right.value, 0.5f)
    }
}
