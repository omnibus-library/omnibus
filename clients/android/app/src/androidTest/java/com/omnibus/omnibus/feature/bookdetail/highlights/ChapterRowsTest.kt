package com.omnibus.omnibus.feature.bookdetail.highlights

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The By chapter list: which rows show, in what order, and what a tap on one asks for. */
class ChapterRowsTest {

    @get:Rule
    val rule = createComposeRule()

    private val toggled = mutableListOf<RowKey>()
    private var folds = 0
    private var handled = 0

    /** Sets [state] as the window is, or as a window [windowWidthDp] wide when given. */
    private fun setContent(state: HighlightsUIState, windowWidthDp: Int? = null) {
        rule.setContent {
            val configuration = LocalConfiguration.current
            val window = windowWidthDp?.let { Configuration(configuration).apply { screenWidthDp = it } } ?: configuration
            CompositionLocalProvider(LocalConfiguration provides window) {
                OmnibusTheme(darkTheme = true) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        HighlightsContent(
                            state,
                            HighlightsHandlers(
                                onToggleChapter = { toggled += it },
                                onToggleFold = { folds++ },
                                onJumpHandled = { handled++ },
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun header(index: Int) = rule.onNodeWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(index)))

    @Test
    fun threeOpenChapters_showEveryRow() {
        setContent(mapState(testMap(lead = listOf(0, 1, 2).map { testChapterRow(it, count = 5) })))

        rule.onAllNodes(highlightRowMatcher).assertCountEquals(15)
    }

    @Test
    fun aClosedChapter_showsItsHeaderAndNoCards() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0, open = false)))))

        header(0).assertIsDisplayed()
        rule.onAllNodes(highlightRowMatcher).assertCountEquals(0)
    }

    @Test
    fun aHeader_isNamedForItsTitleAndCount() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0, count = 3, title = "Ash")))))

        header(0).assertContentDescriptionEquals("Ash, 3 highlights")
    }

    @Test
    fun aHeader_namesWhetherItsRowIsOpen() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0, open = true), testChapterRow(1, open = false)))))

        header(0).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        header(1).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    }

    @Test
    fun tappingAHeader_asksToToggleItsRow() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(4)))))

        header(4).performClick()

        assertEquals(listOf<RowKey>(RowKey.Chapter(4)), toggled)
    }

    @Test
    fun aHeader_hasNoColourBarInAWindowNarrowerThan720Dp() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)))), windowWidthDp = 719)

        rule.onAllNodesWithTag(HighlightsTestTags.MIX, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aHeader_showsItsColourBarInAWindow720DpWide() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)))), windowWidthDp = 720)

        rule.onAllNodesWithTag(HighlightsTestTags.MIX, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun theReadersChapter_isMarkedReadingNow() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0), testChapterRow(1, reading = true)))))

        rule.onAllNodes(hasText("Reading now")).assertCountEquals(1)
        rule.onNodeWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(1))).assert(hasText("Reading now"))
    }

    @Test
    fun theReadersChapterHeader_isNamedReadingNowToo() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(1, count = 3, title = "Ash", reading = true)))))

        header(1).assertContentDescriptionEquals("Reading now, Ash, 3 highlights")
    }

    @Test
    fun withTheOtherChaptersFolded_theLeadingChapterComesFirstThenTheFoldRow() {
        val lead = testChapterRow(1, count = 10)
        val folded = listOf(testChapterRow(0, count = 10, open = false), testChapterRow(2, count = 10, open = false))
        setContent(mapState(testMap(lead = listOf(lead), folded = folded)))

        val leadTop = header(1).getUnclippedBoundsInRoot().top
        val foldTop = rule.onNodeWithTag(HighlightsTestTags.FOLD).getUnclippedBoundsInRoot().top
        assertTrue("the leading chapter's header sits above the fold row", leadTop < foldTop)
        rule.onNodeWithTag(HighlightsTestTags.FOLD).assertTextEquals("2 other chapters · 20 highlights", "Show")
    }

    @Test
    fun theFoldedHeaders_stayOutOfTheListUntilTheFoldIsExpanded() {
        val folded = listOf(testChapterRow(0, open = false), testChapterRow(2, open = false))
        setContent(mapState(testMap(lead = listOf(testChapterRow(1)), folded = folded)))

        rule.onAllNodesWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(0))).assertCountEquals(0)
        rule.onAllNodesWithTag(HighlightsTestTags.rowHeader(RowKey.Chapter(2))).assertCountEquals(0)
    }

    @Test
    fun anExpandedFold_listsBothFoldedHeaders() {
        val folded = listOf(testChapterRow(0, open = false), testChapterRow(2, open = false))
        setContent(mapState(testMap(lead = listOf(testChapterRow(1)), folded = folded, foldOpen = true)))

        header(0).assertIsDisplayed()
        header(2).assertIsDisplayed()
        rule.onNodeWithTag(HighlightsTestTags.FOLD).assertTextEquals("2 other chapters · 6 highlights", "Hide")
    }

    @Test
    fun tappingTheFoldRow_asksToToggleTheFold() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(1)), folded = listOf(testChapterRow(0, open = false)))))

        rule.onNodeWithTag(HighlightsTestTags.FOLD).performClick()

        assertEquals(1, folds)
    }

    @Test
    fun theTrailingLine_countsTheChaptersWithNoHighlights() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)), emptyChapters = 4)))

        rule.onNodeWithTag(HighlightsTestTags.TRAILING).assertTextEquals("4 more chapters, no highlights yet")
    }

    @Test
    fun theTrailingLine_isSingularForOneChapter() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)), emptyChapters = 1)))

        rule.onNodeWithTag(HighlightsTestTags.TRAILING).assertTextEquals("1 more chapter, no highlights yet")
    }

    @Test
    fun withNoEmptyChapters_thereIsNoTrailingLine() {
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)), emptyChapters = 0)))

        rule.onAllNodesWithTag(HighlightsTestTags.TRAILING).assertCountEquals(0)
    }

    @Test
    fun thePdfPagesAndUnplacedGroups_follow_theChapters() {
        val groups = listOf(
            testChapterRow(7, open = false).copy(key = RowKey.PdfPages, title = ""),
            testChapterRow(8, open = false).copy(key = RowKey.Unplaced, title = ""),
        )
        setContent(mapState(testMap(lead = listOf(testChapterRow(0)), groups = groups)))

        rule.onNodeWithTag(HighlightsTestTags.rowHeader(RowKey.PdfPages)).assertContentDescriptionEquals("PDF pages, 3 highlights")
        rule.onNodeWithTag(HighlightsTestTags.rowHeader(RowKey.Unplaced)).assertContentDescriptionEquals("Unplaced, 3 highlights")
    }

    @Test
    fun aJump_bringsTheRowFarBelowIntoViewAndSaysItDid() {
        val rows = (0 until 40).map { testChapterRow(it, open = false) }
        setContent(mapState(testMap(lead = rows), jump = JumpTarget.Row(RowKey.Chapter(39))))

        rule.waitForIdle()

        header(39).assertIsDisplayed()
        assertEquals(1, handled)
    }

    @Test
    fun aStructureFailure_showsTheMessageAndEveryRow() {
        val rows = List(4) { testRow(it + 1L) }
        setContent(HighlightsUIState(HighlightsUIContent.Loaded(rows, map = null, structureFailed = true), 0L))

        rule.onNodeWithText("The chapters couldn't load.").assertIsDisplayed()
        rule.onAllNodes(highlightRowMatcher).assertCountEquals(4)
    }
}
