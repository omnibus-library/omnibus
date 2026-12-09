package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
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
}
